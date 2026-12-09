package com.arcane.data.providers

import com.arcane.core.net.Http

import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

/**
 * MMani lane (mmani.com + play.anien.top) — permanent port of the dango
 * MMani provider (registry v76, mmani-1.0.0.mjs), anime-only. Native port
 * of lib/server/mmani.ts.
 *
 *   1. /ajax.php?search&keyword={title} → items keyed by the AniList id
 *      (X-KF-Req key scraped from the site HTML, fallback baked in)
 *   2. /ajax.php?episodes&epid={id} → per-server episode slugs
 *   3. /ajax.php?eplink&data={slug} → play.anien.top page →
 *      window.PLAYER_CONFIG.videoUrl (+ subtitle tracks)
 *
 * Deviations forced by the on-device contract (documented, TS-faithful
 * where possible):
 *   · TS uses plain node fetch (the site 403s impersonation header sets) →
 *     Http.text with the same UA. Http.text exposes no response headers, so
 *     the TS session-cookie handshake (Set-Cookie → Cookie on ajax.php)
 *     cannot be replicated.
 *   · TS `!res.ok` checks become empty-body / JSON-parse-failure checks —
 *     a non-OK response body never parses as the expected JSON, so the
 *     lane degrades to the same "no servers" outcome.
 *   · The sub+dub Promise.all is issued sequentially (the coroutine-API
 *     whitelist here is withTimeoutOrNull/delay); order of the merged
 *     result is preserved [sub, dub].
 */
object MMani {

    private const val MM_BASE = "https://mmani.com"
    private const val MM_PLAY_BASE = "https://play.anien.top"
    private const val MM_FALLBACK_KEY = "20821feefa3cd385c5850cc8"

    /** Scraped X-KF-Req key with a 24h validity window (TS module state). */
    private var mmReqKey: Pair<String, Long>? = null

    private val MM_QUALITY_RE = Regex("(2160|1440|1080|720|480|360)p")

