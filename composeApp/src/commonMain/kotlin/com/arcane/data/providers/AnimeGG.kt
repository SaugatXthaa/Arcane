package com.arcane.data.providers

import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * AnimeGG lane (animegg.org) — native port of lib/server/animegg.ts (dango
 * provider animegg-1.0.1.mjs), anime-only.
 *
 *   1. /search?q={title} → series slug (site-native search, HTML)
 *   2. /{slug}-episode-{n} → the episode page's mirror tabs
 *      (data-toggle="tab" · data-id · data-version=subbed|dubbed)
 *   3. /embed/{embedId} → var videoSources = [{label,file}, …] (HLS master)
 *
 * AnimeGG carries English soft subs AND Arabic hard-sub mirrors; the sub
 * tabs play Japanese audio, the dubbed tabs play the English dub.
 */
object AnimeGG {

    private const val BASE = "https://www.animegg.org"

    private data class EmbedSource(val label: String?, val file: String)

    /* ---------------- JSON helpers (file-scoped, same shape as other lanes) ---------------- */

    private fun jparse(text: String?): JsonElement? =
        if (text.isNullOrBlank()) null else runCatching { Json.parseToJsonElement(text) }.getOrNull()

    private fun JsonElement?.jobj(key: String): JsonObject? = (this as? JsonObject)?.get(key) as? JsonObject

    private fun JsonElement?.jarr(key: String): JsonArray? = (this as? JsonObject)?.get(key) as? JsonArray

