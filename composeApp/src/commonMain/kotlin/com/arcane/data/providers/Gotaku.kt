package com.arcane.data.providers

import com.arcane.core.net.Http
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsBytes
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.random.Random

/**
 * Gotaku.to — native port of lib/server/gotaku.ts (the vendored direct lane,
 * port of the addon's measured gotaku.cjs chain).
 *
 * The site's whole delivery tree is encrypted for its own player:
 *   - API (gotaku.to/api/v1): plain JSON / zlib / SEALED [ver|iv|ct+tag]
 *     responses; key = HKDF-SHA256(static IKM, "", "api-seal|v1")
 *   - client-version gate: every k-carrying endpoint 426s when the ?k= stamp
 *     lags the deployed SPA → the k is DISCOVERED via a bounded ladder
 *     (band 18..7 first, then 40..19, then 6..1) against /api/v1/auth/me,
 *     cached for 6h (self-heals on bumps)
 *   - embed (gotakuplay.nl): page → manifest base+stamp → AES-GCM request
 *     token → manifest config {source, fallbacks, keySeed, token, ...}
 *   - playlists: AES-GCM blobs (key = HKDF(b64url(keySeed), salt=token,
 *     info="pl|v1")); segments: raw TS with the FIRST 8192 bytes XOR'd by
 *     AES-256-CTR (counter = SHA-256(fname)[0:8] || zeros)
 *
 * The TS lane serves the decrypted tree from ARCANE's own origin via
 * HMAC-signed proxy payloads (/api/gotaku/hls/<payload>) — the same URL
 * construction is kept here. node:crypto/fetchWithDoh are replaced with the
 * pure-Kotlin SHA-256/HMAC/HKDF/GCM stack (shared Aes module) and Http.client.
 */
object Gotaku {

    private const val SITE_BASE = "https://gotaku.to"
    private const val EMBED_HOST = "gotakuplay.nl"
    private const val GOTAKU_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    private const val TIMEOUT_MS = 12_000L

    // static seal IKMs (measured 2026-11-23 re-capture — see the addon worklog)
    private val API_IKM = hexToBytes("f50c25cdc4fb974c90aace7684388e5a64521117877bab8a342dff0f36902907")
    private val EMB_IKM = hexToBytes("458e5403c40a73332706df406193dd6b040a2ea97a6bb59b52b294a61006e6ef")

    private data class GtCfg(val source: String, val fallbacks: List<String>, val token: String, val keySeed: String)
    private data class GtSession(val epId: String, val type: String, val embedPageUrl: String, val cfg: GtCfg, val plKey: ByteArray)
    private data class GtTitle(val id: String, val name: String, val fullName: String?)
    private data class GtEpisode(val id: String, val number: String)
    private data class GtFlags(
        val hardSub: Boolean,
        val softSub: Boolean,
        val dub: Boolean,
        val intro: SkipWindow?,
        val outro: SkipWindow?,
    )
    private data class GtCatalog(val titleId: String, val episodeId: String, val gotakuName: String, val intro: SkipWindow?, val outro: SkipWindow?)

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

    private fun JsonElement?.jlong(key: String): Long? =
        jstr(key)?.trim()?.toDoubleOrNull()?.toLong()

    /* ---------------- base64 (byte-level, like Buffer base64url) ---------------- */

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

    private fun b64UrlEncode(src: ByteArray): String =
        b64FromBytes(src).replace('+', '-').replace('/', '_').trimEnd('=')

    private fun b64UrlDecode(s: String): ByteArray = b64ToBytes(s.replace('-', '+').replace('_', '/'))

    private fun hex(b: ByteArray): String {
        val digits = "0123456789abcdef"
        val out = StringBuilder(b.size * 2)
        for (x in b) {
            val v = x.toInt() and 0xFF
            out.append(digits[v ushr 4]).append(digits[v and 0xF])
        }
        return out.toString()
    }

    /* ---------------- pure-Kotlin SHA-256 / HMAC-SHA256 / HKDF ---------------- */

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

