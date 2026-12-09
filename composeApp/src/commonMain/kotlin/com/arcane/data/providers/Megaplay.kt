package com.arcane.data.providers

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

/**
 * MegaPlay lane (megaplay.buzz/stream/ani) — permanent port of the dango
 * MegaPlay provider (registry v76, megaplay-1.0.5.mjs), anime-only.
 *
 *   1. https://megaplay.buzz/stream/ani/{anilistId}/{ep}/{sub|dub}  → page
 *      (the route accepts the AniList id DIRECTLY — no search round-trip)
 *   2. data-id → /stream/getSourcesNew?id=… → { enc } (AES-256-CBC) or a
 *      direct file; the AES key/iv pair is brute-forced against the strings
 *      of megaplay's own newclient.min.js (exactly what dango does)
 *   3. nexabloom CDN master URLs are HMAC-signed with the provider's token
 *      key so playback never 403s, and subtitle files ride the CDN mirror.
 *
 * Sub (Japanese audio + English soft subs) and Dub (English audio) both
 * resolve — the mode is the last path segment, so both audio languages come
 * back for every episode the site carries.
 */
object Megaplay {

    private const val BASE = "https://megaplay.buzz"
    private const val CDN_TOKEN_KEY = "MpCdnT0k3n!9f2K#xQ7vL5mR8wN1pY4s"
    private const val CDN_MIRROR = "https://fetch.nexabloom.top"

    private const val MEGA_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    private const val B64_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    /* ---------------- entry point ---------------- */