    private fun JsonObject.mmStr(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull

    /** new URL(ref, base) for the shapes the lane actually sees. */
    private fun mmResolveUrl(ref: String, base: String): String? {
        val r = ref.trim()
        if (r.isEmpty()) return null
        if (r.startsWith("http://") || r.startsWith("https://")) return r
        val p = ParsedUrl.parse(base) ?: return null
        val root = "${p.scheme}://${p.host}"
        return when {
            r.startsWith("//") -> "${p.scheme}:$r"
            r.startsWith("/") -> root + r
            else -> "$root${p.path.substringBeforeLast('/')}/$r"
        }
    }

    private suspend fun mmGetKey(): String {
        val cached = mmReqKey
        if (cached != null && nowMs() - cached.second < 24 * 60 * 60 * 1000L) return cached.first
        // plain fetch (the site's own client shape) — the ajax API answers
        // 403 Forbidden to the impersonation header set
        val key = runCatching {
            val html = withTimeoutOrNull(15_000L) {
                Http.text(
                    "$MM_BASE/",
                    headers = mapOf("User-Agent" to PROVIDER_UA, "Accept" to "text/html"),
                    timeoutMs = 15_000L,
                )
            } ?: ""
            Regex("window\\.fetch,\\s*[\"']([0-9a-f]+)[\"']").firstGroup(html)
        }.getOrNull()
        if (key.isNullOrEmpty()) return MM_FALLBACK_KEY
        mmReqKey = key to nowMs()
        return key
    }

    /** /ajax.php helper — null on failure (TS: !res.ok / throw → null). */
    private suspend fun mmApi(query: String): JsonElement? {
        val key = mmGetKey()
        val headers = mapOf(
            "User-Agent" to PROVIDER_UA,
            "Accept" to "application/json",
            "X-KF-Req" to key,
            "Referer" to "$MM_BASE/",
            // TS also replays the homepage session cookie here; Http.text
            // exposes no response headers, so that handshake can't be ported
        )
        val raw = withTimeoutOrNull(20_000L) {
            runCatching { Http.text("$MM_BASE/ajax.php?$query", headers = headers, timeoutMs = 20_000L) }.getOrNull()
        }
        if (raw.isNullOrEmpty()) return null
        return runCatching { Json.parseToJsonElement(raw) }.getOrNull()
    }

    private data class MmCandidate(val anilist: String, val score: Double)

    private suspend fun mmMatchSlug(titles: List<String>, year: Int?): String? {
        val key = "mmani:slug:${titles.joinToString("|").take(80)}"
        (cacheGet(key) as? String)?.takeIf { it.isNotEmpty() }?.let { return it }
        for (t in titles) {
            val data = runCatching { mmApi("search&keyword=${urlEncode(t)}&page=1&limit=8") }.getOrNull()
            val items = (data as? JsonObject)?.get("data") as? JsonArray ?: JsonArray(emptyList())
            var best: MmCandidate? = null
            for (itemEl in items) {
                val item = itemEl as? JsonObject ?: continue
                val anilist = item.mmStr("anilist")?.takeIf { v -> v.isNotEmpty() && v != "0" } ?: continue
                val postname = item.mmStr("postname") ?: ""
                val score = bestSimilarity(postname, titles)
                val postyear = (item["postyear"] as? JsonPrimitive)?.doubleOrNull
                val bonus = if (year != null && postyear != null && postyear == year.toDouble()) 0.05 else 0.0
                if (best == null || score + bonus > best.score) {
                    best = MmCandidate(anilist = anilist, score = score + bonus)
                }
            }
            val winner = best
            if (winner != null && winner.score >= 0.72) {
                cacheSet(key, winner.anilist, 24 * 60 * 60 * 1000L)
                return winner.anilist
            }
        }
        return null
    }

    private data class MmPlay(val url: String, val subtitles: List<SubTrack>)

    private suspend fun mmResolvePlay(playUrl: String): MmPlay? {
        val cacheKey = "mmani:play:${playUrl.take(140)}"
        (cacheGet(cacheKey) as? MmPlay)?.let { return it }
        val html = runCatching {
            withTimeoutOrNull(20_000L) {
                Http.text(
                    playUrl,
                    headers = mapOf("User-Agent" to PROVIDER_UA, "Referer" to "$MM_PLAY_BASE/"),
                    timeoutMs = 20_000L,
                )
            }
        }.getOrNull()
        if (html.isNullOrEmpty()) return null
        val raw = Regex("window\\.PLAYER_CONFIG\\s*=\\s*(\\{[\\s\\S]*?\\})\\s*;?\\s*</script>", RegexOption.IGNORE_CASE)
            .firstGroup(html) ?: return null
        val cfg = runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return null
        val videoUrl = cfg.mmStr("videoUrl")?.takeIf { it.isNotEmpty() } ?: return null
        val url = mmResolveUrl(videoUrl, playUrl) ?: return null
        val subtitles = (cfg["tracks"] as? JsonArray ?: JsonArray(emptyList()))
            .mapNotNull { tEl ->
                val t = tEl as? JsonObject ?: return@mapNotNull null
                val file = t.mmStr("file")?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val kind = t.mmStr("kind")
                if (kind != null && !Regex("caption|sub", RegexOption.IGNORE_CASE).containsMatchIn(kind)) {
                    return@mapNotNull null
                }
                SubTrack(label = t.mmStr("label")?.takeIf { it.isNotEmpty() } ?: "English", url = file)
            }
        val out = MmPlay(url = url, subtitles = subtitles)
        cacheSet(cacheKey, out, 600 * 1000L)
        return out
    }

    private suspend fun mmTryFetchStream(anilistId: String, ep: Int, mode: String): List<ResolvedServer> {
        val serversJson = runCatching { mmApi("episodes&epid=${urlEncode(anilistId)}") }.getOrNull()
        val all = serversJson as? JsonArray ?: JsonArray(emptyList())
        val out = mutableListOf<ResolvedServer>()
        for (svEl in all.take(4)) {
            val sv = svEl as? JsonObject ?: continue
            val eps = sv["server_data"] as? JsonArray ?: JsonArray(emptyList())
            var target: JsonObject? = null
            for (eEl in eps) {
                val e = eEl as? JsonObject ?: continue
                val nameStr = e.mmStr("name")?.takeIf { it.isNotEmpty() }
                    ?: e.mmStr("slug")?.takeIf { it.isNotEmpty() }
                    ?: ""
                val n = Regex("(\\d+)").find(nameStr)?.groupValues?.get(1) ?: continue
                if (n.toIntOrNull() == ep) {
                    target = e
                    break
                }
            }
            val link = target?.mmStr("link")?.takeIf { it.isNotEmpty() } ?: continue
            val entries = runCatching { mmApi("eplink&data=${urlEncode(link)}") }.getOrNull()
            val entryList = entries as? JsonArray ?: continue
            for (entryEl in entryList.take(2)) {
                val entry = entryEl as? JsonObject ?: continue
                val entryLink = entry.mmStr("link")?.takeIf { it.isNotEmpty() } ?: continue
                val play = mmResolvePlay(entryLink) ?: continue
                val serverLabel = entry.mmStr("server")?.takeIf { it.isNotEmpty() }
                    ?: sv.mmStr("server_name")?.takeIf { it.isNotEmpty() }
                    ?: "Server"
                val q = MM_QUALITY_RE.find(play.url)?.groupValues?.get(1)
                out.add(
                    ResolvedServer(
                        id = "mmani:$anilistId:$ep:$mode:${out.size}",
                        label = "MMani $serverLabel ${if (mode == "dub") "Dub" else "Sub"}",
                        group = "MMani",
                        quality = if (q != null) "${q}p" else "auto",
                        url = play.url,
                        type = if (play.url.contains(".m3u8")) "hls" else "mp4",
                        audio = if (mode == "dub") "dub" else "sub",
                        validated = false,
                        headers = mapOf("User-Agent" to PROVIDER_UA, "Referer" to "$MM_PLAY_BASE/"),
                        subtitles = play.subtitles,
                    ),
                )
            }
        }
        return out
    }

    suspend fun servers(titles: List<String>, ep: Int, seasonYear: Int?): List<ResolvedServer> =
        runCatching {
            val id = mmMatchSlug(titles, seasonYear)
            if (id.isNullOrEmpty()) return@runCatching emptyList<ResolvedServer>()
            val cacheKey = "mmani:$id:$ep"
            (cacheGet(cacheKey) as? List<ResolvedServer>)?.let { return@runCatching it }
            // TS races sub+dub via Promise.all; the coroutine whitelist here
            // (withTimeoutOrNull/delay) means sequential halves — each is
            // independently failure-safe, merged order [sub, dub] preserved
            val sub = runCatching { mmTryFetchStream(id, ep, "sub") }.getOrDefault(emptyList())
            val dub = runCatching { mmTryFetchStream(id, ep, "dub") }.getOrDefault(emptyList())
            val servers = sub + dub
            if (servers.isNotEmpty()) cacheSet(cacheKey, servers, 3 * 60 * 1000L)
            servers
        }.getOrDefault(emptyList())
}