    /** crypto.hkdfSync("sha256", ikm, salt, info, len) port. */
    private fun hkdf(ikm: ByteArray, salt: ByteArray, info: String, len: Int = 32): ByteArray {
        val prk = hmacSha256(if (salt.isEmpty()) ByteArray(32) else salt, ikm)
        val out = ByteArray(len)
        var t = ByteArray(0)
        var pos = 0
        var counter = 1
        while (pos < len) {
            t = hmacSha256(prk, t + info.encodeToByteArray() + byteArrayOf(counter.toByte()))
            val n = minOf(32, len - pos)
            t.copyInto(out, pos, 0, n)
            pos += n
            counter++
        }
        return out
    }

    /* ---------------- GCM (node createDecipheriv/createCipheriv parity) ---------------- */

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

    /** gcmDec — AES-256-GCM decrypt with strict tag verification (like d.final()). */
    private fun gcmDec(key: ByteArray, iv: ByteArray, data: ByteArray): ByteArray {
        if (data.size < 16) throw IllegalStateException("gotaku gcm short body")
        val ct = data.copyOfRange(0, data.size - 16)
        val tag = data.copyOfRange(data.size - 16, data.size)
        val plain = Aes.aesGcmDecrypt(key, iv, ct, tag)
        // strict verification — node throws on auth failure, so do we
        val aes = Aes.keyExpansion(key)
        val h = aes.encryptBlock(ByteArray(16))
        val j0 = if (iv.size == 12) iv + byteArrayOf(0, 0, 0, 1) else iv
        val ej0 = aes.encryptBlock(j0)
        val gh = ghash(ct, h)
        var diff = 0
        for (i in 0 until 16) diff = diff or (((ej0[i].toInt() xor gh[i].toInt()) xor tag[i].toInt()) and 0xFF)
        if (diff != 0) throw IllegalStateException("gotaku gcm authentication failed")
        return plain
    }

    /** gcmEnc — AES-256-GCM encrypt returning ct+tag (for the embed request token). */
    private fun gcmEnc(key: ByteArray, iv: ByteArray, plain: ByteArray): ByteArray {
        val aes = Aes.keyExpansion(key)
        val h = aes.encryptBlock(ByteArray(16))
        val j0 = iv + byteArrayOf(0, 0, 0, 1)
        val ctr = j0.copyOf()
        for (i in 15 downTo 12) {
            ctr[i] = ((ctr[i].toInt() + 1) and 0xFF).toByte()
            if (ctr[i].toInt() != 0) break
        }
        val ct = Aes.aesCtrCrypt(key, ctr, plain)
        val gh = ghash(ct, h)
        val ej0 = aes.encryptBlock(j0)
        val tag = ByteArray(16) { (ej0[it].toInt() xor gh[it].toInt()).toByte() }
        return ct + tag
    }

    /* ---------------- zlib inflate (node inflateSync replacement) ---------------- */

    private const val MAX_BITS = 15

    private class BitIn(private val data: ByteArray, private var pos: Int) {
        private var bitbuf = 0
        private var bitcnt = 0

        fun bits(need: Int): Int {
            var value = bitbuf
            while (bitcnt < need) {
                if (pos >= data.size) throw IllegalStateException("inflate: out of input")
                value = value or ((data[pos++].toInt() and 0xFF) shl bitcnt)
                bitcnt += 8
            }
            bitbuf = value ushr need
            bitcnt -= need
            return value and ((1 shl need) - 1)
        }

        fun align() {
            bitbuf = 0
            bitcnt = 0
        }

        fun advance(n: Int) {
            pos += n
        }

        val bytePos: Int get() = pos
    }

    private class Huff(val count: IntArray, val symbol: IntArray)

    private val L_BASE = intArrayOf(
        3, 4, 5, 6, 7, 8, 9, 10, 11, 13, 15, 17, 19, 23, 27, 31, 35, 43, 51, 59,
        67, 83, 99, 115, 131, 163, 195, 227, 258,
    )
    private val L_EXTRA = intArrayOf(
        0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 2, 2, 2, 2, 3, 3, 3, 3, 4, 4, 4, 4, 5, 5, 5, 5, 0,
    )
    private val D_BASE = intArrayOf(
        1, 2, 3, 4, 5, 7, 9, 13, 17, 25, 33, 49, 65, 97, 129, 193, 257, 385, 513, 769,
        1025, 1537, 2049, 3073, 4097, 6145, 8193, 12289, 16385, 24577,
    )
    private val D_EXTRA = intArrayOf(
        0, 0, 0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 6, 6, 7, 7, 8, 8,
        9, 9, 10, 10, 11, 11, 12, 12, 13, 13,
    )
    private val CL_ORDER = intArrayOf(16, 17, 18, 0, 8, 7, 9, 6, 10, 5, 11, 4, 12, 3, 13, 2, 14, 1, 15)

