package com.arcane.core.net

import io.ktor.client.*
import io.ktor.client.engine.*
import io.ktor.client.plugins.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

expect fun createPlatformHttpClientEngineFactory(): HttpClientEngineFactory<*>

/**
 * Deployed site origin that carries the server-side relay routes
 * (/api/anilist, /api/mangadex, /api/streams, /api/proxy, /api/mangadex-img).
 * The native app uses these as fallback lanes whenever a device's direct
 * upstream connection fails (carrier DNS, regional blocks, WAFs) — the same
 * reason the web app routes its own catalog traffic through this origin.
 */
const val SITE_ORIGIN = "https://anime-app-l6v5.zai-ai.site"

/** Shared HTTP client — long timeouts, redirects, browser-like defaults. */
object Http {
    val client: HttpClient = HttpClient(createPlatformHttpClientEngineFactory()) {
        expectSuccess = false
        followRedirects = true
        install(HttpTimeout) {
            requestTimeoutMillis = 60_000
            connectTimeoutMillis = 20_000
            socketTimeoutMillis = 60_000
        }
        BrowserUserAgent()
    }

    // HARD WALL-CLOCK CAPS (the "skeleton forever / Starting playback forever"
    // killer): the engine-level HttpTimeout plugin is not guaranteed to cover
    // every stall phase (DNS, TLS, redirect chains) on every platform engine,
    // so every call is additionally wrapped in a coroutine withTimeout. A call
    // can now NEVER outlive its budget on Android OR iOS — it either returns
    // or throws (callers runCatching → fallback lanes kick in).

    suspend fun text(
        url: String,
        headers: Map<String, String> = emptyMap(),
        timeoutMs: Long = 20_000,
        userAgent: String? = null,
    ): String = withTimeout(timeoutMs + 3_000) {
        client.get(url) {
            headers.forEach { (k, v) -> this.header(k, v) }
            userAgent?.let { this.userAgent(it) }
            timeout { requestTimeoutMillis = timeoutMs }
        }.bodyAsText()
    }

    suspend fun bytes(
        url: String,
        headers: Map<String, String> = emptyMap(),
        timeoutMs: Long = 30_000,
    ): ByteArray = withTimeout(timeoutMs + 3_000) {
        client.get(url) {
            headers.forEach { (k, v) -> this.header(k, v) }
            timeout { requestTimeoutMillis = timeoutMs }
        }.bodyAsBytes()
    }

    suspend fun status(
        url: String,
        headers: Map<String, String> = emptyMap(),
        timeoutMs: Long = 12_000,
    ): Int = withTimeout(timeoutMs + 3_000) {
        client.get(url) {
            headers.forEach { (k, v) -> this.header(k, v) }
            timeout { requestTimeoutMillis = timeoutMs }
        }.status.value
    }

    suspend fun post(
        url: String,
        body: String,
        headers: Map<String, String> = emptyMap(),
        timeoutMs: Long = 25_000,
    ): String = withTimeout(timeoutMs + 5_000) {
        client.post(url) {
            headers.forEach { (k, v) -> this.header(k, v) }
            if (!headers.containsKey("Content-Type")) header("Content-Type", "application/json")
            setBody(body)
            timeout { requestTimeoutMillis = timeoutMs }
        }.bodyAsText()
    }
}

/** True when the throwable is a coroutine timeout (hard cap or engine). */
fun isTimeout(t: Throwable): Boolean =
    t is TimeoutCancellationException || t.cause is TimeoutCancellationException
