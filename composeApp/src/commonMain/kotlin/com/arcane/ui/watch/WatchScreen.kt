package com.arcane.ui.watch

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.arcane.core.i18n.I18n
import com.arcane.core.store.DataStore
import com.arcane.core.store.Kv
import com.arcane.core.store.ListStatus
import com.arcane.core.store.Lists
import com.arcane.core.store.LocalListEntry
import com.arcane.core.store.Progress
import com.arcane.core.store.Settings
import com.arcane.core.store.WatchProgress
import com.arcane.core.store.nowMs
import com.arcane.core.theme.LocalArcaneColors
import com.arcane.data.anilist.FuzzyDate
import com.arcane.data.anilist.Media
import com.arcane.data.anilist.fetchMedia
import com.arcane.data.anilist.fetchMediaBatch
import com.arcane.data.providers.ResolvedServer
import com.arcane.data.providers.StreamResolver
import com.arcane.data.providers.nextFallbackServer
import com.arcane.data.providers.pickPreferredServer
import com.arcane.data.providers.serverMatchesAudio
import com.arcane.features.DeArrowApi
import com.arcane.features.PlayQueue
import com.arcane.features.RydApi
import com.arcane.features.SleepTimer
import com.arcane.features.VideoLinks
import com.arcane.downloads.DownloadManager
import com.arcane.player.YouTubePlayer
import com.arcane.player.PlayerEngine
import com.arcane.player.PlayerHost
import com.arcane.player.PlayerSource
import com.arcane.player.SubtitleInfo
import com.arcane.player.createPlayerEngine
import com.arcane.player.playerHaptic
import com.arcane.ui.components.CoverAvatar
import com.arcane.ui.components.LocalToast
import com.arcane.ui.components.PillButton
import com.arcane.ui.components.WebBottomSheet
import com.arcane.ui.components.WebIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlin.math.roundToInt

/**
 * Watch page — 1:1 port of the web app/watch/page.tsx (YouTube watch-page
 * parity): NO top bar while content plays (player starts right below the
 * status bar on a black strip), player area ("Starting playback…" cover
 * state + glass back chevron), title/info strip opening the description
 * sheet, action row (avatar + SaveToList + like/dislike/share/download/
 * comments), Audio/Server chips, Episodes / Watch order / More like this
 * tabs, local comments, go-to-top pill and the Audio/Server/Download/Share/
 * Episode-options/Description sheets. Server resolution mirrors the page's
 * wave merging (9s/22s/38s pickups, auto-pick via pickPreferredServer,
 * playback-error fallback via nextFallbackServer).
 */

/* ---------------- helpers (web lib/format.ts + lib/anilist.ts ports) ---------------- */

private val MONTHS = listOf(
    "January", "February", "March", "April", "May", "June",
    "July", "August", "September", "October", "November", "December",
)
private val MONTHS_SHORT = listOf(
    "Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec",
)

private fun compactNumber(n: Long?): String {
    if (n == null) return ""
    val v = n.toDouble()
    fun trim(x: Double): String {
        val one = (x * 10).roundToInt() / 10.0
        return if (one == kotlin.math.floor(one)) one.toInt().toString() else one.toString()
    }
    return when {
        v >= 1e9 -> "${trim(v / 1e9)}B"
        v >= 1e6 -> "${trim(v / 1e6)}M"
        v >= 1e3 -> "${trim(v / 1e3)}K"
        else -> n.toString()
    }
}

private fun timeAgoLabel(ts: Long): String {
    val mins = (nowMs() - ts) / 60000
    fun plural(n: Long, w: String) = "$n $w${if (n == 1L) "" else "s"} ago"
    if (mins < 1) return "just now"
    if (mins < 60) return plural(mins, "minute")
    val hours = mins / 60
    if (hours < 24) return plural(hours, "hour")
    val days = hours / 24
    if (days < 7) return plural(days, "day")
    val weeks = days / 7
    if (weeks < 5) return plural(weeks, "week")
    val months = days / 30
    if (months < 12) return plural(months, "month")
    return plural(days / 365, "year")
}

private fun formatLabelOf(f: String?): String = when (f) {
    "TV" -> "TV Series"
    "TV_SHORT" -> "TV Short"
    "MOVIE" -> "Movie"
    "SPECIAL" -> "Special"
    "OVA" -> "OVA"
    "ONA" -> "ONA"
    "MUSIC" -> "Music"
    null, "" -> ""
    else -> f
}

private fun statusLabelOf(s: String?): String = when (s) {
    "FINISHED" -> "Finished"
    "RELEASING" -> "Airing"
    "NOT_YET_RELEASED" -> "Upcoming"
    "CANCELLED" -> "Cancelled"
    "HIATUS" -> "On Hiatus"
    null, "" -> ""
    else -> s
}

private fun formatDurationLabel(minutes: Int?): String {
    if (minutes == null || minutes <= 0) return ""
    if (minutes < 60) return "$minutes min"
    val h = minutes / 60
    val m = minutes % 60
    return if (m != 0) "$h hr $m min" else "$h hr"
}

private fun countdownLabel(seconds: Long): String {
    if (seconds <= 0) return "now"
    val d = seconds / 86400
    val h = (seconds % 86400) / 3600
    val m = (seconds % 3600) / 60
    return when {
        d > 0 -> "${d}d ${h}h"
        h > 0 -> "${h}h ${m}m"
        else -> "${m}m"
    }
}

private fun startDateLabelOf(d: FuzzyDate?): String {
    val year = d?.year ?: return ""
    val sb = StringBuilder()
    d.month?.let { if (it in 1..12) sb.append(MONTHS[it - 1]).append(" ") }
    d.day?.let { sb.append(it).append(", ") }
    sb.append(year)
    return sb.toString()
}

private fun stripHtmlOf(html: String?): String {
    if (html.isNullOrBlank()) return ""
    return html
        .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("</?(?!br)[^>]*>", RegexOption.IGNORE_CASE), "")
        .replace("&quot;", "\"")
        .replace("&#039;", "'")
        .replace("&apos;", "'")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&mdash;", "—")
        .replace("&hellip;", "…")
        .replace("&nbsp;", " ")
        .trim()
}

/** web episodeCount(d) */
private fun episodeTotal(m: Media?): Int {
    if (m == null) return 12
    if (m.format == "MOVIE") return 1
    m.episodes?.let { return it }
    if (m.streamingEpisodes.isNotEmpty()) return m.streamingEpisodes.size
    m.nextAiringEpisode?.let { return maxOf(1, it.episode - 1) }
    return if (m.format == "ONA" || m.format == "TV") 12 else 1
}

private fun epTitleFor(m: Media?, n: Int): String {
    val raw = m?.streamingEpisodes?.getOrNull(n - 1)?.title
    val stripped = raw?.replace(Regex("^Episode\\s+\\d+\\s*[-–:]?\\s*", RegexOption.IGNORE_CASE), "")?.trim()
    return if (stripped.isNullOrEmpty()) "Episode $n" else stripped
}

private fun episodeLabelFor(ep: Int, total: Int): String =
    if (total > 0) "EP $ep/$total" else "EP $ep"

/* ---------------- local comments (Kv JSON list) ---------------- */

@Serializable
private data class CommentItem(val id: Long, val text: String, val at: Long)

private fun loadComments(mediaId: Int, ep: Int): List<CommentItem> {
    val raw = Kv.get("comments:$mediaId:$ep") ?: return emptyList()
    return runCatching {
        DataStore.json.decodeFromString(ListSerializer(CommentItem.serializer()), raw)
    }.getOrDefault(emptyList())
}

private fun saveComments(mediaId: Int, ep: Int, list: List<CommentItem>) {
    Kv.put(
        "comments:$mediaId:$ep",
        DataStore.json.encodeToString(ListSerializer(CommentItem.serializer()), list),
    )
}

/**
 * Shared engine holder — web playbackBridge parity. One engine per
 * (media, episode) that SURVIVES back navigation: PiP/miniplayer keeps the
 * stream alive after onBack(), and re-entering the same episode resumes the
 * running playback instead of restarting it (PlayerScreen guards with
 * lastUrl). A different episode releases the previous engine.
 *
 * INTERNAL so the AppRoot floating-miniplayer overlay can reach the same
 * still-playing engine when the watch page is minimized to a window.
 */
internal object WatchEnginePool {
    var engine: PlayerEngine? = null
    var key: String = ""
    var lastUrl: String = ""

    fun acquire(key: String): PlayerEngine {
        if (this.key != key) {
            engine?.release()
            engine = createPlayerEngine()
            this.key = key
            lastUrl = ""
        }
        return engine ?: createPlayerEngine().also { engine = it }
    }

    /** Current engine without acquiring (floating-miniplayer overlay). */
    fun engineOrNull(): PlayerEngine? = engine

    /** Close the floating miniplayer for good — stop and drop the engine. */
    fun releaseAndClear() {
        runCatching { engine?.release() }
        engine = null
        key = ""
        lastUrl = ""
    }
}

/* ---------------- watch screen ---------------- */

/** YouTube video key from a stream URL — powers SponsorBlock/RYD/DeArrow. */
private fun youtubeIdOf(url: String): String = run {
    val m = Regex("(?:youtube\\.com/(?:watch\\?v=|embed/|shorts/)|youtu\\.be/)([A-Za-z0-9_-]{11})").find(url)
    m?.groupValues?.get(1).orEmpty()
}