    private fun construct(lengths: IntArray): Huff {
        val n = lengths.size
        val count = IntArray(MAX_BITS + 1)
        for (sym in lengths) count[sym]++
        if (count[0] == n) return Huff(count, IntArray(0))
        var left = 1
        for (len in 1..MAX_BITS) {
            left = left shl 1
            left -= count[len]
            if (left < 0) throw IllegalStateException("inflate: over-subscribed")
        }
        val offs = IntArray(MAX_BITS + 2)
        for (len in 1 until MAX_BITS) offs[len + 1] = offs[len] + count[len]
        val symbol = IntArray(n)
        for (sym in lengths.indices) if (lengths[sym] != 0) symbol[offs[lengths[sym]]++] = sym
        return Huff(count, symbol)
    }

    private fun decode(bs: BitIn, h: Huff): Int {
        var code = 0
        var first = 0
        var index = 0
        for (len in 1..MAX_BITS) {
            code = code or bs.bits(1)
            val cnt = h.count[len]
            if (code - cnt < first) {
                val idx = index + (code - first)
                if (idx >= h.symbol.size) throw IllegalStateException("inflate: bad code")
                return h.symbol[idx]
            }
            index += cnt
            first += cnt
            first = first shl 1
            code = code shl 1
        }
        throw IllegalStateException("inflate: ran out of codes")
    }

    private class OutBuf(val cap: Int) {
        var buf = ByteArray(1 shl 16)
        var len = 0

        fun growTo(extra: Int) {
            if (len + extra > cap) throw IllegalStateException("inflate: output limit exceeded")
            if (len + extra > buf.size) {
                var n = buf.size
                while (n < len + extra) n = n shl 1
                buf = buf.copyOf(n)
            }
        }

        fun put(b: Int) {
            growTo(1)
            buf[len++] = b.toByte()
        }
    }

    private fun inflateCodes(bs: BitIn, out: OutBuf, hlit: Huff, hdist: Huff) {
        while (true) {
            val sym = decode(bs, hlit)
            if (sym < 256) {
                out.put(sym)
            } else if (sym == 256) {
                return
            } else {
                val lc = sym - 257
                if (lc >= 29) throw IllegalStateException("inflate: bad length code")
                val length = L_BASE[lc] + bs.bits(L_EXTRA[lc])
                val dsym = decode(bs, hdist)
                if (dsym >= 30) throw IllegalStateException("inflate: bad distance code")
                val dist = D_BASE[dsym] + bs.bits(D_EXTRA[dsym])
                if (dist > out.len) throw IllegalStateException("inflate: distance too far")
                for (i in 0 until length) {
                    val b = out.buf[out.len - dist].toInt() and 0xFF
                    out.put(b)
                }
            }
        }
    }

    private fun fixedLit(): Huff {
        val lengths = IntArray(288) { when { it < 144 -> 8; it < 256 -> 9; it < 280 -> 7; else -> 8 } }
        return construct(lengths)
    }

    private fun fixedDist(): Huff = construct(IntArray(30) { 5 })

    private fun dynamicTables(bs: BitIn): Pair<Huff, Huff> {
        val nlen = bs.bits(5) + 257
        val ndist = bs.bits(5) + 1
        val ncode = bs.bits(4) + 4
        if (nlen > 286 || ndist > 30) throw IllegalStateException("inflate: bad counts")
        val lengths = IntArray(19)
        for (i in 0 until ncode) lengths[CL_ORDER[i]] = bs.bits(3)
        val clHuff = construct(lengths)
        val lens = IntArray(nlen + ndist)
        var idx = 0
        while (idx < nlen + ndist) {
            val sym = decode(bs, clHuff)
            if (sym < 16) {
                lens[idx++] = sym
            } else {
                val value: Int
                val rep: Int
                when (sym) {
                    16 -> {
                        if (idx == 0) throw IllegalStateException("inflate: repeat with no previous")
                        value = lens[idx - 1]
                        rep = 3 + bs.bits(2)
                    }
                    17 -> {
                        value = 0
                        rep = 3 + bs.bits(3)
                    }
                    else -> {
                        value = 0
                        rep = 11 + bs.bits(7)
                    }
                }
                if (idx + rep > nlen + ndist) throw IllegalStateException("inflate: too many lengths")
                repeat(rep) { lens[idx++] = value }
            }
        }
        if (lens[256] == 0) throw IllegalStateException("inflate: missing end-of-block")
        return construct(lens.copyOf(nlen)) to construct(lens.copyOfRange(nlen, nlen + ndist))
    }

