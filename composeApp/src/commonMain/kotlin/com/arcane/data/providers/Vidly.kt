package com.arcane.data.providers

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Vidly lane (vidly.pro) — permanent port of the dango Vidly provider
 * (registry v76, vidly-1.0.0.mjs), anime-only.
 *
 *   https://vidly.pro/anime/{anilistId}/{ep}/{sub|dub}  → page embeds a
 *   sealed payload `v1.<data>` per stream; the seal is a custom
 *   FNV/xor-shift stream cipher keyed with TR_SECRET + the payload nonce —
 *   ported byte-for-byte below. The unsealed JSON carries per-quality HLS
 *   sources + subtitles for the requested audio language.
 */
object Vidly {

    private const val SITE = "https://vidly.pro"
    private const val TR_SECRET = "vY7#qL2!mZ9@wK4\$"

    /* ---------------- entry point ---------------- */

    suspend fun servers(m: MediaLite, ep: Int): List<ResolvedServer> {
        val anilistId = m.id
        return runCatching {
            val cacheKey = "vidly:$anilistId:$ep"
            (cacheGet(cacheKey) as? List<*>)?.filterIsInstance<ResolvedServer>()
                ?.takeIf { it.isNotEmpty() }?.let { return it }
            // Promise.all([sub, dub]) — both audio lanes in parallel
            val (sub, dub) = coroutineScope {
                val a = async { runCatching { tryFetchStream(anilistId, ep, "sub") }.getOrDefault(emptyList<ResolvedServer>()) }
                val b = async { runCatching { tryFetchStream(anilistId, ep, "dub") }.getOrDefault(emptyList<ResolvedServer>()) }
                a.await() to b.await()
            }
            val out = sub + dub
            if (out.isNotEmpty()) cacheSet(cacheKey, out, 3 * 60 * 1000L)
            out
        }.getOrDefault(emptyList())
    }

    /* ---------------- page → sealed payload ---------------- */

    private suspend fun tryFetchStream(anilistId: Int, ep: Int, mode: String): List<ResolvedServer> {
        val pageUrl = "$SITE/anime/$anilistId/$ep/$mode"
        val page = withTimeoutOrNull(15_000) {
            cfGet(
                pageUrl,
                chromeHeaders(mapOf("User-Agent" to PROVIDER_UA, "Accept" to "text/html,*/*"), referer = "$SITE/"),
                20_000,
            )
        } ?: return emptyList()
        if (page.isEmpty()) return emptyList()
        val data = sealedStreams(page) ?: return emptyList()
        val streams = data["streams"] as? JsonArray ?: return emptyList()
        val out = mutableListOf<ResolvedServer>()
        for (stream in streams.take(3)) {
            val o = stream as? JsonObject ?: continue
            val url = (o["url"] as? JsonPrimitive)?.contentOrNull ?: continue
            if (!isHttpUrl(url)) continue
            val subtitles = ((o["subtitles"] as? JsonArray) ?: JsonArray(emptyList())).mapNotNull { st ->
                val so = st as? JsonObject ?: return@mapNotNull null
                val su = (so["url"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
                if (!isHttpUrl(su)) return@mapNotNull null
                SubTrack(
                    (so["label"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }
                        ?: (so["lang"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }
                        ?: "English",
                    su,
                )
            }
            out.add(
                ResolvedServer(
                    id = "vidly:$anilistId:$ep:$mode:${out.size}",
                    label = "Vidly ${if (mode == "dub") "Dub" else "Sub"}",
                    group = "Vidly",
                    quality = (o["quality"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() } ?: "auto",
                    url = url,
                    type = if (url.contains(".m3u8")) "hls" else "mp4",
                    audio = if (mode == "dub") "dub" else "sub",
                    headers = mapOf("User-Agent" to PROVIDER_UA, "Referer" to "$SITE/", "Origin" to SITE),
                    subtitles = subtitles,
                ),
            )
        }
        return out
    }

    private fun isHttpUrl(u: String): Boolean =
        Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(u)

    private fun sealedStreams(html: String): JsonObject? {
        for (m in Regex("v1\\.[a-zA-Z0-9_-]+").findAll(html)) {
            val data = unseal(m.value) ?: continue
            val streams = data["streams"] as? JsonArray
            if (streams != null && streams.isNotEmpty()) return data
        }
        return null
    }

    /**
     * FNV/xor-shift stream cipher — byte-for-byte port of the provider's
     * unseal(): the payload is `v1.` + base64url(nonce(12) + cipher(data));
     * 4 FNV-1a hashes over TR_SECRET and the nonce seed an s/n/l/a xor-shift
     * rotation that emits one 32-bit keystream word per 4 data bytes.
     */
    private fun unseal(payload: String): JsonObject? {
        return runCatching {
            val b64 = payload.substring(3).replace('-', '+').replace('_', '/')
            val raw = b64DecodeBytes(b64)
            val data = raw.copyOfRange(12, raw.size)
            val nonce = raw.copyOfRange(0, 12)
            val keys = IntArray(4) { i ->
                var h: Int = 0x811C9DC5.toInt() xor (0x9E3779B9.toInt() * i)
                for (ch in TR_SECRET) h = (h xor ch.code) * 0x1000193
                for (x in nonce) h = (h xor (x.toInt() and 0xFF)) * 0x1000193
                h
            }
            var s = keys[0]
            var n = keys[1]
            var l = keys[2]
            var a = keys[3]
            var r = 0
            for (i in data.indices) {
                if ((i and 3) == 0) {
                    // JS: let t = ((s >>>= 0) + (n >>>= 0)) | 0;
                    //     s = n ^ (n >>> 9);  n = (l + (l << 3)) | 0;
                    //     l = ((l = (l << 21) | (l >>> 11)) + (t = (t + (a = (a + 1) | 0)) | 0)) | 0;
                    //     r = t >>> 0;
                    val t = s + n
                    s = n xor (n ushr 9)
                    n = l + (l shl 3)
                    l = (l shl 21) or (l ushr 11)
                    a += 1
                    val t2 = t + a
                    l += t2
                    r = t2
                }
                data[i] = (data[i].toInt() xor ((r ushr ((i and 3) * 8)) and 0xFF)).toByte()
            }
            Json.parseToJsonElement(data.decodeToString()) as? JsonObject
        }.getOrNull()
    }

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
}
