package com.arcane.data.providers

import com.arcane.core.net.Http
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.header
import io.ktor.client.request.setBody
import io.ktor.client.plugins.timeout
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText

/**
 * Cloudflare-aware fetch for the provider lanes — native port of
 * lib/server/cfhttp.ts.
 *
 * · Complete Chrome 124 header set (got-scraping parity) so header
 *   fingerprint checks pass.
 * · Per-origin cookie jar: cf_clearance + session cookies persist per host
 *   for 6h (a stale clearance is worse than a fresh 403).
 * · Challenge detection by body ("Just a moment" / "Attention Required")
 *   and by 403/503 status, with one automatic re-entry retry.
 */

const val CF_UA: String =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

private const val CHROME_UA_AND: String = PROVIDER_UA

/** Complete Chrome 124 header set (same shape as cfhttp.ts chromeHeaders). */
fun chromeHeaders(extra: Map<String, String> = emptyMap(), referer: String? = null): MutableMap<String, String> {
    val h = linkedMapOf(
        "User-Agent" to CF_UA,
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,image/apng,*/*;q=0.8,application/signed-exchange;v=b3;q=0.7",
        "Accept-Language" to "en-US,en;q=0.9",
        "Cache-Control" to "no-cache",
        "Pragma" to "no-cache",
        "sec-ch-ua" to "\"Chromium\";v=\"124\", \"Google Chrome\";v=\"124\", \"Not.A/Brand\";v=\"99\"",
        "sec-ch-ua-mobile" to "?0",
        "sec-ch-ua-platform" to "\"Windows\"",
        "Sec-Fetch-Dest" to "document",
        "Sec-Fetch-Mode" to "navigate",
        "Sec-Fetch-Site" to if (referer != null) "same-origin" else "none",
        "Sec-Fetch-User" to "?1",
        "Upgrade-Insecure-Requests" to "1",
    )
    if (referer != null) h["Referer"] = referer
    h.putAll(extra)
    return h
}

/** Chrome-on-Android header set — many mobile-first lanes prefer it. */
fun chromeMobileHeaders(extra: Map<String, String> = emptyMap(), referer: String? = null): MutableMap<String, String> {
    val h = linkedMapOf(
        "User-Agent" to CHROME_UA_AND,
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8",
        "Accept-Language" to "en-US,en;q=0.9",
        "Sec-Fetch-Dest" to "document",
        "Sec-Fetch-Mode" to "navigate",
        "Sec-Fetch-Site" to if (referer != null) "same-origin" else "none",
        "Upgrade-Insecure-Requests" to "1",
    )
    if (referer != null) h["Referer"] = referer
    h.putAll(extra)
    return h
}

/* ---------------- per-origin cookie jar (in-memory, 6h TTL) ---------------- */

private object CookieJar {
    private val jars = HashMap<String, MutableMap<String, String>>()
    private val at = HashMap<String, Long>()

    fun get(host: String): MutableMap<String, String> {
        val stamp = at[host] ?: 0L
        val jar = jars[host]
        if (jar != null && nowMs() - stamp < 6 * 60 * 60 * 1000L) return jar
        jars.remove(host); at.remove(host)
        val fresh = linkedMapOf<String, String>()
        jars[host] = fresh; at[host] = nowMs()
        return fresh
    }

    fun store(host: String, setCookies: List<String>) {
        if (setCookies.isEmpty()) return
        val jar = get(host)
        for (raw in setCookies) {
            val first = raw.split(";").firstOrNull()?.trim() ?: continue
            val idx = first.indexOf('=')
            if (idx <= 0) continue
            val name = first.substring(0, idx).trim()
            val value = first.substring(idx + 1).trim()
            if (name.isNotEmpty() && value.isNotEmpty() && !name.equals("expires", true) && !name.equals("max-age", true)) {
                jar[name] = value
            }
        }
    }

    fun header(host: String): String? {
        val jar = get(host)
        if (jar.isEmpty()) return null
        return jar.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }
}

private fun hostOf(url: String): String = ParsedUrl.parse(url)?.host ?: url

/** True when the response body/status is a Cloudflare challenge. */
private fun isChallenge(status: Int, body: String): Boolean {
    if (status == 403 || status == 503 || status == 429) return true
    val b = body.take(4000)
    return b.contains("Just a moment") || b.contains("Attention Required") ||
        b.contains("cf-browser-verification") || b.contains("challenge-platform")
}

private suspend fun cfGetRaw(
    url: String,
    headers: Map<String, String>,
    timeoutMs: Long,
): Pair<Int, String> {
    val host = hostOf(url)
    val h = headers.toMutableMap()
    CookieJar.header(host)?.let { h["Cookie"] = it }
    // capture Set-Cookie through a HEAD-less trick: Ktor bodies don't expose
    // headers here, so wrap: perform the request manually
    val resp = Http.client.get(url) {
        h.forEach { (k, v) -> header(k, v) }
        timeout { requestTimeoutMillis = timeoutMs }
    }
    val setCookies = resp.headers.getAll("Set-Cookie") ?: emptyList()
    if (setCookies.isNotEmpty()) CookieJar.store(host, setCookies)
    val text = resp.bodyAsTextSafe()
    return resp.status.value to text
}

private suspend fun io.ktor.client.statement.HttpResponse.bodyAsTextSafe(): String =
    try { bodyAsText() } catch (_: Throwable) { "" }

/** Cloudflare-aware GET returning the body; empty string on total failure. */
suspend fun cfGet(
    url: String,
    headers: Map<String, String> = emptyMap(),
    timeoutMs: Long = 20_000,
    referer: String? = null,
): String {
    val h = if (headers.isEmpty()) chromeHeaders(referer = referer) else headers.toMutableMap().apply {
        if (referer != null && !containsKey("Referer")) put("Referer", referer)
    }
    val host = hostOf(url)
    repeat(2) { attempt ->
        val (status, body) = runCatching { cfGetRaw(url, h, timeoutMs) }.getOrDefault(0 to "")
        if (body.isNotEmpty() && !isChallenge(status, body)) return body
        if (attempt == 1) return body
        // challenge — clear cookies for the host and retry once
        CookieJar.get(host).clear()
        kotlinx.coroutines.delay(900)
    }
    return ""
}

/** Cloudflare-aware GET returning (status, body). */
suspend fun cfGet2(
    url: String,
    headers: Map<String, String> = emptyMap(),
    timeoutMs: Long = 20_000,
): Pair<Int, String> {
    val h = if (headers.isEmpty()) chromeHeaders() else headers.toMutableMap()
    val host = hostOf(url)
    repeat(2) { attempt ->
        val (status, body) = runCatching { cfGetRaw(url, h, timeoutMs) }.getOrDefault(0 to "")
        if (body.isNotEmpty() && !isChallenge(status, body)) return status to body
        if (attempt == 1) return status to body
        CookieJar.get(host).clear()
        kotlinx.coroutines.delay(900)
    }
    return 0 to ""
}

/** Cloudflare-aware JSON GET — returns the raw text; caller parses. */
suspend fun cfJsonGet(
    url: String,
    headers: Map<String, String> = emptyMap(),
    timeoutMs: Long = 15_000,
    referer: String? = null,
): String {
    val h = headers.ifEmpty { chromeHeaders(
        extra = mapOf("Accept" to "application/json, text/plain, */*"),
        referer = referer,
    ) }.toMutableMap()
    h.putIfAbsent("Accept", "application/json, text/plain, */*")
    return cfGet(url, h, timeoutMs, referer)
}

/** Cloudflare-aware POST (form or JSON body). */
suspend fun cfPost(
    url: String,
    body: String,
    isJson: Boolean,
    headers: Map<String, String> = emptyMap(),
    timeoutMs: Long = 20_000,
    referer: String? = null,
): String {
    val h = headers.toMutableMap().apply {
        if (referer != null && !containsKey("Referer")) put("Referer", referer)
        putIfAbsent("Content-Type", if (isJson) "application/json" else "application/x-www-form-urlencoded")
        putIfAbsent("Accept", "application/json, text/plain, */*")
    }
    val host = hostOf(url)
    repeat(2) { attempt ->
        val resp = runCatching {
            Http.client.post(url) {
                h.forEach { (k, v) -> header(k, v) }
                CookieJar.header(host)?.let { header("Cookie", it) }
                setBody(body)
                timeout { requestTimeoutMillis = timeoutMs }
            }
        }.getOrNull() ?: return ""
        val setCookies = resp.headers.getAll("Set-Cookie") ?: emptyList()
        if (setCookies.isNotEmpty()) CookieJar.store(host, setCookies)
        val text = runCatching { resp.bodyAsText() }.getOrDefault("")
        val status = resp.status.value
        if (text.isNotEmpty() && !isChallenge(status, text)) return text
        if (attempt == 1) return text
        CookieJar.get(host).clear()
        kotlinx.coroutines.delay(900)
    }
    return ""
}

private fun <K, V> MutableMap<K, V>.putIfAbsent(k: K, v: V) {
    if (!containsKey(k)) put(k, v)
}
