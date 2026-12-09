package com.arcane.data.providers

import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * 123Anime lane (123animehub.cc) — permanent port of the dango 123Anime
 * provider (registry v76, 123anime-1.0.1.mjs), anime-only. Native port of
 * lib/server/anime123.ts.
 *
 *   1. /ajax/film/search?keyword={title} → HTML items (slugs)
 *   2. /ajax/episode/info?epr={slug}/1/10&ts=00{n} → embed target
 *   3. play2.echovideo.ru/hs/{part} → id="sources" JSON → HLS master
 *      (the hs route is the site's HARDSUB variant — Japanese audio with
 *      burned-in English subs; the sbv2 route is the soft-sub variant)
 *
 * TS `!res.ok` status checks become empty-body checks + downstream parse
 * failures (cfGet hands back "" on transport failure, and a 4xx body cannot
 * match the extraction regexes) — the lane degrades to the same "no
 * servers" outcome either way.
 */
object Anime123 {

    private const val A123_BASE = "https://123animehub.cc"
    private const val A123_ECHO = "https://play2.echovideo.ru"

    private fun JsonObject.a123Str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull

    private suspend fun a123MatchSlug(titles: List<String>): String? {
        val key = "a123:slug:${titles.joinToString("|").take(80)}"
        (cacheGet(key) as? String)?.takeIf { it.isNotEmpty() }?.let { return it }
        for (t in titles) {
            val raw = withTimeoutOrNull(15_000L) {
                cfGet(
                    "$A123_BASE/ajax/film/search?sort=year%3Adesc&keyword=${urlEncode(t)}",
                    headers = chromeHeaders(
                        extra = mapOf(
                            "User-Agent" to PROVIDER_UA,
                            "X-Requested-With" to "XMLHttpRequest",
                            "Referer" to "$A123_BASE/home",
                            "Accept" to "application/json",
                        ),
                        referer = "$A123_BASE/home",
                    ),
                    timeoutMs = 15_000L,
                )
            } ?: ""
            if (raw.isEmpty()) continue
            // the endpoint wraps the item HTML in {html: "..."} — older
            // builds answered with bare HTML
            var body = raw
            runCatching {
                val el = Json.parseToJsonElement(raw) as? JsonObject ?: return@runCatching
                val html = (el["html"] as? JsonPrimitive)?.contentOrNull
                if (!html.isNullOrEmpty()) body = html
            }
            var bestSlug: String? = null
            var bestScore = -1.0
            for (m in Regex("href=\"([^\"]*/anime/([^\"?#/]+)[^\"]*)\"[^>]*>([^<]+)<", RegexOption.IGNORE_CASE)
                .findAll(body)
            ) {
                val slug = m.groupValues[2]
                val name = m.groupValues[3].trim()
                val score = bestSimilarity(name, titles)
                if (bestSlug == null || score > bestScore) {
                    bestSlug = slug
                    bestScore = score
                }
            }
            // fallback: slug-name match when the anchor text didn't carry the title
            if (bestSlug == null) {
                for (m in Regex("/anime/([a-z0-9-]+)", RegexOption.IGNORE_CASE).findAll(body)) {
                    val slug = m.groupValues[1]
                    val name = slug.replace("-", " ")
                    val score = bestSimilarity(name, titles)
                    if (bestSlug == null || score > bestScore) {
                        bestSlug = slug
                        bestScore = score
                    }
                }
            }
            val winner = bestSlug
            if (winner != null && bestScore >= 0.72) {
                cacheSet(key, winner, 24 * 60 * 60 * 1000L)
                return winner
            }
        }
        return null
    }

    private suspend fun a123ExtractDirect(target: String): String? {
        val part = target.substringAfter("/embed-3/", "")
            .substringBefore('?')
            .substringBefore('#')
        if (part.isEmpty()) return null
        val page = withTimeoutOrNull(15_000L) {
            cfGet(
                "$A123_ECHO/hs/$part",
                headers = chromeHeaders(
                    extra = mapOf("User-Agent" to PROVIDER_UA, "Referer" to target),
                    referer = target,
                ),
                timeoutMs = 15_000L,
            )
        } ?: ""
        if (page.isEmpty()) return null
        val sourcesJson = Regex("id=\"sources\"[^>]*>[\\s\\S]*?(\\{[\\s\\S]*?\\})\\s*</div>", RegexOption.IGNORE_CASE)
            .firstGroup(page) ?: return null
        val src = runCatching {
            (Json.parseToJsonElement(sourcesJson.replace("&quot;", "\"")) as? JsonObject)
                ?.a123Str("sources")
        }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return null
        return src.replace("\\/", "/")
    }

    private suspend fun a123TryFetchStream(slug: String, ep: Int): List<ResolvedServer> {
        val ts = ep.toString().padStart(3, '0')
        val referer = "$A123_BASE/anime/$slug/episode/$ep"
        val info = withTimeoutOrNull(20_000L) {
            cfGet(
                "$A123_BASE/ajax/episode/info?epr=${urlEncode("$slug/1/10")}&ts=${urlEncode(ts)}",
                headers = chromeHeaders(
                    extra = mapOf(
                        "User-Agent" to PROVIDER_UA,
                        "X-Requested-With" to "XMLHttpRequest",
                        "Referer" to referer,
                        "Accept" to "application/json",
                    ),
                    referer = referer,
                ),
                timeoutMs = 20_000L,
            )
        } ?: ""
        if (info.isEmpty()) return emptyList()
        val target = runCatching {
            val el = Json.parseToJsonElement(info) as? JsonObject
            listOf("target", "link", "url").firstNotNullOfOrNull { key ->
                el?.a123Str(key)?.takeIf { it.isNotEmpty() }
            }
        }.getOrNull() ?: return emptyList()
        val direct = a123ExtractDirect(target) ?: return emptyList()
        return listOf(
            ResolvedServer(
                id = "a123:$slug:$ep",
                label = "123Anime Hardsub",
                group = "123Anime",
                quality = "auto",
                url = direct,
                type = "hls",
                audio = "sub",
                validated = false,
                headers = mapOf("User-Agent" to PROVIDER_UA, "Referer" to "$A123_ECHO/"),
            ),
        )
    }

    suspend fun servers(titles: List<String>, ep: Int): List<ResolvedServer> = runCatching {
        val slug = a123MatchSlug(titles)
        if (slug.isNullOrEmpty()) return@runCatching emptyList<ResolvedServer>()
        val cacheKey = "a123:$slug:$ep"
        (cacheGet(cacheKey) as? List<ResolvedServer>)?.let { return@runCatching it }
        val servers = a123TryFetchStream(slug, ep)
        if (servers.isNotEmpty()) cacheSet(cacheKey, servers, 3 * 60 * 1000L)
        servers
    }.getOrDefault(emptyList())
}
