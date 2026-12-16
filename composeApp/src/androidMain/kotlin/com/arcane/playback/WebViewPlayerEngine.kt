package com.arcane.playback

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.arcane.ArcaneApp
import com.arcane.player.BasePlayerEngine
import com.arcane.player.PlayerSource
import com.arcane.player.PlayerState
import com.arcane.player.WebPlayerEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.InputStream

/**
 * The :ytplayer web player engine — the bundled YouTube-replica player
 * (assets/webplayer/) rendered in a WebView. Replaces the ExoPlayer engine
 * permanently: all playback (HLS via hls.js with the native fallback, MP4),
 * quality selection, captions, gestures and settings live in the web player.
 *
 * The engine's job is the bridge:
 *  - setSource/play/seek/speed/quality... → window.ARCANE_NATIVE.cmd(json)
 *  - state/actions/events                → ArcaneHost.postMessage(json)
 *  - provider headers (Referer/UA) are injected by intercepting the media
 *    requests (without them most provider CDNs answer 403) and CORS headers
 *    are added so hls.js's fetch loader can read the streams.
 */
class WebViewPlayerEngine(context: Context) : BasePlayerEngine() {

    private companion object {
        const val PLAYER_URL = "file:///android_asset/webplayer/index.html"
        const val DEFAULT_TRANSPORT_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 Chrome/140 Mobile Safari/537.36"
    }

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var currentSource: PlayerSource? = null
    private val pendingCmds = ArrayDeque<String>()
    private var pageReady = false
    private var released = false

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var focusRequest: AudioFocusRequest? = null
    private var hasFocus = false

    val webView: WebView = createWebView(context)

    /* ---------------- WebView bootstrap ---------------- */

