package com.arcane.data.providers

import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/**
 * AniPm lane (anipm.pk — the ani.pm successor) — native port of
 * lib/server/anipm.ts.
 *
 * Current chain (verified against the live API):
 *   1. /api/anime/playback-bootstrap/settlar/{id}?ep={n}&lang={sub|dub}&backup=1
 *      → settlarSelection + per-episode channel flags (anipmPackages)
 *   2. /api/anime/settlar/session?selection=…&provider=anipm&ep={n}&channel={channel}
 *      → embedUrl (embed.settlar.io/embed/v1?t=…)
 *   3. https://embed.settlar.io/api/embed/session?t=… → { source (HLS), subtitles[] }
 *
 * Channels — every variant the packages flag enables, so the user gets
 * Japanese audio with soft subs AND hardsubs plus the English dub lanes:
 *   sub / subhard / subcr  (Japanese audio)
 *   dub / dubhard / dubcr  (English dub audio)
 *
 * The lane runs through the Cloudflare cascade (cfGet/cfJsonGet) — anipm.pk
 * sits behind Cloudflare for datacenter IPs.
 *
 * ADAPTATION NOTE: the Kotlin lane signature carries no anilist id, so the
 * TS `anilist/{id}` bootstrap source cannot be built — the search-resolved
 * settlar id is the source here, and the cache keys swap the anilist-id
 * segment for a title-derived one (same `anipm2:*` prefixes as the TS).
 */
object AniPm {

    private val BASES = listOf("https://anipm.pk", "https://ani.pm")
    private const val EMBED_ORIGIN = "https://embed.settlar.io"

    /* ---------------- private JSON helpers (file-scoped) ---------------- */

    private fun jparse(text: String?): JsonElement? =
        if (text.isNullOrBlank()) null else runCatching { Json.parseToJsonElement(text) }.getOrNull()

    private fun JsonElement?.jobj(key: String): JsonObject? = (this as? JsonObject)?.get(key) as? JsonObject

    private fun JsonElement?.jarr(key: String): JsonArray? = (this as? JsonObject)?.get(key) as? JsonArray

