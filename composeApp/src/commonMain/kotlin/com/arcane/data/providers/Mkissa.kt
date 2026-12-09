package com.arcane.data.providers

import com.arcane.core.net.Http
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * MKissa lane (mkissa.to / anime.nexus) — native port of lib/server/mkissa.ts
 * (dango provider mkissa-1.0.3.mjs), anime-only, sub + dub.
 *
 * The API (api.mkissa.net/graphql) signs every request with the public client
 * build protocol (buildId 192, HMAC-keyed AES-256-GCM envelopes) and answers
 * inside an encrypted envelope. The TS provider ships its own dependency-free
 * pure-JS SHA-256/HMAC/AES-GCM — ported here as pure Kotlin on top of the
 * shared Aes block-cipher module (no javax.crypto, no node:crypto).
 *
 * Source servers resolve through filelotion.fyi (the "Default" HLS CDN) or
 * direct m3u8/mp4 URLs. The `ok` server is an iframe — skipped.
 */
object Mkissa {

    private const val SITE = "https://mkissa.to"
    private const val API = "https://api.mkissa.net"
    private const val BUILD = "192"
    private val MASK = intArrayOf(
        67, 73, 142, 125, 102, 65, 181, 202, 172, 251, 96, 70, 50, 170, 192, 3, 138, 159, 207, 240,
        69, 43, 203, 15, 129, 181, 152, 164, 37, 191, 8, 168,
    )

    private const val SF =
        "query(\$search:SearchInput,\$limit:Int,\$page:Int,\$translationType:VaildTranslationTypeEnumType)" +
            "{shows(search:\$search,limit:\$limit,page:\$page,translationType:\$translationType)" +
            "{pageInfo{total} edges{_id name englishName aniListId availableEpisodes}}}"

    private const val EQ =
        "query(\$showId:String!,\$translationType:VaildTranslationTypeEnumType!,\$episodeString:String!)" +
            "{episode(showId:\$showId,translationType:\$translationType,episodeString:\$episodeString)" +
            "{episodeString sourceUrls show{_id name countryOfOrigin}}}"

    /* ---------------- JSON helpers (file-scoped, same shape as other lanes) ---------------- */

    private fun jparse(text: String?): JsonElement? =
        if (text.isNullOrBlank()) null else runCatching { Json.parseToJsonElement(text) }.getOrNull()

    private fun JsonElement?.jobj(key: String): JsonObject? = (this as? JsonObject)?.get(key) as? JsonObject

    private fun JsonElement?.jarr(key: String): JsonArray? = (this as? JsonObject)?.get(key) as? JsonArray

