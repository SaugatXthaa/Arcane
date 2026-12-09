package com.arcane.data.providers

import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Animeya lane (animeya.cc) — native port of lib/server/animeya.ts
 * (permanent port of the dango Animeya provider, anime-only, sub + dub):
 *
 *   1. /browser?search={title} → slug list (HTML)
 *   2. /api/trpc/episode.getAllEpisodesByMediaSlugWithPagination → episode ids
 *   3. /api/trpc/episode.getEpisodeFullById → players[] (HLS/Mp4/EMBED) +
 *      subtitle tracks, tagged with langue (ENG/JPN) and subType (SUB/DUB)
 *
 * NOTE: animeya's SharePoint "download.aspx?share=…" direct links resolve to
 * myanime.sharepoint.com which is NXDOMAIN worldwide (dead tenant) — they
 * never matched a branch here, so the lane never surfaces them.
 */
object Animeya {

    private const val BASE = "https://animeya.cc"

    /** Embed-path circuit breaker — when the first extraction of an embed
     *  page comes back empty the embed path is switched off for half an hour
     *  (hosts gate the playlist behind inline JS; the lane stays fast). */
    private var embedPathBlockedUntil = 0L

    /* ---------------- private JSON helpers (file-scoped) ---------------- */

    private fun jparse(text: String?): JsonElement? =
        if (text.isNullOrBlank()) null else runCatching { Json.parseToJsonElement(text) }.getOrNull()

    private fun JsonElement?.jobj(key: String): JsonObject? = (this as? JsonObject)?.get(key) as? JsonObject

    private fun JsonElement?.jarr(key: String): JsonArray? = (this as? JsonObject)?.get(key) as? JsonArray