    private fun inflateRaw(data: ByteArray, start: Int, cap: Int): ByteArray {
        val bs = BitIn(data, start)
        val out = OutBuf(cap)
        do {
            val last = bs.bits(1)
            when (bs.bits(2)) {
                0 -> {
                    bs.align()
                    val len = bs.bits(8) or (bs.bits(8) shl 8)
                    val nlen = bs.bits(8) or (bs.bits(8) shl 8)
                    if (len != (nlen.inv() and 0xFFFF)) throw IllegalStateException("inflate: stored length mismatch")
                    if (bs.bytePos + len > data.size) throw IllegalStateException("inflate: stored block out of input")
                    out.growTo(len)
                    data.copyInto(out.buf, out.len, bs.bytePos, bs.bytePos + len)
                    out.len += len
                    bs.advance(len)
                }
                1 -> inflateCodes(bs, out, fixedLit(), fixedDist())
                2 -> {
                    val (hl, hd) = dynamicTables(bs)
                    inflateCodes(bs, out, hl, hd)
                }
                else -> throw IllegalStateException("inflate: invalid block type")
            }
        } while (last == 0)
        return out.buf.copyOf(out.len)
    }

    private fun inflateZlib(data: ByteArray, cap: Int): ByteArray? = runCatching {
        if (data.size < 3) return@runCatching null
        val cmf = data[0].toInt() and 0xFF
        val flg = data[1].toInt() and 0xFF
        if ((cmf and 0x0F) != 8) return@runCatching null
        if (((cmf shl 8) or flg) % 31 != 0) return@runCatching null
        inflateRaw(data, 2, cap)
    }.getOrNull()

    private fun maybeInflate(buf: ByteArray): ByteArray =
        if (buf.size > 1 && (buf[0].toInt() and 0xFF) == 0x78) {
            (inflateZlib(buf, 32 * 1024 * 1024) ?: buf)
        } else {
            buf
        }

    /* ---------------- client-version (k) discovery ---------------- */

    private const val K_LADDER_MAX = 40
    private var kLatched = 0
    private var kLatchedAt = 0L

    private suspend fun probeK(n: Int): Boolean {
        val status = withTimeoutOrNull(15_000) {
            runCatching {
                Http.client.get("$SITE_BASE/api/v1/auth/me?k=$n") {
                    header("User-Agent", GOTAKU_UA)
                    header("Accept", "application/json")
                    header("Referer", "$SITE_BASE/")
                    timeout { requestTimeoutMillis = 6_000 }
                }.status.value
            }.getOrDefault(0)
        } ?: 0
        return status == 200
    }

    private suspend fun discoverK(): Int {
        // SMART BAND FIRST: the site accepts current AND previous builds
        // (measured: 11 and 10 both 200, 12+ 426) and bumps by small steps — so
        // the likely band (18..7, highest first) answers in ~2 probes. Only a
        // big version jump falls through to the full ladder. Highest-accepted
        // wins: only the CURRENT build seals responses under the current IKM.
        val band = listOf(18, 17, 16, 15, 14, 13, 12, 11, 10, 9, 8, 7)
        for (n in band) if (probeK(n)) return latchK(n)
        for (n in K_LADDER_MAX downTo 19) if (probeK(n)) return latchK(n)
        for (n in 6 downTo 1) if (probeK(n)) return latchK(n)
        return 0
    }

    private fun latchK(n: Int): Int {
        kLatched = n
        kLatchedAt = nowMs()
        return n
    }

    private fun currentK(): Int =
        if (kLatched != 0 && nowMs() - kLatchedAt < 6 * 60 * 60 * 1000L) kLatched else 0

    private fun withK(path: String, k: Int): String = "$path${if (path.contains("?")) "&" else "?"}k=$k"

    /* ---------------- HTTP (plain fetch + guarded buffer) ---------------- */