    private fun JsonElement?.jstr(key: String): String? =
        ((this as? JsonObject)?.get(key) as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

    private fun JsonElement?.jbool(key: String): Boolean? =
        ((this as? JsonObject)?.get(key) as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
            ?.let { if (it == "true") true else if (it == "false") false else null }

    /* ---------------- base64 (byte-level, like Buffer) ---------------- */

    private const val B64_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    private fun b64FromBytes(src: ByteArray): String {
        val out = StringBuilder()
        var i = 0
        while (i + 3 <= src.size) {
            val t = ((src[i].toInt() and 0xFF) shl 16) or ((src[i + 1].toInt() and 0xFF) shl 8) or
                (src[i + 2].toInt() and 0xFF)
            out.append(B64_ALPHABET[(t shr 18) and 0x3F])
            out.append(B64_ALPHABET[(t shr 12) and 0x3F])
            out.append(B64_ALPHABET[(t shr 6) and 0x3F])
            out.append(B64_ALPHABET[t and 0x3F])
            i += 3
        }
        val rem = src.size - i
        if (rem == 1) {
            val t = (src[i].toInt() and 0xFF) shl 16
            out.append(B64_ALPHABET[(t shr 18) and 0x3F])
            out.append(B64_ALPHABET[(t shr 12) and 0x3F])
            out.append("==")
        } else if (rem == 2) {
            val t = ((src[i].toInt() and 0xFF) shl 16) or ((src[i + 1].toInt() and 0xFF) shl 8)
            out.append(B64_ALPHABET[(t shr 18) and 0x3F])
            out.append(B64_ALPHABET[(t shr 12) and 0x3F])
            out.append(B64_ALPHABET[(t shr 6) and 0x3F])
            out.append('=')
        }
        return out.toString()
    }

    /** Byte-level base64 decode (invalid characters and padding are skipped). */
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
                else -> continue
            }
            buf = (buf shl 6) or v
            bits += 6
            if (bits >= 8) {
                bits -= 8
                if (outIdx < out.size) out[outIdx++] = ((buf shr bits) and 0xFF).toByte()
            }
        }
        return out.copyOf(outIdx) // trim so padded inputs yield exact byte counts (Buffer parity)
    }

    /** K.unbase64 — strict (shape check + length % 4 == 0), throws like the TS. */
    private fun unbase64Strict(value: String): ByteArray {
        if (!Regex("^[A-Za-z0-9+/]*={0,2}\$").matches(value) || value.length % 4 != 0) {
            throw IllegalStateException("Invalid Base64")
        }
        return b64ToBytes(value)
    }

    private fun hex(b: ByteArray): String {
        val digits = "0123456789abcdef"
        val out = StringBuilder(b.size * 2)
        for (x in b) {
            val v = x.toInt() and 0xFF
            out.append(digits[v ushr 4]).append(digits[v and 0xF])
        }
        return out.toString()
    }

    /* ---------------- pure-Kotlin SHA-256 / HMAC-SHA256 ---------------- */

    private val SHA_K = intArrayOf(
        0x428a2f98, 0x71374491, 0xb5c0fbcf.toInt(), 0xe9b5dba5.toInt(), 0x3956c25b, 0x59f111f1, 0x923f82a4.toInt(), 0xab1c5ed5.toInt(),
        0xd807aa98.toInt(), 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe.toInt(), 0x9bdc06a7.toInt(), 0xc19bf174.toInt(),
        0xe49b69c1.toInt(), 0xefbe4786.toInt(), 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
        0x983e5152.toInt(), 0xa831c66d.toInt(), 0xb00327c8.toInt(), 0xbf597fc7.toInt(), 0xc6e00bf3.toInt(), 0xd5a79147.toInt(), 0x06ca6351, 0x14292967,
        0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e.toInt(), 0x92722c85.toInt(),
        0xa2bfe8a1.toInt(), 0xa81a664b.toInt(), 0xc24b8b70.toInt(), 0xc76c51a3.toInt(), 0xd192e819.toInt(), 0xd6990624.toInt(), 0xf40e3585.toInt(), 0x106aa070,
        0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
        0x748f82ee, 0x78a5636f, 0x84c87814.toInt(), 0x8cc70208.toInt(), 0x90befffa.toInt(), 0xa4506ceb.toInt(), 0xbef9a3f7.toInt(), 0xc67178f2.toInt()
    )

    private fun rotr(x: Int, n: Int): Int = (x ushr n) or (x shl (32 - n))

    private fun sha256(data: ByteArray): ByteArray {
        var h0: Int = 0x6a09e667.toInt(); var h1: Int = 0xbb67ae85.toInt(); var h2: Int = 0x3c6ef372.toInt(); var h3: Int = 0xa54ff53a.toInt()
        var h4: Int = 0x510e527f.toInt(); var h5: Int = 0x9b05688c.toInt(); var h6: Int = 0x1f83d9ab.toInt(); var h7: Int = 0x5be0cd19.toInt()
        val bitLen = data.size.toLong() * 8
        val total = ((data.size + 9 + 63) / 64) * 64
        val buf = ByteArray(total)
        data.copyInto(buf)
        buf[data.size] = 0x80.toByte()
        for (i in 0 until 8) buf[total - 1 - i] = ((bitLen ushr (8 * i)) and 0xFF).toByte()
        val w = IntArray(64)
        var block = 0
        while (block < total) {
            for (i in 0 until 16) {
                val o = block + i * 4
                w[i] = ((buf[o].toInt() and 0xFF) shl 24) or ((buf[o + 1].toInt() and 0xFF) shl 16) or
                    ((buf[o + 2].toInt() and 0xFF) shl 8) or (buf[o + 3].toInt() and 0xFF)
            }
            for (i in 16 until 64) {
                val s0 = rotr(w[i - 15], 7) xor rotr(w[i - 15], 18) xor (w[i - 15] ushr 3)
                val s1 = rotr(w[i - 2], 17) xor rotr(w[i - 2], 19) xor (w[i - 2] ushr 10)
                w[i] = w[i - 16] + s0 + w[i - 7] + s1
            }
            var a = h0; var b = h1; var c = h2; var d = h3
            var e = h4; var f = h5; var g = h6; var h = h7
            for (i in 0 until 64) {
                val s1 = rotr(e, 6) xor rotr(e, 11) xor rotr(e, 25)
                val ch = (e and f) xor (e.inv() and g)
                val t1 = h + s1 + ch + SHA_K[i] + w[i]
                val s0 = rotr(a, 2) xor rotr(a, 13) xor rotr(a, 22)
                val maj = (a and b) xor (a and c) xor (b and c)
                val t2 = s0 + maj
                h = g; g = f; f = e; e = d + t1
                d = c; c = b; b = a; a = t1 + t2
            }
            h0 += a; h1 += b; h2 += c; h3 += d
            h4 += e; h5 += f; h6 += g; h7 += h
            block += 64
        }
        val hs = intArrayOf(h0, h1, h2, h3, h4, h5, h6, h7)
        val out = ByteArray(32)
        for (i in 0 until 8) {
            out[i * 4] = ((hs[i] ushr 24) and 0xFF).toByte()
            out[i * 4 + 1] = ((hs[i] ushr 16) and 0xFF).toByte()
            out[i * 4 + 2] = ((hs[i] ushr 8) and 0xFF).toByte()
            out[i * 4 + 3] = (hs[i] and 0xFF).toByte()
        }
        return out
    }

    private fun hmacSha256(key: ByteArray, message: ByteArray): ByteArray {
        val k = if (key.size > 64) sha256(key) else key
        val block = ByteArray(64)
        k.copyInto(block)
        val inner = ByteArray(64) { (block[it].toInt() xor 0x36).toByte() }
        val outer = ByteArray(64) { (block[it].toInt() xor 0x5C).toByte() }
        return sha256(outer + sha256(inner + message))
    }

    /* ---------------- AES-256-GCM (K.gcm port, on the shared Aes module) ---------------- */

    /** GF(2^128) GHASH — identical to the provider's K.ghash. */
    private fun ghash(data: ByteArray, h: ByteArray): ByteArray {
        var blocks = data
        val pad = (16 - (blocks.size % 16)) % 16
        if (pad > 0) blocks = blocks + ByteArray(pad)
        val lenBlock = ByteArray(16)
        val bits = data.size.toLong() * 8
        for (i in 0 until 8) lenBlock[15 - i] = ((bits ushr (8 * i)) and 0xFF).toByte()
        blocks = blocks + lenBlock
        val y = ByteArray(16)
        var off = 0
        while (off < blocks.size) {
            val x = ByteArray(16) { (y[it].toInt() xor blocks[off + it].toInt()).toByte() }
            val z = ByteArray(16)
            val v = h.copyOf()
            for (bit in 0 until 128) {
                if (((x[bit shr 3].toInt() and 0xFF) shr (7 - (bit and 7))) and 1 == 1) {
                    for (i in 0 until 16) z[i] = (z[i].toInt() xor v[i].toInt()).toByte()
                }
                val low = v[15].toInt() and 1
                for (i in 15 downTo 0) {
                    val shifted = ((v[i].toInt() and 0xFF) ushr 1) or
                        (if (i > 0) ((v[i - 1].toInt() and 1) shl 7) else 0)
                    v[i] = shifted.toByte()
                }
                if (low == 1) v[0] = (v[0].toInt() xor 0xE1).toByte()
            }
            for (i in 0 until 16) y[i] = z[i]
            off += 16
        }
        return y
    }

    /** K.gcm port — AES-256-GCM over 12-byte nonces; verifies the tag when decrypting. */
    private fun mkGcm(key: ByteArray, nonce: ByteArray, input: ByteArray, decrypt: Boolean): ByteArray {
        if (nonce.size != 12 || (decrypt && input.size < 16)) throw IllegalStateException("Invalid GCM envelope")
        val aes = Aes.keyExpansion(key)
        val h = aes.encryptBlock(ByteArray(16))
        val j0 = nonce + byteArrayOf(0, 0, 0, 1)
        val body = if (decrypt) input.copyOfRange(0, input.size - 16) else input
        val out = ByteArray(body.size)
        val counter = j0.copyOf()
        var off = 0
        while (off < body.size) {
            for (i in 15 downTo 12) {
                counter[i] = ((counter[i].toInt() + 1) and 0xFF).toByte()
                if (counter[i].toInt() != 0) break
            }
            val stream = aes.encryptBlock(counter)
            val n = minOf(16, body.size - off)
            for (i in 0 until n) out[off + i] = (body[off + i].toInt() xor stream[i].toInt()).toByte()
            off += 16
        }
        val hash = ghash(if (decrypt) body else out, h)
        val ej0 = aes.encryptBlock(j0)
        val tag = ByteArray(16) { (ej0[it].toInt() xor hash[it].toInt()).toByte() }
        if (decrypt) {
            for (i in 0 until 16) {
                if (tag[i] != input[input.size - 16 + i]) {
                    throw IllegalStateException("MKissa response authentication failed")
                }
            }
            return out
        }
        return out + tag
    }

    /* ---------------- client (plain fetch — the signed API rejects impersonation) ---------------- */

    private var cachedEpoch = -1
    private var cachedKey: ByteArray? = null

    private suspend fun request(
        path: String,
        method: String = "GET",
        headers: Map<String, String> = emptyMap(),
        body: String? = null,
    ): Pair<Int, String> {
        // EXACTLY the provider's header set
        val h = linkedMapOf("User-Agent" to "Mozilla/5.0", "Referer" to "$SITE/", "Origin" to SITE)
        h.putAll(headers)
        return withTimeoutOrNull(15_000) {
            runCatching {
                val resp = if (method == "POST") {
                    Http.client.post(path) {
                        h.forEach { (k, v) -> header(k, v) }
                        if (body != null) setBody(body)
                        timeout { requestTimeoutMillis = 15_000 }
                    }
                } else {
                    Http.client.get(path) {
                        h.forEach { (k, v) -> header(k, v) }
                        timeout { requestTimeoutMillis = 15_000 }
                    }
                }
                resp.status.value to runCatching { resp.bodyAsText() }.getOrDefault("")
            }.getOrDefault(0 to "")
        } ?: (0 to "")
    }

    private fun maskBytes(): ByteArray = ByteArray(MASK.size) { MASK[it].toByte() }

    private suspend fun bootstrap(): Pair<Int, ByteArray> {
        cachedKey?.let { if (cachedEpoch >= 0) return cachedEpoch to it }
        val period = 315_360_000_000L
        val now = nowMs()
        val current = now / period
        val epochs = if (now - current * period < 86_400_000L) {
            listOf(current - 1, current)
        } else {
            listOf(current, current - 1)
        }
        for (epoch in epochs) {
            try {
                val intermediate = hmacSha256(maskBytes(), "nJ8T1biU:$BUILD".encodeToByteArray())
                val signature = hex(hmacSha256(intermediate, "k7:mkissa.to:mkissa:$epoch:$BUILD".encodeToByteArray()))
                val (st, body) = request(
                    "$API/client-crypto/v1/bootstrap?buildId=$BUILD&k=k7",
                    headers = mapOf("x-build-id" to BUILD, "x-aa-boot" to signature),
                )
                if (st != 200) throw IllegalStateException("bootstrap HTTP $st")
                val data = (jparse(body) as? JsonObject) ?: throw IllegalStateException("bootstrap format changed")
                if (data.jstr("k") != "k7") throw IllegalStateException("bootstrap format changed")
                val epochRaw = ((data["epoch"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content)
                    ?.toDoubleOrNull() ?: throw IllegalStateException("bootstrap format changed")
                if (epochRaw != kotlin.math.floor(epochRaw)) throw IllegalStateException("bootstrap format changed")
                val part = unbase64Strict(data.jstr("partB") ?: "")
                if (part.size != 32) throw IllegalStateException("bootstrap format changed")
                val key = ByteArray(32) { ((part[it].toInt() and 0xFF) xor MASK[it]).toByte() }
                cachedEpoch = epochRaw.toInt()
                cachedKey = key
                return cachedEpoch to key
            } catch (_: Exception) {
                /* next epoch */
            }
        }
        throw IllegalStateException("MKissa protocol unavailable")
    }

    private suspend fun graphql(query: String, variables: JsonObject, secured: Boolean = false): JsonObject {
        for (attempt in 0 until (if (secured) 2 else 1)) {
            var extensions: JsonObject? = null
            var session: Pair<Int, ByteArray>? = null
            val headers = linkedMapOf("Content-Type" to "application/json")
            if (secured) {
                session = bootstrap()
                val (epoch, key) = session
                val qh = hex(sha256(query.encodeToByteArray()))
                val ts = (nowMs() / 300_000L) * 300_000L
                val iv = sha256("$epoch:$BUILD:$qh:$ts:k7".encodeToByteArray()).copyOfRange(0, 12)
                val message = buildJsonObject {
                    put("v", 1)
                    put("ts", ts)
                    put("epoch", epoch)
                    put("buildId", BUILD)
                    put("qh", qh)
                    put("k", "k7")
                }.toString()
                val aaReq = b64FromBytes(
                    byteArrayOf(1) + iv + mkGcm(key, iv, message.encodeToByteArray(), decrypt = false),
                )
                extensions = buildJsonObject {
                    put(
                        "persistedQuery",
                        buildJsonObject {
                            put("version", 1)
                            put("sha256Hash", qh)
                        },
                    )
                    put("k", "k7")
                    put("aaReq", aaReq)
                }
                headers["x-build-id"] = BUILD
            }
            val bodyJson = buildJsonObject {
                put("query", query)
                put("variables", variables)
                extensions?.let { put("extensions", it) }
            }
            val (st, text) = request("$API/api", method = "POST", headers = headers, body = bodyJson.toString())
            if (st != 200) throw IllegalStateException("mkissa api HTTP $st")
            val data = (jparse(text) as? JsonObject) ?: throw IllegalStateException("mkissa bad json")
            val errors = data["errors"] as? JsonArray
            if (errors != null && errors.isNotEmpty()) throw IllegalStateException("mkissa upstream error")
            val d = data["data"] as? JsonObject ?: throw IllegalStateException("mkissa no data")
            val tobeParsed = d["tobeparsed"] as? JsonPrimitive
            if (tobeParsed != null && tobeParsed !is JsonNull && tobeParsed.isString) {
                val s = session ?: throw IllegalStateException("unexpected encrypted response")
                if (tobeParsed.content.length > 2 * 1024 * 1024) {
                    // huge envelopes (1000+-episode shows) would burn CPU in the
                    // pure-Kotlin GCM — bail, the other lanes carry the episode
                    throw IllegalStateException("mkissa envelope too large")
                }
                val envelope = unbase64Strict(tobeParsed.content)
                if (envelope.size < 29 || (envelope[0].toInt() and 0xFF) != 1) {
                    throw IllegalStateException("unsupported envelope")
                }
                val plain = mkGcm(
                    s.second,
                    envelope.copyOfRange(1, 13),
                    envelope.copyOfRange(13, envelope.size),
                    decrypt = true,
                )
                return jparse(plain.decodeToString()) as? JsonObject
                    ?: throw IllegalStateException("mkissa envelope bad json")
            }
            return d
        }
        throw IllegalStateException("mkissa signing stale")
    }

    /* ---------------- lane ---------------- */

    private suspend fun searchShow(anilistId: Int, titles: List<String>, mode: String): String? {
        val key = "mkissa:show:$anilistId:$mode"
        val cached = cacheGet(key) as? String
        if (cached != null) return cached
        for (query in titles.take(2)) {
            try {
                val variables = buildJsonObject {
                    put(
                        "search",
                        buildJsonObject {
                            put("query", query)
                            put("allowAdult", false)
                            put("allowUnknown", false)
                        },
                    )
                    put("limit", 40)
                    put("page", 1)
                    put("translationType", mode)
                }
                val data = graphql(SF, variables, secured = false)
                val edges = data.jobj("shows")?.jarr("edges") ?: emptyList()
                fun countFor(e: JsonElement): Int {
                    val o = e as? JsonObject ?: return 0
                    val a = o["availableEpisodes"] ?: return 0
                    return when (a) {
                        is JsonNull -> 0
                        is JsonPrimitive -> a.content.toDoubleOrNull()?.toInt() ?: 0
                        is JsonObject -> a.jstr(mode)?.toDoubleOrNull()?.toInt() ?: 0
                        else -> 0
                    }
                }
                val exact = edges.firstOrNull { el ->
                    ((el as? JsonObject)?.jstr("aniListId"))?.toDoubleOrNull() == anilistId.toDouble() &&
                        countFor(el) > 0
                }
                val pick = exact ?: edges.firstOrNull { el ->
                    countFor(el) > 0 && bestSimilarity(
                        (el as? JsonObject)?.jstr("name")?.takeIf { it.isNotEmpty() }
                            ?: (el as? JsonObject)?.jstr("englishName") ?: "",
                        titles,
                    ) >= 0.75
                }
                val id = (pick as? JsonObject)?.jstr("_id")?.takeIf { it.isNotEmpty() }
                if (id != null) {
                    cacheSet(key, id, 24 * 60 * 60 * 1000L)
                    return id
                }
            } catch (_: Exception) {
                /* next */
            }
        }
        return null
    }

    private fun typeOf(url: String): String = when {
        Regex("\\.m3u8(?:[?#]|\$)", RegexOption.IGNORE_CASE).containsMatchIn(url) -> "m3u8"
        Regex("\\.mp4(?:[?#]|\$)", RegexOption.IGNORE_CASE).containsMatchIn(url) -> "mp4"
        else -> "unknown"
    }

    private fun decodeHexSource(url: String): String {
        if (Regex("^--[a-f0-9]+\$", RegexOption.IGNORE_CASE).matches(url) && (url.length - 2) % 2 == 0) {
            return url.substring(2).chunked(2)
                .joinToString("") { v -> (((v.toIntOrNull(16) ?: 0) xor 56) and 0xFFFF).toChar().toString() }
        }
        return url
    }

    private suspend fun resolveSource(sourceUrl: String, referer: String): List<Pair<String, String>> {
        val url = decodeHexSource(sourceUrl)
        // Default server: filelotion.fyi JSON links
        if (Regex("^/apivtwo/[a-z0-9/]+\\?id=", RegexOption.IGNORE_CASE).containsMatchIn(url)) {
            val endpoint = "https://filelotion.fyi" + url.replace("?id=", ".json?id=")
            val res = request(endpoint, headers = mapOf("Referer" to "https://filelotion.fyi/"))
            val data = jparse(res.second) ?: throw IllegalStateException("filelotion bad json")
            val out = mutableListOf<Pair<String, String>>()
            for (link in data.jarr("links") ?: emptyList()) {
                val media = link.jstr("link") ?: link.jstr("url")
                if (media.isNullOrEmpty() || !Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(media)) continue
                val type = when {
                    link.jbool("hls") == true || Regex("\\.m3u8", RegexOption.IGNORE_CASE).containsMatchIn(media) -> "hls"
                    Regex("\\.mp4", RegexOption.IGNORE_CASE).containsMatchIn(media) -> "mp4"
                    else -> null
                }
                if (type == null) continue
                out.add(media to type)
            }
            return out.take(1)
        }
        if (Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(url) && typeOf(url) != "unknown") {
            return listOf(url to if (typeOf(url) == "m3u8") "hls" else "mp4")
        }
        // embed page scrape
        if (Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(url)) {
            val res = request(url, headers = mapOf("Referer" to referer))
            val out = mutableListOf<Pair<String, String>>()
            for (m in Regex("\\b(?:file|src|source)\\s*[:=]\\s*[\"']([^\"']+)[\"']").findAll(res.second)) {
                val value = m.groupValues[1]
                    .replace("\\/", "/")
                    .replace("&quot;", "\"")
                    .replace("&amp;", "&")
                if (Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(value) && typeOf(value) != "unknown") {
                    out.add(value to if (typeOf(value) == "m3u8") "hls" else "mp4")
                }
            }
            return out.take(1)
        }
        return emptyList()
    }

    private suspend fun tryFetchStream(showId: String, ep: Int, mode: String): List<ResolvedServer> {
        val variables = buildJsonObject {
            put("showId", showId)
            put("translationType", mode)
            put("episodeString", ep.toString())
        }
        val data = graphql(EQ, variables, secured = true)
        val sources = (data.jobj("episode")?.jarr("sourceUrls") ?: emptyList())
            .mapNotNull { it as? JsonObject }
            .filter { it.jstr("sourceUrl")?.isNotEmpty() == true }
        val servers = mutableListOf<ResolvedServer>()
        val referer = "$SITE/anime/$showId"
        for (source in sources.take(5)) {
            val name = source.jstr("sourceName")?.takeIf { it.isNotEmpty() } ?: "Server"
            if (name.lowercase() == "ok") continue // iframe server — not playable in-app
            try {
                val links = resolveSource(source.jstr("sourceUrl") ?: "", referer)
                val first = links.firstOrNull() ?: continue
                servers.add(
                    ResolvedServer(
                        id = "mkissa:$showId:$ep:$mode:${servers.size}",
                        label = "MKissa $name ${if (mode == "dub") "Dub" else "Sub"}",
                        group = "MKissa",
                        quality = "auto",
                        url = first.first,
                        type = first.second,
                        audio = if (mode == "dub") "dub" else "sub",
                        headers = mapOf(
                            "User-Agent" to "Mozilla/5.0",
                            "Referer" to if (name.lowercase() == "default") "https://filelotion.fyi/" else referer,
                        ),
                    )
                )
            } catch (_: Exception) {
                /* next source */
            }
            if (servers.size >= 3) break
        }
        return servers
    }

    suspend fun servers(anilistId: Int, titles: List<String>, ep: Int): List<ResolvedServer> {
        val cacheKey = "mkissa:$anilistId:$ep"
        @Suppress("UNCHECKED_CAST")
        val cached = cacheGet(cacheKey) as? List<ResolvedServer>
        if (cached != null) return cached
        return runCatching {
            val subId = runCatching { searchShow(anilistId, titles, "sub") }.getOrNull()
            val dubId = runCatching { searchShow(anilistId, titles, "dub") }.getOrNull()
            val servers = mutableListOf<ResolvedServer>()
            if (subId != null) {
                servers.addAll(runCatching { tryFetchStream(subId, ep, "sub") }.getOrDefault(emptyList()))
            }
            if (dubId != null) {
                servers.addAll(runCatching { tryFetchStream(dubId, ep, "dub") }.getOrDefault(emptyList()))
            }
            if (servers.isNotEmpty()) cacheSet(cacheKey, servers, 3 * 60 * 1000L)
            servers
        }.getOrDefault(emptyList())
    }
}
