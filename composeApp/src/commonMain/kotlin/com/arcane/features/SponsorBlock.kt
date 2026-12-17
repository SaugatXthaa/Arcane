package com.arcane.features

import com.arcane.core.net.Http
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.builtins.ListSerializer

/**
 * SponsorBlock integration (sponsor.ajay.app) — the open crowd-sourced
 * segment database. Skip modes, category controls, progress markers, skip
 * notices and sounds, plus vote/submit endpoints, mirroring the SponsorBlock
 * feature set. Segments resolve by video ID; content that has no YouTube key
 * keeps its provider intro/outro windows handled by the same skip engine in
 * the player chrome (unified notice + marker rendering).
 */
object SponsorBlockApi {

    private const val BASE = "https://sponsor.ajay.app/api"
    private val JSON = Json { ignoreUnknownKeys = true; isLenient = true }

    @Serializable
    data class Segment(
        val category: String,
        val startSec: Double,
        val endSec: Double,
        val uuid: String = "",
        val actionType: String = "skip",
    )

    @Serializable
    private data class RawSegment(
        val category: String = "",
        val videoDuration: Double = 0.0,
        val actionType: String = "skip",
        val uuid: String = "",
        val segment: List<Double> = emptyList(),
    )

    /** Category catalog — key, display name, marker color (SponsorBlock palette). */
    data class CategoryDef(val key: String, val label: String, val color: Long)
    val CATEGORIES = listOf(
        CategoryDef("sponsor", "Sponsor", 0xFF00D400),
        CategoryDef("selfpromo", "Unpaid/Self promotion", 0xFFFFE800),
        CategoryDef("interaction", "Interaction reminder", 0xFFCC00FF),
        CategoryDef("intro", "Intermission/Intro", 0xFF00FFFF),
        CategoryDef("outro", "Outro", 0xFF0202ED),
        CategoryDef("preview", "Preview/Recap", 0xFF008FD6),
        CategoryDef("filler", "Filler tangent", 0xFF7300FF),
        CategoryDef("music_offtopic", "Non-music", 0xFFFF9900),
        CategoryDef("poi_highlight", "Highlight", 0xFFFF1680),
    )
    fun categoryLabel(key: String): String = CATEGORIES.firstOrNull { it.key == key }?.label ?: key
    fun categoryColor(key: String): Long = CATEGORIES.firstOrNull { it.key == key }?.color ?: 0x88888800

    /** Fetch skip segments for a video. No key / no segments → empty list. */
    suspend fun fetch(videoId: String, categories: List<String>): List<Segment> {
        if (videoId.isBlank() || categories.isEmpty()) return emptyList()
        return runCatching {
            val cats = categories.joinToString(",") { "category=$it" }
            val body = Http.text("$BASE/skipSegments?videoID=$videoId&$cats&actionType=skip", timeoutMs = 10_000)
            val raw = JSON.decodeFromString(ListSerializer(RawSegment.serializer()), body)
            raw.filter { it.segment.size >= 2 }.map {
                Segment(
                    category = it.category,
                    startSec = it.segment[0],
                    endSec = it.segment[1],
                    uuid = it.uuid,
                    actionType = it.actionType,
                )
            }.filter { it.endSec > it.startSec }
        }.getOrDefault(emptyList())
    }

    /** Vote a segment up/down (POST, fire-and-forget; failures ignored). */
    suspend fun vote(uuid: String, upvote: Boolean) {
        if (uuid.isBlank()) return
        runCatching {
            Http.post(
                "$BASE/voteOnSponsorTime?uuid=$uuid&userID=${deviceId()}&type=${if (upvote) 1 else 0}",
                body = "{}",
                timeoutMs = 8_000,
            )
        }
    }

    @Serializable
    private data class SegmentPayload(
        val videoID: String,
        val startTime: Double,
        val endTime: Double,
        val category: String,
    )