    private suspend fun httpPlainGet(url: String): Pair<Int, ByteArray> =
        withTimeoutOrNull(15_000) {
            runCatching {
                val resp = Http.client.get(url) {
                    header("User-Agent", GOTAKU_UA)
                    header("Accept", "application/json")
                    timeout { requestTimeoutMillis = TIMEOUT_MS }
                }
                resp.status.value to runCatching { resp.bodyAsBytes() }.getOrDefault(ByteArray(0))
            }.getOrDefault(0 to ByteArray(0))
        } ?: (0 to ByteArray(0))

    private suspend fun guardedBuffer(
        url: String,
        headers: Map<String, String> = emptyMap(),
        timeout: Long = TIMEOUT_MS,
    ): Pair<Int, ByteArray> {
        val h = linkedMapOf("User-Agent" to GOTAKU_UA)
        h.putAll(headers)
        return withTimeoutOrNull(15_000) {
            runCatching {
                val resp = Http.client.get(url) {
                    h.forEach { (k, v) -> header(k, v) }
                    timeout { requestTimeoutMillis = timeout }
                }
                resp.status.value to runCatching { resp.bodyAsBytes() }.getOrDefault(ByteArray(0))
            }.getOrDefault(0 to ByteArray(0))
        } ?: (0 to ByteArray(0))
    }

    /* ---------------- sealed/plain JSON client ---------------- */

    private suspend fun apiFetch(path: String): JsonObject {
        var k = currentK()
        if (k == 0) k = discoverK()
        if (k == 0) throw IllegalStateException("gotaku k discovery failed")
        var result = httpPlainGet("$SITE_BASE${withK(path, k)}")
        if (result.first == 426) {
            val fresh = discoverK()
            if (fresh != 0 && fresh != k) {
                result = httpPlainGet("$SITE_BASE${withK(path, fresh)}")
            }
        }
        val (status, buf) = result
        if (status !in 200..299) throw IllegalStateException("gotaku api $status for $path")
        if (buf.size > 4 * 1024 * 1024) throw IllegalStateException("gotaku api body too large")
        if (buf.isNotEmpty() && (buf[0].toInt() and 0xFF) == 0x7B) {
            return jparse(buf.decodeToString()) as? JsonObject
                ?: throw IllegalStateException("gotaku api bad json")
        }
        if (buf.isNotEmpty() && (buf[0].toInt() and 0xFF) == 0x78) {
            val inflated = inflateZlib(buf, 32 * 1024 * 1024)
                ?: throw IllegalStateException("gotaku api inflate failed")
            return jparse(inflated.decodeToString()) as? JsonObject
                ?: throw IllegalStateException("gotaku api bad json")
        }
        if (buf.size < 15) throw IllegalStateException("gotaku api short sealed body")
        val key = hkdf(API_IKM, ByteArray(0), "api-seal|v1")
        val plain = maybeInflate(gcmDec(key, buf.copyOfRange(1, 13), buf.copyOfRange(13, buf.size)))
        return jparse(plain.decodeToString()) as? JsonObject
            ?: throw IllegalStateException("gotaku api bad json")
    }

    /* ---------------- embed session ---------------- */

    private suspend fun fetchEmbedPageUrl(epId: String, type: String): String {
        val data = apiFetch("/api/v1/episodes/${urlEncode(epId)}/embed?type=${urlEncode(type)}")
        val url = data.jobj("data")?.jstr("url")
        if (url.isNullOrEmpty() || !url.contains(EMBED_HOST)) {
            throw IllegalStateException("gotaku embed url missing for $epId:$type")
        }
        return url
    }

