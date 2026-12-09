package com.arcane.data.providers

import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * AnimePahe lane (animepahe.pw) — native port of lib/server/animepahe.ts
 * (dango provider animepahe-1.0.2.mjs), anime-only (HARD subs).
 *
 *   1. /api?m=search&q={title} → { data: [{ slug, title, session }] }
 *   2. /api?m=release&id={session}&page={p} → per-episode { session }
 *   3. /play/{animeSession}/{episodeSession} → kwik embed URL (data-src buttons)
 *   4. kwik page → obfuscated JS evaluating to source='{m3u8}' — the
 *      deobfuscation ported from dango's resolveKwik (no eval: extract the
 *      string literals and reassemble the piecewise m3u8 URL)
 *
 * animepahe sits behind Cloudflare for datacenter IPs — every request rides
 * the CF-aware cascade (cfGet2) with the per-origin cookie jar.
 */
object AnimePahe {

    private const val BASE = "https://animepahe.pw"

    private data class PaheShow(val slug: String, val session: String)

    /* ---------------- JSON helpers (file-scoped, same shape as other lanes) ---------------- */

    private fun jparse(text: String?): JsonElement? =
        if (text.isNullOrBlank()) null else runCatching { Json.parseToJsonElement(text) }.getOrNull()

    private fun JsonElement?.jobj(key: String): JsonObject? = (this as? JsonObject)?.get(key) as? JsonObject

    private fun JsonElement?.jarr(key: String): JsonArray? = (this as? JsonObject)?.get(key) as? JsonArray

