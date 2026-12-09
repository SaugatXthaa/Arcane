package com.arcane.data.providers

import kotlinx.serialization.Serializable

/**
 * On-device provider engine — the native port of ARCANE's server-side
 * resolver (lib/server). Every lane scrapes its source DIRECTLY from the
 * device: no serverless proxy, no 502/507.
 *
 * commonMain-safe: pure Kotlin only (no java.* — this code also compiles
 * for iOS via Kotlin/Native).
 */

/** Chrome-on-Android UA used by every lane (same as lib/server/util.ts). */
const val PROVIDER_UA: String =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Mobile Safari/537.36"

@Serializable
data class SubTrack(val label: String, val url: String)

@Serializable
data class SkipWindow(val start: Long, val end: Long)

/** One playable server produced by a provider lane. */
@Serializable
data class ResolvedServer(
    val id: String,
    val label: String,
    val group: String,
    val quality: String = "auto",
    val url: String,
    val type: String = "hls",           // "hls" | "mp4"
    val audio: String? = null,          // "sub" | "hardsub" | "dub"
    val validated: Boolean = false,
    val headers: Map<String, String> = emptyMap(),
    val meta: Map<String, String> = emptyMap(),
    val subtitles: List<SubTrack> = emptyList(),
    val intro: SkipWindow? = null,
    val outro: SkipWindow? = null,
)

/** Minimal AniList media info needed by the lanes (resolve.ts MediaLite). */
data class MediaLite(
    val id: Int,
    val idMal: Int?,
    val format: String?,
    val titleRomaji: String,
    val titleEnglish: String?,
    val titlePreferred: String?,
    val seasonYear: Int?,
    val episodes: Int?,
    val genres: List<String> = emptyList(),
) {
    fun titles(): List<String> = listOf(titleEnglish, titleRomaji, titlePreferred)
        .mapNotNull { it?.trim() }
        .filter { it.isNotBlank() }
        .distinct()
}

/* ---------------- base64 + url encode/decode (pure Kotlin) ---------------- */

private const val B64_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

fun b64encode(s: String): String {
    val bytes = s.encodeToByteArray()
    val out = StringBuilder()
    var i = 0
    while (i < bytes.size) {
        val b0 = bytes[i].toInt() and 0xFF
        val b1 = if (i + 1 < bytes.size) bytes[i + 1].toInt() and 0xFF else 0
        val b2 = if (i + 2 < bytes.size) bytes[i + 2].toInt() and 0xFF else 0
        val triple = (b0 shl 16) or (b1 shl 8) or b2
        out.append(B64_CHARS[(triple shr 18) and 0x3F])
        out.append(B64_CHARS[(triple shr 12) and 0x3F])
        out.append(if (i + 1 < bytes.size) B64_CHARS[(triple shr 6) and 0x3F] else '=')
        out.append(if (i + 2 < bytes.size) B64_CHARS[triple and 0x3F] else '=')
        i += 3
    }
    return out.toString()
}

fun b64decode(s: String): String {
    val src = s.trim().replace("=", "")
    val out = ByteArray(src.length * 6 / 8)
    var outIdx = 0
    var buffer = 0
    var bits = 0
    for (c in src) {
        val v = when (c) {
            in 'A'..'Z' -> c - 'A'
            in 'a'..'z' -> c - 'a' + 26
            in '0'..'9' -> c - '0' + 52
            '+' -> 62
            '/' -> 63
            '-' -> 62
            '_' -> 63
            else -> continue
        }
        buffer = (buffer shl 6) or v
        bits += 6
        if (bits >= 8) {
            bits -= 8
            if (outIdx < out.size) out[outIdx++] = ((buffer shr bits) and 0xFF).toByte()
        }
    }
    return out.decodeToString()
}

fun b64urldecode(s: String): String = b64decode(s.replace('-', '+').replace('_', '/'))

fun hexToBytes(hex: String): ByteArray {
    val clean = hex.trim().removePrefix("0x")
    val out = ByteArray(clean.length / 2)
    for (i in out.indices) {
        out[i] = clean.substring(i * 2, i * 2 + 2).toIntOrNull(16)?.toByte() ?: 0
    }
    return out
}

fun urlEncode(s: String): String {
    val allowed = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_.~"
    val sb = StringBuilder()
    for (b in s.encodeToByteArray()) {
        val c = b.toInt() and 0xFF
        val ch = c.toChar()
        if (allowed.indexOf(ch) >= 0) sb.append(ch)
        else {
            sb.append('%')
            val hex = c.toString(16).uppercase()
            if (hex.length < 2) sb.append('0')
            sb.append(hex)
        }
    }
    return sb.toString()
}

fun urlDecode(s: String): String {
    val replaced = s.replace('+', ' ')
    val out = StringBuilder()
    var i = 0
    while (i < replaced.length) {
        val c = replaced[i]
        if (c == '%' && i + 2 < replaced.length) {
            val hex = replaced.substring(i + 1, i + 3)
            val v = hex.toIntOrNull(16)
            if (v != null) { out.append(v.toByte().toInt().toChar()); i += 3; continue }
        }
        out.append(c); i++
    }
    return out.toString()
}

