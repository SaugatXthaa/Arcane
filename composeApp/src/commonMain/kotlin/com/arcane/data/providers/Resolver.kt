package com.arcane.data.providers

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import com.arcane.data.anilist.mediaLite

/**
 * The on-device orchestrator — native port of lib/server/resolve.ts.
 *
 * Resolves every provider lane in parallel for one episode and merges a
 * unified ordered server list. FAST-FIRST: playback starts as soon as 4+
 * servers land or the collect window passes; slow lanes keep resolving in
 * the background and their results are merged into the cache that follow-up
 * pickups read.
 */

@Serializable
data class StreamsResult(
    val anilistId: Int,
    val episode: Int,
    val servers: List<ResolvedServer>,
    val lanes: Map<String, Int>,
    val cached: String = "none",
)

private const val FRESH_TTL = 150_000L
private const val STALE_TTL = 43_200_000L
private const val COLLECT_MS = 3800L
private const val MAX_WAIT_MS = 18000L
private const val POOL = 5

object StreamResolver {

    private data class Lane(
        val key: String,
        val slow: Boolean = false,
        val factory: suspend (MediaLite, List<String>, Int) -> List<ResolvedServer>,
    )

    private val lanes: List<Lane> = listOf(
        // Deployed-site lane FIRST — it is the exact endpoint the web watch
        // page uses (server-side resolution + proxy-absolutized URLs), its
        // servers always play on both platforms, and its position at the
        // head of the list reproduces the web's server ordering.
        Lane("site", slow = true) { m, _, ep -> SiteStreams.servers(m.id, ep) },
        Lane("megaplay") { m, _, ep -> Megaplay.servers(m, ep) },
        Lane("justanime") { m, _, ep -> Justanime.servers(m, ep) },
        Lane("anipm") { _, t, ep -> AniPm.servers(t, ep) },
        Lane("vidly") { m, _, ep -> Vidly.servers(m, ep) },
        Lane("anikotoS") { _, t, ep -> Anikoto.servers(t, ep, dub = false) },
        Lane("anikotoD") { _, t, ep -> Anikoto.servers(t, ep, dub = true) },
        Lane("kaaS") { _, t, ep -> Kaa.servers(t, ep, dub = false) },
        Lane("kaaD") { _, t, ep -> Kaa.servers(t, ep, dub = true) },
        Lane("usqS") { m, t, ep -> UniqueStream.servers(t, ep, dub = false, idMal = m.idMal) },
        Lane("usqD") { m, t, ep -> UniqueStream.servers(t, ep, dub = true, idMal = m.idMal) },
        Lane("mmani") { m, t, ep -> MMani.servers(t, ep, m.seasonYear) },
        Lane("gotaku", slow = true) { _, t, ep -> Gotaku.servers(t, ep) },
        Lane("mkissa", slow = true) { m, t, ep -> Mkissa.servers(m.id, t, ep) },
        Lane("animepahe", slow = true) { _, t, ep -> AnimePahe.servers(t, ep) },
        Lane("mirS", slow = true) { m, t, ep -> Miruro.servers(m.id, t, ep, dub = false) },
        Lane("mirD", slow = true) { m, t, ep -> Miruro.servers(m.id, t, ep, dub = true) },
        Lane("anizone") { _, t, ep -> AniZone.servers(t, ep) },
        Lane("animegg") { _, t, ep -> AnimeGG.servers(t, ep) },
        Lane("anime123") { _, t, ep -> Anime123.servers(t, ep) },
    )

    private val waveScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    suspend fun resolveAll(anilistId: Int, episode: Int, force: Boolean = false): StreamsResult {
        val cacheKey = "streams:$anilistId:$episode"
        if (!force) {
            (cacheGet("fresh:$cacheKey") as? CachedEntry)?.let { fresh ->
                return StreamsResult(anilistId, episode, fresh.servers, fresh.lanes, "fresh")
            }
            (cacheGet("stale:$cacheKey") as? CachedEntry)?.let { stale ->
                // instant stale answer + background refresh for the next pickup
                waveScope.launch { runCatching { resolveUncached(anilistId, episode, cacheKey) } }
                return StreamsResult(anilistId, episode, stale.servers, stale.lanes, "stale")
            }
        }
        return resolveUncached(anilistId, episode, cacheKey)
    }

