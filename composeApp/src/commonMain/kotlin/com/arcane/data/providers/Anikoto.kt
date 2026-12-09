package com.arcane.data.providers

import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Anikoto lane (anikototv.to) — native port of lib/server/anikoto.ts.
 *
 * HTML scrape → megaplay embed → AES-256-CBC encrypted getSourcesNew payload:
 *   1. /filter?keyword={title} → best-fuzzy show href (score >= 0.8)
 *   2. show page → #watch-main data-id → /ajax/episode/list → episode anchor
 *   3. /ajax/server/list (data-type sub|dub section) → data-link-id[s]
 *   4. /ajax/server?get={linkId} → megaplay embed URL → embed page data-id
 *   5. {origin}/stream/getSourcesNew?id=…&s=… → { enc } → AES-256-CBC decrypt → .file
 */
object Anikoto {

    private const val BASE = "https://anikototv.to"

    /** aes-256 key = utf8("i?LMTAx0Q6,:}50U") padded to 32 bytes with zeros;
     *  iv = utf8("W0;27ToaUpl_P%'c") — identical to the TS constants. */
    private val KEY = "i?LMTAx0Q6,:}50U".encodeToByteArray() + ByteArray(16)
    private val IV = "W0;27ToaUpl_P%'c".encodeToByteArray()

    /* ---------------- private JSON helpers (file-scoped) ---------------- */

    private fun jparse(text: String?): JsonElement? =
        if (text.isNullOrBlank()) null else runCatching { Json.parseToJsonElement(text) }.getOrNull()

    private fun JsonElement?.jobj(key: String): JsonObject? = (this as? JsonObject)?.get(key) as? JsonObject

    private fun JsonElement?.jarr(key: String): JsonArray? = (this as? JsonObject)?.get(key) as? JsonArray

