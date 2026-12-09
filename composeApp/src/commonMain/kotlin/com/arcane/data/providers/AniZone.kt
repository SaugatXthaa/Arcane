package com.arcane.data.providers

import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * AniZone lane (anizone.to) — native port of lib/server/anizone.ts (dango
 * provider anizone-1.0.1.mjs), anime-only (soft subs, Japanese audio).
 *
 * The site is a Laravel Livewire app: search results and watch pages carry
 * their payloads as embedded `JSON.parse('…')` arguments, NOT plain HTML:
 *   1. /anime?search={title}      → `items: JSON.parse('…')` → slugs
 *   2. /anime/{slug}/{episode}    → `vidstackPlayer(JSON.parse('…'))` →
 *      { src (HLS), subtitles: [{ file, title, language }] }
 *
 * AniZone only ships Japanese audio with English soft subs — the lane reports
 * those servers; the audio tag stays "sub".
 */
object AniZone {

    private const val BASE = "https://anizone.to"

    private data class SearchItem(val slug: String, val title: String)
    private data class WatchPayload(val src: String, val subs: List<Pair<String, String>>)

    /* ---------------- JSON helpers (file-scoped, same shape as other lanes) ---------------- */

    private fun jparse(text: String?): JsonElement? =
        if (text.isNullOrBlank()) null else runCatching { Json.parseToJsonElement(text) }.getOrNull()

    private fun JsonElement?.jobj(key: String): JsonObject? = (this as? JsonObject)?.get(key) as? JsonObject

    private fun JsonElement?.jarr(key: String): JsonArray? = (this as? JsonObject)?.get(key) as? JsonArray

    private fun JsonElement?.jstr(key: String): String? =
        ((this as? JsonObject)?.get(key) as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

    /* ---------------- Livewire payload decoding ---------------- */

    private fun decodeEntities(s: String): String {
        var out = s.replace(Regex("&#x([0-9a-fA-F]+);")) { m ->
            val code = m.groupValues[1].toIntOrNull(16) ?: 0
            (code and 0xFFFF).toChar().toString()
        }
        out = out.replace(Regex("&#(\\d+);")) { m ->
            val code = m.groupValues[1].toIntOrNull() ?: 0
            (code and 0xFFFF).toChar().toString()
        }
        return out
            .replace("&quot;", "\"")
            .replace(Regex("&#39;|&apos;"), "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&amp;", "&")
    }

    /** Livewire payloads are single-quoted JS strings with \uXXXX escapes —
     *  decoded exactly like the dango provider's decodeJsonArgument. */
    private fun decodeJsonArgument(raw: String?): JsonElement? {
        if (raw.isNullOrEmpty()) return null
        val marker = "\u0001U\u0001"
        // protect genuinely-escaped "\\uXXXX" sequences from the first pass
        var value = raw.replace(Regex("\\\\\\\\u([0-9a-fA-F]{4})")) { m -> marker + m.groupValues[1] }
        // decode single-backslash \uXXXX escapes
        value = value.replace(Regex("\\\\u([0-9a-fA-F]{4})")) { m ->
            ((m.groupValues[1].toIntOrNull(16) ?: 0) and 0xFFFF).toChar().toString()
        }
        // restore the protected ones
        value = value.replace(Regex("\u0001U\u0001([0-9a-fA-F]{4})")) { m -> "\\u" + m.groupValues[1] }
        return runCatching { Json.parseToJsonElement(value) }.getOrNull()
    }

    /** `name: JSON.parse('…')` — the generic Livewire embedded-payload pattern. */
    private fun jsonArgument(html: String, name: String): JsonElement? {
        val pattern = Regex(
            Regex.escape(name) + "\\s*:\\s*JSON\\.parse\\('((?:[^'\\\\]|\\\\.)*)'\\)",
            RegexOption.IGNORE_CASE,
        )
        return decodeJsonArgument(pattern.find(html)?.groupValues?.getOrNull(1))
    }

    /** `vidstackPlayer(JSON.parse('…'))` — the watch-page player payload. */
    private fun playerData(html: String): JsonObject? {
        val m = Regex(
            "vidstackPlayer\\s*\\(\\s*JSON\\.parse\\('((?:[^'\\\\]|\\\\.)*)'\\)\\s*\\)",
            RegexOption.IGNORE_CASE,
        ).find(html)?.groupValues?.getOrNull(1)
        return decodeJsonArgument(m) as? JsonObject
    }

    private fun parseSearchItems(html: String): List<SearchItem> {
        val arr = jsonArgument(html, "items") as? JsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val slug = o.jstr("slug") ?: return@mapNotNull null
            if (!Regex("^[a-z0-9-]+\$", RegexOption.IGNORE_CASE).matches(slug)) return@mapNotNull null
            val tl = o.jobj("title_list")
            val title = tl?.jstr("1")?.takeIf { it.isNotEmpty() }
                ?: tl?.jstr("5")?.takeIf { it.isNotEmpty() }
                ?: tl?.jstr("8")?.takeIf { it.isNotEmpty() }
                ?: tl?.keys?.firstOrNull()?.let { k -> tl.jstr(k)?.takeIf { v -> v.isNotEmpty() } }
                ?: o.jstr("main_title")?.takeIf { it.isNotEmpty() }
                ?: ""
            if (title.isEmpty()) null else SearchItem(slug, title)
        }
    }

