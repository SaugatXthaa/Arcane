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

/**
 * Miruro lane (miruro.cx / miruro.to) — native port of lib/server/miruro.ts.
 *
 * API v1 with XOR-obfuscated catalog responses ("miruro/catalog" key) behind
 * gzip/brotli/deflate encodings:
 *   1. /api/v1/anime?q={title}&limit=15&is_adult=false → search hits
 *   2. /api/v1/anime/{id}/episodes/{n}/play → tracks[].providers[].servers[].streams[]
 *
 * The TS lane reads the RAW response buffer (cfFetchRaw) and decodes
 * gzip/deflate/XOR-obfuscated bodies itself — ported here on top of
 * Http.client raw bytes plus a pure-Kotlin DEFLATE decoder (commonMain-safe,
 * no node:zlib). Brotli bodies cannot be decoded in commonMain (no pure-Kotlin
 * brotli decoder); the driven engines never negotiate br, so that branch is
 * effectively unreachable and kept as a no-op.
 */
object Miruro {

    private val BASES = listOf("https://www.miruro.cx", "https://miruro.cx", "https://miruro.to")
    private val XOR_KEY = "miruro/catalog".encodeToByteArray()

    /** 24MB — the catalog JSON for a 1100-episode show would otherwise
     *  decompress to hundreds of MB and OOM the container (the exact crash the
     *  forensics caught on lane `mirD` — same cap as the TS constant). */
    private const val MAX_DECOMPRESSED = 24 * 1024 * 1024

    /* ---------------- JSON helpers (file-scoped, same shape as other lanes) ---------------- */

    private fun jparse(text: String?): JsonElement? =
        if (text.isNullOrBlank()) null else runCatching { Json.parseToJsonElement(text) }.getOrNull()

    private fun JsonElement?.jobj(key: String): JsonObject? = (this as? JsonObject)?.get(key) as? JsonObject

    private fun JsonElement?.jarr(key: String): JsonArray? = (this as? JsonObject)?.get(key) as? JsonArray