    @SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
    private fun createWebView(context: Context): WebView {
        val wv = WebView(context)
        wv.setBackgroundColor(android.graphics.Color.BLACK)
        wv.setLayerType(android.view.View.LAYER_TYPE_HARDWARE, null)
        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            // The player autoplays like YouTube; the user-gesture gate is off.
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = true
            allowContentAccess = true
            // Offline episodes play from app-private files (file:// + hls.js)
            @Suppress("DEPRECATION")
            allowFileAccessFromFileURLs = true
            @Suppress("DEPRECATION")
            allowUniversalAccessFromFileURLs = true
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            cacheMode = WebSettings.LOAD_DEFAULT
            useWideViewPort = true
            loadWithOverviewMode = false
            // The replica's UA for the page itself; stream headers are set
            // per-request in shouldInterceptRequest.
            userAgentString = DEFAULT_TRANSPORT_UA
        }
        wv.addJavascriptInterface(Bridge(), "ArcaneHost")
        wv.webViewClient = StreamClient()
        wv.webChromeClient = object : android.webkit.WebChromeClient() {}
        wv.loadUrl(PLAYER_URL)
        return wv
    }

    /* ---------------- bridge: JS → native ---------------- */

    private inner class Bridge {
        @JavascriptInterface
        fun postMessage(json: String) {
            handleJsMessage(json)
        }
    }

    private fun handleJsMessage(json: String) {
        val obj = try {
            JSONObject(json)
        } catch (_: Exception) {
            return
        }
        when (obj.optString("type")) {
            "ready" -> {
                pageReady = true
                tryEmit(WebPlayerEvent.Ready)
                // flush everything the native side sent before the bundle
                // finished loading (evaluateJavascript races the page)
                while (pendingCmds.isNotEmpty()) {
                    pendingCmds.removeFirstOrNull()?.let { cmd(it) }
                }
            }
            "state" -> {
                update {
                    it.copy(
                        playing = obj.optBoolean("playing", false),
                        buffering = obj.optBoolean("buffering", false),
                        positionMs = obj.optLong("positionMs", 0L),
                        durationMs = obj.optLong("durationMs", 0L),
                        bufferedMs = obj.optLong("bufferedMs", 0L),
                        ended = obj.optBoolean("ended", false),
                        error = obj.optString("error", "").ifEmpty { null },
                        speed = obj.optDouble("speed", 1.0).toFloat(),
                        quality = obj.optString("quality", "auto"),
                        qualities = optStringList(obj, "qualities").ifEmpty {
                            listOf("auto", "1080p", "720p", "480p", "360p")
                        },
                        muted = obj.optBoolean("muted", false),
                        volume = obj.optDouble("volume", 1.0).toFloat(),
                        loop = obj.optBoolean("loop", false),
                        subtitleTracks = optStringList(obj, "subtitleTracks")
                            .ifEmpty { listOf("off") },
                        selectedSubtitle = obj.optString("selectedSubtitle", "off"),
                        audioTracks = optStringList(obj, "audioTracks"),
                        selectedAudioTrack = obj.optString("selectedAudio", "").ifEmpty { null },
                        pipActive = _state.value.pipActive,
                        fullscreen = obj.optBoolean("fullscreen", false),
                    )
                }
                val w = obj.optInt("videoW", 0)
                val h = obj.optInt("videoH", 0)
                if (w > 0 && h > 0) {
                    update { it.copy(videoW = w, videoH = h) }
                }
                if (obj.optBoolean("playing", false)) requestAudioFocus() else abandonAudioFocus()
            }
            "action" -> {
                val action = obj.optString("action", "")
                if (action.isNotEmpty()) {
                    tryEmit(WebPlayerEvent.Action(action, obj.optString("value", "").ifEmpty { null }))
                }
            }
            "fullscreen" -> {
                tryEmit(
                    WebPlayerEvent.Fullscreen(
                        obj.optBoolean("on", false),
                        obj.optString("orientation", "portrait"),
                    )
                )
            }
            "gesture" -> {
                tryEmit(
                    WebPlayerEvent.Gesture(
                        obj.optString("kind", "brightness"),
                        obj.optDouble("value", 0.0).toFloat(),
                    )
                )
            }
            "progressSave" -> {
                tryEmit(
                    WebPlayerEvent.ProgressSave(
                        obj.optLong("positionMs", 0L),
                        obj.optLong("durationMs", 0L),
                    )
                )
            }
            "haptic" -> tryEmit(WebPlayerEvent.Haptic)
            "error" -> {
                val msg = obj.optString("message", "Stream error")
                update { it.copy(error = msg, buffering = false) }
                tryEmit(WebPlayerEvent.StreamError(msg))
            }
        }
    }

    private fun optStringList(obj: JSONObject, key: String): List<String> {
        val arr = obj.optJSONArray(key) ?: return emptyList()
        val out = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val s = arr.optString(i, "")
            if (s.isNotEmpty()) out.add(s)
        }
        return out
    }

    /* ---------------- bridge: native → JS ---------------- */

    private fun cmd(json: String) {
        if (released) return
        if (!pageReady) {
            // the page is still loading — keep every command (play/pause/
            // config/setSource…) so nothing is lost before the bridge mounts
            synchronized(pendingCmds) { pendingCmds.addLast(json) }
            if (pendingCmds.size > 32) {
                synchronized(pendingCmds) {
                    while (pendingCmds.size > 32) pendingCmds.removeFirstOrNull()
                }
            }
            return
        }
        main.post {
            if (released) return@post
            runCatching {
                webView.evaluateJavascript(
                    "window.ARCANE_NATIVE.cmd(" + JSONObject.quote(json) + ")",
                    null,
                )
            }
        }
    }

    /* ---------------- source ---------------- */

    override fun setSource(source: PlayerSource) {
        currentSource = source
        val json = buildSourceJson(source)
        cmd(json)
        update {
            it.copy(
                positionMs = source.startPositionMs.coerceAtLeast(0),
                durationMs = 0,
                bufferedMs = 0,
                error = null,
                ended = false,
                buffering = true,
                subtitleTracks = (listOf("off") + source.subtitles.map { s -> s.label }),
                selectedSubtitle = if (source.subtitles.isNotEmpty()) source.subtitles.first().label else "off",
            )
        }
    }

    private fun buildSourceJson(source: PlayerSource): String {
        val o = JSONObject()
        o.put("type", "setSource")
        val s = JSONObject()
        s.put("url", source.url)
        s.put("type", source.type.ifEmpty { "hls" })
        val headers = JSONObject()
        source.headers.forEach { (k, v) ->
            if (k.isNotBlank() && v.isNotBlank()) headers.put(k, v)
        }
        if (headers.keys().asSequence().none { it.equals("User-Agent", true) }) {
            headers.put("User-Agent", DEFAULT_TRANSPORT_UA)
        }
        val origin = originOf(source.url)
        if (headers.keys().asSequence().none { it.equals("Referer", true) } && origin.isNotEmpty()) {
            headers.put("Referer", "$origin/")
        }
        s.put("headers", headers)
        val subs = JSONArray()
        source.subtitles.forEach { sub ->
            val so = JSONObject()
            so.put("label", sub.label)
            so.put("url", sub.url)
            if (!sub.lang.isNullOrEmpty()) so.put("lang", sub.lang)
            subs.put(so)
        }
        s.put("subtitles", subs)
        s.put("autoplay", source.autoplay)
        s.put("startPositionMs", source.startPositionMs.coerceAtLeast(0))
        s.put("title", source.title)
        s.put("episodeLabel", source.episodeLabel)
        source.introWindow?.let {
            val w = JSONArray()
            w.put(it.first / 1000.0)
            w.put(it.second / 1000.0)
            s.put("introWindow", w)
        }
        source.outroWindow?.let {
            if (it.second > it.first && it.first > 0) {
                val w = JSONArray()
                w.put(it.first / 1000.0)
                w.put(it.second / 1000.0)
                s.put("outroWindow", w)
            }
        }
        s.put("hasNext", source.hasNext)
        s.put("hasPrev", source.hasPrev)
        s.put("serverLabel", source.serverLabel)
        s.put("audioLang", source.audioLang)
        o.put("source", s)
        return o.toString()
    }

    private fun originOf(url: String): String {
        val m = Regex("^(https?://[^/]+)").find(url) ?: return ""
        return m.groupValues[1]
    }

    /* ---------------- stream request interception ----------------
     * Provider CDNs require the transport headers (UA / Referer / Origin);
     * without them they answer 403 and the player loops on
     * "switching server…". WebKit/Chromium cannot add per-request headers
     * for media loads, so every http(s) request is served through OkHttp
     * with the headers attached, plus permissive CORS so hls.js's fetch
     * loader can read the bytes. */

    private inner class StreamClient : WebViewClient() {
        private val http = okhttp3.OkHttpClient.Builder()
            .connectTimeout(java.time.Duration.ofSeconds(20))
            .readTimeout(java.time.Duration.ofSeconds(60))
            .followRedirects(true)
            .build()

        override fun shouldInterceptRequest(
            view: WebView?,
            request: WebResourceRequest?,
        ): WebResourceResponse? {
            val req = request ?: return null
            val url = req.url ?: return null
            val scheme = url.scheme ?: return null
            if (scheme != "http" && scheme != "https") return null
            if (req.method != "GET" && req.method != "HEAD" && req.method != "OPTIONS") return null

            val headers = okhttp3.Headers.Builder()
            req.requestHeaders?.forEach { (k, v) ->
                if (!k.equals("user-agent", true) && !k.equals("referer", true) && !k.equals("origin", true)) {
                    headers.add(k, v)
                }
            }
            val src = currentSource
            val extra = src?.headers ?: emptyMap()
            val origin = originOf(url.toString())
            var ua: String? = null
            var referer: String? = null
            extra.forEach { (k, v) ->
                if (k.isNotBlank() && v.isNotBlank()) {
                    when {
                        k.equals("User-Agent", true) -> ua = v
                        k.equals("Referer", true) -> referer = v
                        k.equals("Origin", true) -> {}
                        else -> headers.add(k, v)
                    }
                }
            }
            if (ua == null) ua = DEFAULT_TRANSPORT_UA
            if (referer == null && origin.isNotEmpty()) referer = "$origin/"
            if (referer != null) headers.add("Referer", referer!!)
            headers.add("User-Agent", ua!!)
            if (origin.isNotEmpty()) headers.add("Origin", origin)

            // CORS preflight: answer with permissive CORS headers directly.
            if (req.method == "OPTIONS") {
                return corsResponse(200, "text/plain", ByteArrayInputStream(ByteArray(0)))
            }

            val call = try {
                val builder = okhttp3.Request.Builder().url(url.toString()).method(req.method, null)
                headers.build().forEach { (k, v) -> builder.header(k, v) }
                http.newCall(builder.build())
            } catch (_: Exception) {
                return null
            }
            return try {
                // The response is NOT closed here: the WebView consumes the
                // stream asynchronously and closes it, which releases the
                // OkHttp connection back to the pool.
                val resp = call.execute()
                val body: InputStream = resp.body?.byteStream() ?: ByteArrayInputStream(ByteArray(0))
                val mime = resp.header("Content-Type") ?: guessMime(url.toString())
                val out = WebResourceResponse(mime, resp.header("Content-Encoding"), body)
                out.responseHeaders = mutableMapOf(
                    "Access-Control-Allow-Origin" to "*",
                    "Access-Control-Allow-Headers" to "*",
                    "Access-Control-Expose-Headers" to "Content-Length,Content-Range",
                    "Cache-Control" to (resp.header("Cache-Control") ?: "no-store"),
                )
                out
            } catch (_: Exception) {
                null
            }
        }

        private fun corsResponse(code: Int, mime: String, body: InputStream): WebResourceResponse {
            val out = WebResourceResponse(mime, "utf-8", code, "OK", null, body)
            out.responseHeaders = mutableMapOf(
                "Access-Control-Allow-Origin" to "*",
                "Access-Control-Allow-Headers" to "*",
                "Access-Control-Allow-Methods" to "GET,HEAD,OPTIONS",
                "Access-Control-Expose-Headers" to "Content-Length,Content-Range",
            )
            return out
        }

        private fun guessMime(url: String): String = when {
            url.contains(".m3u8") -> "application/vnd.apple.mpegurl"
            url.contains(".mp4") -> "video/mp4"
            url.contains(".ts") -> "video/mp2t"
            url.contains(".vtt") -> "text/vtt"
            else -> "application/octet-stream"
        }
    }

    /* ---------------- audio focus ---------------- */

    private fun requestAudioFocus() {
        if (hasFocus || audioManager == null) return
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
            .build()
        val req = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attrs)
                .setOnAudioFocusChangeListener { }
                .build()
        } else null
        hasFocus = try {
            if (req != null) {
                focusRequest = req
                audioManager.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            } else {
                @Suppress("DEPRECATION")
                audioManager.requestAudioFocus({ }, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN) ==
                    AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun abandonAudioFocus() {
        if (!hasFocus) return
        hasFocus = false
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && focusRequest != null) {
                audioManager?.abandonAudioFocusRequest(focusRequest!!)
            } else {
                @Suppress("DEPRECATION")
                audioManager?.abandonAudioFocus({ })
            }
        } catch (_: Exception) {
        }
    }

    /* ---------------- embed chrome configuration ----------------
     * The same WebView is re-parented between the watch page, the floating
     * mini window and the system PiP window — the web player must know which
     * chrome to draw (video-only in the mini window, minimal chrome in PiP). */
    override fun setEmbedConfig(miniMode: Boolean, systemPip: Boolean) {
        val o = JSONObject()
        o.put("type", "config")
        val c = JSONObject()
        c.put("miniMode", miniMode)
        c.put("systemPip", systemPip)
        o.put("config", c)
        cmd(o.toString())
    }

    /* ---------------- PlayerEngine ---------------- */

    override fun play() = cmd("{\"type\":\"play\"}")
    override fun pause() = cmd("{\"type\":\"pause\"}")

    override fun seekTo(ms: Long, playAfter: Boolean) {
        val o = JSONObject()
        o.put("type", "seek")
        o.put("ms", ms.coerceAtLeast(0))
        cmd(o.toString())
        update { it.copy(positionMs = ms.coerceAtLeast(0), ended = false) }
    }

    override fun setSpeed(speed: Float) {
        val o = JSONObject()
        o.put("type", "speed")
        o.put("v", speed.toDouble())
        cmd(o.toString())
        update { it.copy(speed = speed) }
    }

    override fun setQuality(quality: String) {
        val o = JSONObject()
        o.put("type", "quality")
        o.put("q", quality)
        cmd(o.toString())
        update { it.copy(quality = quality) }
    }

    override fun setMuted(muted: Boolean) {
        val o = JSONObject()
        o.put("type", "muted")
        o.put("v", muted)
        cmd(o.toString())
        update { it.copy(muted = muted) }
    }

    override fun setVolume(volume: Float) {
        val o = JSONObject()
        o.put("type", "volume")
        o.put("v", volume.coerceIn(0f, 1f).toDouble())
        cmd(o.toString())
        update { it.copy(volume = volume.coerceIn(0f, 1f), muted = volume <= 0f) }
    }

    override fun setLoop(loop: Boolean) {
        val o = JSONObject()
        o.put("type", "loop")
        o.put("v", loop)
        cmd(o.toString())
        update { it.copy(loop = loop) }
    }

    override fun selectSubtitle(label: String) {
        val o = JSONObject()
        o.put("type", "subtitle")
        o.put("label", label)
        cmd(o.toString())
        update { it.copy(selectedSubtitle = label) }
    }

    override fun setSubtitleScale(scale: Float) {
        // caption styling lives in the web player's caption settings
    }

    override fun enterPip() {
        com.arcane.player.tryEnterPip()
    }

    override fun exitPip() {
        // leaving system PiP is user-driven on Android
    }

    override fun release() {
        if (released) return
        released = true
        abandonAudioFocus()
        main.post {
            runCatching { webView.destroy() }
        }
    }
}
