package com.arcane.data.providers

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/**
 * JustAnime lane (justanime.to) — permanent port of the dango JustAnime
 * provider (registry v76, justanime-1.0.1.mjs), anime-only.
 *
 *   core.justanime.to/api/watch/{anilistId}/episode/{ep}/{megaplay|zokoanime|animegg}
 *   → { sub: { sources[], subtitles[] }, dub: { … } }
 *
 * The API accepts the AniList id DIRECTLY (no search round-trip) and answers
 * both audio languages' sources in one response — sub (Japanese) and dub
 * (English) resolve in a single parallel round.
 */
object Justanime {

    private const val API = "https://core.justanime.to/api"
    private const val SITE = "https://justanime.to"
    private val SERVERS = listOf("megaplay", "zokoanime", "animegg")

    /* ---------------- entry point ---------------- */

    suspend fun servers(m: MediaLite, ep: Int): List<ResolvedServer> {
        val anilistId = m.id
        return runCatching {
            val cacheKey = "justanime:$anilistId:$ep"
            (cacheGet(cacheKey) as? List<*>)?.filterIsInstance<ResolvedServer>()
                ?.takeIf { it.isNotEmpty() }?.let { return it }
            // one parallel round over all (mode × server) jobs; each job is
            // self-catching so a dead server never cancels the wave
            val jobs = mutableListOf<suspend () -> List<ResolvedServer>>()
            for (mode in listOf("sub", "dub")) {
                for (server in SERVERS) {
                    jobs.add { fetchOne(anilistId, ep, server, mode) }
                }
            }
            // Promise.all(jobs.map(job => job().catch(() => [])))
            val settled = coroutineScope {
                jobs.map { fn ->
                    async { runCatching { fn() }.getOrDefault(emptyList<ResolvedServer>()) }
                }.awaitAll()
            }
            val seen = mutableSetOf<String>()
            val out = mutableListOf<ResolvedServer>()
            for (list in settled) {
                for (s in list) {
                    val k = "${s.audio}|${s.url.takeLast(48)}"
                    if (seen.contains(k)) continue
                    seen.add(k)
                    out.add(s)
                }
            }
            if (out.isNotEmpty()) cacheSet(cacheKey, out, 3 * 60 * 1000L)
            out
        }.getOrDefault(emptyList())
    }

    /* ---------------- one (server × mode) fetch ---------------- */

    private fun qualityNum(v: String?): Int {
        val m = Regex("(360|480|720|1080|2160)").find(v ?: "") ?: return 0
        return m.value.toIntOrNull() ?: 0
    }

    private suspend fun fetchOne(anilistId: Int, ep: Int, server: String, mode: String): List<ResolvedServer> {
        val body = withTimeoutOrNull(15_000) {
            cfJsonGet(
                "$API/watch/$anilistId/episode/$ep/$server",
                chromeHeaders(
                    mapOf(
                        "User-Agent" to PROVIDER_UA,
                        "Accept" to "application/json",
                        "Origin" to SITE,
                        "Referer" to "$SITE/",
                    ),
                    referer = "$API/",
                ),
                20_000,
            )
        } ?: return emptyList()
        if (body.isEmpty()) return emptyList()
        val data = runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return emptyList()
        val track = (if (mode == "dub") data["dub"] else data["sub"]) as? JsonObject ?: return emptyList()
        val sources = (track["sources"] as? JsonArray) ?: JsonArray(emptyList())
        val first = sources.mapNotNull { it as? JsonObject }
            .firstOrNull { ((it["url"] as? JsonPrimitive)?.contentOrNull ?: "").isNotEmpty() }
            ?: return emptyList()
        val url = (first["url"] as? JsonPrimitive)?.contentOrNull ?: return emptyList()
        val q = qualityNum((first["quality"] as? JsonPrimitive)?.contentOrNull)
        // TS: first.isM3U8 === true (JSON boolean literal only) || /\.m3u8(?:[?#]|$)/i
        val flag = first["isM3U8"]
        val isM3U8 = flag is JsonPrimitive && !flag.isString && flag.booleanOrNull == true
        val m3u8 = Regex("\\.m3u8[?#]", RegexOption.IGNORE_CASE).containsMatchIn(url) ||
            url.lowercase().endsWith(".m3u8")
        val type = if (isM3U8 || m3u8) "hls" else "mp4"
        val subs = ((track["subtitles"] as? JsonArray) ?: JsonArray(emptyList())) +
            ((track["tracks"] as? JsonArray) ?: JsonArray(emptyList()))
        val subtitles = subs.mapNotNull { s ->
            val o = s as? JsonObject ?: return@mapNotNull null
            val f = (o["file"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            SubTrack(
                (o["label"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() } ?: "English",
                f,
            )
        }
        val referer = (first["headers"] as? JsonObject)?.get("Referer")
            ?.let { (it as? JsonPrimitive)?.contentOrNull?.takeIf { t -> t.isNotEmpty() } }
            ?: (track["headers"] as? JsonObject)?.get("Referer")
                ?.let { (it as? JsonPrimitive)?.contentOrNull?.takeIf { t -> t.isNotEmpty() } }
            ?: "https://www.animegg.org/"
        return listOf(
            ResolvedServer(
                id = "justanime:$server:$anilistId:$ep:$mode",
                label = "JustAnime ${if (mode == "dub") "Dub" else "Sub"}",
                group = "JustAnime",
                quality = if (q > 0) "${q}p" else "auto",
                url = url,
                type = type,
                audio = if (mode == "dub") "dub" else "sub",
                headers = mapOf("User-Agent" to PROVIDER_UA, "Referer" to referer),
                subtitles = subtitles,
            ),
        )
    }
}