    private fun JsonElement?.jstr(key: String): String? =
        ((this as? JsonObject)?.get(key) as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

    /* ---------------- kwik deobfuscation ---------------- */

    private fun kwikPayload(html: String): String? {
        // kwik serves the stream script inside a <script> with eval-rotated strings
        val blocks = Regex("<script[^>]*>([\\s\\S]*?)</script>")
            .findAll(html).map { it.value }.filter { it.contains("source") }.toList()
        for (block in blocks) {
            val inner = block.replace(Regex("</?script[^>]*>"), "")
            if (inner.isBlank()) continue
            val out = runCatching { evalKwik(inner) }.getOrNull()
            if (out != null) return out
        }
        return null
    }

    /** Deobfuscate a kwik script without eval: concatenate rotated array pieces. */
    private fun evalKwik(script: String): String? {
        // kwik pattern: var _0x…=[…]; const pieces joined by + — pull every string
        // literal and look for the m3u8 piecewise assembly
        val strings = Regex("'((?:[^'\\\\]|\\\\.)*)'|\"((?:[^\"\\\\]|\\\\.)*)\"")
            .findAll(script)
            .map { m ->
                (m.groupValues[1].ifEmpty { m.groupValues[2] })
                    .replace(Regex("\\\\(.)")) { g -> g.groupValues[1] }
            }
            .toList()
        // direct hit
        val direct = strings.firstOrNull { Regex("\\.m3u8").containsMatchIn(it) && it.length > 20 }
        if (direct != null) return direct
        // piecewise: join all short strings and look for the assembled url
        val joined = strings.joinToString("")
        return Regex("https?://[^'\\\"]+\\.m3u8[^'\\\"]*").find(joined)?.value
    }

    /* ---------------- search + episode sessions ---------------- */

    private suspend fun searchSlug(titles: List<String>): PaheShow? {
        val key = "pahe:slug:${titles.joinToString("|").take(80)}"
        val cached = cacheGet(key) as? PaheShow
        if (cached != null) return cached
        for (t in titles) {
            val (status, body) = withTimeoutOrNull(15_000) {
                cfGet2(
                    "$BASE/api?m=search&q=${urlEncode(t)}",
                    mapOf("User-Agent" to PROVIDER_UA, "Accept" to "application/json", "Referer" to "$BASE/"),
                    timeoutMs = 15_000,
                )
            } ?: continue
            if (status >= 400) continue
            val data = jparse(body) ?: continue
            var best: PaheShow? = null
            var bestScore = 0.0
            for (el in data.jarr("data") ?: emptyList()) {
                val slug = el.jstr("slug") ?: continue
                val session = el.jstr("session") ?: continue
                if (slug.isEmpty() || session.isEmpty()) continue
                val score = bestSimilarity(el.jstr("title") ?: "", titles)
                if (best == null || score > bestScore) {
                    best = PaheShow(slug, session)
                    bestScore = score
                }
            }
            if (best != null && bestScore >= 0.75) {
                cacheSet(key, best, 24 * 60 * 60 * 1000L)
                return best
            }
        }
        return null
    }

    private suspend fun episodeSession(animeSession: String, ep: Int): String? {
        val key = "pahe:eps:$animeSession:$ep"
        val cached = cacheGet(key) as? String
        if (cached != null) return cached
        for (page in 1..3) {
            val (status, body) = withTimeoutOrNull(15_000) {
                cfGet2(
                    "$BASE/api?m=release&id=${urlEncode(animeSession)}&page=$page&sort=episode_asc",
                    mapOf("User-Agent" to PROVIDER_UA, "Accept" to "application/json", "Referer" to "$BASE/"),
                    timeoutMs = 15_000,
                )
            } ?: return null
            if (status >= 400) return null
            val data = jparse(body) ?: return null
            val list = data.jarr("data") ?: emptyList()
            val hit = list.firstOrNull { el ->
                (el as? JsonObject)?.jstr("episode")?.toDoubleOrNull() == ep.toDouble()
            }
            val hitSession = hit?.jstr("session")
            if (!hitSession.isNullOrEmpty()) {
                cacheSet(key, hitSession, 30 * 60 * 1000L)
                return hitSession
            }
            val last = list.lastOrNull()
            val lastEp = (last as? JsonObject)?.jstr("episode")?.toDoubleOrNull()
            if (lastEp != null && lastEp < ep) return null // series ends before this ep
        }
        return null
    }

    private suspend fun kwikM3u8(kwikUrl: String): Pair<String, String>? {
        val (status, body) = withTimeoutOrNull(15_000) {
            cfGet2(
                kwikUrl,
                mapOf("User-Agent" to PROVIDER_UA, "Accept" to "text/html,*/*", "Referer" to "$BASE/"),
                timeoutMs = 15_000,
            )
        } ?: return null
        if (status >= 400) return null
        val payload = kwikPayload(body) ?: return null
        val referer = if (kwikUrl.split("/file/").firstOrNull().orEmpty().isNotEmpty()) {
            kwikUrl
        } else {
            "https://kwik.cx/"
        }
        return payload to referer
    }

    private suspend fun tryFetchStream(animeSession: String, ep: Int, mode: String): List<ResolvedServer> {
        val epSession = episodeSession(animeSession, ep) ?: return emptyList()
        val (status, body) = withTimeoutOrNull(15_000) {
            cfGet2(
                "$BASE/play/$animeSession/$epSession",
                mapOf("User-Agent" to PROVIDER_UA, "Accept" to "text/html,*/*", "Referer" to "$BASE/"),
                timeoutMs = 15_000,
            )
        } ?: return emptyList()
        if (status >= 400) return emptyList()
        val servers = mutableListOf<ResolvedServer>()
        // the play page lists quality buttons per audio: data-src (kwik urls) tagged
        // with data-audio (japanese/english) and data-quality
        for (m in Regex("<button[^>]*data-src=[\"']([^\"']+)[\"'][^>]*>", RegexOption.IGNORE_CASE).findAll(body)) {
            val tag = m.value
            val src = m.groupValues[1]
            val audio = (
                Regex("data-audio=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
                    .find(tag)?.groupValues?.getOrNull(1) ?: "japanese"
                ).lowercase()
            val quality = Regex("data-quality=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
                .find(tag)?.groupValues?.getOrNull(1) ?: "auto"
            val isDub = audio.contains("english") || audio.contains("dub")
            if ((mode == "dub") != isDub) continue
            val kwik = kwikM3u8(src) ?: continue
            if (kwik.first.isEmpty()) continue
            servers.add(
                ResolvedServer(
                    id = "pahe:$epSession:$quality:${if (isDub) "d" else "s"}",
                    label = "AnimePahe $quality ${if (isDub) "Dub" else "Sub"}",
                    group = "AnimePahe",
                    quality = if (quality.lowercase().contains("unknown")) "auto" else quality.lowercase(),
                    url = kwik.first,
                    type = "hls",
                    audio = if (isDub) "dub" else "sub",
                    headers = mapOf("User-Agent" to PROVIDER_UA, "Referer" to kwik.second),
                )
            )
            if (servers.size >= 4) break
        }
        return servers
    }

    suspend fun servers(titles: List<String>, ep: Int): List<ResolvedServer> {
        val show = runCatching { searchSlug(titles) }.getOrNull() ?: return emptyList()
        val cacheKey = "pahe:${show.session}:$ep"
        @Suppress("UNCHECKED_CAST")
        val cached = cacheGet(cacheKey) as? List<ResolvedServer>
        if (cached != null) return cached
        return runCatching {
            val sub = runCatching { tryFetchStream(show.session, ep, "sub") }.getOrDefault(emptyList())
            val dub = runCatching { tryFetchStream(show.session, ep, "dub") }.getOrDefault(emptyList())
            val servers = sub + dub
            if (servers.isNotEmpty()) cacheSet(cacheKey, servers, 3 * 60 * 1000L)
            servers
        }.getOrDefault(emptyList())
    }
}