/** Minimal URL parser for commonMain (no java.net.URI). */
data class ParsedUrl(val scheme: String, val host: String, val path: String, val query: String) {
    companion object {
        fun parse(raw: String): ParsedUrl? {
            val m = Regex("^(\\w+)://([^/?#]+)([^?#]*)\\??([^#]*)").find(raw.trim()) ?: return null
            val g = m.groupValues
            return ParsedUrl(g[1], g[2], g[3].ifEmpty { "/" }, g[4])
        }
    }
    fun param(name: String): String? =
        query.split('&').firstOrNull { it.substringBefore('=') == name }?.substringAfter('=')
}

/* ---------------- in-memory cache (bounded, TTL) ---------------- */

internal object MemCache {
    private val map = LinkedHashMap<String, Pair<Long, Any?>>()
    private const val MAX = 500

    fun get(key: String): Any? {
        val hit = map[key] ?: return null
        if (nowMs() > hit.first) { map.remove(key); return null }
        return hit.second
    }

    fun set(key: String, value: Any?, ttlMs: Long) {
        if (map.size >= MAX) {
            val iter = map.entries.iterator()
            repeat(MAX / 3) { if (iter.hasNext()) { iter.next(); iter.remove() } }
        }
        map[key] = nowMs() + ttlMs to value
    }
}

/** Monotonic wall clock in ms (commonMain-safe via com.arcane.core.Clock). */
expect fun nowMs(): Long

fun cacheGet(key: String): Any? = MemCache.get(key)
fun cacheSet(key: String, value: Any?, ttlMs: Long) = MemCache.set(key, value, ttlMs)

/* ---------------- title similarity (util.ts port) ---------------- */

private fun normTitle(s: String): String =
    s.lowercase().replace(Regex("[×xX]"), "x").replace(Regex("[^a-z0-9]+"), "")

/** 0..1 — exact 1, prefix 0.9, contains 0.75, else 4-gram Dice overlap. */
fun similarity(a: String, b: String): Double {
    val na = normTitle(a); val nb = normTitle(b)
    if (na.isEmpty() || nb.isEmpty()) return 0.0
    if (na == nb) return 1.0
    if (na.length >= 4 && nb.length >= 4 && (na.startsWith(nb) || nb.startsWith(na))) return 0.9
    if (na.contains(nb) || nb.contains(na)) return 0.75
    val ga = na.chunked(4).toMutableSet()
    val gb = nb.chunked(4).toMutableSet()
    var hits = 0
    for (g in gb) if (ga.contains(g)) hits++
    return (2.0 * hits) / ((ga.size + gb.size).coerceAtLeast(1))
}

/** Best similarity between a candidate title and any known title. */
fun bestSimilarity(candidate: String, titles: List<String>): Double =
    titles.maxOfOrNull { similarity(candidate, it) } ?: 0.0

fun levenshtein(a: String, b: String): Int {
    if (a == b) return 0
    if (a.isEmpty()) return b.length
    if (b.isEmpty()) return a.length
    var prev = IntArray(b.length + 1) { it }
    for (i in a.indices) {
        val cur = IntArray(b.length + 1)
        cur[0] = i + 1
        for (j in b.indices) {
            val cost = if (a[i] == b[j]) 0 else 1
            cur[j + 1] = minOf(cur[j] + 1, prev[j + 1] + 1, prev[j] + cost)
        }
        prev = cur
    }
    return prev[b.length]
}

fun fuzzyEquals(a: String, b: String, threshold: Int = 3): Boolean {
    val na = normTitle(a); val nb = normTitle(b)
    if (na == nb) return true
    if (levenshtein(na, nb) <= threshold) return true
    return bestSimilarity(na, listOf(nb)) >= 0.9
}

/* ---------------- helpers shared by lanes ---------------- */

/** Look for a JSON array/object starting at [start] (bracket matching). */
fun extractBalancedJson(text: String, start: Int): String? {
    if (start >= text.length) return null
    val open = text[start]
    val close = if (open == '{') '}' else if (open == '[') ']' else return null
    var depth = 0
    var inStr = false
    var esc = false
    for (i in start until text.length) {
        val c = text[i]
        if (inStr) {
            if (esc) esc = false
            else if (c == '\\') esc = true
            else if (c == '"') inStr = false
        } else when (c) {
            '"' -> inStr = true
            open -> depth++
            close -> { depth--; if (depth == 0) return text.substring(start, i + 1) }
        }
    }
    return null
}

/** Regex helper returning first match group or null. */
fun Regex.firstGroup(text: String, group: Int = 1): String? =
    find(text)?.groupValues?.getOrNull(group)

fun Regex.allGroups(text: String, group: Int = 1): List<String> =
    findAll(text).mapNotNull { it.groupValues.getOrNull(group) }.toList()

/** Unescape common JS string escapes found inside scraped sources. */
fun jsUnescape(s: String): String = s
    .replace("\\/", "/")
    .replace("\\\"", "\"")
    .replace("\\'", "'")
    .replace("\\\\", "\\")