    private fun JsonElement?.jstr(key: String): String? =
        ((this as? JsonObject)?.get(key) as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

    private fun JsonElement?.jbool(key: String): Boolean? =
        ((this as? JsonObject)?.get(key) as? JsonPrimitive)?.takeIf { it !is JsonNull }?.booleanOrNull

    /** Titles-derived cache segment (the TS keys these caches by anilistId). */
    private fun titleKey(titles: List<String>): String = titles.joinToString("|").take(80)

    /** settlar ids are the site's own — the search endpoint resolves them by
     *  title (first 3 titles, first hit wins, 24h cache). */
    private suspend fun settlarIdFor(titles: List<String>): String? {
        val key = "anipm2:settlar:${titleKey(titles)}"
        (cacheGet(key) as? String)?.let { return it }
        for (t in titles.take(3)) {
            if (t.isBlank()) continue
            try {
                val body = withTimeoutOrNull(15_000) {
                    cfJsonGet(
                        "${BASES[0]}/api/anime/search?q=${urlEncode(t)}",
                        mapOf("User-Agent" to PROVIDER_UA),
                        timeoutMs = 15_000,
                        referer = "${BASES[0]}/",
                    )
                } ?: continue
                val items = jparse(body)?.jarr("items") ?: continue
                val pick = items.firstOrNull()
                val id = pick?.jstr("id")
                if (id != null) {
                    cacheSet(key, id, 24 * 60 * 60 * 1000L)
                    return id
                }
            } catch (_: Exception) {
                /* next title */
            }
        }
        return null
    }

    /** Playback bootstrap — the search-resolved settlar id is the source
     *  (their anilist mapping table misses many titles); 4-minute cache. */
    private suspend fun bootstrap(titles: List<String>, ep: Int, lang: String): JsonObject? {
        val key = "anipm2:boot:${titleKey(titles)}:$ep:$lang"
        (cacheGet(key) as? JsonObject)?.let { return it }
        val settlarId = settlarIdFor(titles) ?: return null
        val source = "settlar/$settlarId"
        for (base in BASES) {
            try {
                val body = withTimeoutOrNull(15_000) {
                    cfJsonGet(
                        "$base/api/anime/playback-bootstrap/$source?ep=$ep&lang=$lang&backup=1",
                        mapOf("User-Agent" to PROVIDER_UA),
                        timeoutMs = 15_000,
                        referer = "$base/",
                    )
                } ?: continue
                val res = jparse(body) as? JsonObject ?: continue
                if (res.jstr("settlarSelection") != null) {
                    cacheSet(key, res, 4 * 60 * 1000L)
                    return res
                }
            } catch (_: Exception) {
                /* next base */
            }
        }
        return null
    }

    private data class EmbedSession(val source: String, val subs: List<SubTrack>)

    private suspend fun resolveChannel(selection: String, ep: Int, channel: String): EmbedSession? {
        for (base in BASES) {
            try {
                val sessionBody = withTimeoutOrNull(15_000) {
                    cfJsonGet(
                        "$base/api/anime/settlar/session?selection=${urlEncode(selection)}&provider=anipm&ep=$ep&channel=$channel&telemetry=0",
                        mapOf("User-Agent" to PROVIDER_UA),
                        timeoutMs = 15_000,
                        referer = "$base/",
                    )
                } ?: continue
                val embedUrl = jparse(sessionBody)?.jstr("embedUrl") ?: continue
                val tRaw = ParsedUrl.parse(embedUrl)?.param("t") ?: continue
                val t = urlEncode(urlDecode(tRaw))
                val dataBody = withTimeoutOrNull(15_000) {
                    cfJsonGet(
                        "$EMBED_ORIGIN/api/embed/session?t=$t",
                        mapOf("User-Agent" to PROVIDER_UA, "Accept" to "application/json"),
                        timeoutMs = 15_000,
                        referer = embedUrl,
                    )
                } ?: continue
                val data = jparse(dataBody) ?: continue
                val source = data.jstr("source")
                if (data.jstr("kind") != "hls" || source == null) return null
                val subs = (data.jarr("subtitles") ?: emptyList()).mapNotNull { s ->
                    val url = s.jstr("url")?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                    val label = s.jstr("label")?.takeIf { it.isNotEmpty() }
                        ?: s.jstr("srclang")?.takeIf { it.isNotEmpty() }
                        ?: "Subtitle"
                    SubTrack(label, url)
                }
                return EmbedSession(source, subs)
            } catch (_: Exception) {
                /* next base */
            }
        }
        return null
    }

    /** The full ordered channel list for the requested audio language. */
    private fun channelsFor(lang: String, flags: JsonObject?): List<Pair<String, String>> {
        val all = if (lang == "dub") listOf(
            "dub" to "Dub",
            "dubhard" to "Dub Hardsub",
            "dubcr" to "CR Dub",
        ) else listOf(
            "sub" to "Sub",
            "subhard" to "Hardsub",
            "subcr" to "CR Sub",
        )
        return all.filter { (ch, _) ->
            if (flags != null) flags.jbool(ch) == true else !ch.endsWith("cr")
        }
    }

    suspend fun servers(titles: List<String>, ep: Int): List<ResolvedServer> = runCatching {
        val cacheKey = "anipm2:${titleKey(titles)}:$ep"
        (cacheGet(cacheKey) as? List<*>)?.filterIsInstance<ResolvedServer>()?.takeIf { it.isNotEmpty() }?.let { return it }

        val servers = mutableListOf<ResolvedServer>()
        val seen = mutableSetOf<String>()
        // both audio languages are collected so the Audio switcher always has
        // real counterparts to move between (TS resolves them in parallel)
        for (lang in listOf("sub", "dub")) {
            val boot = bootstrap(titles, ep, lang) ?: continue
            val selection = boot.jstr("settlarSelection") ?: continue
            val flags = boot.jobj("anipmPackages")?.jobj("episodes")?.get(ep.toString()) as? JsonObject
            for ((channel, label) in channelsFor(lang, flags)) {
                val sess = resolveChannel(selection, ep, channel) ?: continue
                val k = "$channel|${sess.source.takeLast(40)}"
                if (seen.contains(k)) continue
                seen.add(k)
                servers.add(
                    ResolvedServer(
                        id = "anipm:$channel",
                        label = "AniPm $label",
                        group = "AniPm",
                        quality = "auto",
                        url = sess.source,
                        type = "hls",
                        audio = if (channel.startsWith("dub")) "dub" else "sub",
                        headers = mapOf("User-Agent" to PROVIDER_UA, "Referer" to "$EMBED_ORIGIN/"),
                        subtitles = sess.subs,
                    )
                )
            }
        }
        if (servers.isNotEmpty()) cacheSet(cacheKey, servers, 3 * 60 * 1000L)
        servers
    }.getOrDefault(emptyList())
}
