package com.arcane.data.providers

import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

/**
 * KickAssAnime lane (kaa.lt) — native port of lib/server/kaa.ts. FIXED
 * endpoints (the old GET /api/search started answering 404 "Route
 * GET:/search not found"; the dango provider confirmed the live surface):
 *
 *   · POST /api/fsearch {page:1, query} → { result: [{slug,title_en,year}] }
 *   · GET  /api/show/{slug}/episodes?ep={cursor}&lang={ja-JP|en-US}
 *   · GET  /api/show/{slug}/episode/{fullEpSlug} → { servers: [{name,src}] }
 *   · player page → cat-player "manifest" (hls.krussdomi.com) + subtitles
 *
 * The TS kaaServers(titles, episode, dub, seasonYear?) carried an optional
 * seasonYear hint for the slug-matching bonus; the on-device lane signature
 * is (titles, ep, dub), so matchShow runs with year=null (the ±bonus code is
 * kept for parity). The TS hydrateAstroProps helper is dead code in the
 * source lane (the astro-island route no longer matches) and is not ported.
 */
object Kaa {

    private const val KAA_BASE = "https://kaa.lt"

    /** cat-player manifest regexes (dango's extraction, both TS patterns). */
    private val KAA_MANIFEST_A =
        Regex("\"manifest\"\\s*:\\s*\\[0\\s*,\\s*\"(//[^\"\\]]+\\.m3u8[^\"\\]]*)\"\\]")
    private val KAA_MANIFEST_B =
        Regex("\"manifest\"\\s*:\\s*\\[0\\s*,\\s*\"((?:https?:)?//[^\"\\]]+\\.m3u8[^\"\\]]*)\"\\]")