    /** Submit a new segment for the video (POST, fire-and-forget). */
    suspend fun submit(videoId: String, category: String, startSec: Double, endSec: Double) {
        if (videoId.isBlank() || endSec <= startSec) return
        runCatching {
            Http.post(
                "$BASE/skipSegments?videoID=$videoId&userID=${deviceId()}",
                body = JSON.encodeToString(
                    ListSerializer(SegmentPayload.serializer()),
                    listOf(SegmentPayload(videoId, startSec, endSec, category)),
                ),
                timeoutMs = 10_000,
            )
        }
    }

    /** Stable per-install anonymous userID (no account, no tracking). */
    fun deviceId(): String =
        com.arcane.core.store.Kv.get("sb_userid") ?: run {
            val id = (0..31).map { "0123456789abcdef".random() }.joinToString("")
            com.arcane.core.store.Kv.put("sb_userid", id)
            id
        }
}

/**
 * Per-player skip engine. The player chrome feeds the current position every
 * tick and receives either "you are inside a skippable segment" (manual mode
 * renders the pill) or an auto-skip decision. Also owns the markers list the
 * progress bar draws.
 */
class SponsorBlockController(private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)) {

    val segments = kotlinx.coroutines.flow.MutableStateFlow<List<SponsorBlockApi.Segment>>(emptyList())
    /** VideoId currently bound — empty when the content has no YouTube key. */
    val videoId = kotlinx.coroutines.flow.MutableStateFlow("")

    /** Segment key -> last time we auto-skipped it (avoid skip loops at boundaries). */
    private val lastSkipAt = mutableMapOf<String, Long>()
    private var fetchJob: Job? = null
    private val mutex = Mutex()

    /** (Re)load segments for a video. Empty/blank id clears. */
    fun bind(key: String?, categories: List<String>) {
        val id = key?.trim().orEmpty()
        if (id == videoId.value) return
        videoId.value = id
        segments.value = emptyList()
        fetchJob?.cancel()
        if (id.isEmpty()) return
        fetchJob = scope.launch {
            val loaded = SponsorBlockApi.fetch(id, categories)
            if (videoId.value == id) segments.value = loaded
        }
    }

    fun clear() {
        fetchJob?.cancel()
        videoId.value = ""
        segments.value = emptyList()
        lastSkipAt.clear()
    }

    /**
     * Evaluate the position — returns the segment that should be skipped NOW
     * (auto mode), or null. Manual mode never auto-decides; the chrome asks
     * [segmentAt] for the pill. Skips honor a 2s re-entry guard per segment.
     * The guard map is read AND written under the mutex (the tick loop runs
     * on the UI dispatcher while fetches run on Default — never touch it
     * unsynchronized).
     */
    suspend fun autoSkipTarget(
        posSec: Double,
        categories: List<String>,
        autoSkip: Boolean,
    ): SponsorBlockApi.Segment? {
        if (!autoSkip) return null
        val hit = segmentAt(posSec, categories) ?: return null
        val now = com.arcane.core.store.nowMs()
        val key = hit.uuid.ifEmpty { hit.category }
        val shouldSkip = mutex.withLock {
            val last = lastSkipAt[key] ?: 0L
            if (now - last < 2_000) false else { lastSkipAt[key] = now; true }
        }
        return if (shouldSkip) hit else null
    }

    /** The segment containing [posSec] (for the manual skip pill). */
    fun segmentAt(posSec: Double, categories: List<String>): SponsorBlockApi.Segment? =
        segments.value.firstOrNull {
            it.category in categories && posSec >= it.startSec && posSec < it.endSec
        }

    /** Segment touching [posSec] within [graceSec] — keeps the manual pill visible briefly. */
    fun segmentNear(posSec: Double, categories: List<String>, graceSec: Double = 8.0): SponsorBlockApi.Segment? =
        segments.value.firstOrNull {
            it.category in categories && posSec >= it.startSec - graceSec && posSec < it.endSec
        }
}