    private suspend fun resolveSession(epId: String, type: String): GtSession {
        val embedPageUrl = fetchEmbedPageUrl(epId, type)
        val (_, pbuf) = guardedBuffer(embedPageUrl, mapOf("Referer" to "$SITE_BASE/"))
        val html = pbuf.decodeToString()
        val mbase = Regex("data-manifest-base=\"([^\"]+)\"").firstGroup(html)
        val mstamp = Regex("data-manifest-stamp=\"([^\"]+)\"").firstGroup(html)
        if (mbase == null || mstamp == null) throw IllegalStateException("gotaku embed page without manifest base/stamp")

        // request token: AES-GCM(EMB_IKM, rand12, {nonce, stamp}) → b64url(iv|ct|tag)
        val nonce = Random.Default.nextBytes(16)
        val iv = Random.Default.nextBytes(12)
        val tokenJson = buildJsonObject {
            put("nonce", b64UrlEncode(nonce))
            put("stamp", mstamp)
        }.toString()
        val token = b64UrlEncode(iv + gcmEnc(EMB_IKM, iv, tokenJson.encodeToByteArray()))

        val (mst, mbuf) = guardedBuffer(
            "$mbase/$token",
            mapOf("Accept" to "text/plain", "Referer" to "$embedPageUrl?autoplay=true"),
        )
        if (mst != 200 || mbuf.isEmpty()) throw IllegalStateException("gotaku manifest HTTP $mst")
        val mblob = b64UrlDecode(mbuf.decodeToString().trim())
        if (mblob.size < 13) throw IllegalStateException("gotaku manifest config incomplete")
        val cfgRaw = gcmDec(hkdf(EMB_IKM, nonce, "manifest-resp|v1"), mblob.copyOfRange(0, 12), mblob.copyOfRange(12, mblob.size))
        val cfg = jparse(maybeInflate(cfgRaw).decodeToString()) as? JsonObject
            ?: throw IllegalStateException("gotaku manifest config incomplete")
        val source = cfg.jstr("source") ?: throw IllegalStateException("gotaku manifest config incomplete")
        val keySeed = cfg.jstr("keySeed") ?: throw IllegalStateException("gotaku manifest config incomplete")
        val cfgToken = cfg.jstr("token") ?: throw IllegalStateException("gotaku manifest config incomplete")
        val fallbacks = (cfg.jarr("fallbacks") ?: emptyList()).mapNotNull { el ->
            (el as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
        }
        val plKey = hkdf(b64UrlDecode(keySeed), cfgToken.encodeToByteArray(), "pl|v1")
        return GtSession(epId, type, embedPageUrl, GtCfg(source, fallbacks, cfgToken, keySeed), plKey)
    }

    private suspend fun getSession(epId: String, type: String): GtSession {
        val ck = "$epId:$type"
        val hit = cacheGet(ck) as? GtSession
        if (hit != null) return hit
        val s = resolveSession(epId, type)
        cacheSet(ck, s, 90_000L)
        return s
    }

    /* ---------------- blob fetch ---------------- */

    private suspend fun fetchBlobText(url: String, plKey: ByteArray): String {
        val (st, buf) = guardedBuffer(url, mapOf("Referer" to "https://gotakuplay.nl/"))
        if (st != 200 || buf.isEmpty()) throw IllegalStateException("gotaku blob HTTP $st")
        fun tryDecrypt(data: ByteArray): String? = runCatching {
            if (data.size < 29) return@runCatching null
            maybeInflate(gcmDec(plKey, data.copyOfRange(0, 12), data.copyOfRange(12, data.size))).decodeToString()
        }.getOrNull()
        tryDecrypt(buf)?.let { return it }
        tryDecrypt(b64UrlDecode(buf.decodeToString().trim()))?.let { return it }
        throw IllegalStateException("gotaku blob decrypt failed")
    }

    /* ---------------- segment de-obfuscation ---------------- */

    private fun segmentCounter(fname: String): ByteArray {
        val base = fname.replace(Regex("\\.[a-z0-9]+\$", RegexOption.IGNORE_CASE), "")
        return sha256(base.encodeToByteArray()).copyOfRange(0, 8) + ByteArray(8)
    }

    private fun deobfSegment(buf: ByteArray, keySeedB64: String, fname: String): ByteArray {
        val key = b64UrlDecode(keySeedB64)
        val ctr = segmentCounter(fname)
        val out = buf.copyOf()
        val n = minOf(8192, out.size)
        if (n > 0) {
            val enc = Aes.aesCtrCrypt(key, ctr, out.copyOfRange(0, n))
            enc.copyInto(out, 0)
        }
        return out
    }

    private fun looksLikeTs(buf: ByteArray): Boolean {
        var hits = 0
        var n = 0
        var i = 0
        val end = minOf(buf.size, 1880)
        while (i + 188 <= end) {
            n++
            if ((buf[i].toInt() and 0xFF) == 0x47) hits++
            i += 188
        }
        return n > 0 && hits >= n - 1
    }

    private fun qualityLabelFromMaster(masterText: String): String {
        var best = 0
        for (m in Regex("RESOLUTION=\\d+x(\\d+)").allGroups(masterText)) {
            val h = m.toIntOrNull() ?: continue
            if (h > best) best = h
        }
        if (best == 0) return "Auto"
        if (best >= 2160) return "4K"
        return "${best}p"
    }

    /* ---------------- signed payload codec ---------------- */

    private var proxySecretCache: String? = null

    private fun ByteArray.toHexLower(): String = hex(this)

    private fun proxySecret(): String {
        proxySecretCache?.let { return it }
        val s = hex(sha256("gotaku-proxy-v1|arcane-app".encodeToByteArray()))
        proxySecretCache = s
        return s
    }

    private fun encodePayload(epId: String, type: String): String {
        val body = b64UrlEncode(
            buildJsonObject {
                put("e", epId)
                put("t", type)
                put("k", "master")
            }.toString().encodeToByteArray(),
        )
        val sig = b64UrlEncode(hmacSha256(proxySecret().encodeToByteArray(), body.encodeToByteArray()))
        return "$body.$sig"
    }

    /* ---------------- tree validation (honest zero beats a dead card) ---------------- */

    private suspend fun validateTree(session: GtSession): Pair<Boolean, String> {
        try {
            val master = fetchBlobText(session.cfg.source, session.plKey)
            if (!master.contains("#EXTM3U")) return false to "master not-hls"
            val variantLine = master.split("\n").map { it.trim() }
                .firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
                ?: return false to "master has no variants"
            val variant = fetchBlobText(variantLine, session.plKey)
            if (!variant.contains("#EXTM3U")) return false to "variant not-hls"
            val segLine = variant.split("\n").map { it.trim() }
                .firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
                ?: return false to "variant has no segments"
            val (st, sbuf) = guardedBuffer(segLine, mapOf("Referer" to "https://gotakuplay.nl/"), 15_000)
            if (st != 200 || sbuf.isEmpty()) return false to "segment $st"
            val fname = (segLine.split("/").lastOrNull() ?: "")
                .replace(Regex("\\.[a-z0-9]+\$", RegexOption.IGNORE_CASE), "")
            val deobf = deobfSegment(sbuf, session.cfg.keySeed, fname)
            if (!looksLikeTs(deobf)) return false to "segment de-obf failed"
            return true to qualityLabelFromMaster(master)
        } catch (e: Exception) {
            return false to (e.message ?: "error").take(80)
        }
    }

    /* ---------------- catalog ---------------- */

    private suspend fun searchTitles(query: String, limit: Int = 24): List<GtTitle> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val ck = "q:${q.lowercase()}:$limit"
        @Suppress("UNCHECKED_CAST")
        val hit = cacheGet(ck) as? List<GtTitle>
        if (hit != null) return hit
        val data = apiFetch("/api/v1/titles?q=${urlEncode(q)}&limit=$limit")
        val titles = (data.jarr("data") ?: emptyList()).mapNotNull { el ->
            val id = el.jstr("id")?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            GtTitle(id, el.jstr("name") ?: "", el.jstr("full_name"))
        }
        if (titles.isNotEmpty()) cacheSet(ck, titles, 30 * 60 * 1000L)
        return titles
    }