    private fun JsonElement?.jstr(key: String): String? =
        ((this as? JsonObject)?.get(key) as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

    /* ---------------- HTML helpers ---------------- */

    private fun attr(tag: String, name: String): String {
        val esc = Regex.escape(name)
        return Regex("\\b$esc=[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE)
            .find(tag)?.groupValues?.getOrNull(1) ?: ""
    }

    /* ---------------- search ---------------- */

    private suspend fun matchSlug(titles: List<String>): String? {
        val key = "animegg:slug:${titles.joinToString("|").take(80)}"
        val cached = cacheGet(key) as? String
        if (cached != null) return cached
        for (t in titles) {
            val (status, body) = withTimeoutOrNull(15_000) {
                cfGet2(
                    "$BASE/search?q=${urlEncode(t)}",
                    mapOf("User-Agent" to PROVIDER_UA, "Accept" to "text/html,*/*", "Referer" to "$BASE/"),
                    timeoutMs = 15_000,
                )
            } ?: continue
            if (status >= 400) continue
            var bestSlug: String? = null
            var bestScore = 0.0
            var hasBest = false
            for (m in Regex("href=\"/series/([a-z0-9-]+)\"", RegexOption.IGNORE_CASE).findAll(body)) {
                val slug = m.groupValues[1]
                val name = slug
                    .replace(Regex("-\\d+\$"), "")
                    .replace(Regex("-season-\\d+.*\$", RegexOption.IGNORE_CASE), "")
                    .replace("-", " ")
                val score = bestSimilarity(name, titles)
                if (!hasBest || score > bestScore) {
                    bestSlug = slug
                    bestScore = score
                    hasBest = true
                }
            }
            if (hasBest && bestScore >= 0.75) {
                cacheSet(key, bestSlug!!, 24 * 60 * 60 * 1000L)
                return bestSlug
            }
        }
        return null
    }

    private suspend fun seriesPage(slug: String): String? {
        val key = "animegg:series:$slug"
        val cached = cacheGet(key) as? String
        if (cached != null) return cached
        val (status, body) = withTimeoutOrNull(15_000) {
            cfGet2(
                "$BASE/series/$slug",
                mapOf("User-Agent" to PROVIDER_UA, "Accept" to "text/html,*/*", "Referer" to "$BASE/"),
                timeoutMs = 15_000,
            )
        } ?: return null
        val html = if (status == 200) body else ""
        cacheSet(key, html, 30 * 60 * 1000L)
        return html.ifEmpty { null }
    }

    /** The episode page lives under the show's SITE name (often different from
     *  the series slug) — parse the real href out of the series page. */
    private suspend fun episodeHref(slug: String, ep: Int): String? {
        val html = seriesPage(slug) ?: return null
        val link = Regex("href=\"(/[^\\\"]*episode-$ep(?:\\.\\d+)?[^\\\"]*)\"(?:\\s|#|>)").firstGroup(html)
            ?: Regex("href=\"(/[^\\\"]*episode-$ep[^\\\"]*)\"").firstGroup(html)
        return link?.split("#")?.firstOrNull()
    }

    private suspend fun episodePage(href: String): String? {
        val key = "animegg:ep:$href"
        val cached = cacheGet(key) as? String
        if (cached != null) return cached
        val (status, body) = withTimeoutOrNull(15_000) {
            cfGet2(
                "$BASE$href",
                mapOf("User-Agent" to PROVIDER_UA, "Accept" to "text/html,*/*", "Referer" to "$BASE/"),
                timeoutMs = 15_000,
            )
        } ?: return null
        val html = if (status == 200 && body.contains("data-toggle")) body else ""
        cacheSet(key, html, 10 * 60 * 1000L)
        return html.ifEmpty { null }
    }

    private suspend fun embedSources(embedId: String): List<EmbedSource> {
        val (status, body) = withTimeoutOrNull(15_000) {
            cfGet2(
                "$BASE/embed/$embedId",
                mapOf("User-Agent" to PROVIDER_UA, "Referer" to "$BASE/"),
                timeoutMs = 15_000,
            )
        } ?: return emptyList()
        if (status >= 400) return emptyList()
        val raw = Regex("var\\s+videoSources\\s*=\\s*(\\[[\\s\\S]*?\\]);").firstGroup(body) ?: return emptyList()
        return runCatching {
            val json = raw
                .replace(Regex("([{,]\\s*)([a-zA-Z_][a-zA-Z0-9_]*)\\s*:")) { m ->
                    m.groupValues[1] + "\"" + m.groupValues[2] + "\":"
                }
                .replace(Regex(":\\s*'([^']*)'")) { m -> ": \"" + m.groupValues[1] + "\"" }
            val arr = jparse(json) as? JsonArray ?: return@runCatching emptyList<EmbedSource>()
            arr.mapNotNull { el ->
                val file = el.jstr("file")?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                EmbedSource(el.jstr("label"), if (file.startsWith("http")) file else "$BASE$file")
            }
        }.getOrDefault(emptyList())
    }

    /* ---------------- lane ---------------- */

    private suspend fun tryFetchStream(slug: String, ep: Int, mode: String): List<ResolvedServer> {
        val href = episodeHref(slug, ep) ?: return emptyList()
        val html = episodePage(href) ?: return emptyList()
        val tabs = mutableListOf<Pair<String, String>>() // embedId to mirror
        for (m in Regex("<a\\b[^>]*data-toggle=[\"']tab[\"'][^>]*>", RegexOption.IGNORE_CASE).findAll(html)) {
            val tag = m.value
            val embedId = attr(tag, "data-id")
            val version = attr(tag, "data-version").ifEmpty { "subbed" }
            val normalized = if (version.startsWith("dub")) "dub" else "sub"
            if (normalized == mode && embedId.isNotEmpty()) {
                tabs.add(embedId to attr(tag, "data-mirror").ifEmpty { "AnimeGG" })
            }
        }
        if (tabs.isEmpty()) return emptyList()
        val servers = mutableListOf<ResolvedServer>()
        var i = 0
        for (tab in tabs.take(3)) {
            val first = embedSources(tab.first).firstOrNull() ?: continue
            servers.add(
                ResolvedServer(
                    id = "animegg:${tab.first}:$mode",
                    label = "${tab.second} ${if (mode == "dub") "Dub" else "Sub"}",
                    group = "AnimeGG",
                    quality = first.label?.takeIf { it.isNotEmpty() } ?: "auto",
                    url = first.file,
                    type = if (first.file.contains(".m3u8")) "hls" else "mp4",
                    audio = if (mode == "dub") "dub" else "sub",
                    headers = mapOf("User-Agent" to PROVIDER_UA, "Referer" to "$BASE/"),
                    meta = mapOf("idx" to i.toString()),
                )
            )
            i++
        }
        return servers
    }

    suspend fun servers(titles: List<String>, ep: Int): List<ResolvedServer> {
        val slug = runCatching { matchSlug(titles) }.getOrNull() ?: return emptyList()
        val cacheKey = "animegg:$slug:$ep"
        @Suppress("UNCHECKED_CAST")
        val cached = cacheGet(cacheKey) as? List<ResolvedServer>
        if (cached != null) return cached
        return runCatching {
            val sub = runCatching { tryFetchStream(slug, ep, "sub") }.getOrDefault(emptyList())
            val dub = runCatching { tryFetchStream(slug, ep, "dub") }.getOrDefault(emptyList())
            val servers = sub + dub
            if (servers.isNotEmpty()) cacheSet(cacheKey, servers, 3 * 60 * 1000L)
            servers
        }.getOrDefault(emptyList())
    }
}