    private fun JsonObject.kaaStr(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.kaaArr(key: String): JsonArray? = this[key] as? JsonArray

    private fun JsonObject.kaaNum(key: String): Double? =
        (this[key] as? JsonPrimitive)?.doubleOrNull

    private fun JsonObject.kaaInt(key: String): Int? =
        (this[key] as? JsonPrimitive)?.intOrNull

    /** TS cfFetch merges the caller headers over the full Chrome 124 set. */
    private fun kaaApiHeaders(): Map<String, String> = chromeHeaders(
        extra = mapOf(
            "User-Agent" to PROVIDER_UA,
            "Origin" to KAA_BASE,
            "Accept" to "application/json",
        ),
        referer = "$KAA_BASE/",
    )

    /** One episodes-API hit — episode_string + slug build the full ep slug. */
    private data class KaaEp(val episodeString: String?, val slug: String)

    /** new URL(ref, base) for the shapes the lane actually sees. */
    private fun kaaResolveUrl(ref: String, base: String): String? {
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

    /** cat-player subtitle objects — port of the dango parsePlayerSubtitles. */
    private fun kaaPlayerSubtitles(html: String): List<SubTrack> {
        val seen = mutableSetOf<String>()
        val tracks = mutableListOf<SubTrack>()
        val blockRe = Regex("\\[0,\\{([^}]*)\\}\\]")
        val langRe = Regex("\"language\"\\s*:\\s*\\[0\\s*,\\s*\"([^\"]+)\"")
        val nameRe = Regex("\"name\"\\s*:\\s*\\[0\\s*,\\s*\"([^\"]+)\"")
        val srcRe = Regex("\"src\"\\s*:\\s*\\[0\\s*,\\s*\"(https?://[^\"]+\\.(?:srt|vtt)[^\"]*)\"")
        for (blockMatch in blockRe.findAll(html)) {
            val block = blockMatch.groupValues[1]
            val src = srcRe.find(block)?.groupValues?.get(1) ?: continue
            val url = src.replace(Regex("^https:///"), "https://")
            if (!seen.add(url)) continue
            val name = nameRe.find(block)?.groupValues?.get(1)
            val lang = langRe.find(block)?.groupValues?.get(1)
            tracks.add(SubTrack(label = name ?: lang ?: "English", url = url))
        }
        return tracks
    }

    private suspend fun kaaMatchShow(titles: List<String>, year: Int?): String? {
        val key = "kaa2:slug:${titles.joinToString("|").take(80)}:${year ?: 0}"
        (cacheGet(key) as? String)?.takeIf { it.isNotEmpty() }?.let { return it }
        for (title in titles) {
            if (title.isEmpty()) continue
            val payload = JsonObject(mapOf("page" to JsonPrimitive(1), "query" to JsonPrimitive(title))).toString()
            val raw = withTimeoutOrNull(15_000L) {
                // TS sends the JSON body under cfFetch's form-urlencoded
                // Content-Type (apiHeaders carries no Content-Type override)
                cfPost("$KAA_BASE/api/fsearch", payload, isJson = false, headers = kaaApiHeaders(), timeoutMs = 15_000L)
            } ?: ""
            if (raw.isEmpty()) continue
            val el = runCatching { Json.parseToJsonElement(raw) }.getOrNull() ?: continue
            // fsearch answers { result: [...] } (older builds answered the bare array)
            val items = el as? JsonArray ?: (el as? JsonObject)?.kaaArr("result") ?: continue
            if (items.isEmpty()) continue
            var bestSlug: String? = null
            var bestScore = Double.NEGATIVE_INFINITY
            for (itemEl in items) {
                val item = itemEl as? JsonObject ?: continue
                val slug = item.kaaStr("slug")?.takeIf { it.isNotEmpty() } ?: continue
                val cand = item.kaaStr("title_en")?.takeIf { it.isNotEmpty() }
                    ?: item.kaaStr("title")?.takeIf { it.isNotEmpty() }
                    ?: ""
                if (cand.isEmpty()) continue
                var score = bestSimilarity(cand, titles)
                val itemYear = item.kaaInt("year")
                if (year != null) {
                    if (itemYear != null && itemYear == year) score += 0.2
                    else if (itemYear != null && itemYear != 0) score -= 0.15
                }
                if (bestSlug == null || score > bestScore) {
                    bestSlug = slug
                    bestScore = score
                }
            }
            if (bestSlug != null && bestScore >= 0.85) {
                cacheSet(key, bestSlug, 24 * 60 * 60 * 1000L)
                return bestSlug
            }
        }
        return null
    }

    private suspend fun kaaEpisodeFor(slug: String, ep: Int, lang: String): KaaEp? {
        val key = "kaa2:ep:$slug:$ep:$lang"
        when (val cached = cacheGet(key)) {
            is KaaEp -> return cached
            "" -> return null // negative cache — TS stores null misses for 5 min
        }
        // the ?ep= cursor form answers a window around the requested episode;
        // fall back to the page=1 form when the cursor window misses it
        val forms = listOf(
            "ep=$ep&lang=$lang",
            "lang=$lang&page=1",
            "ep=${ep + 1}&lang=$lang",
            "ep=${ep + 2}&lang=$lang",
        )
        for (form in forms) {
            val raw = withTimeoutOrNull(15_000L) {
                cfJsonGet("$KAA_BASE/api/show/$slug/episodes?$form", headers = kaaApiHeaders(), timeoutMs = 15_000L)
            } ?: ""
            if (raw.isEmpty()) continue
            val el = runCatching { Json.parseToJsonElement(raw) }.getOrNull() ?: continue
            val result = (el as? JsonObject)?.kaaArr("result") ?: continue
            for (epEl in result) {
                val e = epEl as? JsonObject ?: continue
                if (e.kaaNum("episode_number") != ep.toDouble()) continue
                val slugPart = e.kaaStr("slug")?.takeIf { it.isNotEmpty() } ?: continue
                val hit = KaaEp(episodeString = e.kaaStr("episode_string"), slug = slugPart)
                cacheSet(key, hit, 30 * 60 * 1000L)
                return hit
            }
        }
        cacheSet(key, "", 5 * 60 * 1000L)
        return null
    }

    suspend fun servers(titles: List<String>, ep: Int, dub: Boolean): List<ResolvedServer> {
        val cacheKey = "kaa2:${titles.joinToString("|").take(80)}:$ep:${if (dub) "d" else "s"}"
        (cacheGet(cacheKey) as? List<ResolvedServer>)?.let { return it }
        return runCatching {
            val slug = kaaMatchShow(titles, null) ?: return@runCatching emptyList<ResolvedServer>()
            val wantLang = if (dub) "en-US" else "ja-JP"
            // the dub episode window lives under the en-US lang
            val hit = kaaEpisodeFor(slug, ep, wantLang)
                ?: kaaEpisodeFor(slug, ep, "ja-JP")
                ?: return@runCatching emptyList<ResolvedServer>()
            val epSlug = "ep-${hit.episodeString ?: ""}-${hit.slug}"
            val raw = withTimeoutOrNull(15_000L) {
                cfJsonGet("$KAA_BASE/api/show/$slug/episode/$epSlug", headers = kaaApiHeaders(), timeoutMs = 15_000L)
            } ?: ""
            val epInfo = runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
            val servers = mutableListOf<ResolvedServer>()
            for (serverEl in epInfo?.kaaArr("servers") ?: JsonArray(emptyList())) {
                try {
                    val server = serverEl as? JsonObject ?: continue
                    val src = server.kaaStr("src")?.takeIf { it.isNotEmpty() } ?: continue
                    val serverUrl = kaaResolveUrl(src, KAA_BASE) ?: continue
                    val page = withTimeoutOrNull(15_000L) {
                        cfGet(
                            serverUrl,
                            headers = chromeHeaders(
                                extra = mapOf(
                                    "User-Agent" to PROVIDER_UA,
                                    "Referer" to "$KAA_BASE/",
                                    "Accept" to "text/html",
                                ),
                                referer = serverUrl,
                            ),
                            timeoutMs = 15_000L,
                        )
                    } ?: ""
                    // TS skips empty pages and any >= 400 status; cfGet hands
                    // back "" on transport failure, and a 4xx body cannot
                    // match the manifest regex below anyway
                    if (page.isEmpty()) continue
                    val body = page.replace("&quot;", "\"")
                    // cat-player pages carry the manifest directly:
                    // "manifest":[0,"//hls…/master.m3u8"]
                    val manifest = KAA_MANIFEST_A.firstGroup(body)
                        ?: KAA_MANIFEST_B.firstGroup(body)
                        ?: continue
                    val manifestUrl = if (manifest.startsWith("//")) "https:$manifest" else manifest
                    val subtitles = kaaPlayerSubtitles(body)
                    val origin = ParsedUrl.parse(serverUrl)?.let { "${it.scheme}://${it.host}" } ?: continue
                    val name = server.kaaStr("name")?.takeIf { it.isNotEmpty() }
                    servers.add(
                        ResolvedServer(
                            id = "kaa:${name ?: "kaa"}:$ep:${if (dub) "d" else "s"}:${servers.size}",
                            label = "${name ?: "KickAssAnime"} ${if (dub) "Dub" else "Sub"}",
                            group = "KickAssAnime",
                            quality = "auto",
                            url = manifestUrl,
                            type = "hls",
                            audio = if (dub) "dub" else "sub",
                            validated = false,
                            headers = mapOf(
                                "User-Agent" to PROVIDER_UA,
                                "Referer" to "$origin/",
                                "Origin" to origin,
                            ),
                            subtitles = subtitles,
                        ),
                    )
                } catch (_: Throwable) {
                    /* next server */
                }
            }
            if (servers.isNotEmpty()) cacheSet(cacheKey, servers, 300 * 1000L)
            servers
        }.getOrDefault(emptyList())
    }
}