    private fun JsonElement?.jstr(key: String): String? =
        ((this as? JsonObject)?.get(key) as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

    private fun headerMapOf(o: JsonObject?): Map<String, String> =
        o?.entries?.mapNotNull { (k, v) ->
            ((v as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content)?.let { k to it }
        }?.toMap() ?: emptyMap()

    /* ---------------- pure-Kotlin DEFLATE (gzip / zlib) — node:zlib replacement ---------------- */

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
        if (count[0] == n) return Huff(count, IntArray(0)) // degenerate — decode will fail if used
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

    /** zlib.gunzipSync port — requires the gzip magic, honors the 24MB cap. */
    private fun inflateGzip(data: ByteArray, cap: Int): ByteArray? = runCatching {
        if (data.size < 18) return@runCatching null
        if ((data[0].toInt() and 0xFF) != 0x1F || (data[1].toInt() and 0xFF) != 0x8B) return@runCatching null
        if ((data[2].toInt() and 0xFF) != 8) return@runCatching null
        val flags = data[3].toInt() and 0xFF
        var pos = 10
        if (flags and 0x04 != 0) {
            if (pos + 2 > data.size) return@runCatching null
            val xlen = (data[pos].toInt() and 0xFF) or ((data[pos + 1].toInt() and 0xFF) shl 8)
            pos += 2 + xlen
        }
        if (flags and 0x08 != 0) {
            while (pos < data.size && data[pos].toInt() != 0) pos++
            pos++
        }
        if (flags and 0x10 != 0) {
            while (pos < data.size && data[pos].toInt() != 0) pos++
            pos++
        }
        if (flags and 0x02 != 0) pos += 2
        if (pos >= data.size) return@runCatching null
        inflateRaw(data, pos, cap)
    }.getOrNull()

    /** zlib.inflateSync port — zlib (0x78 xx) wrapper only. */
    private fun inflateZlib(data: ByteArray, cap: Int): ByteArray? = runCatching {
        if (data.size < 3) return@runCatching null
        val cmf = data[0].toInt() and 0xFF
        val flg = data[1].toInt() and 0xFF
        if ((cmf and 0x0F) != 8) return@runCatching null
        if (((cmf shl 8) or flg) % 31 != 0) return@runCatching null
        inflateRaw(data, 2, cap)
    }.getOrNull()

    /* ---------------- body decoding (decodeBody port) ---------------- */

    private fun xorDecode(buf: ByteArray, key: ByteArray): ByteArray =
        ByteArray(buf.size) { (buf[it].toInt() xor key[it % key.size].toInt()).toByte() }

    private fun decodeBody(buf: ByteArray, encoding: String): String {
        if (buf.isEmpty()) return ""
        if (buf.size > 6 * 1024 * 1024) return "" // refuse huge bodies outright
        val b0 = buf[0].toInt() and 0xFF
        val b1 = if (buf.size > 1) buf[1].toInt() and 0xFF else -1
        var data = buf
        runCatching {
            data = when {
                encoding == "gzip" || (b0 == 0x1F && b1 == 0x8B) -> inflateGzip(buf, MAX_DECOMPRESSED) ?: buf
                // "br": brotli is not decodable in commonMain (no pure-Kotlin brotli);
                // engines driven here never negotiate br — keep raw, matching the
                // TS behavior of failing over to the XOR/gzip path.
                encoding == "br" -> buf
                encoding == "deflate" || (b0 == 0x78 && (b1 == 156 || b1 == 1 || b1 == 218)) ->
                    inflateZlib(buf, MAX_DECOMPRESSED) ?: buf
                else -> buf
            }
        }
        val d0 = if (data.isNotEmpty()) data[0].toInt() and 0xFF else -1
        if (d0 == 123 || d0 == 91) return data.decodeToString() // plain JSON
        return runCatching { inflateGzip(xorDecode(data, XOR_KEY), MAX_DECOMPRESSED)?.decodeToString() }
            .getOrElse {
                // latin1-ish fallback (data.toString("latin1") parity)
                buildString { for (b in data) append((b.toInt() and 0xFF).toChar()) }
            } ?: ""
    }

    private fun fixLeadingSlashes(s: String): String =
        Regex("^(https?://)/+", RegexOption.IGNORE_CASE).replace(s) { m -> m.groupValues[1] }

    /* ---------------- API cascade (miruroJson port) ---------------- */

    private suspend fun miruroJson(path: String, timeoutMs: Long = 15_000): JsonElement? {
        for (base in BASES) {
            val result = withTimeoutOrNull(timeoutMs) {
                runCatching {
                    val r = Http.client.get("$base$path") {
                        header("User-Agent", PROVIDER_UA)
                        header("Accept", "application/json, text/plain, */*")
                        header("Accept-Language", "en-US,en;q=0.9")
                        header("Origin", base)
                        header("Referer", "$base/")
                        header("sec-fetch-site", "same-origin")
                        timeout { requestTimeoutMillis = timeoutMs }
                    }
                    val st = r.status.value
                    val buf = if (st < 400) runCatching { r.bodyAsBytes() }.getOrDefault(ByteArray(0)) else ByteArray(0)
                    st to buf
                }.getOrDefault(0 to ByteArray(0))
            } ?: continue
            val (st, buf) = result
            if (st >= 400) continue
            val text = decodeBody(buf, if (buf.size > 1 && (buf[0].toInt() and 0xFF) == 0x1F) "gzip" else "")
            if (text.isEmpty() || text.contains("Just a moment") || text.contains("cf-chl")) continue
            val parsed = jparse(text) ?: continue
            return parsed
        }
        return null
    }

    /* ---------------- lane ---------------- */

    suspend fun servers(anilistId: Int, titles: List<String>, ep: Int, dub: Boolean): List<ResolvedServer> {
        val cacheKey = "miruro:$anilistId:$ep:${if (dub) "d" else "s"}"
        @Suppress("UNCHECKED_CAST")
        val cached = cacheGet(cacheKey) as? List<ResolvedServer>
        if (cached != null) return cached
        val servers = mutableListOf<ResolvedServer>()
        return runCatching {
            val search = miruroJson("/api/v1/anime?q=${urlEncode(titles.firstOrNull() ?: "")}&limit=15&is_adult=false")
                ?: return@runCatching servers.toList()
            val items: List<JsonElement> = when {
                search is JsonArray -> search
                else -> search.jarr("results") ?: search.jarr("data") ?: emptyList()
            }
            val hit = items.firstOrNull { el -> el.jstr("anilistId") == anilistId.toString() }
                ?: items.firstOrNull { el ->
                    val en = el.jobj("title")?.jstr("english")?.lowercase() ?: ""
                    val ro = el.jobj("title")?.jstr("romaji")?.lowercase() ?: ""
                    titles.any { t -> en == t.lowercase() || ro == t.lowercase() }
                }
            val miruroId = hit?.jstr("id")?.takeIf { it.isNotEmpty() } ?: return@runCatching servers.toList()
            val play = miruroJson("/api/v1/anime/${urlEncode(miruroId)}/episodes/$ep/play")
                ?: return@runCatching servers.toList()
            val tracks = play.jarr("tracks") ?: emptyList()
            if (tracks.isEmpty()) return@runCatching servers.toList()
            for (trackEl in tracks) {
                val track = trackEl as? JsonObject ?: continue
                val trackName = (track.jstr("track") ?: "").lowercase()
                if (dub != (trackName == "dub")) continue
                for (providerEl in track.jarr("providers") ?: emptyList()) {
                    val provider = providerEl as? JsonObject ?: continue
                    val subtitles = (provider.jarr("subtitles") ?: emptyList()).mapNotNull { s ->
                        val file = s.jstr("file")?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                        val format = s.jstr("format") ?: ""
                        if (format != "vtt" && format != "srt") return@mapNotNull null
                        SubTrack(
                            s.jstr("label")?.takeIf { it.isNotEmpty() }
                                ?: s.jstr("language")?.takeIf { it.isNotEmpty() }
                                ?: "Subtitle",
                            fixLeadingSlashes(file),
                        )
                    }
                    for (serverEl in provider.jarr("servers") ?: emptyList()) {
                        val server = serverEl as? JsonObject ?: continue
                        for (streamEl in server.jarr("streams") ?: emptyList()) {
                            val stream = streamEl as? JsonObject ?: continue
                            val rawUrl = stream.jstr("url")?.takeIf { it.isNotEmpty() } ?: continue
                            val format = (stream.jstr("format") ?: "").lowercase()
                            if (format != "hls" && format != "mp4") continue
                            val url = fixLeadingSlashes(rawUrl)
                            val name = provider.jstr("provider")?.takeIf { it.isNotEmpty() }
                                ?: server.jstr("server")?.takeIf { it.isNotEmpty() }
                                ?: "Miruro"
                            servers.add(
                                ResolvedServer(
                                    id = "miruro:${provider.jstr("provider") ?: ""}:${server.jstr("server") ?: ""}:$trackName:${servers.size}",
                                    label = "$name ${stream.jstr("quality") ?: ""}".trim() + if (trackName == "dub") " Dub" else "",
                                    group = "Miruro",
                                    quality = stream.jstr("quality") ?: "auto",
                                    url = url,
                                    type = if (format == "hls") "hls" else "mp4",
                                    headers = headerMapOf(server.jobj("headers")),
                                    subtitles = subtitles,
                                )
                            )
                        }
                    }
                }
            }
            if (servers.isNotEmpty()) cacheSet(cacheKey, servers.toList(), 180_000L)
            servers.toList()
        }.getOrDefault(emptyList())
    }
}