    private suspend fun searchSlugs(titles: List<String>): List<SearchItem> {
        val found = LinkedHashMap<String, Triple<String, String, Double>>()
        for (t in titles.take(4)) {
            val (status, body) = withTimeoutOrNull(15_000) {
                cfGet2(
                    "$BASE/anime?search=${urlEncode(t)}",
                    mapOf("User-Agent" to PROVIDER_UA, "Accept" to "text/html,*/*", "Referer" to "$BASE/anime"),
                    timeoutMs = 15_000,
                )
            } ?: continue
            if (status >= 400) continue
            for (it in parseSearchItems(body)) {
                val score = bestSimilarity(it.title, titles)
                val prev = found[it.slug]
                if (prev == null || score > prev.third) found[it.slug] = Triple(it.slug, it.title, score)
            }
        }
        return found.values.sortedByDescending { it.third }.map { SearchItem(it.first, it.second) }
    }

    /** English subs first, then non-CC, then everything else (dango's rank). */
    private fun subtitleRank(title: String, language: String?): Int {
        val label = title.lowercase()
        val lang = (language ?: "").lowercase()
        val isEn = lang == "en" || lang.startsWith("en-") || lang.startsWith("en_") || label.contains("english")
        if (!isEn) return 5
        if (Regex("signs?\\s*&\\s*songs|signs|songs").containsMatchIn(label)) return 4
        if (Regex("forced").containsMatchIn(label)) return 3
        if (Regex("\\bcc\\b|\\bsdh\\b|\\bcc-|-cc").containsMatchIn(label)) return 2
        if (Regex("karaoke|styled|asakura|horriblesubs|subsplease|erai-raws").containsMatchIn(label)) return 2
        return if (label.trim() == "english") 0 else 1
    }

    private suspend fun watchPayload(slug: String, ep: Int): WatchPayload? {
        val key = "anizone:watch2:$slug:$ep"
        val cached = cacheGet(key) as? WatchPayload
        if (cached != null) return cached
        val (status, body) = withTimeoutOrNull(15_000) {
            cfGet2(
                "$BASE/anime/$slug/$ep",
                mapOf("User-Agent" to PROVIDER_UA, "Accept" to "text/html,*/*", "Referer" to "$BASE/anime/$slug"),
                timeoutMs = 15_000,
            )
        } ?: return null
        if (status != 200) return null
        val player = playerData(body) ?: return null
        val src = player.jstr("src")?.takeIf { it.isNotEmpty() } ?: return null
        val subs = (player.jarr("subtitles") ?: emptyList()).mapNotNull { s ->
            val file = s.jstr("file")?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val title = s.jstr("title")?.takeIf { it.isNotEmpty() }
                ?: s.jstr("language")?.takeIf { it.isNotEmpty() }
                ?: "Unknown"
            title to file
        }.sortedBy { subtitleRank(it.first, null) }.take(6)
        val out = WatchPayload(src.replace(Regex("\\\\/"), "/"), subs)
        cacheSet(key, out, 30 * 60 * 1000L)
        return out
    }

    suspend fun servers(titles: List<String>, ep: Int): List<ResolvedServer> {
        val cacheKey = "anizone2:${titles.joinToString("|").take(60)}:$ep"
        @Suppress("UNCHECKED_CAST")
        val cached = cacheGet(cacheKey) as? List<ResolvedServer>
        if (cached != null) return cached
        return runCatching {
            val candidates = searchSlugs(titles)
            if (candidates.isEmpty()) return@runCatching emptyList<ResolvedServer>()
            // the search score already picked the best slug — try it, then one spare
            for (c in candidates.take(2)) {
                val payload = watchPayload(c.slug, ep) ?: continue
                if (payload.src.isEmpty()) continue
                val servers = listOf(
                    ResolvedServer(
                        id = "anizone:${c.slug}:$ep",
                        label = "AniZone Sub",
                        group = "AniZone",
                        quality = "auto",
                        url = if (payload.src.startsWith("http")) payload.src else "$BASE${payload.src}",
                        type = if (payload.src.contains(".m3u8")) "hls" else "mp4",
                        audio = "sub",
                        headers = mapOf("User-Agent" to PROVIDER_UA, "Referer" to "$BASE/"),
                        subtitles = payload.subs.mapIndexed { i, s ->
                            SubTrack(s.first.ifEmpty { "English${if (i > 0) " ${i + 1}" else ""}" }, s.second)
                        },
                    )
                )
                cacheSet(cacheKey, servers, 3 * 60 * 1000L)
                return@runCatching servers
            }
            emptyList<ResolvedServer>()
        }.getOrDefault(emptyList())
    }
}