    suspend fun servers(m: MediaLite, ep: Int): List<ResolvedServer> {
        val anilistId = m.id
        val malId = m.idMal
        return runCatching {
            val cacheKey = "megaplay:$anilistId:$ep"
            (cacheGet(cacheKey) as? List<*>)?.filterIsInstance<ResolvedServer>()
                ?.takeIf { it.isNotEmpty() }?.let { return it }
            // the ani route (AniList-keyed) misses many titles — the mal route
            // is the fallback (verified: JJK resolves only through mal/40748)
            val attempts = mutableListOf<suspend () -> List<ResolvedServer>>()
            for (mode in listOf("sub", "dub")) {
                attempts.add { tryFetchStream(anilistId.toString(), "ani", ep, mode) }
            }
            if (malId != null && malId > 0) {
                for (mode in listOf("sub", "dub")) {
                    attempts.add { tryFetchStream(malId.toString(), "mal", ep, mode) }
                }
            }
            // Promise.all(attempts.map(fn => fn().catch(() => [])))
            val settled = coroutineScope {
                attempts.map { fn ->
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

    /* ---------------- page → sources chain ---------------- */

    private suspend fun tryFetchStream(routeId: String, route: String, ep: Int, mode: String): List<ResolvedServer> {
        val pageUrl = "$BASE/stream/$route/$routeId/$ep/$mode"
        val page = withTimeoutOrNull(15_000) {
            cfGet(
                pageUrl,
                chromeHeaders(mapOf("User-Agent" to MEGA_UA, "Referer" to "$BASE/"), referer = "$BASE/"),
                20_000,
            )
        } ?: return emptyList()
        if (page.isEmpty()) return emptyList()
        val idMatch = Regex("data-id=\"([0-9]+)\"").firstGroup(page)
            ?: Regex("<title>File ([0-9]+)", RegexOption.IGNORE_CASE).firstGroup(page)
            ?: return emptyList()
        val resolved = fetchSources(idMatch, pageUrl) ?: return emptyList()
        val file = resolved.file
        val data = resolved.data
        val subtitles = ((data["tracks"] as? JsonArray) ?: JsonArray(emptyList()))
            .mapNotNull { it as? JsonObject }
            .mapNotNull { t ->
                val f = (t["file"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
                val kind = ((t["kind"] as? JsonPrimitive)?.contentOrNull ?: "").lowercase()
                if (kind.isNotEmpty() && !kind.contains("caption") && !kind.contains("sub")) return@mapNotNull null
                val label = (t["label"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() } ?: "English"
                SubTrack(label, subtitleMirror(f) ?: f)
            }
        return listOf(
            ResolvedServer(
                id = "megaplay:$routeId:$ep:$mode",
                label = "MegaPlay ${if (mode == "dub") "Dub" else "Sub"}",
                group = "MegaPlay",
                quality = "auto",
                url = signMaster(file, 3600),
                type = if (file.contains(".m3u8")) "hls" else "mp4",
                audio = if (mode == "dub") "dub" else "sub",
                headers = mapOf("User-Agent" to MEGA_UA, "Referer" to "$BASE/"),
                subtitles = subtitles,
                intro = skipWindowOf(data["intro"] as? JsonObject),
                outro = skipWindowOf(data["outro"] as? JsonObject),
            ),
        )
    }

    private data class MegaResolved(val file: String, val data: JsonObject)

    private suspend fun fetchSources(fileId: String, pageUrl: String): MegaResolved? {
        val origin = ParsedUrl.parse(pageUrl)?.let { "${it.scheme}://${it.host}" } ?: return null
        val headers = chromeHeaders(
            mapOf(
                "User-Agent" to MEGA_UA,
                "X-Requested-With" to "XMLHttpRequest",
                "Accept" to "application/json, text/plain, */*",
                "Referer" to pageUrl,
            ),
            referer = "$BASE/",
        )
        val body = withTimeoutOrNull(15_000) {
            cfJsonGet("$origin/stream/getSourcesNew?id=${urlEncode(fileId)}", headers, 15_000)
        } ?: return null
        if (body.isEmpty()) return null
        val data = runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return null
        val direct = megaFileOf(data, withFileFallback = false)
        if (direct != null) return MegaResolved(direct, data)
        val enc = (data["enc"] as? JsonPrimitive)?.contentOrNull
        if (enc != null) {
            // megaplay's client script carries the current key/iv — grab it once
            var script: String? = null
            val page = withTimeoutOrNull(15_000) {
                cfGet(
                    pageUrl,
                    chromeHeaders(mapOf("User-Agent" to MEGA_UA, "Referer" to "$BASE/"), referer = "$BASE/"),
                    15_000,
                )
            }
            if (!page.isNullOrEmpty()) {
                val src = Regex("<script[^>]+src=\"([^\"]*newclient[^\"]*)\"").firstGroup(page)
                    ?: Regex("<script[^>]+src=\"([^\"]*client[^\"]*)\"").firstGroup(page)
                if (src != null) {
                    val scriptUrl = resolveUrl(src, pageUrl)
                    if (scriptUrl != null) {
                        val sc = withTimeoutOrNull(15_000) {
                            cfGet(scriptUrl, chromeHeaders(mapOf("User-Agent" to MEGA_UA), referer = pageUrl), 15_000)
                        }
                        script = sc?.takeIf { it.isNotEmpty() }
                    }
                }
            }
            val file = decryptSources(enc, script)
            if (file != null) return MegaResolved(file, data)
        }
        return null
    }

    /* ---------------- payload decryption ---------------- */

    /** file = sources[0].file / sources.file (array or object shape), optional j.file fallback. */
    private fun megaFileOf(j: JsonObject, withFileFallback: Boolean): String? {
        val fromSources = when (val sources = j["sources"]) {
            is JsonArray -> (sources.firstOrNull() as? JsonObject)
                ?.let { (it["file"] as? JsonPrimitive)?.contentOrNull }
            is JsonObject -> (sources["file"] as? JsonPrimitive)?.contentOrNull
            else -> null
        }?.takeIf { it.isNotEmpty() }
        if (fromSources != null) return fromSources
        if (!withFileFallback) return null
        return (j["file"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }
    }

    private fun tryDecrypt(enc: String, keyStr: String, ivStr: String): String? {
        val key = keyStr.encodeToByteArray()
        val iv = ivStr.encodeToByteArray()
        if (key.size < 16 || key.size > 32 || iv.size != 16) return null
        return runCatching {
            val data = b64DecodeBytes(enc.replace("-", "+").replace("_", "/"))
            // dango: Buffer.concat([key, Buffer.alloc(32 - key.length)]).subarray(0, 32)
            val padded = (key + ByteArray(32 - key.size)).copyOf(32)
            val plain = pkcs7Unpad(Aes.aesCbcDecrypt(padded, iv, data)).decodeToString()
            val j = Json.parseToJsonElement(plain) as? JsonObject
            if (j == null) null else megaFileOf(j, withFileFallback = true)
        }.getOrNull()
    }

    private fun decryptSources(enc: String, clientScript: String?): String? {
        // known pair first (anikoto lane's values — megaplay reuses them)
        tryDecrypt(enc, "i?LMTAx0Q6,:}50U", "W0;27ToaUpl_P%'c")?.let { return it }
        if (clientScript == null) return null
        // bounded brute force — the client script can carry thousands of strings;
        // capping keeps the lane CPU-cheap (the correct pair is always near the
        // top of the literal pool in practice)
        val values = scriptStrings(clientScript)
            .filter { s -> s.encodeToByteArray().size in 1..32 }
            .take(160)
        val ivs = values.filter { it.encodeToByteArray().size == 16 }.take(24)
        for (k in values) {
            for (iv in ivs) {
                tryDecrypt(enc, k, iv)?.let { return it }
            }
        }
        return null
    }

    /** Every string literal in a minified script (dango's getScriptStrings, trimmed). */
    private fun scriptStrings(script: String): List<String> {
        val re = Regex("\"((?:[^\"\\\\]|\\\\.)*)\"|'((?:[^'\\\\]|\\\\.)*)'")
        val out = mutableListOf<String>()
        for (m in re.findAll(script)) {
            val raw = m.groups[1]?.value ?: m.groups[2]?.value ?: ""
            val s = Regex("\\\\(.)").replace(raw, "\$1")
            if (s.isNotEmpty()) out.add(s)
        }
        return out
    }

    /* ---------------- CDN master URL signing (HMAC-SHA256, base64url) ---------------- */

    private fun signMaster(masterUrl: String, ttlSeconds: Long = 120): String {
        val m = Regex("/([a-f0-9]{32})/([a-f0-9]{32})/", RegexOption.IGNORE_CASE).find(masterUrl)
            ?: return masterUrl
        val pathSeg = "${m.groupValues[1].lowercase()}/${m.groupValues[2].lowercase()}"
        val expires = nowMs() / 1000 + ttlSeconds
        val message = "$expires|$pathSeg"
        val msgBytes = message.encodeToByteArray()
        val sig = b64Url(hmacSha256(CDN_TOKEN_KEY.encodeToByteArray(), msgBytes))
        val token = "${b64Url(msgBytes)}.$sig"
        return runCatching {
            val sep = if (masterUrl.contains('?')) "&" else "?"
            "$masterUrl${sep}token=${urlEncode(token)}"
        }.getOrDefault(masterUrl)
    }

    /* ---------------- pure-Kotlin SHA-256 + HMAC (crypto.createHmac parity) ---------------- */

    private fun rotr(x: Int, n: Int): Int = (x ushr n) or (x shl (32 - n))

        private val SHA_H0: IntArray = intArrayOf(
        0x6a09e667.toInt(), 0xbb67ae85.toInt(), 0x3c6ef372.toInt(), 0xa54ff53a.toInt(),
        0x510e527f.toInt(), 0x9b05688c.toInt(), 0x1f83d9ab.toInt(), 0x5be0cd19.toInt(),
    )

        private val SHA_K: IntArray = intArrayOf(
        0x428a2f98, 0x71374491, 0xb5c0fbcf.toInt(), 0xe9b5dba5.toInt(), 0x3956c25b, 0x59f111f1, 0x923f82a4.toInt(), 0xab1c5ed5.toInt(),
        0xd807aa98.toInt(), 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe.toInt(), 0x9bdc06a7.toInt(), 0xc19bf174.toInt(),
        0xe49b69c1.toInt(), 0xefbe4786.toInt(), 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
        0x983e5152.toInt(), 0xa831c66d.toInt(), 0xb00327c8.toInt(), 0xbf597fc7.toInt(), 0xc6e00bf3.toInt(), 0xd5a79147.toInt(), 0x06ca6351, 0x14292967,
        0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e.toInt(), 0x92722c85.toInt(),
        0xa2bfe8a1.toInt(), 0xa81a664b.toInt(), 0xc24b8b70.toInt(), 0xc76c51a3.toInt(), 0xd192e819.toInt(), 0xd6990624.toInt(), 0xf40e3585.toInt(), 0x106aa070,
        0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
        0x748f82ee, 0x78a5636f, 0x84c87814.toInt(), 0x8cc70208.toInt(), 0x90befffa.toInt(), 0xa4506ceb.toInt(), 0xbef9a3f7.toInt(), 0xc67178f2.toInt(),
    )

    private fun sha256(message: ByteArray): ByteArray {
        val h = SHA_H0.copyOf()
        val k = SHA_K
        val bitLen = message.size.toLong() * 8
        val paddedLen = ((message.size + 8) / 64 + 1) * 64
        val padded = ByteArray(paddedLen)
        message.copyInto(padded)
        padded[message.size] = 0x80.toByte()
        for (i in 0 until 8) {
            padded[paddedLen - 1 - i] = ((bitLen ushr (8 * i)) and 0xFF).toByte()
        }
        val w = IntArray(64)
        var block = 0
        while (block < paddedLen) {
            for (t in 0 until 16) {
                val i = block + t * 4
                w[t] = ((padded[i].toInt() and 0xFF) shl 24) or
                    ((padded[i + 1].toInt() and 0xFF) shl 16) or
                    ((padded[i + 2].toInt() and 0xFF) shl 8) or
                    (padded[i + 3].toInt() and 0xFF)
            }
            for (t in 16 until 64) {
                val s0 = rotr(w[t - 15], 7) xor rotr(w[t - 15], 18) xor (w[t - 15] ushr 3)
                val s1 = rotr(w[t - 2], 17) xor rotr(w[t - 2], 19) xor (w[t - 2] ushr 10)
                w[t] = w[t - 16] + s0 + w[t - 7] + s1
            }
            var a = h[0]
            var b = h[1]
            var c = h[2]
            var d = h[3]
            var e = h[4]
            var f = h[5]
            var g = h[6]
            var hh = h[7]
            for (t in 0 until 64) {
                val s1 = rotr(e, 6) xor rotr(e, 11) xor rotr(e, 25)
                val ch = (e and f) xor (e.inv() and g)
                val temp1 = hh + s1 + ch + k[t] + w[t]
                val s0 = rotr(a, 2) xor rotr(a, 13) xor rotr(a, 22)
                val maj = (a and b) xor (a and c) xor (b and c)
                val temp2 = s0 + maj
                hh = g
                g = f
                f = e
                e = d + temp1
                d = c
                c = b
                b = a
                a = temp1 + temp2
            }
            h[0] += a
            h[1] += b
            h[2] += c
            h[3] += d
            h[4] += e
            h[5] += f
            h[6] += g
            h[7] += hh
            block += 64
        }
        val out = ByteArray(32)
        for (i in 0 until 8) {
            out[i * 4] = (h[i] ushr 24).toByte()
            out[i * 4 + 1] = ((h[i] ushr 16) and 0xFF).toByte()
            out[i * 4 + 2] = ((h[i] ushr 8) and 0xFF).toByte()
            out[i * 4 + 3] = (h[i] and 0xFF).toByte()
        }
        return out
    }

    private fun hmacSha256(key: ByteArray, msg: ByteArray): ByteArray {
        val block = 64
        val k = if (key.size > block) sha256(key) else key
        val padded = k + ByteArray(block - k.size)
        val ipad = ByteArray(block) { (padded[it].toInt() xor 0x36).toByte() }
        val opad = ByteArray(block) { (padded[it].toInt() xor 0x5c).toByte() }
        return sha256(opad + sha256(ipad + msg))
    }

    /* ---------------- byte-level base64 (node Buffer parity) ---------------- */

    private fun b64Encode(bytes: ByteArray): String {
        val out = StringBuilder()
        var i = 0
        while (i + 3 <= bytes.size) {
            val triple = ((bytes[i].toInt() and 0xFF) shl 16) or
                ((bytes[i + 1].toInt() and 0xFF) shl 8) or
                (bytes[i + 2].toInt() and 0xFF)
            out.append(B64_ALPHABET[(triple shr 18) and 0x3F])
            out.append(B64_ALPHABET[(triple shr 12) and 0x3F])
            out.append(B64_ALPHABET[(triple shr 6) and 0x3F])
            out.append(B64_ALPHABET[triple and 0x3F])
            i += 3
        }
        val rem = bytes.size - i
        if (rem == 1) {
            val b = bytes[i].toInt() and 0xFF
            out.append(B64_ALPHABET[(b shr 2) and 0x3F])
            out.append(B64_ALPHABET[(b shl 4) and 0x3F])
            out.append("==")
        } else if (rem == 2) {
            val d = ((bytes[i].toInt() and 0xFF) shl 8) or (bytes[i + 1].toInt() and 0xFF)
            out.append(B64_ALPHABET[(d shr 10) and 0x3F])
            out.append(B64_ALPHABET[(d shr 4) and 0x3F])
            out.append(B64_ALPHABET[(d shl 2) and 0x3F])
            out.append("=")
        }
        return out.toString()
    }

    /** node's base64url: standard alphabet with -/_ swapped, no padding. */
    private fun b64Url(bytes: ByteArray): String =
        b64Encode(bytes).replace('+', '-').replace('/', '_').trimEnd('=')

    /** Lenient base64 → bytes: invalid chars dropped, url-safe alphabet accepted. */
    private fun b64DecodeBytes(s: String): ByteArray {
        val src = StringBuilder(s.length)
        for (c in s) {
            val mapped = when {
                c in 'A'..'Z' -> c
                c in 'a'..'z' -> c
                c in '0'..'9' -> c
                c == '+' || c == '/' -> c
                c == '-' -> '+'
                c == '_' -> '/'
                else -> null
            }
            if (mapped != null) src.append(mapped)
        }
        val out = ByteArray(src.length * 6 / 8)
        var buf = 0
        var bits = 0
        var o = 0
        for (c in src) {
            val v = when {
                c in 'A'..'Z' -> c - 'A'
                c in 'a'..'z' -> c - 'a' + 26
                c in '0'..'9' -> c - '0' + 52
                c == '+' -> 62
                else -> 63
            }
            buf = (buf shl 6) or v
            bits += 6
            if (bits >= 8) {
                bits -= 8
                if (o < out.size) out[o] = ((buf shr bits) and 0xFF).toByte()
                o++
            }
        }
        return out
    }

    /* ---------------- URL / skip-window helpers ---------------- */

    /** Subtitle files ride the CDN mirror (same path/query/hash as the origin URL). */
    private fun subtitleMirror(raw: String): String? {
        val u = ParsedUrl.parse(raw) ?: return null
        val hash = raw.substringAfter('#', "")
        return "$CDN_MIRROR${u.path}${if (u.query.isNotEmpty()) "?${u.query}" else ""}$hash"
    }

    private fun skipWindowOf(o: JsonObject?): SkipWindow? {
        val start = (o?.get("start") as? JsonPrimitive)?.doubleOrNull ?: return null
        if (start == 0.0) return null
        val end = (o?.get("end") as? JsonPrimitive)?.doubleOrNull ?: 0.0
        return SkipWindow(start.toLong(), end.toLong())
    }

    /** new URL(ref, base) for the shapes megaplay's script tags use. */
    private fun resolveUrl(ref: String, base: String): String? {
        if (ref.startsWith("http://") || ref.startsWith("https://")) return ref
        val b = ParsedUrl.parse(base) ?: return null
        return when {
            ref.startsWith("//") -> "${b.scheme}:$ref"
            ref.startsWith("/") -> "${b.scheme}://${b.host}$ref"
            else -> {
                val dir = b.path.substringBeforeLast('/')
                "${b.scheme}://${b.host}${if (dir.isEmpty()) "" else dir}/$ref"
            }
        }
    }
}