    @Serializable
    private data class CachedEntry(val servers: List<ResolvedServer>, val lanes: Map<String, Int>)

    private suspend fun resolveUncached(anilistId: Int, episode: Int, cacheKey: String): StreamsResult {
        val media = mediaLite(anilistId) ?: MediaLite(
            id = anilistId, idMal = null, format = null,
            titleRomaji = "", titleEnglish = null, titlePreferred = null,
            seasonYear = null, episodes = null,
        )
        val titles = media.titles()

        val results = HashMap<String, List<ResolvedServer>>()
        val resultsMutex = Mutex()
        val laneQueue = Channel<Lane>(Channel.UNLIMITED)

        for (lane in lanes) laneQueue.trySend(lane)

        val workerScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val workers = (0 until POOL).map {
            workerScope.launch {
                for (lane in laneQueue) {
                    val out = withTimeoutOrNull(if (lane.slow) 47_000L else 15_000L) {
                        runCatching { lane.factory(media, titles, episode) }.getOrDefault(emptyList())
                    } ?: emptyList()
                    resultsMutex.withLock { results[lane.key] = out }
                }
            }
        }
        val anyCount = { results.values.sumOf { it.size } }

<<<<<<< HEAD
        // FAST-FIRST collect window: return as soon as 4+ servers landed or
        // COLLECT_MS passed with any server present
=======
        // FAST-FIRST collect window: return as soon as 4+ servers landed,
        // the collect window passed with any server present, or the deployed
        // site lane (head of the list, same endpoint the web watch page uses)
        // has landed and had a moment to be joined by the fastest scrapers
>>>>>>> main
        val t0 = nowMs()
        while (nowMs() - t0 < MAX_WAIT_MS) {
            val elapsed = nowMs() - t0
            if (anyCount() >= 4) break
            if (elapsed >= COLLECT_MS && anyCount() > 0) break
<<<<<<< HEAD
=======
            if (elapsed >= 2200 && (results["site"]?.isNotEmpty() == true)) break
>>>>>>> main
            delay(120)
        }
        val first = mergeResults(results, media, episode)
        // background drain: slow lanes keep resolving; the cache refreshes
        // so follow-up pickups (player fallback merge) see the fuller list
        waveScope.launch {
            withTimeoutOrNull(30_000L) { workers.joinAll() }
            laneQueue.close()
            val full = mergeResults(results, media, episode)
            if (full.servers.size > first.servers.size) {
                cacheSet("fresh:$cacheKey", CachedEntry(full.servers, full.lanes), FRESH_TTL)
                cacheSet("stale:$cacheKey", CachedEntry(full.servers, full.lanes), STALE_TTL)
            }
        }
        if (first.servers.isNotEmpty()) {
            cacheSet("fresh:$cacheKey", CachedEntry(first.servers, first.lanes), FRESH_TTL)
            cacheSet("stale:$cacheKey", CachedEntry(first.servers, first.lanes), STALE_TTL)
        }
        return first
    }