    private fun JsonElement?.jstr(key: String): String? =
        ((this as? JsonObject)?.get(key) as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

    private fun JsonElement?.jint(key: String): Int? = jstr(key)?.trim()?.toIntOrNull()

    /* ---------------- slug + episode lookups (cached) ---------------- */

    private suspend fun matchSlug(titles: List<String>, anilistId: Int): String? {
        val key = "animeya:slug:$anilistId"
        (cacheGet(key) as? String)?.let { return it }
        for (t in titles) {
            try {
                val body = withTimeoutOrNull(15_000) {
                    cfGet(
                        "$BASE/browser?search=${urlEncode(t)}",
                        mapOf(
                            "User-Agent" to PROVIDER_UA,
                            "Accept" to "text/html,*/*",
                            "Referer" to "$BASE/",
                        ),
                        timeoutMs = 15_000,
                    )
                } ?: continue
                if (body.isEmpty()) continue
                // slugs end with a numeric id — /watch/attack-on-titan-16498 —
                // prefer the entry whose id equals the AniList id, else best
                // title score
                var bestSlug: String? = null
                var bestScore = 0.0
                for (m in Regex("href=\"/watch/([a-z0-9-]+)\"", RegexOption.IGNORE_CASE).findAll(body)) {
                    val slug = m.groupValues[1]
                    val numeric = Regex("-(\\d+)$").firstGroup(slug)
                    var score = titles.maxOfOrNull {
                        similarity(it, Regex("-\\d+$").replace(slug, "").replace("-", " "))
                    } ?: 0.0
                    if (numeric != null && numeric.toIntOrNull() == anilistId) score = 3.0
                    if (bestSlug == null || score > bestScore) {
                        bestSlug = slug
                        bestScore = score
                    }
                }
                if (bestSlug != null && bestScore >= 0.75) {
                    cacheSet(key, bestSlug, 24 * 60 * 60 * 1000L)
                    return bestSlug
                }
            } catch (_: Exception) {
                /* next */
            }
        }
        return null
    }

    private suspend fun episodeId(slug: String, ep: Int): Int? {
        val key = "animeya:ep:$slug:$ep"
        (cacheGet(key) as? Int)?.let { return it }
        try {
            val slugEsc = slug.replace("\\", "\\\\").replace("\"", "\\\"")
            val payload = "{\"0\":{\"json\":{\"slug\":\"$slugEsc\",\"page\":1,\"pageSize\":100}}}"
            val body = withTimeoutOrNull(15_000) {
                cfGet(
                    "$BASE/api/trpc/episode.getAllEpisodesByMediaSlugWithPagination?batch=1&input=${urlEncode(payload)}",
                    mapOf(
                        "User-Agent" to PROVIDER_UA,
                        "Accept" to "application/json",
                        "Referer" to "$BASE/watch/$slug",
                    ),
                    timeoutMs = 15_000,
                )
            } ?: return null
            if (body.isEmpty()) return null
            // trpc batch=1 responses are objects keyed "0" (the TS reads them
            // through data[0], which JS resolves to the "0" property)
            val eps = jparse(body)?.jobj("0")?.jobj("result")?.jobj("data")?.jobj("json")?.jarr("eps")
                ?: return null
            val hit = eps.firstOrNull { e ->
                e.jstr("episodeNumber")?.trim()?.toDoubleOrNull() == ep.toDouble() && e.jstr("id") != null
            } ?: return null
            val id = hit.jint("id") ?: return null
            cacheSet(key, id, 30 * 60 * 1000L)
            return id
        } catch (_: Exception) {
            /* miss */
        }
        return null
    }

    /* ---------------- subtitle + embed harvesting ---------------- */

    private fun collectSubs(value: JsonElement?, out: MutableList<SubTrack>) {
        // NOTE: identical to the TS helper — only array-shaped fields are
        // iterated; object-shaped track bags fall through empty there too.
        val arr = value as? JsonArray ?: return
        val ext = Regex("\\.(vtt|ass|srt)", RegexOption.IGNORE_CASE)
        for (item in arr) {
            val o = item as? JsonObject ?: continue
            val url = o.jstr("file")?.takeIf { it.isNotEmpty() }
                ?: o.jstr("url")?.takeIf { it.isNotEmpty() }
                ?: continue
            if (!ext.containsMatchIn(url)) continue
            val label = o.jstr("label")?.takeIf { it.isNotEmpty() }
                ?: o.jstr("lang")?.takeIf { it.isNotEmpty() }
                ?: o.jstr("language")?.takeIf { it.isNotEmpty() }
                ?: "English"
            out.add(SubTrack(label, url))
        }
    }

    /** Every https://…m3u8 URL inside a blob of text (embed pages hide the
     *  playlist in inline scripts and nested iframe wrappers). */
    private fun extractM3u8FromText(text: String): List<String> =
        Regex("""https?://[^\s"'<>\\]+\.m3u8[^\s"'<>\\]*""", RegexOption.IGNORE_CASE)
            .findAll(text)
            .map { it.value.replace("\\/", "/") }
            .distinct()
            .toList()

    /** Port of dango's extractEpisodeHls: fetch an embed page, harvest every
     *  .m3u8 it references, then follow its nested iframe/script wrappers
     *  (up to six) doing the same — that is where streamwish/filemoon/
     *  ryderjet embeds hide the playable playlist. */
    private suspend fun fetchEmbedHls(url: String): List<String> {
        if (nowMs() < embedPathBlockedUntil) return emptyList()
        val hls = LinkedHashSet<String>()
        val first = withTimeoutOrNull(15_000) {
            cfGet(
                url,
                mapOf("User-Agent" to PROVIDER_UA, "Accept" to "text/html,*/*", "Referer" to "$BASE/"),
                timeoutMs = 15_000,
            )
        } ?: return emptyList()
        if (first.isEmpty()) return emptyList()
        hls.addAll(extractM3u8FromText(first))
        if (hls.isEmpty()) {
            embedPathBlockedUntil = nowMs() + 30 * 60 * 1000L
            return emptyList()
        }
        // nested wrappers (iframe src / player "src=" redirects), one extra level
        val nested = Regex("""(?:<iframe[^>]+src=|src:\s*)["']?(https?://[^"'\s<>]+)["']?""", RegexOption.IGNORE_CASE)
            .allGroups(first)
            .filter { u ->
                !Regex("""\.(js|css|png|jpg|jpeg|svg|mp4)(\?|$)""", RegexOption.IGNORE_CASE).containsMatchIn(u) &&
                    !u.contains("animeya.cc")
            }
            .take(6)
        for (candidate in LinkedHashSet(nested)) {
            try {
                val page = withTimeoutOrNull(15_000) {
                    cfGet(
                        candidate,
                        mapOf("User-Agent" to PROVIDER_UA, "Accept" to "text/html,*/*", "Referer" to url),
                        timeoutMs = 15_000,
                    )
                } ?: continue
                if (page.isEmpty()) continue
                hls.addAll(extractM3u8FromText(page))
                if (hls.size >= 2) break // one working playlist is enough — stay fast
            } catch (_: Exception) {
                /* next wrapper */
            }
        }
        return hls.toList()
    }

    /* ---------------- per-mode stream resolution ---------------- */

    private suspend fun tryFetchStream(slug: String, ep: Int, mode: String): List<ResolvedServer> {
        val id = episodeId(slug, ep) ?: return emptyList()
        val payload = "{\"0\":{\"json\":$id}}"
        val body = withTimeoutOrNull(15_000) {
            cfGet(
                "$BASE/api/trpc/episode.getEpisodeFullById?batch=1&input=${urlEncode(payload)}",
                mapOf(
                    "User-Agent" to PROVIDER_UA,
                    "Accept" to "application/json",
                    "Referer" to "$BASE/watch/$slug",
                ),
                timeoutMs = 15_000,
            )
        } ?: return emptyList()
        if (body.isEmpty()) return emptyList()
        val episodeData = jparse(body)?.jobj("0")?.jobj("result")?.jobj("data")?.jobj("json")
            ?: return emptyList()
        val players = episodeData.jarr("players") ?: emptyList()
        val subtitles = mutableListOf<SubTrack>()
        collectSubs(episodeData.get("subtitles"), subtitles)
        collectSubs(episodeData.get("tracks"), subtitles)
        for (p in players) {
            // p.subtitles || p.tracks || p.captions (JSON null counts as absent)
            val po = p as? JsonObject
            val bag = listOfNotNull(po?.get("subtitles"), po?.get("tracks"), po?.get("captions"))
                .firstOrNull { it !is JsonNull }
            collectSubs(bag, subtitles)
        }
        val servers = mutableListOf<ResolvedServer>()
        val wanted = players.filter { p ->
            val url = p.jstr("url")
            if (url.isNullOrEmpty()) return@filter false
            val subType = (p.jstr("subType") ?: "").uppercase()
            val langue = (p.jstr("langue") ?: "").uppercase()
            val isDub = subType == "DUB" || (subType == "NONE" && langue == "ENG")
            (mode == "dub") == isDub
        }
        for (p in wanted.take(3)) {
            try {
                var playUrl: String? = null
                var type = "mp4"
                val purl = p.jstr("url") ?: ""
                if (p.jstr("type") == "HLS" || purl.contains(".m3u8")) {
                    playUrl = purl.takeIf { it.isNotEmpty() }
                    type = "hls"
                } else if (p.jstr("name") == "Mp4") {
                    val embedHtml = withTimeoutOrNull(15_000) {
                        cfGet(
                            purl,
                            mapOf("User-Agent" to PROVIDER_UA, "Accept" to "text/html,*/*", "Referer" to "$BASE/"),
                            timeoutMs = 15_000,
                        )
                    }
                    val hit = embedHtml?.let { Regex("src:\\s*\"(https://.*?\\.mp4)\"").firstGroup(it) }
                    if (hit != null) playUrl = hit
                } else if (p.jstr("type") == "EMBED" || purl.contains("embed")) {
                    // the modern lane: vidnest / streamwish / filemoon /
                    // ryderjet embeds — harvest the playlist out of their wrappers
                    val found = fetchEmbedHls(purl)
                    if (found.isNotEmpty()) {
                        playUrl = found[0]
                        type = "hls"
                    }
                }
                if (playUrl == null) continue
                servers.add(
                    ResolvedServer(
                        id = "animeya:$id:$mode:${servers.size}",
                        label = "Animeya ${p.jstr("quality") ?: ""} ${if (mode == "dub") "Dub" else "Sub"}".trim(),
                        group = "Animeya",
                        quality = p.jstr("quality")?.takeIf { it.isNotEmpty() } ?: "auto",
                        url = playUrl,
                        type = type,
                        audio = if (mode == "dub") "dub" else "sub",
                        headers = mapOf(
                            "User-Agent" to PROVIDER_UA,
                            "Referer" to if (type == "hls") purl.ifEmpty { "$BASE/" } else "https://www.mp4upload.com/",
                        ),
                        subtitles = subtitles,
                    )
                )
            } catch (_: Exception) {
                /* next player */
            }
        }
        return servers
    }

    suspend fun servers(titles: List<String>, ep: Int, anilistId: Int): List<ResolvedServer> = runCatching {
        val slug = matchSlug(titles, anilistId) ?: return emptyList()
        val cacheKey = "animeya:$slug:$ep"
        (cacheGet(cacheKey) as? List<*>)?.filterIsInstance<ResolvedServer>()?.takeIf { it.isNotEmpty() }?.let { return it }
        val sub = runCatching { tryFetchStream(slug, ep, "sub") }.getOrDefault(emptyList())
        val dub = runCatching { tryFetchStream(slug, ep, "dub") }.getOrDefault(emptyList())
        val servers = sub + dub
        if (servers.isNotEmpty()) cacheSet(cacheKey, servers, 3 * 60 * 1000L)
        servers
    }.getOrDefault(emptyList())
}