    private suspend fun episodeList(titleId: String): List<GtEpisode> {
        val ck = "e:$titleId"
        @Suppress("UNCHECKED_CAST")
        val hit = cacheGet(ck) as? List<GtEpisode>
        if (hit != null) return hit
        val data = apiFetch("/api/v1/titles/${urlEncode(titleId)}/episodes")
        val eps = (data.jarr("data") ?: emptyList()).mapNotNull { el ->
            val id = el.jstr("id")?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            GtEpisode(id, el.jstr("number") ?: "")
        }
        if (eps.isNotEmpty()) cacheSet(ck, eps, 30 * 60 * 1000L)
        return eps
    }

    private suspend fun episodeDetail(epId: String): GtFlags? {
        val data = apiFetch("/api/v1/episodes/${urlEncode(epId)}")
        val d = data.jobj("data") ?: return null
        val skip = d.jobj("skip")
        val intro = skip?.jobj("intro")?.let { SkipWindow(it.jlong("start") ?: 0L, it.jlong("end") ?: 0L) }
        val outro = skip?.jobj("outro")?.let { SkipWindow(it.jlong("start") ?: 0L, it.jlong("end") ?: 0L) }
        return GtFlags(
            d.jbool("hard_sub") == true,
            d.jbool("soft_sub") == true,
            d.jbool("dub") == true,
            intro,
            outro,
        )
    }