@Composable
fun WatchScreen(
    mediaId: Int,
    episode: Int,
    startAtMs: Long,
    onBack: () -> Unit,
    onOpenMedia: (Int) -> Unit,        // open another anime's watch page (new page)
    onOpenDetail: (Int) -> Unit,       // open anime detail
    onOpenSearch: (String) -> Unit,
    onOpenSettings: (String) -> Unit = {},
    onSwitchSeries: (Int, Int) -> Unit = { id, _ -> onOpenMedia(id) },
    // YouTube season-switch parity: selecting another series (or a queue item
    // from another series) swaps the page in place — back exits the player
    // instead of stepping back through every visited series
) {
    val arcane = LocalArcaneColors.current
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    val settings = Settings.current

    var media by remember { mutableStateOf<Media?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var currentEpisode by remember(mediaId) { mutableIntStateOf(episode.coerceAtLeast(1)) }
    var liked by remember(mediaId, currentEpisode) { mutableStateOf<String?>(null) }
    // Return YouTube Dislike counts for YouTube-keyed content (ytkace parity)
    var rydCounts by remember(mediaId, currentEpisode) { mutableStateOf<com.arcane.features.RydApi.Counts?>(null) }
    // DeArrow community title for YouTube-keyed content (ytkace parity —
    // replaces the default title when the setting is on and branding exists)
    var deArrowTitle by remember(mediaId, currentEpisode) { mutableStateOf<String?>(null) }
    // keyed by mediaId: switching SERIES (YouTube season switch) lands on the
    // new series' EPISODES list, never stuck on the tab you switched from
    var tab by remember(mediaId) { mutableStateOf("episodes") }
    var order by remember(mediaId) { mutableStateOf<List<Media>>(emptyList()) }
    var orderLoading by remember { mutableStateOf(false) }
    var progressMap by remember { mutableStateOf<Map<Int, Pair<Double, Double>>>(emptyMap()) }
    var progressTick by remember(mediaId) { mutableIntStateOf(0) }
    var kebabEp by remember { mutableStateOf<Int?>(null) }
    var audioSheet by remember { mutableStateOf(false) }
    var serverSheet by remember { mutableStateOf(false) }
    var dlSheet by remember { mutableStateOf(false) }
    var shareSheet by remember { mutableStateOf(false) }
    var descOpen by remember { mutableStateOf(false) }
    var commentsOpen by remember { mutableStateOf(false) }
    var comments by remember(mediaId, currentEpisode) { mutableStateOf<List<CommentItem>>(emptyList()) }
    var commentText by remember { mutableStateOf("") }
    var saveMenuOpen by remember { mutableStateOf(false) }
    var listEntry by remember(mediaId) { mutableStateOf(Lists.get(mediaId)) }
    var showTop by remember { mutableStateOf(false) }
    val scrollState = rememberScrollState()

    // servers / resolution state
    var servers by remember(mediaId, currentEpisode) { mutableStateOf<List<ResolvedServer>>(emptyList()) }
    var serverId by remember(mediaId, currentEpisode) { mutableStateOf("") }
    var autoLockId by remember(mediaId, currentEpisode) { mutableStateOf<String?>(null) }
    var failedIds by remember(mediaId, currentEpisode) { mutableStateOf<Set<String>>(emptySet()) }
    var resolving by remember(mediaId, currentEpisode) { mutableStateOf(true) }
    var resolveGaveUp by remember(mediaId, currentEpisode) { mutableStateOf(false) }
    var started by remember(mediaId, currentEpisode) { mutableStateOf(false) }
    var resumeAtMs by remember(mediaId, currentEpisode) { mutableStateOf(0L) }
    var resolveTick by remember(mediaId) { mutableIntStateOf(0) }
    var lastFallbackAt by remember { mutableStateOf(0L) }
    var audioLang by remember { mutableStateOf(Settings.current.audioLang) }

    // download-sheet options
    var dlQueue by remember { mutableStateOf("1") }
    var dlQuality by remember { mutableStateOf(Settings.current.dlDefaultQuality) }
    var dlAudio by remember { mutableStateOf(Settings.current.audioLang) }
    var dlSubs by remember { mutableStateOf("original") }
    var dlBusy by remember { mutableStateOf(false) }
    var dlMsg by remember { mutableStateOf("") }

    // YouTube fullscreen: when the player enters fullscreen the watch page
    // reflows so the player fills the ENTIRE screen (no top bar, no content
    // below) — the exact behavior the user reported as "full display doesn't work".
    // Hoisted as a MutableState and handed to ArcanePlayer so the player's own
    // chrome state survives the layout-slot swap.
    val playerFullscreen = remember { mutableStateOf(false) }

    // Android system PiP: while the activity is inside the system PiP window,
    // the page reflows to PLAYER-ONLY fullscreen so the floating window shows
    // just the video (YouTube PiP parity) — and restores the user's mode on exit.
    // (The fullscreen branch below still requires a resolved server; without
    // one the reflow is a no-op.)
    var prePipFullscreen by remember { mutableStateOf(false) }
    LaunchedEffect(com.arcane.player.SystemPip.active) {
        if (com.arcane.player.SystemPip.active) {
            prePipFullscreen = playerFullscreen.value
            playerFullscreen.value = true
        } else {
            playerFullscreen.value = prePipFullscreen
        }
    }

    val total = episodeTotal(media)
    val engine = remember(mediaId, currentEpisode) { WatchEnginePool.acquire("$mediaId:$currentEpisode") }
    val engineState by engine.state.collectAsState()
    val downloads by DownloadManager.items.collectAsState()
    val downloaded = downloads.firstOrNull { it.anilistId == mediaId && it.episode == currentEpisode }
    val lang = settings.language
    fun t(key: String): String = I18n.t(lang, key)

    // YouTube miniplayer hand-off: when the player minimized itself (chevron
    // down / PiP button / swipe-down), activate the floating window on exit
    // instead of tearing anything down — the pool keeps the engine playing.
    DisposableEffect(mediaId, currentEpisode) {
        onDispose {
            if (com.arcane.player.MiniPlayer.minimizePending) {
                com.arcane.player.MiniPlayer.minimizePending = false
                com.arcane.player.MiniPlayer.activate(
                    mediaId = mediaId,
                    episode = currentEpisode,
                    title = media?.title?.display() ?: "",
                    epLabel = episodeLabelFor(currentEpisode, episodeTotal(media)),
                )
            }
        }
    }

    // keep the resolved position when switching servers/audio (resumeAtRef)
    LaunchedEffect(engineState.positionMs) {
        if (!started && engineState.positionMs > 2000) started = true
    }

    fun selectedServer(): ResolvedServer? {
        val pinned = if (serverId.isNotEmpty()) servers.firstOrNull { it.id == serverId } else null
        if (pinned != null) {
            autoLockId = pinned.id
            return pinned
        }
        val locked = autoLockId?.let { id -> servers.firstOrNull { it.id == id } }
        if (locked != null && started) return locked
        val pick = pickPreferredServer(servers, audioLang, Settings.current.defaultServer)
        autoLockId = pick?.id
        return pick
    }
    val selected = selectedServer()
    val actualAudio = when (selected?.audio) {
        "dub" -> "Dub"
        "hardsub" -> "Hardsub"
        "sub" -> "Sub"
        else -> when (audioLang) {
            "dub" -> "Dub"
            "hardsub" -> "Hardsub"
            else -> "Sub"
        }
    }

    /* ---------------- data loading ---------------- */

    LaunchedEffect(mediaId) {
        media = null
        error = null
        descOpen = false
        val m = runCatching { fetchMedia(mediaId) }.getOrNull()
        if (m == null) error = "Failed to load anime" else media = m
        listEntry = Lists.get(mediaId)
    }

    // likes + comments + sync toast (web [mediaId, ep] effect)
    LaunchedEffect(mediaId, currentEpisode) {
        liked = Kv.get("likes:$mediaId:$currentEpisode")?.takeIf { it == "like" || it == "dislike" }
        comments = loadComments(mediaId, currentEpisode)
        toast.show("Sync to episode $currentEpisode")
    }

    // per-episode progress map for the episodes tab
    LaunchedEffect(media?.id, total, progressTick) {
        val m = media ?: return@LaunchedEffect
        val map = mutableMapOf<Int, Pair<Double, Double>>()
        for (i in 1..minOf(total, 300)) {
            val h = Progress.forEpisode(m.id, i)
            if (h != null && h.durationSec > 0) map[i] = h.positionSec to h.durationSec
        }
        progressMap = map
    }

    // resolve servers for this episode, then merge the late waves (9s/22s/38s)
    LaunchedEffect(mediaId, currentEpisode, audioLang, resolveTick) {
        resolving = true
        resolveGaveUp = false
        failedIds = emptySet()
        serverId = ""
        autoLockId = null
        started = false
        val first = StreamResolver.mergeFull(
            runCatching { StreamResolver.resolveAll(mediaId, currentEpisode, resolveTick > 0) }.getOrNull()?.servers ?: emptyList(),
        )
        if (first.isNotEmpty()) {
            servers = first
            val hasWant = first.any { serverMatchesAudio(it, audioLang) }
            if (!hasWant) {
                toast.show(if (audioLang == "dub") "Dub audio not available — playing Sub" else "Sub audio not available — playing Dub")
            }
        }
        resolving = false
        var anyFound = first.isNotEmpty()
        if (first.isEmpty()) {
            // nothing yet — keep retrying quietly until servers show up.
            // Ladder step 0: a DIRECT site-lane hit — the deployed origin is
            // the same endpoint the web watch page uses and answers in ~1-3s
            // when healthy, so a device whose on-device scraper lanes are
            // blocked gets servers in seconds instead of "Searching for
            // server" forever. Later steps keep the full resolver (forced).
            val fastSite = runCatching { com.arcane.data.providers.SiteStreams.servers(mediaId, currentEpisode) }.getOrNull().orEmpty()
            if (fastSite.isNotEmpty()) {
                servers = StreamResolver.mergeFull(fastSite)
                anyFound = true
            }
            if (!anyFound) for (d in listOf(6000L, 16000L, 30000L)) {
                kotlinx.coroutines.delay(d)
                val r2 = runCatching { StreamResolver.resolveAll(mediaId, currentEpisode, d >= 20000L) }.getOrNull() ?: continue
                val merged = StreamResolver.mergeFull(r2.servers)
                if (merged.isNotEmpty()) {
                    servers = merged
                    anyFound = true
                    break
                }
                // every ladder step also re-hits the site lane directly
                val siteRetry = runCatching { com.arcane.data.providers.SiteStreams.servers(mediaId, currentEpisode) }.getOrNull().orEmpty()
                if (siteRetry.isNotEmpty()) {
                    servers = StreamResolver.mergeFull(siteRetry)
                    anyFound = true
                    break
                }
            }
        }
        // honest failure state: after the full retry ladder, surface a retry
        // affordance instead of an eternal spinner (late waves still merge)
        if (!anyFound && servers.isEmpty()) resolveGaveUp = true
        // LATE WAVES: append servers we don't have yet — the playing server is
        // never yanked, the list simply grows
        for (d in listOf(9000L, 22000L, 38000L)) {
            kotlinx.coroutines.delay(d)
            val r2 = runCatching { StreamResolver.resolveAll(mediaId, currentEpisode, false) }.getOrNull() ?: continue
            val merged = StreamResolver.mergeFull(r2.servers)
            if (merged.isEmpty()) continue
            val have = servers.map { it.group to it.url.takeLast(48) }.toSet()
            val additions = merged.filter { (it.group to it.url.takeLast(48)) !in have }
            if (additions.isNotEmpty()) servers = servers + additions
        }
    }

    // feed the engine when the playing server changes
    LaunchedEffect(selected?.id) {
        val s = selected ?: return@LaunchedEffect
        val st = engine.state.value
        val alreadyPlaying = WatchEnginePool.lastUrl == s.url && st.durationMs > 0 && st.positionMs > 0
        if (alreadyPlaying) return@LaunchedEffect
        val hist = Progress.forEpisode(mediaId, currentEpisode)
        val routeStart = if (currentEpisode == episode) startAtMs else 0L
        val resumeSec = when {
            resumeAtMs > 0 -> resumeAtMs / 1000.0
            routeStart > 0 -> routeStart / 1000.0
            hist != null && hist.durationSec > 0 && hist.positionSec / hist.durationSec < 0.95 -> hist.positionSec
            else -> 0.0
        }
        resumeAtMs = 0L
        engine.setSource(
            PlayerSource(
                url = s.url,
                type = s.type,
                headers = s.headers,
                subtitles = s.subtitles.map { SubtitleInfo(it.label, it.url) },
                autoplay = true,
                startPositionMs = (resumeSec * 1000).toLong(),
                title = media?.title?.display() ?: "ARCANE",
                episodeLabel = episodeLabelFor(currentEpisode, total),
                introWindow = selectedServer()?.intro?.takeIf { it.end > it.start }?.let { it.start to it.end },
                outroWindow = selectedServer()?.outro?.takeIf { it.end > it.start }?.let { it.start to it.end },
                hasNext = total <= 0 || currentEpisode < total,
                hasPrev = currentEpisode > 1,
                serverLabel = selectedServer()?.label ?: "",
                audioLang = audioLang,
            ),
        )
        WatchEnginePool.lastUrl = s.url
        // the queue's "now playing" context (ytkace queue sheet header)
        PlayQueue.current.value = PlayQueue.QueueItem(
            id = "$mediaId:$currentEpisode",
            mediaId = mediaId,
            episode = currentEpisode,
            title = media?.title?.display() ?: "ARCANE",
            epLabel = episodeLabelFor(currentEpisode, total),
            cover = media?.coverImage?.best() ?: "",
            addedAt = nowMs(),
        )
    }

    // Return YouTube Dislike counts for the playing server's video key
    LaunchedEffect(selected?.id, currentEpisode, settings.rydCounts) {
        val vid = youtubeIdOf(selectedServer()?.url ?: "")
        if (vid.isEmpty() || !settings.rydCounts) {
            rydCounts = null
            return@LaunchedEffect
        }
        rydCounts = RydApi.votes(vid)
    }

    // DeArrow community titles (ytkace parity) — fetch branding for the
    // playing server's video key and swap the watch-page title when the
    // community submitted one. Off / no key / no branding → original title.
    LaunchedEffect(selected?.id, currentEpisode, settings.deArrow) {
        val vid = youtubeIdOf(selectedServer()?.url ?: "")
        if (vid.isEmpty() || !settings.deArrow) {
            deArrowTitle = null
            return@LaunchedEffect
        }
        deArrowTitle = DeArrowApi.branding(vid).title
    }

    // playback error → next fallback server (web handlePlaybackError)
    LaunchedEffect(engineState.error) {
        if (engineState.error == null) return@LaunchedEffect
        val cur = selectedServer() ?: return@LaunchedEffect
        val now = nowMs()
        if (now - lastFallbackAt < 1200) return@LaunchedEffect
        lastFallbackAt = now
        failedIds = failedIds + cur.id
        resumeAtMs = engine.state.value.positionMs
        val next = nextFallbackServer(servers, failedIds, cur.id, audioLang)
        if (next != null) {
            serverId = next.id
            toast.show("Server unavailable — switched to ${next.label}")
        } else {
            toast.show("All servers failed — try another episode or come back later.")
        }
    }

    // series chain (PREQUEL root → SEQUELs) — PRELOADED the moment the page's
    // media is known (not when the SERIES tab opens), so the list is already
    // there when the user taps the tab. Cached per media for instant reopens.
    LaunchedEffect(mediaId, media) {
        if (media == null || order.isNotEmpty() || orderLoading) return@LaunchedEffect
        orderLoading = true
        order = orderCache[mediaId] ?: runCatching { buildWatchOrder(mediaId, media) }.getOrDefault(emptyList())
        if (order.isNotEmpty()) orderCache[mediaId] = order
        orderLoading = false
    }

    // go-to-top visibility (web: scrollTop > 500)
    LaunchedEffect(scrollState) {
        snapshotFlow { scrollState.value }.collect { showTop = it > 500 }
    }

    /* ---------------- actions ---------------- */

    fun goEp(n: Int) {
        if (n >= 1 && (total <= 0 || n <= total)) currentEpisode = n
    }

    /** RYD vote submission (opt-in) — called by the host after setLike. */
    fun maybeSubmitRydVote(kind: String) {
        val vid = youtubeIdOf(selectedServer()?.url ?: "")
        if (Settings.current.rydVote && vid.isNotEmpty()) {
            scope.launch { RydApi.submitVote(vid, kind == "like") }
        }
    }

    fun saveProgress(positionMs: Long, durationMs: Long) {
        if (Settings.current.pauseHistory) return
        if (durationMs <= 0) return
        if (positionMs < 3000) return
        val posMs = if (positionMs >= durationMs * 0.95) 0L else positionMs
        Progress.save(
            WatchProgress(
                anilistId = mediaId,
                episode = currentEpisode,
                positionSec = posMs / 1000.0,
                durationSec = durationMs / 1000.0,
                updatedAt = nowMs(),
                title = media?.title?.display() ?: "",
                cover = media?.coverImage?.best() ?: "",
                episodeTitle = "",
                serverLabel = selectedServer()?.label ?: "",
            ),
        )
        Lists.get(mediaId)?.let { entry ->
            Lists.upsert(
                entry.copy(
                    progress = maxOf(entry.progress, currentEpisode),
                    updatedAt = nowMs(),
                ),
            )
        }
        progressTick++
    }

    fun switchAudio(lane: String) {
        if (audioLang == lane) return
        val pos = engine.state.value.positionMs
        if (pos > 3000) resumeAtMs = pos
        autoLockId = null
        failedIds = emptySet()
        serverId = ""
        audioLang = lane
        Settings.update { it.copy(audioLang = lane) }
        val label = when (lane) {
            "sub" -> "Sub (Japanese)"
            "hardsub" -> "Hardsub (Japanese)"
            else -> "Dub (English)"
        }
        toast.show("Audio: $label")
    }

    fun pickServer(id: String) {
        failedIds = emptySet()
        resumeAtMs = 0L
        serverId = id
        autoLockId = null
    }

    fun setLike(kind: String) {
        playerHaptic()
        val next = if (liked == kind) null else kind
        val key = "likes:$mediaId:$currentEpisode"
        if (next == null) Kv.remove(key) else Kv.put(key, next)
        liked = next
        toast.show(
            when (next) {
                "like" -> "Liked episode"
                "dislike" -> "Disliked episode"
                else -> "Reaction removed"
            },
        )
        // Return YouTube Dislike vote submission (opt-in, YouTube-keyed content)
        // lives in the host overrides (maybeSubmitRydVote) — host is declared later.
    }

    fun toggleList() {
        val m = media ?: return
        val existing = Lists.get(m.id)
        if (existing != null) {
            Lists.remove(m.id)
            listEntry = null
            toast.show("Removed from list")
        } else {
            Lists.upsert(
                LocalListEntry(
                    mediaId = m.id,
                    status = "watching",
                    progress = currentEpisode,
                    updatedAt = nowMs(),
                    title = m.title.display(),
                    cover = m.coverImage.best(),
                    episodes = total,
                ),
            )
            listEntry = Lists.get(m.id)
            toast.show("Added to list")
        }
    }

    fun saveToListStatus(status: String) {
        val m = media ?: return
        val now = nowMs()
        val existing = Lists.get(m.id)
        val entry = existing?.copy(status = status, updatedAt = now)
            ?: LocalListEntry(
                mediaId = m.id,
                status = status,
                progress = 0,
                updatedAt = now,
                title = m.title.display(),
                cover = m.coverImage.best(),
                episodes = total,
            )
        Lists.upsert(entry)
        listEntry = entry
        saveMenuOpen = false
        toast.show("Saved to \u201C${ListStatus.label(status)}\u201D")
    }

    fun removeFromList() {
        Lists.remove(mediaId)
        listEntry = null
        saveMenuOpen = false
        toast.show("Removed from your list")
    }

    fun markWatched(n: Int, watched: Boolean) {
        if (watched) {
            Progress.save(
                WatchProgress(
                    anilistId = mediaId,
                    episode = n,
                    positionSec = 0.0,
                    durationSec = ((media?.duration ?: 24) * 60).toDouble(),
                    updatedAt = nowMs(),
                    title = media?.title?.display() ?: "",
                    cover = media?.coverImage?.best() ?: "",
                ),
            )
            toast.show("Episode $n marked as watched")
        } else {
            val h = Progress.forEpisode(mediaId, n)
            if (h != null) {
                // no remove API on Progress — write an empty (duration-0) tombstone
                Progress.save(
                    WatchProgress(
                        anilistId = mediaId,
                        episode = n,
                        positionSec = 0.0,
                        durationSec = 0.0,
                        updatedAt = nowMs(),
                        title = h.title,
                        cover = h.cover,
                    ),
                )
                toast.show("Episode $n marked as unwatched")
            }
        }
        progressTick++
    }

    fun addComment() {
        val text = commentText.trim()
        if (text.isEmpty()) return
        val next = listOf(CommentItem(id = nowMs(), text = text, at = nowMs())) + comments
        comments = next
        saveComments(mediaId, currentEpisode, next)
        commentText = ""
    }

    fun queueDownload(s: ResolvedServer, audio: String, epNum: Int = currentEpisode, suffix: String = "", audioOnly: Boolean = false) {
        DownloadManager.queue(
            com.arcane.core.store.DownloadItem(
                id = "dl-$mediaId-$epNum-${nowMs()}" + if (audioOnly) "-audio" else "",
                anilistId = mediaId,
                episode = epNum,
                title = media?.title?.display() ?: "Anime $mediaId",
                cover = media?.coverImage?.best() ?: "",
                audio = audio,
                quality = if (audioOnly) "audio" else s.quality.ifBlank { "auto" },
                state = "queued",
                filePath = "",
                sourceUrl = s.url,
                type = s.type,
                headers = s.headers,
                createdAt = nowMs(),
                episodeTitle = (if (audioOnly) "Audio · Episode $epNum" else "Episode $epNum") + suffix,
                kind = if (audioOnly) "audio" else "",
            ),
        )
    }

    fun pickSourceFor(lane: String, pool: List<ResolvedServer>): ResolvedServer? {
        val matching = pool.filter { serverMatchesAudio(it, lane) }
        val list = matching.ifEmpty { pool }
        if (list.isEmpty()) return null
        val chosen = if (dlQuality == "auto") list.firstOrNull() else list.firstOrNull { it.quality == dlQuality }
        return chosen ?: list.maxByOrNull { it.quality.filter { c -> c.isDigit() }.toIntOrNull() ?: 0 }
    }

    fun doDownload() {
        if (media == null) return
        if (servers.isEmpty()) {
            toast.show(t("dl_queued_toast"))
            return
        }
        if (dlAudio == "both") {
            val dub = pickSourceFor("dub", servers)
            val sub = pickSourceFor("sub", servers)
            if (dub != null && sub != null && dub.url != sub.url) {
                queueDownload(dub, "dub", currentEpisode, " - Dub")
                queueDownload(sub, "sub", currentEpisode, " - Sub")
                toast.show("Downloading English (dub) + Japanese (sub)")
            } else {
                val one = dub ?: sub
                if (one == null) {
                    toast.show(t("dl_queued_toast"))
                    return
                }
                queueDownload(one, dlAudio)
                toast.show("Multi-language unavailable — downloading the available audio")
            }
        } else {
            val chosen = pickSourceFor(dlAudio, servers)
            if (chosen == null) {
                toast.show(t("dl_queued_toast"))
                return
            }
            queueDownload(chosen, dlAudio, audioOnly = dlQuality == "audio")
            if (!serverMatchesAudio(chosen, dlAudio)) {
                toast.show(
                    if (dlAudio == "dub") "English dub unavailable — downloading Japanese (sub)"
                    else "Sub unavailable — downloading the available audio",
                )
            }
        }
        dlSheet = false
        toast.show(
            when {
                dlQuality == "audio" -> "Audio only download queued"
                dlQuality == "auto" -> t("dl_best")
                else -> dlQuality
            },
        )
    }

    fun doDownloadBatch() {
        if (media == null || dlBusy) return
        dlBusy = true
        dlMsg = t("dl_queuing")
        scope.launch {
            val from = when (dlQueue) {
                "season" -> 1
                else -> currentEpisode
            }
            val to = when (dlQueue) {
                "5" -> minOf(total, currentEpisode + 4)
                "season" -> total
                else -> currentEpisode
            }
            // episodes resolve 3-at-a-time instead of strictly serial, so
            // "Next 5 / Whole season" lands in the queue fast and the engine
            // starts every download instantly
            val eps = (from..to).toList()
            var done = 0
            val gate = kotlinx.coroutines.sync.Semaphore(3)
            val jobs = eps.map { n ->
                scope.launch(Dispatchers.Default) {
                    gate.acquire()
                    try {
                        val r = runCatching { StreamResolver.resolveAll(mediaId, n) }.getOrNull()
                        val list = StreamResolver.mergeFull(r?.servers ?: emptyList())
                        val src = pickSourceFor(dlAudio, list)
                        if (src != null) queueDownload(src, dlAudio, n)
                    } finally {
                        gate.release()
                        done++
                        dlMsg = "${t("dl_queuing")} $done/${eps.size} (EP$n)"
                    }
                }
            }
            jobs.forEach { it.join() }
            dlBusy = false
            dlMsg = ""
            toast.show(t("dl_queued_toast"))
            dlSheet = false
        }
    }

    /* ---------------- host ---------------- */

    // capture under a different name — the PlayerHost member onBack() would
    // otherwise shadow the closure parameter and recurse into itself
    val backToRoute = onBack
    val host = object : PlayerHost {
        override fun onBack() = backToRoute()
        override fun onNextEpisode() { goEp(currentEpisode + 1) }
        override fun onPrevEpisode() { if (currentEpisode > 1) goEp(currentEpisode - 1) }
        override fun hasNext(): Boolean = total <= 0 || currentEpisode < total
        override fun hasPrev(): Boolean = currentEpisode > 1
        override fun introWindow(): Pair<Long, Long>? =
            selectedServer()?.intro?.takeIf { it.end > it.start }?.let { it.start to it.end }
        override fun outroWindow(): Pair<Long, Long> =
            selectedServer()?.outro?.takeIf { it.end > it.start }?.let { it.start to it.end } ?: (0L to 0L)
        override fun onProgressSave(positionMs: Long, durationMs: Long) = saveProgress(positionMs, durationMs)
        override fun onEpisodeEnded() {
            val s = engine.state.value
            if (s.durationMs > 0) saveProgress(s.durationMs, s.durationMs)
            // "sleep at episode end" wins: pause and do not advance anything (ytkace)
            if (SleepTimer.waitingForEpisodeEnd) {
                SleepTimer.fireOnEpisodeEnd()
                return
            }
            // play queue advance — the queue wins over the episode chain (ytkace)
            val looping = PlayQueue.loopMode.value == "one"
            val next = PlayQueue.advance()
            when {
                looping && next != null -> engine.seekTo(0, playAfter = true)   // repeat current
                next != null -> {
                    if (next.mediaId == mediaId && next.episode == currentEpisode) {
                        engine.seekTo(0, playAfter = true)
                    } else if (next.mediaId == mediaId) {
                        goEp(next.episode)
                    } else {
                        onSwitchSeries(next.mediaId, next.episode)
                    }
                }
            }
        }
        override fun serverLabel(): String = selectedServer()?.label ?: ""
        override fun onServersClicked() { serverSheet = true }
        override fun episodeLabel(): String = episodeLabelFor(currentEpisode, total)
        override fun title(): String = media?.title?.display() ?: ""
        override fun onQualityPicked(q: String) = engine.setQuality(q)
        override fun onPipEntered() {}
        override fun onFullscreenChanged(fs: Boolean) { playerFullscreen.value = fs }
        override fun serverGroup(): String = selectedServer()?.group ?: ""
        override fun servers(): List<ResolvedServer> = servers
        override fun serverId(): String = serverId
        override fun onPickServer(id: String) { pickServer(id) }
        override fun serversLoading(): Boolean = resolving
        override fun onAudioPick(lane: String) { switchAudio(lane) }
        override fun audioLang(): String = audioLang
        override fun epNumber(): Int = currentEpisode
        override fun totalEps(): Int = total
        override fun onGoEp(n: Int) { goEp(n) }
        override fun onCloseTab() {
            // X / PiP close mark: the playing tab closes COMPLETELY (never
            // expands back to fullscreen) — engine released, route popped.
            com.arcane.ui.watch.WatchEnginePool.releaseAndClear()
            com.arcane.player.MiniPlayer.dismiss()
            backToRoute()
        }
        // YouTube-parity page actions
        override fun likedState(): String? = liked
        override fun onLikeToggle() { setLike("like"); maybeSubmitRydVote("like") }
        override fun onDislikeToggle() { setLike("dislike"); maybeSubmitRydVote("dislike") }
        override fun onSaveToList() { saveMenuOpen = !saveMenuOpen }
        override fun onShareClick() { shareSheet = true }
        override fun onDownloadClick() { dlSheet = true }
        override fun onCommentsClick() { commentsOpen = !commentsOpen }
        override fun onOpenSubtitleStyle() { onOpenSettings("subtitles") }
        // fullscreen chrome (official YouTube parity)
        override fun channelHandle(): String {
            val src = media?.studios?.main()?.firstOrNull().takeIf { !it.isNullOrBlank() }
                ?: media?.title?.display()
            val h = (src ?: "").lowercase().filter { it in 'a'..'z' || it in '0'..'9' }
            return if (h.isNotBlank()) "@$h" else ""
        }
        override fun nextEpisodeThumb(): String {
            val n = currentEpisode + 1
            if (n > total) return ""
            return media?.streamingEpisodes?.getOrNull(n - 1)?.thumbnail
                ?: media?.coverImage?.best() ?: ""
        }

        // ---- v3.41 hooks (SponsorBlock / RYD / transcript / queue) ----
        override fun videoId(): String = youtubeIdOf(selectedServer()?.url ?: "")
        override fun subtitleUrlFor(label: String): String? =
            selectedServer()?.subtitles?.firstOrNull { it.label == label }?.url
                ?: selectedServer()?.subtitles?.firstOrNull()?.url
        override fun onPlayFromQueue(mediaIdQ: Int, episodeQ: Int) {
            if (mediaIdQ == mediaId) {
                goEp(episodeQ)
            } else {
                onSwitchSeries(mediaIdQ, episodeQ)
            }
        }
    }

    /* ---------------- UI ---------------- */

    val title = deArrowTitle ?: media?.title?.display() ?: ""
    val handleSource = media?.studios?.main()?.firstOrNull().takeIf { !it.isNullOrBlank() } ?: title
    val infoHandle = handleSource.lowercase().filter { it in 'a'..'z' || it in '0'..'9' }
    val mediaStartDate = media?.startDate
    val infoDate = if (mediaStartDate?.year != null) startDateLabelOf(mediaStartDate) else "recently"
    val genreTags = media?.genres.orEmpty().take(2)
        .joinToString(" ") { "#" + it.replace(Regex("\\s+"), "") }
    val subAvailable = servers.any { it.audio == "sub" }
    val hardAvailable = servers.any { it.audio == "hardsub" }
    val dubAvailable = servers.any { it.audio == "dub" }

    if (error != null) {
        Column(
            Modifier.fillMaxSize().background(arcane.bg).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text("This anime could not be loaded", color = arcane.text, fontSize = 18.sp, fontWeight = FontWeight.Medium)
            Text(error ?: "", color = arcane.text2, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
            PillButton(label = "Back to home", primary = true, modifier = Modifier.padding(top = 16.dp)) { onBack() }
        }
        return
    }

    // meTube AmbientGlow parity: when Ambient is on (player gear menu) and the
    // video plays, the watch page's background glows with the episode's art —
    // a blurred, saturated cover wash cross-faded behind the content
    val ambientOn = settings.ambientMode && engineState.playing && !playerFullscreen.value
    Box(Modifier.fillMaxSize().background(arcane.bg)) {
        if (ambientOn) {
            val glowCover = media?.coverImage?.best() ?: ""
            if (glowCover.isNotEmpty()) {
                Box(Modifier.matchParentSize()) {
                    AsyncImage(
                        glowCover,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize().blur(64.dp).graphicsLayer {
                            alpha = 0.34f
                            scaleX = 1.35f
                            scaleY = 1.35f
                        },
                    )
                    Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.45f)))
                }
            }
        }

        // FULLSCREEN — the player fills the whole screen (YouTube): no top bar,
        // no ambient wash, no page content below. Sheets further down in this
        // Box (download/share/audio/server) stay reachable from the player.
        // ONE player instance for inline AND fullscreen — fullscreen flips only
        // the slot's modifiers. The old code composed ArcanePlayer at TWO call
        // sites (inline slot / fullscreen slot), so every fullscreen toggle
        // DESTROYED and RECREATED the whole player: chrome state (controls,
        // settings sheet, tap funnel, rotation flags) reset, the video surface
        // re-attached mid-gesture, and taps landed on a half-initialized
        // instance — the reported "after fullscreen the settings don't show
        // when pressing the player" defect. A single stable slot removes the
        // entire class of bugs (YouTube keeps one player instance too).
        Column(Modifier.fillMaxSize()) {
            // ---------- player slot — YouTube watch parity: inline is the 16:9
            // box below the status bar (black strip above); fullscreen fills
            // the whole screen edge-to-edge (no status-bar pad) ----------
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(Color.Black)
                    .then(
                        if (playerFullscreen.value) Modifier.fillMaxSize()
                        else Modifier.statusBarsPadding()
                    ),
            ) {
                Box(
                    Modifier
                        .then(
                            if (playerFullscreen.value) Modifier.fillMaxSize()
                            else Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                        )
                        .background(Color.Black),
                ) {
                if (selected != null) {
                    YouTubePlayer(engine = engine, host = host, fullscreenState = playerFullscreen, modifier = Modifier.fillMaxSize())
                } else {
                    // no server yet: cover at 40% + spinner + "Starting playback…"
                    val cover = media?.coverImage?.best() ?: ""
                    if (cover.isNotEmpty()) {
                        AsyncImage(
                            cover,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize().alpha(0.4f),
                        )
                    }
                    Column(
                        Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        if (resolveGaveUp) {
                            Text(
                                "Playback is taking too long",
                                color = Color.White.copy(alpha = 0.85f),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                "Couldn't reach any server — check your connection and try again.",
                                color = Color.White.copy(alpha = 0.55f),
                                fontSize = 11.sp,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                modifier = Modifier.padding(top = 4.dp).padding(horizontal = 24.dp),
                            )
                            Text(
                                "Tap to retry",
                                color = arcane.brandText,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .padding(top = 12.dp)
                                    .clip(RoundedCornerShape(100.dp))
                                    .background(Color.White.copy(alpha = 0.14f))
                                    .clickable { resolveTick++ }
                                    .padding(horizontal = 18.dp, vertical = 8.dp),
                            )
                        } else {
                            CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp, modifier = Modifier.size(36.dp))
                            Text(
                                "Starting playback…",
                                color = Color.White.copy(alpha = 0.8f),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(top = 12.dp),
                            )
                        }
                    }
                }
            }
            }

            // ---------- scrolling content (inline mode only — fullscreen is
            // player-only, exactly like the YouTube fullscreen) ----------
            if (!playerFullscreen.value) {
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(horizontal = 12.dp),
            ) {
                if (media == null) {
                    // skeleton (web: aspect-video box + two bars)
                    Box(
                        Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                            .background(arcane.surface).padding(top = 16.dp, start = 12.dp),
                    ) {}
                    Box(Modifier.padding(top = 16.dp).width(280.dp).height(20.dp).clip(RoundedCornerShape(4.dp)).background(arcane.surface))
                    Box(Modifier.padding(top = 8.dp).width(180.dp).height(16.dp).clip(RoundedCornerShape(4.dp)).background(arcane.surface))
                } else {
                    // title — tap opens the description sheet
                    Text(
                        "$title: Episode $currentEpisode",
                        color = arcane.text,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = 22.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .padding(top = 12.dp)
                            .fillMaxWidth()
                            .clickable { descOpen = true },
                    )

                    // single-line info strip: @handle views views date #tags ...more
                    Text(
                        buildAnnotatedString {
                            withStyle(SpanStyle(fontWeight = FontWeight.Medium, color = arcane.text)) { append("@$infoHandle") }
                            append(" ")
                            append("${compactNumber(media?.popularity?.toLong())} views $infoDate")
                            if (genreTags.isNotEmpty()) append(" $genreTags")
                            append(" ")
                            withStyle(SpanStyle(fontWeight = FontWeight.Medium, color = arcane.text)) { append(t("watch_more_info")) }
                        },
                        color = arcane.text2,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .padding(top = 4.dp)
                            .fillMaxWidth()
                            .clickable { descOpen = true },
                    )

                    // action row: avatar + SaveToList pill + icon buttons
                    Row(
                        Modifier.fillMaxWidth().padding(top = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        CoverAvatar(url = media?.coverImage?.best() ?: "", size = 38.dp, onClick = { onOpenDetail(mediaId) })
                        Spacer(Modifier.width(8.dp))
                        Box {
                            val inList = listEntry != null
                            Text(
                                if (inList) ListStatus.label(ListStatus.normalize(listEntry!!.status)) else "Add to list",
                                color = if (inList) arcane.text else arcane.brandText,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(100.dp))
                                    .background(if (inList) arcane.surface2 else arcane.brand)
                                    .clickable { saveMenuOpen = !saveMenuOpen }
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                            DropdownMenu(
                                expanded = saveMenuOpen,
                                onDismissRequest = { saveMenuOpen = false },
                            ) {
                                ListStatus.ALL.forEach { st ->
                                    DropdownMenuItem(
                                        text = { Text(ListStatus.label(st), color = arcane.text, fontSize = 14.sp) },
                                        onClick = { saveToListStatus(st) },
                                        trailingIcon = {
                                            if (ListStatus.normalize(listEntry?.status ?: "") == st) {
                                                WebIcon("check", size = 18.dp, color = arcane.text)
                                            }
                                        },
                                    )
                                }
                                if (listEntry != null) {
                                    DropdownMenuItem(
                                        text = { Text("Remove from list", color = arcane.text2, fontSize = 14.sp) },
                                        onClick = { removeFromList() },
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        IconCircle("thumbs-up", filled = liked == "like") { setLike("like") }
                        IconCircle("thumbs-down", filled = liked == "dislike") { setLike("dislike") }
                        IconCircle("share-2") { shareSheet = true }
                        IconCircle("download") { dlSheet = true }
                        IconCircle("message-square-text") { commentsOpen = !commentsOpen }
                    }

                    // Return YouTube Dislike counts (ytkace parity — shown when
                    // the content carries a YouTube video key)
                    if (rydCounts != null) {
                        Text(
                            "${compactNumber(rydCounts!!.likes)} likes · ${compactNumber(rydCounts!!.dislikes)} dislikes",
                            color = arcane.text2,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }

                    // chips row: audio lane + server (lane of the PLAYING server)
                    Row(
                        Modifier.fillMaxWidth().padding(top = 10.dp).horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ActionChip("${t("watch_audio")} • $actualAudio", "volume-2") { audioSheet = true }
                        ActionChip("${t("watch_server")} • ${selected?.label?.takeIf { it.isNotBlank() } ?: "Auto"}", "antenna") { serverSheet = true }
                    }

                    // tab pills — SERIES first (the user asked for Series before
                    // Episodes, YouTube season-switcher parity)
                    Row(
                        Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TabPill(t("watch_watch_order"), tab == "series") { tab = "series" }
                        TabPill(t("watch_episodes"), tab == "episodes") { tab = "episodes" }
                        TabPill(t("watch_more"), tab == "more") { tab = "more" }
                    }

                    // ---------- episodes tab ----------
                    if (tab == "episodes") {
                        Column(Modifier.fillMaxWidth()) {
                            for (n in 1..total) {
                                val p = progressMap[n]
                                val hidden = settings.hideSpoilers &&
                                    (p == null || p.first / maxOf(1.0, p.second) < 0.8) &&
                                    n != currentEpisode
                                EpisodeRow(
                                    n = n,
                                    current = currentEpisode,
                                    thumb = media?.streamingEpisodes?.getOrNull(n - 1)?.thumbnail ?: media?.coverImage?.best() ?: "",
                                    title = if (hidden) "Episode $n" else epTitleFor(media, n),
                                    subline = when {
                                        p != null -> "${((p.second - p.first) / 60).roundToInt()} min left"
                                        n <= currentEpisode -> "Watched"
                                        else -> "Episode $n"
                                    },
                                    hidden = hidden,
                                    progress = p?.let { (it.first / maxOf(1.0, it.second)).toFloat() },
                                    onOpen = { goEp(n) },
                                    onKebab = { kebabEp = n },
                                )
                                if (n < total) {
                                    Box(Modifier.fillMaxWidth().height(1.dp).background(arcane.line))
                                }
                            }
                        }
                    }

                    // ---------- series tab (renamed from "watch order") ----------
                    // YouTube season-switcher parity: every series of the franchise
                    // listed as Season 1, Season 2, … (the TAB itself stays
                    // "Series" — only the list entries say Season). Tapping one
                    // swaps the page to that series so its FULL episode list
                    // loads (select season 2 → all season-2 episodes).
                    if (tab == "series") {
                        if (orderLoading) {
                            Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                for (i in 0 until 4) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Box(Modifier.size(width = 44.dp, height = 64.dp).clip(RoundedCornerShape(8.dp)).background(arcane.surface2))
                                        Box(Modifier.weight(1f).height(16.dp).clip(RoundedCornerShape(4.dp)).background(arcane.surface2))
                                    }
                                }
                            }
                        } else if (order.isEmpty()) {
                            Text(
                                "Series information is not available for this anime yet.",
                                color = arcane.text2,
                                fontSize = 14.sp,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 56.dp),
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            )
                        } else {
                            Column(Modifier.fillMaxWidth()) {
                                order.forEachIndexed { i, m ->
                                    val isCurrent = m.id == mediaId
                                    Row(
                                        Modifier.fillMaxWidth().clickable { onSwitchSeries(m.id, 1) }.padding(vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text(
                                                "Season ${i + 1}",
                                                color = if (isCurrent) arcane.brand else arcane.text,
                                                fontSize = 15.sp,
                                                fontWeight = FontWeight.Bold,
                                            )
                                            if (isCurrent) {
                                                Text(
                                                    "Now playing",
                                                    color = arcane.brand,
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    modifier = Modifier.padding(top = 2.dp),
                                                )
                                            }
                                        }
                                        Box(
                                            Modifier.size(width = 44.dp, height = 64.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(arcane.surface2),
                                        ) {
                                            AsyncImage(
                                                m.coverImage.best(),
                                                contentDescription = null,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        }
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                m.title.display(),
                                                color = if (isCurrent) arcane.brand else arcane.text,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            val eps = m.episodes
                                            Text(
                                                "${formatLabelOf(m.format)} • ${if (eps != null && eps > 0) "$eps ep" else "1 Ep"} ${m.seasonYear ?: ""}".trim(),
                                                color = arcane.text2,
                                                fontSize = 12.sp,
                                                modifier = Modifier.padding(top = 2.dp),
                                            )
                                        }
                                        if (!isCurrent) {
                                            WebIcon("chevron-right", size = 18.dp, color = arcane.text2)
                                        }
                                    }
                                    if (i < order.lastIndex) {
                                        Box(Modifier.fillMaxWidth().height(1.dp).background(arcane.line))
                                    }
                                }
                            }
                        }
                    }

                    // ---------- more like this tab ----------
                    if (tab == "more") {
                        val recs = media?.recommendations?.edges?.mapNotNull { it.node?.mediaRecommendation }.orEmpty()
                        if (recs.isEmpty()) {
                            Text(
                                "Nothing is available here yet.",
                                color = arcane.text2,
                                fontSize = 14.sp,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp),
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            )
                        } else {
                            Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                                for (chunk in recs.chunked(2)) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        chunk.forEach { m ->
                                            Column(Modifier.weight(1f).clickable { onOpenMedia(m.id) }) {
                                                Box(
                                                    Modifier.fillMaxWidth().aspectRatio(2f / 3f)
                                                        .clip(RoundedCornerShape(12.dp))
                                                        .background(arcane.surface2),
                                                ) {
                                                    AsyncImage(
                                                        m.coverImage.best(),
                                                        contentDescription = m.title.display(),
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier.fillMaxSize(),
                                                    )
                                                }
                                                Text(
                                                    m.title.display(),
                                                    color = arcane.text,
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.padding(top = 6.dp),
                                                )
                                                Text(
                                                    "${formatLabelOf(m.format)} ${m.seasonYear ?: ""}".trim(),
                                                    color = arcane.text2,
                                                    fontSize = 12.sp,
                                                )
                                            }
                                        }
                                        if (chunk.size == 1) Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }

                    // ---------- comments ----------
                    if (commentsOpen) {
                        Column(Modifier.fillMaxWidth().padding(top = 20.dp)) {
                            Text("${comments.size} Comments", color = arcane.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Box(
                                    Modifier.size(32.dp).clip(CircleShape).background(arcane.surface2),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text("G", color = arcane.text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                                Column(Modifier.weight(1f)) {
                                    var composerFocused by remember { mutableStateOf(false) }
                                    Box(
                                        Modifier.fillMaxWidth()
                                            .drawBehind {
                                                val sw = 1.dp.toPx()
                                                val y = size.height - sw / 2
                                                drawLine(
                                                    if (composerFocused) arcane.text else arcane.line,
                                                    Offset(0f, y),
                                                    Offset(size.width, y),
                                                    strokeWidth = sw,
                                                )
                                            }
                                            .padding(bottom = 6.dp),
                                    ) {
                                        BasicTextField(
                                            value = commentText,
                                            onValueChange = { commentText = it },
                                            textStyle = TextStyle(color = arcane.text, fontSize = 14.sp),
                                            cursorBrush = SolidColor(arcane.text),
                                            modifier = Modifier.fillMaxWidth().onFocusChanged { composerFocused = it.isFocused },
                                            decorationBox = { inner ->
                                                Box {
                                                    if (commentText.isEmpty()) {
                                                        Text(
                                                            "Add a comment (stored on this device only)...",
                                                            color = arcane.text2,
                                                            fontSize = 14.sp,
                                                        )
                                                    }
                                                    inner()
                                                }
                                            },
                                        )
                                    }
                                    if (commentText.isNotBlank()) {
                                        Row(
                                            Modifier.fillMaxWidth().padding(top = 8.dp),
                                            horizontalArrangement = Arrangement.End,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                "Cancel",
                                                color = arcane.text,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Medium,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(100.dp))
                                                    .clickable { commentText = "" }
                                                    .padding(horizontal = 16.dp, vertical = 6.dp),
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                "Comment",
                                                color = arcane.brandText,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Medium,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(100.dp))
                                                    .background(arcane.brand)
                                                    .clickable { addComment() }
                                                    .padding(horizontal = 16.dp, vertical = 6.dp),
                                            )
                                        }
                                    }
                                }
                            }
                            Column(Modifier.fillMaxWidth().padding(top = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                comments.forEach { c ->
                                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Box(
                                            Modifier.size(if (Settings.current.enlargeAvatars) 44.dp else 32.dp).clip(CircleShape).background(arcane.surface2),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text("G", color = arcane.text, fontSize = if (Settings.current.enlargeAvatars) 16.sp else 12.sp, fontWeight = FontWeight.Bold)
                                        }
                                        Column(Modifier.weight(1f)) {
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                Text("@guest", color = arcane.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                                Text(timeAgoLabel(c.at), color = arcane.text2, fontSize = 13.sp)
                                            }
                                            Text(
                                                c.text,
                                                color = arcane.text,
                                                fontSize = 14.sp,
                                                lineHeight = 20.sp,
                                                modifier = Modifier.padding(top = 2.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(32.dp))
                }
            }
            }
        }

        // go-to-top pill (page layout only — never over the fullscreen player)
        if (showTop && !playerFullscreen.value) {
            Row(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 96.dp)
                    .clip(RoundedCornerShape(100.dp))
                    .background(arcane.surface)
                    .border(0.5.dp, arcane.line, RoundedCornerShape(100.dp))
                    .clickable { scope.launch { scrollState.animateScrollTo(0) } }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                WebIcon("chevron-up", size = 18.dp, color = arcane.text)
                Text("Top", color = arcane.text, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
        }

        /* ---------------- sheets & dialogs ---------------- */

        // audio track sheet — YouTube-style rows: title + availability note,
        // leading check for the active lane, disabled lanes greyed out
        WebBottomSheet(visible = audioSheet, onDismiss = { audioSheet = false }, title = "Audio track") {
            Text(
                "Playing $actualAudio on ${selected?.label?.takeIf { it.isNotBlank() } ?: "Auto"} • availability per server.",
                color = arcane.text2,
                fontSize = 13.sp,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            listOf(
                Triple("sub", "Sub (Japanese)", subAvailable),
                Triple("hardsub", "Hardsub (Japanese)", hardAvailable),
                Triple("dub", "Dub (English)", dubAvailable),
            ).forEach { (lane, label, available) ->
                Row(
                    Modifier.fillMaxWidth()
                        .alpha(if (available) 1f else 0.45f)
                        .clickable(enabled = available) {
                            switchAudio(lane)
                            audioSheet = false
                        }
                        .padding(vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.width(28.dp), contentAlignment = Alignment.CenterStart) {
                        if (audioLang == lane) {
                            WebIcon("check", size = 18.dp, color = arcane.text)
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        Text(label, color = arcane.text, fontSize = 15.sp)
                        if (!available) {
                            Text(
                                "Not found for this episode — staying on what plays",
                                color = arcane.text2,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    }
                }
            }
        }

        // server sheet
        WebBottomSheet(visible = serverSheet, onDismiss = { serverSheet = false }, title = "Servers") {
            Row(
                Modifier.fillMaxWidth().clickable {
                    pickServer("")
                    serverSheet = false
                    toast.show("Server: Auto")
                }.padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(t("watch_auto"), color = arcane.text, fontSize = 15.sp, modifier = Modifier.weight(1f))
                if (serverId.isEmpty()) {
                    Text("✓", color = arcane.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
            }
            servers.forEach { s ->
                Row(
                    Modifier.fillMaxWidth().clickable {
                        pickServer(s.id)
                        serverSheet = false
                        toast.show("Server: ${s.label}")
                    }.padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${s.group} · ${s.label}",
                        color = arcane.text,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (selected?.id == s.id) {
                        Text("✓", color = arcane.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            if (servers.isEmpty()) {
                Text(
                    if (resolving) t("watch_preparing") else t("watch_servers_auto"),
                    color = arcane.text2,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            }
        }

        // download sheet — meTube DownloadPicker parity (meetube
        // DownloadPicker.showOptions): single-choice rows with check gutters,
        // one row per queue scope / quality rung / audio lane / subtitle pick —
        // no pill grids, nothing cramped
        WebBottomSheet(visible = dlSheet, onDismiss = { dlSheet = false }, title = "${t("dl_title")} — EP $currentEpisode") {
            Text(t("dl_queue"), color = arcane.text2, fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
            DlCheckRow(t("dl_queue_1"), dlQueue == "1") { dlQueue = "1" }
            DlCheckRow(t("dl_queue_5"), dlQueue == "5") { dlQueue = "5" }
            DlCheckRow(t("dl_queue_season"), dlQueue == "season") { dlQueue = "season" }

            Box(Modifier.fillMaxWidth().height(1.dp).background(arcane.line).padding(top = 8.dp))
            Text(t("dl_quality"), color = arcane.text2, fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
            DlCheckRow("1080p · Sharpest", dlQuality == "1080p") { dlQuality = "1080p" }
            DlCheckRow("720p · Balanced", dlQuality == "720p") { dlQuality = "720p" }
            DlCheckRow("480p · Saves data", dlQuality == "480p") { dlQuality = "480p" }
            DlCheckRow("${t("dl_best")} · picks the top server quality", dlQuality == "auto") { dlQuality = "auto" }
            DlCheckRow("Audio only · smallest download, audio player", dlQuality == "audio") { dlQuality = "audio" }

            Box(Modifier.fillMaxWidth().height(1.dp).background(arcane.line).padding(top = 8.dp))
            Text(t("dl_audio_pref"), color = arcane.text2, fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
            val anySub = servers.any { it.audio == "sub" }
            val anyHard = servers.any { it.audio == "hardsub" }
            val anyDub = servers.any { it.audio == "dub" }
            DlCheckRow("Sub (Japanese)", dlAudio == "sub", enabled = anySub) { dlAudio = "sub" }
            DlCheckRow("Hardsub (Japanese)", dlAudio == "hardsub", enabled = anyHard, note = if (anyHard) null else "Not found for this episode") { dlAudio = "hardsub" }
            DlCheckRow("Dub (English)", dlAudio == "dub", enabled = anyDub, note = if (anyDub) null else "Not found for this episode") { dlAudio = "dub" }
            DlCheckRow(t("dl_both") + " — queue the dub and the sub together", dlAudio == "both") { dlAudio = "both" }

            Box(Modifier.fillMaxWidth().height(1.dp).background(arcane.line).padding(top = 8.dp))
            Text(t("dl_subs_pref"), color = arcane.text2, fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
            DlCheckRow(t("dl_sub_orig"), dlSubs == "original") { dlSubs = "original" }
            DlCheckRow("English", dlSubs == "english") { dlSubs = "english" }
            DlCheckRow("日本語", dlSubs == "japanese") { dlSubs = "japanese" }
            DlCheckRow(t("dl_sub_off"), dlSubs == "off") { dlSubs = "off" }

            Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (downloaded != null) {
                    PillButton(
                        label = t("dl_delete"),
                        primary = false,
                        modifier = Modifier.weight(1f),
                    ) {
                        DownloadManager.remove(downloaded!!)
                        toast.show(t("dl_removed"))
                        dlSheet = false
                    }
                }
                PillButton(
                    label = if (downloaded != null) t("dl_redownload") else t("dl_start"),
                    primary = true,
                    modifier = Modifier.weight(1f),
                ) {
                    if (dlQueue == "1") doDownload() else doDownloadBatch()
                }
            }
            if (dlQueue != "1" && total > 1) {
                PillButton(
                    label = if (dlBusy) (dlMsg.ifBlank { t("dl_queuing") }) else "${t("dl_all")} — " +
                        (if (dlQueue == "5") "EP $currentEpisode–${minOf(total, currentEpisode + 4)}" else "$total EP"),
                    primary = false,
                    enabled = !dlBusy,
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                ) {
                    doDownloadBatch()
                }
            }
        }

        // share sheet — native OS share + share-at-current-time + clean links
        WebBottomSheet(visible = shareSheet, onDismiss = { shareSheet = false }, title = "Share") {
            val posSec = engine.state.value.positionMs / 1000.0
            val cleanLink = VideoLinks.watchLink(mediaId, currentEpisode)
            val shareHead = if (episodeLabelFor(currentEpisode, total).isNotBlank()) {
                "$title · ${episodeLabelFor(currentEpisode, total)}"
            } else title
            Text(
                cleanLink,
                color = arcane.text,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(arcane.surface)
                    .padding(12.dp),
            )
            PillButton(
                label = "Share at current time" + if (posSec > 3.0) " (${com.arcane.player.formatTime((posSec * 1000).toLong())})" else "",
                primary = true,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            ) {
                shareSheet = false
                com.arcane.player.shareText(
                    shareHead,
                    VideoLinks.shareText(title, episodeLabelFor(currentEpisode, total), mediaId, currentEpisode, posSec.takeIf { it > 3.0 }),
                )
            }
            PillButton(
                label = "Share from the start",
                primary = false,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            ) {
                shareSheet = false
                com.arcane.player.shareText(
                    shareHead,
                    VideoLinks.shareText(title, episodeLabelFor(currentEpisode, total), mediaId, currentEpisode),
                )
            }
            PillButton(
                label = "Copy clean link",
                primary = false,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            ) {
                com.arcane.player.copyToClipboard("ARCANE link", cleanLink)
                shareSheet = false
                toast.show("Clean link copied")
            }
        }

        // description sheet
        if (descOpen && media != null) {
            DescriptionSheet(
                media = media!!,
                title = title,
                total = total,
                currentEpisode = currentEpisode,
                inList = listEntry != null,
                onToggleList = { toggleList() },
                onOpenDetail = onOpenDetail,
                onOpenMedia = onOpenMedia,
                lang = lang,
                onClose = { descOpen = false },
            )
        }

        // episode kebab sheet
        WebBottomSheet(visible = kebabEp != null, onDismiss = { kebabEp = null }, title = "Episode ${kebabEp ?: ""} options") {
            val n = kebabEp
            SheetOptionRow("Play next", false) {
                if (n != null) {
                    PlayQueue.playNext(mediaId, n, media?.title?.display() ?: "ARCANE", episodeLabelFor(n, total), media?.coverImage?.best() ?: "")
                    toast.show("EP $n will play next")
                }
                kebabEp = null
            }
            SheetOptionRow("Play last", false) {
                if (n != null) {
                    PlayQueue.playLast(mediaId, n, media?.title?.display() ?: "ARCANE", episodeLabelFor(n, total), media?.coverImage?.best() ?: "")
                    toast.show("EP $n added to the queue")
                }
                kebabEp = null
            }
            SheetOptionRow(t("watch_mark_watched"), false) {
                if (n != null) markWatched(n, true)
                kebabEp = null
            }
            SheetOptionRow(t("watch_mark_unwatched"), false) {
                if (n != null) markWatched(n, false)
                kebabEp = null
            }
            SheetOptionRow("Download", false) {
                kebabEp = null
                dlSheet = true
            }
            SheetOptionRow("Share", false) {
                kebabEp = null
                shareSheet = true
            }
        }
    }
}

/* ---------------- pieces ---------------- */

@Composable
private fun IconCircle(name: String, filled: Boolean = false, onClick: () -> Unit) {
    val arcane = LocalArcaneColors.current
    // web watch page: p-2.5 touch + 20px glyph = 40px control
    Box(
        Modifier.size(40.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        WebIcon(name, size = 20.dp, color = arcane.text, filled = filled)
    }
}

@Composable
private fun ActionChip(label: String, icon: String, onClick: () -> Unit) {
    val arcane = LocalArcaneColors.current
    // web watch page chip: px-3.5 py-2, gap 1.5, 16px icon, 13px text
    Row(
        Modifier.clip(RoundedCornerShape(100.dp))
            .background(arcane.surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        WebIcon(icon, size = 16.dp, color = arcane.text)
        Text(label, color = arcane.text, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
private fun TabPill(label: String, active: Boolean, onClick: () -> Unit) {
    val arcane = LocalArcaneColors.current
    // web watch page tab: px-4 py-1.5, 13px text
    Text(
        label,
        color = if (active) arcane.brandText else arcane.text,
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier
            .clip(RoundedCornerShape(100.dp))
            .background(if (active) arcane.brand else arcane.surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 6.dp),
    )
}

/** meTube item_mobile_quality_row: check gutter + label (+ optional note), 20dp padding. */
@Composable
private fun DlCheckRow(label: String, checked: Boolean, enabled: Boolean = true, note: String? = null, onClick: () -> Unit) {
    val arcane = LocalArcaneColors.current
    Row(
        Modifier.fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
            if (checked) WebIcon("check", size = 18.dp, color = arcane.text)
        }
        Column(Modifier.padding(start = 8.dp)) {
            Text(
                label,
                color = if (enabled) arcane.text else arcane.text2.copy(alpha = 0.6f),
                fontSize = 15.sp,
                lineHeight = 19.sp,
            )
            note?.let {
                Text(it, color = arcane.text2, fontSize = 11.sp, lineHeight = 14.sp)
            }
        }
    }
}

@Composable
private fun DlPill(label: String, active: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val arcane = LocalArcaneColors.current
    Text(
        label,
        color = if (active) arcane.brandText else arcane.text,
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        modifier = modifier
            .clip(RoundedCornerShape(100.dp))
            .background(if (active) arcane.brand else arcane.surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun SheetOptionRow(label: String, selected: Boolean, onClick: () -> Unit) {
    val arcane = LocalArcaneColors.current
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = arcane.text, fontSize = 15.sp, modifier = Modifier.weight(1f))
        if (selected) {
            Text("✓", color = arcane.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun EpisodeRow(
    n: Int,
    current: Int,
    thumb: String,
    title: String,
    subline: String,
    hidden: Boolean,
    progress: Float?,
    onOpen: () -> Unit,
    onKebab: () -> Unit,
) {
    val arcane = LocalArcaneColors.current
    Row(
        Modifier.fillMaxWidth().padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.width(150.dp).aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(12.dp))
                .background(arcane.surface2)
                .clickable(onClick = onOpen),
        ) {
            if (!hidden && thumb.isNotEmpty()) {
                AsyncImage(
                    thumb,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (hidden) {
                Box(
                    Modifier.fillMaxSize().background(Color(0xD9000000)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("Episode $n", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                }
            }
            Text(
                "EP $n",
                color = Color.White,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(bottom = 4.dp, end = 4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color(0xCC000000))
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            )
            if (progress != null) {
                Box(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp).background(Color(0x4DFFFFFF)),
                ) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(progress.coerceIn(0f, 1f)).background(arcane.text))
                }
            }
        }
        Column(Modifier.weight(1f).clickable(onClick = onOpen)) {
            Text(
                title,
                color = arcane.text,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(subline, color = arcane.text2, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
        }
        Box(
            Modifier.size(36.dp).clip(CircleShape).clickable(onClick = onKebab),
            contentAlignment = Alignment.Center,
        ) {
            WebIcon("more-vertical", size = 20.dp, color = arcane.text2)
        }
    }
}

@Composable
private fun MetaRow(label: String, value: String) {
    val arcane = LocalArcaneColors.current
    if (value.isBlank()) return
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(label, color = arcane.text2, fontSize = 13.sp, modifier = Modifier.width(110.dp))
        Text(value, color = arcane.text, fontSize = 13.sp, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun StatCell(value: String, label: String, modifier: Modifier = Modifier) {
    val arcane = LocalArcaneColors.current
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            value,
            color = arcane.text,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(label, color = arcane.text2, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
    }
}

/** YouTube-style description sheet (web DescriptionSheet). */
@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun DescriptionSheet(
    media: Media,
    title: String,
    total: Int,
    currentEpisode: Int,
    inList: Boolean,
    onToggleList: () -> Unit,
    onOpenDetail: (Int) -> Unit,
    onOpenMedia: (Int) -> Unit,
    lang: String,
    onClose: () -> Unit,
) {
    val arcane = LocalArcaneColors.current
    val toast = LocalToast.current
    var expanded by remember { mutableStateOf(false) }
    val description = stripHtmlOf(media.description).ifBlank { "No description available yet." }
    val sd = media.startDate
    val sdMonth = sd?.month
    val sdDay = sd?.day
    val sdYear = sd?.year
    val statDateValue = when {
        sdMonth != null -> MONTHS_SHORT[sdMonth - 1] + (sdDay?.let { " $it" } ?: "")
        sdYear != null -> sdYear.toString()
        else -> "—"
    }
    val statDateLabel = sdYear?.toString() ?: "Aired"
    val na = media.nextAiringEpisode
    val seasonValue = media.season?.let { s ->
        (s.take(1) + s.drop(1).lowercase() + " " + (media.seasonYear?.toString() ?: "")).trim()
    } ?: ""

    WebBottomSheet(visible = true, onDismiss = onClose, title = title) {
        // channel row
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CoverAvatar(url = media.coverImage.best(), size = 40.dp, onClick = { onOpenDetail(media.id) })
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    color = arcane.text,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text("${compactNumber(media.popularity?.toLong())} members", color = arcane.text2, fontSize = 12.sp)
            }
            Text(
                if (inList) I18n.t(lang, "watch_remove_from_list") else I18n.t(lang, "watch_add_to_list"),
                color = if (inList) arcane.text else arcane.brandText,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(100.dp))
                    .background(if (inList) arcane.surface2 else arcane.brand)
                    .clickable { onToggleList() }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }

        // stats row: Likes | Views | Aired
        Row(
            Modifier.fillMaxWidth().padding(top = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatCell("—", "Likes", Modifier.weight(1f))
            VerticalLine()
            StatCell(compactNumber(media.popularity?.toLong()), "Views", Modifier.weight(1f))
            VerticalLine()
            StatCell(statDateValue, statDateLabel, Modifier.weight(1f))
        }

        // description card — hold-to-copy (ytkace parity)
        Column(
            Modifier.fillMaxWidth().padding(top = 16.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(arcane.surface)
                .combinedClickable(
                    onClick = {},
                    onLongClick = {
                        if (com.arcane.core.store.Settings.current.holdToCopy) {
                            com.arcane.player.copyToClipboard("Description", description)
                            toast.show("Description copied")
                        }
                    },
                )
                .padding(16.dp),
        ) {
            Text(
                description,
                color = arcane.text,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                maxLines = if (expanded) 400 else 6,
                overflow = if (expanded) TextOverflow.Clip else TextOverflow.Ellipsis,
            )
            Text(
                if (expanded) I18n.t(lang, "watch_show_less") else I18n.t(lang, "watch_see_more"),
                color = arcane.text,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 14.dp)
                    .clip(RoundedCornerShape(100.dp))
                    .border(0.5.dp, arcane.line, RoundedCornerShape(100.dp))
                    .clickable { expanded = !expanded }
                    .padding(vertical = 10.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            if (expanded) {
                Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                    MetaRow("Format", formatLabelOf(media.format))
                    MetaRow("Status", statusLabelOf(media.status))
                    MetaRow("Season", seasonValue)
                    MetaRow(
                        "Episodes",
                        if (na != null) "$total (airing — EP ${na.episode} in ${countdownLabel(na.timeUntilAiring)})" else total.toString(),
                    )
                    MetaRow("Duration", formatDurationLabel(media.duration))
                    MetaRow("Studios", media.studios?.main()?.joinToString(", ") ?: "")
                    MetaRow("Genres", media.genres.joinToString(", "))
                    MetaRow("Start date", startDateLabelOf(media.startDate))
                    MetaRow("Average score", media.averageScore?.let { "$it%" } ?: "")
                    MetaRow("Popularity", media.popularity?.let { compactNumber(it.toLong()) } ?: "")
                    if (media.externalLinks.isNotEmpty()) {
                        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                            Text("Watch on", color = arcane.text2, fontSize = 13.sp, modifier = Modifier.width(110.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                for (link in media.externalLinks.take(8)) {
                                    Text(
                                        link.site ?: link.url ?: "",
                                        color = arcane.text,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(100.dp))
                                            .background(arcane.surface2)
                                            .padding(horizontal = 12.dp, vertical = 4.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VerticalLine() {
    val arcane = LocalArcaneColors.current
    Box(Modifier.width(1.dp).height(28.dp).background(arcane.line))
}

/** Per-media Series-tab cache — a re-opened watch page skips the network. */
private val orderCache = mutableMapOf<Int, List<Media>>()

/**
 * Franchise watch order — walk PREQUELs to the root, then follow SEQUELs.
 * FAST PATH: one batched AniList round-trip per frontier (fetchMediaBatch,
 * up to 50 ids each) instead of one sequential fetchMedia() per franchise
 * entry — a 6-series franchise now costs ~2 round-trips instead of ~11.
 */
private suspend fun buildWatchOrder(mediaId: Int, self: Media?): List<Media> {
    val byId = HashMap<Int, Media>()
    (self ?: runCatching { fetchMedia(mediaId) }.getOrNull())?.let { byId[it.id] = it }
    if (byId.isEmpty()) return emptyList()

    fun prequelSequelIds(m: Media): Set<Int> = m.relations?.edges.orEmpty()
        .filter { it.relationType == "PREQUEL" || it.relationType == "SEQUEL" }
        .mapNotNull { e -> e.node?.id?.takeUnless { id -> id in byId } }
        .toSet()

    // expand the relation graph with batched queries (≤4 rounds, ≤60 entries)
    var frontier = byId.values.flatMap { prequelSequelIds(it) }.toSet()
    var rounds = 0
    while (frontier.isNotEmpty() && rounds < 4 && byId.size < 60) {
        val fetched = runCatching { fetchMediaBatch(frontier.toList()) }.getOrDefault(emptyList())
        if (fetched.isEmpty()) break
        byId += fetched.associateBy { it.id }
        frontier = byId.values.flatMap { prequelSequelIds(it) }.toSet()
        rounds++
    }

    // same walk shape as before, now over the local graph (single-fetch
    // fallback only if a hop fell outside a batch window)
    val seen = mutableSetOf(mediaId)
    val chain = mutableListOf<Media>()
    var cur = mediaId
    for (i in 0 until 12) {
        val m = byId[cur] ?: runCatching { fetchMedia(cur) }.getOrNull() ?: break
        val pre = m.relations?.edges
            ?.firstOrNull { it.relationType == "PREQUEL" && it.node != null && it.node.id !in seen }
            ?.node ?: break
        val preFull = byId[pre.id] ?: runCatching { fetchMedia(pre.id) }.getOrNull() ?: break
        seen.add(pre.id)
        chain.add(0, preFull)
        cur = pre.id
    }
    val center = byId[mediaId] ?: return emptyList()
    chain.add(center)
    cur = mediaId
    for (i in 0 until 40) {
        val m = byId[cur] ?: runCatching { fetchMedia(cur) }.getOrNull() ?: break
        val seq = m.relations?.edges
            ?.firstOrNull { it.relationType == "SEQUEL" && it.node != null && it.node.id !in seen }
            ?.node ?: break
        val seqFull = byId[seq.id] ?: runCatching { fetchMedia(seq.id) }.getOrNull() ?: break
        seen.add(seq.id)
        chain.add(seqFull)
        cur = seq.id
    }
    return chain
}