    private fun JsonElement?.jstr(key: String): String? =
        ((this as? JsonObject)?.get(key) as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

    private fun JsonElement?.jlong(key: String): Long? = jstr(key)?.trim()?.toDoubleOrNull()?.toLong()

    /* ---------------- misc private helpers ---------------- */

    private fun apiHeaders(): Map<String, String> = mapOf(
        "User-Agent" to PROVIDER_UA,
        "X-Requested-With" to "XMLHttpRequest",
        "Referer" to "$BASE/",
    )

    private fun decodeEntities(s: String): String = s
        .replace("&#039;", "'")
        .replace("&quot;", "\"")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&amp;", "&")

    /** parseInt(s, 10) || 0 — leading-digit parse (JS semantics). */
    private fun looseParseInt(s: String): Int =
        Regex("""^\s*\d+""").find(s)?.value?.trim()?.toIntOrNull() ?: 0

    /** new URL(href, BASE) for the href shapes this lane produces. */
    private fun absUrl(href: String): String =
        if (href.startsWith("http://") || href.startsWith("https://")) href
        else BASE + if (href.startsWith("/")) href else "/$href"

    /** Byte-level base64 decode (Node Buffer.from(s, "base64") parity —
     *  invalid characters and padding are skipped, not errors). */
    private fun b64ToBytes(s: String): ByteArray {
        val out = ByteArray(s.length * 6 / 8)
        var outIdx = 0
        var buf = 0
        var bits = 0
        for (c in s) {
            val v = when (c) {
                in 'A'..'Z' -> c - 'A'
                in 'a'..'z' -> c - 'a' + 26
                in '0'..'9' -> c - '0' + 52
                '+' -> 62
                '/' -> 63
                else -> continue // padding / whitespace / invalid — ignored
            }
            buf = (buf shl 6) or v
            bits += 6
            if (bits >= 8) {
                bits -= 8
                if (outIdx < out.size) out[outIdx++] = ((buf shr bits) and 0xFF).toByte()
            }
        }
        return out
    }

    /** Decrypt the getSourcesNew payload: base64url → AES-256-CBC(KEY, IV)
     *  → PKCS#7 unpad → JSON → .file. */
    private fun decryptSources(enc: String): String? {
        return try {
            val data = b64ToBytes(enc.replace("-", "+").replace("_", "/"))
            val plain = pkcs7Unpad(Aes.aesCbcDecrypt(KEY, IV, data))
            jparse(plain.decodeToString())?.jstr("file")?.takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            null
        }
    }

    /** /filter?keyword={title} → best-fuzzy match (score >= 0.8). */
    private suspend fun matchShow(titles: List<String>): Pair<String, String>? {
        for (t in titles) {
            if (t.isEmpty()) continue
            try {
                val body = withTimeoutOrNull(15_000) {
                    cfGet("${BASE}/filter?keyword=${urlEncode(t)}", mapOf("User-Agent" to PROVIDER_UA), timeoutMs = 15_000)
                } ?: continue
                if (body.isEmpty()) continue
                val chunks = body.split("<div class=\"item ")
                var bestHref: String? = null
                var bestTitle: String? = null
                var bestScore = 0.0
                for (chunk in chunks.drop(1)) {
                    val m = Regex("""<a class="name d-title" href="([^"]+)"[^>]*>([^<]+)</a>""").find(chunk) ?: continue
                    val title = decodeEntities(m.groupValues[2]).trim()
                    val score = titles.maxOfOrNull { similarity(it, title) } ?: 0.0
                    if (bestHref == null || score > bestScore) {
                        bestHref = m.groupValues[1]
                        bestTitle = title
                        bestScore = score
                    }
                }
                if (bestHref != null && bestScore >= 0.8) return bestHref to bestTitle.orEmpty()
            } catch (_: Exception) {
                /* next title */
            }
        }
        return null
    }

    suspend fun servers(titles: List<String>, ep: Int, dub: Boolean): List<ResolvedServer> = runCatching {
        val cacheKey = "anikoto:${titles.joinToString("|").take(80)}:$ep:${if (dub) "d" else "s"}"
        (cacheGet(cacheKey) as? List<*>)?.filterIsInstance<ResolvedServer>()?.takeIf { it.isNotEmpty() }?.let { return it }

        val servers = mutableListOf<ResolvedServer>()
        val show = matchShow(titles) ?: return servers
        val detail = withTimeoutOrNull(15_000) {
            cfGet(absUrl(show.first), mapOf("User-Agent" to PROVIDER_UA), timeoutMs = 15_000)
        } ?: return servers
        if (detail.isEmpty()) return servers
        val watchId = Regex("id=\"watch-main\"[^>]*?data-id=\"(\\d+)\"").firstGroup(detail) ?: return servers

        val listBody = withTimeoutOrNull(15_000) {
            cfJsonGet("$BASE/ajax/episode/list/$watchId", apiHeaders(), timeoutMs = 15_000)
        }
        val listHtml = jparse(listBody)?.jstr("result") ?: ""
        val anchor = Regex("""<a [^>]*data-num="([^"]*)"[^>]*>""").findAll(listHtml)
            .map { it.value to looseParseInt(it.groupValues[1]) }
            .firstOrNull { it.second == ep } ?: return servers
        val serverIds = Regex("data-ids=\"([^\"]*)\"").firstGroup(anchor.first) ?: ""
        if (serverIds.isEmpty()) return servers

        val serverListBody = withTimeoutOrNull(15_000) {
            cfJsonGet("$BASE/ajax/server/list?servers=${urlEncode(serverIds)}", apiHeaders(), timeoutMs = 15_000)
        }
        val serverListHtml = jparse(serverListBody)?.jstr("result") ?: ""
        val section = Regex("""data-type="${if (dub) "dub" else "sub"}">([\s\S]*?)</ul>""").firstGroup(serverListHtml)
            ?: return servers
        val links = Regex("""data-link-id="([^"]+)"[^>]*>([^<]+)<""").findAll(section).take(4).toList()

        for (link in links) {
            try {
                val linkId = link.groupValues[1]
                val name = decodeEntities(link.groupValues[2]).trim().ifEmpty { "Anikoto" }
                val infoBody = withTimeoutOrNull(15_000) {
                    cfJsonGet("$BASE/ajax/server?get=${urlEncode(linkId)}", apiHeaders(), timeoutMs = 15_000)
                }
                val embedUrl = jparse(infoBody)?.jobj("result")?.jstr("url") ?: ""
                if (!embedUrl.contains("megaplay")) continue

                val embedPage = withTimeoutOrNull(15_000) {
                    cfGet(embedUrl, mapOf("User-Agent" to PROVIDER_UA, "Referer" to "$BASE/"), timeoutMs = 15_000)
                } ?: continue
                if (embedPage.isEmpty()) continue
                val dataId = Regex("data-id=\"(\\d+)\"").firstGroup(embedPage) ?: continue
                val u = ParsedUrl.parse(embedUrl) ?: continue
                val origin = "${u.scheme}://${u.host}"
                val sParam = urlDecode(u.param("s") ?: "")

                val sourcesBody = withTimeoutOrNull(15_000) {
                    cfJsonGet(
                        "$origin/stream/getSourcesNew?id=$dataId${if (sParam.isNotEmpty()) "&s=$sParam" else ""}",
                        mapOf(
                            "User-Agent" to PROVIDER_UA,
                            "X-Requested-With" to "XMLHttpRequest",
                            "Referer" to embedUrl,
                        ),
                        timeoutMs = 15_000,
                    )
                }
                val sources = jparse(sourcesBody) ?: continue
                val enc = sources.jstr("enc") ?: continue
                val streamUrl = decryptSources(enc) ?: continue

                val subtitles = (sources.jarr("tracks") ?: emptyList()).mapNotNull { tr ->
                    if (tr.jstr("kind") != "captions") return@mapNotNull null
                    val file = tr.jstr("file")?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                    SubTrack(tr.jstr("label")?.takeIf { it.isNotEmpty() } ?: "Subtitle", file)
                }
                val intro = sources.jobj("intro")?.let { o ->
                    val end = o.jlong("end")
                    if (end != null && end != 0L) SkipWindow(o.jlong("start") ?: 0L, end) else null
                }
                val outro = sources.jobj("outro")?.let { o ->
                    val end = o.jlong("end")
                    if (end != null && end != 0L) SkipWindow(o.jlong("start") ?: 0L, end) else null
                }

                servers.add(
                    ResolvedServer(
                        id = "anikoto:$linkId:$ep",
                        label = "$name ${if (dub) "Dub" else "Sub"}",
                        group = "Anikoto",
                        quality = "auto",
                        url = streamUrl,
                        type = "hls",
                        headers = mapOf("User-Agent" to PROVIDER_UA, "Referer" to "$origin/"),
                        subtitles = subtitles,
                        intro = intro,
                        outro = outro,
                    )
                )
            } catch (_: Exception) {
                /* next server */
            }
        }
        if (servers.isNotEmpty()) cacheSet(cacheKey, servers, 300_000L)
        return servers
    }.getOrDefault(emptyList())
}