    private fun queryLadder(title: String): List<String> {
        val full = title.trim()
        val out = mutableListOf<String>()
        fun push(q: String) {
            val t = q.trim()
            if (t.isNotEmpty() && !out.contains(t)) out.add(t)
        }
        push(full)
        push(full.split(":").first())
        push(full.replace(Regex("\\s*[(\\[][^)\\]]*[)\\]]"), ""))
        val words = full.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.size > 3) push(words.take(3).joinToString(" "))
        if (words.size > 2) push(words.take(2).joinToString(" "))
        return out
    }

    /** parseInt(s, 10) semantics — leading digits only. */
    private fun looseInt(s: String): Int? {
        val digits = s.trim().takeWhile { it.isDigit() }
        return if (digits.isEmpty()) null else digits.toIntOrNull()
    }

    /** Find the gotaku catalog entry for an AniList title + absolute episode. */
    private suspend fun resolveCatalog(query: String, wanted: Int): GtCatalog? {
        if (query.trim().isEmpty()) return null
        var anchor: GtTitle? = null
        for (q in queryLadder(query)) {
            val hits = runCatching { searchTitles(q, 24) }.getOrDefault(emptyList())
            if (hits.isEmpty()) continue
            val scored = hits.map { it to similarity(it.name, query) }
                .filter { it.second >= 0.55 }
                .sortedByDescending { it.second }
            if (scored.isEmpty()) continue
            anchor = scored.first().first
            break
        }
        anchor ?: return null
        val eps = runCatching { episodeList(anchor.id) }.getOrDefault(emptyList())
        if (eps.isEmpty()) return null
        val ep = eps.firstOrNull { looseInt(it.number) == wanted }
            ?: if (wanted == 1) eps.firstOrNull() else null
        ep ?: return null
        val flags = runCatching { episodeDetail(ep.id) }.getOrNull()
        return GtCatalog(anchor.id, ep.id, anchor.fullName ?: anchor.name, flags?.intro, flags?.outro)
    }

    /* ---------------- public lane: servers ---------------- */

    private val AUDIO_BY_TYPE = mapOf("hard_sub" to "hardsub", "soft_sub" to "sub", "dub" to "dub")
    private val TYPE_LABEL = mapOf("hard_sub" to "Gotaku Hardsub", "soft_sub" to "Gotaku Sub", "dub" to "Gotaku Dub")

    /** Resolve every available gotaku server type for one AniList episode. */
    suspend fun servers(titles: List<String>, ep: Int): List<ResolvedServer> = runCatching {
        val wanted = maxOf(1, ep)
        var cat: GtCatalog? = null
        for (q in titles) {
            cat = runCatching { resolveCatalog(q, wanted) }.getOrNull()
            if (cat != null) break
        }
        cat ?: return@runCatching emptyList<ResolvedServer>()

        val flags = runCatching { episodeDetail(cat.episodeId) }.getOrNull()
        val types = mutableListOf<String>()
        if (flags?.hardSub == true) types.add("hard_sub")
        if (flags?.softSub == true) types.add("soft_sub")
        if (flags?.dub == true) types.add("dub")
        if (types.isEmpty()) return@runCatching emptyList<ResolvedServer>()

        val out = mutableListOf<ResolvedServer>()
        for (type in types) {
            try {
                val session = getSession(cat.episodeId, type)
                val v = validateTree(session)
                if (!v.first) continue // per "only add if it works"
                val payload = encodePayload(cat.episodeId, type)
                out.add(
                    ResolvedServer(
                        id = "gotaku-$type",
                        label = "${TYPE_LABEL.getValue(type)} • ${v.second.ifEmpty { "Auto" }}",
                        group = "Gotaku",
                        quality = v.second.ifEmpty { "auto" },
                        url = "/api/gotaku/hls/$payload",
                        type = "hls",
                        audio = AUDIO_BY_TYPE.getValue(type),
                        subtitles = if (type == "dub") emptyList() else listOf(SubTrack("English", "burned")),
                        intro = flags?.intro,
                        outro = flags?.outro,
                        meta = mapOf("gotaku" to "1"),
                    )
                )
            } catch (_: Exception) {
                /* next type */
            }
        }
        out
    }.getOrDefault(emptyList())
}