    private fun mergeResults(
        results: Map<String, List<ResolvedServer>>,
        media: MediaLite,
        episode: Int,
    ): StreamsResult {
        val laneOrder = listOf(
            "site", "megaplay", "justanime", "anipm", "vidly", "anikotoS", "anikotoD",
            "kaaS", "kaaD", "usqS", "usqD", "mmani", "gotaku", "mkissa",
            "animepahe", "mirS", "mirD", "anizone", "animegg", "anime123",
        )
        val servers = mutableListOf<ResolvedServer>()
        val seen = mutableSetOf<String>()
        var idx = 0
        for (lane in laneOrder) {
            for (s in results[lane].orEmpty()) {
                val k = "${s.group}|${s.url.takeLast(48)}"
                if (seen.contains(k)) continue
                seen.add(k)
                servers.add(s.copy(id = "srv${idx++}"))
            }
        }
        val lanesCounts = mutableMapOf<String, Int>()
        for (lane in laneOrder) {
            val n = results[lane].orEmpty().size
            val base = when (lane) {
                "anikotoS", "anikotoD" -> "anikoto"
                "kaaS", "kaaD" -> "kaa"
                "usqS", "usqD" -> "usq"
                "mirS", "mirD" -> "miruro"
                else -> lane
            }
            lanesCounts[base] = (lanesCounts[base] ?: 0) + n
        }
        return StreamsResult(media.id, episode, servers, lanesCounts)
    }

    fun mergeFull(servers: List<ResolvedServer>): List<ResolvedServer> {
        val seen = mutableSetOf<String>()
        val out = mutableListOf<ResolvedServer>()
        var idx = 0
        for (s in servers) {
            val k = "${s.group}|${s.url.takeLast(48)}"
            if (seen.contains(k)) continue
            seen.add(k)
            out.add(s.copy(id = "srv${idx++}"))
        }
        return out
    }
}

/* ---------------- audio-lane helpers (streams.ts port) ---------------- */

fun serverMatchesAudio(s: ResolvedServer, lang: String): Boolean {
    val want = (lang.ifBlank { "sub" }).lowercase()
    val hay = "${s.label} ${s.group}".lowercase()
    return if (want.startsWith("d") || want.startsWith("e")) {
        if (s.audio != null) s.audio == "dub" else Regex("\\bdub(s|bed)?\\b|\\benglish\\b|\\beng\\b").containsMatchIn(hay)
    } else {
        if (s.audio != null) s.audio == want || (want == "hardsub" && s.audio == "sub") || (want == "sub" && s.audio == "hardsub")
        else !Regex("\\bdub(s|bed)?\\b|\\benglish\\b|\\beng\\b").containsMatchIn(hay)
    }
}

fun pickPreferredServer(servers: List<ResolvedServer>, audioLang: String, defaultServer: String = "auto"): ResolvedServer? {
    if (servers.isEmpty()) return null
    val want = if (audioLang == "dub") "dub" else audioLang.ifBlank { "sub" }
    val matching = servers.filter { serverMatchesAudio(it, want) }
    val pool = if (matching.isNotEmpty()) matching else servers
    val proven = pool.filter { it.validated }
    val candidates = if (proven.isNotEmpty()) proven else pool
    if (defaultServer != "auto") {
        val idx = defaultServer.toIntOrNull()
        if (idx != null && idx - 1 >= 0 && idx - 1 < candidates.size) return candidates[idx - 1]
    }
    return candidates.firstOrNull()
}

fun nextFallbackServer(
    servers: List<ResolvedServer>,
    failedIds: Set<String>,
    currentId: String?,
    audioLang: String?,
): ResolvedServer? {
    if (servers.isEmpty()) return null
    val startIdx = servers.indexOfFirst { it.id == currentId }.coerceAtLeast(0)
    val pool = audioLang?.let { servers.filter { s -> serverMatchesAudio(s, it) } } ?: servers
    val provenPool = pool.filter { it.validated }
    val ordered = if (provenPool.isNotEmpty()) provenPool + pool.filter { !it.validated } else pool
    for (i in 1..ordered.size) {
        val cur = ordered.indexOfFirst { it.id == currentId }.coerceAtLeast(0)
        val cand = ordered[(cur + i) % ordered.size]
        if (!failedIds.contains(cand.id)) return cand
    }
    val provenAll = servers.filter { it.validated }
    val orderedAll = if (provenAll.isNotEmpty()) provenAll + servers.filter { !it.validated } else servers
    for (i in 1..orderedAll.size) {
        val cand = orderedAll[(startIdx + i) % orderedAll.size]
        if (!failedIds.contains(cand.id)) return cand
    }
    return null
}
