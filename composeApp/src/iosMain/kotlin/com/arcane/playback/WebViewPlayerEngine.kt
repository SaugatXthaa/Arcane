package com.arcane.playback

import com.arcane.player.BasePlayerEngine
import com.arcane.player.PlayerJson
import com.arcane.player.PlayerSource
import com.arcane.player.PlayerState
import com.arcane.player.WebPlayerEvent
import kotlinx.cinterop.ExperimentalForeignApi
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSBundle
import platform.Foundation.NSData
import platform.Foundation.NSJSONSerialization
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.dataUsingEncoding
import platform.UIKit.UIColor
import platform.WebKit.WKAudiovisualMediaTypeNone
import platform.WebKit.WKScriptMessage
import platform.WebKit.WKScriptMessageHandlerProtocol
import platform.WebKit.WKUserContentController
import platform.WebKit.WKWebView
import platform.WebKit.WKWebViewConfiguration
import platform.darwin.NSObject

/**
 * The :ytplayer web player engine on iOS — the bundled YouTube-replica
 * player (webplayer/ inside the app bundle) rendered in a WKWebView.
 * Replaces the AVPlayer engine permanently.
 *
 * HLS plays through hls.js (fetch loader carries the provider headers);
 * if MSE is unavailable the player falls back to native HLS playback inside
 * the same WebView. MP4 plays natively.
 */
private class BridgeHandler(private val onMessage: (String) -> Unit) :
    NSObject(), WKScriptMessageHandlerProtocol {

    override fun userContentController(
        userContentController: WKUserContentController,
        didReceiveScriptMessage: WKScriptMessage,
    ) {
        (didReceiveScriptMessage.body as? String)?.let(onMessage)
    }
}

@OptIn(ExperimentalForeignApi::class)
class WebViewPlayerEngine : BasePlayerEngine() {

    val webView: WKWebView = buildWebView()
    private var bridgeHandler: BridgeHandler? = null

    private var currentSource: PlayerSource? = null
    private val pendingCmds = ArrayDeque<String>()
    private var pageReady = false
    private var released = false

    private fun buildWebView(): WKWebView {
        val cfg = WKWebViewConfiguration()
        cfg.mediaTypesRequiringUserActionForPlayback = WKAudiovisualMediaTypeNone
        cfg.allowsInlineMediaPlayback = true
        val ucc: WKUserContentController = cfg.userContentController
        val handler = BridgeHandler { json -> handleJsMessage(json) }
        bridgeHandler = handler
        ucc.addScriptMessageHandler(handler, name = "arcane")
        val wv = WKWebView(frame = CGRectMake(0.0, 0.0, 1.0, 1.0), configuration = cfg)
        wv.customUserAgent = PlayerJson.TRANSPORT_UA
        wv.setOpaque(false)
        wv.setBackgroundColor(UIColor.blackColor)
        wv.scrollView.setScrollEnabled(false)
        wv.scrollView.setBounces(false)
        loadPlayerPage(wv)
        return wv
    }

    private fun loadPlayerPage(wv: WKWebView) {
        val res = NSBundle.mainBundle.resourceURL ?: return
        val index = res.URLByAppendingPathComponent("webplayer/index.html") ?: res
        wv.loadFileURL(index, allowingReadAccessToURL = res)
    }

    /* ---------------- bridge: JS → native ---------------- */

    private fun handleJsMessage(json: String) {
        val data: NSData = (json as NSString).dataUsingEncoding(NSUTF8StringEncoding) ?: return
        val obj = NSJSONSerialization.JSONObjectWithData(data, 0uL, null) as? Map<*, *> ?: return
        when (obj["type"] as? String) {
            "ready" -> {
                pageReady = true
                tryEmit(WebPlayerEvent.Ready)
                while (pendingCmds.isNotEmpty()) {
                    pendingCmds.removeFirstOrNull()?.let { cmd(it) }
                }
            }
            "state" -> {
                fun bl(key: String, def: Boolean = false): Boolean = (obj[key] as? Boolean) ?: def
                fun dl(key: String, def: Double): Double = (obj[key] as? Double) ?: ((obj[key] as? Long)?.toDouble() ?: def)
                fun ll(key: String, def: Long = 0L): Long = (obj[key] as? Long) ?: ((obj[key] as? Double)?.toLong() ?: def)
                fun sl(key: String): String = (obj[key] as? String) ?: ""
                fun slList(key: String): List<String> {
                    val arr = obj[key] as? List<*> ?: return emptyList()
                    return arr.mapNotNull { it as? String }
                }
                update {
                    it.copy(
                        playing = bl("playing"),
                        buffering = bl("buffering"),
                        positionMs = ll("positionMs"),
                        durationMs = ll("durationMs"),
                        bufferedMs = ll("bufferedMs"),
                        ended = bl("ended"),
                        error = sl("error").ifEmpty { null },
                        speed = dl("speed", 1.0).toFloat(),
                        quality = sl("quality").ifEmpty { "auto" },
                        qualities = slList("qualities").ifEmpty {
                            listOf("auto", "1080p", "720p", "480p", "360p")
                        },
                        volume = dl("volume", 1.0).toFloat(),
                        loop = bl("loop"),
                        subtitleTracks = slList("subtitleTracks").ifEmpty { listOf("off") },
                        selectedSubtitle = sl("selectedSubtitle").ifEmpty { "off" },
                        audioTracks = slList("audioTracks"),
                        selectedAudioTrack = sl("selectedAudio").ifEmpty { null },
                        pipActive = _state.value.pipActive,
                        fullscreen = bl("fullscreen"),
                    )
                }
                val w = ll("videoW")
                val h = ll("videoH")
                if (w > 0 && h > 0) update { it.copy(videoW = w.toInt(), videoH = h.toInt()) }
            }
            "action" -> {
                val action = obj["action"] as? String ?: return
                tryEmit(WebPlayerEvent.Action(action, obj["value"] as? String))
            }
            "fullscreen" -> tryEmit(
                WebPlayerEvent.Fullscreen(
                    on = (obj["on"] as? Boolean) ?: false,
                    orientation = (obj["orientation"] as? String) ?: "portrait",
                )
            )
            "gesture" -> tryEmit(
                WebPlayerEvent.Gesture(
                    kind = (obj["kind"] as? String) ?: "brightness",
                    value = ((obj["value"] as? Double) ?: 0.0).toFloat(),
                )
            )
            "progressSave" -> tryEmit(
                WebPlayerEvent.ProgressSave(
                    positionMs = ((obj["positionMs"] as? Long) ?: 0L),
                    durationMs = ((obj["durationMs"] as? Long) ?: 0L),
                )
            )
            "haptic" -> tryEmit(WebPlayerEvent.Haptic)
            "error" -> {
                val msg = (obj["message"] as? String) ?: "Stream error"
                update { it.copy(error = msg, buffering = false) }
                tryEmit(WebPlayerEvent.StreamError(msg))
            }
        }
    }

    /* ---------------- bridge: native → JS ---------------- */

    private fun cmd(json: String) {
        if (released) return
        if (!pageReady) {
            pendingCmds.addLast(json)
            if (pendingCmds.size > 32) {
                while (pendingCmds.size > 32) pendingCmds.removeFirstOrNull()
            }
            return
        }
        runCatching {
            webView.evaluateJavaScript(
                "window.ARCANE_NATIVE.cmd(" + PlayerJson.jsStringArg(json) + ")",
                completionHandler = null,
            )
        }
    }

    /* ---------------- embed chrome configuration ----------------
     * miniMode/systemPip mirror the Android engine: the web player hides
     * its chrome when docked in the floating mini window (the iOS floating
     * window draws its own circles) and keeps video-only there. */
    override fun setEmbedConfig(miniMode: Boolean, systemPip: Boolean) {
        val json = "{\"type\":\"config\",\"config\":{\"miniMode\":" + PlayerJson.bool(miniMode) +
            ",\"systemPip\":" + PlayerJson.bool(systemPip) + "}}"
        cmd(json)
    }

    /* ---------------- PlayerEngine ---------------- */

    override fun setSource(source: PlayerSource) {
        currentSource = source
        val json = PlayerJson.sourceCommand(source)
        cmd(json)
        update {
            it.copy(
                positionMs = source.startPositionMs.coerceAtLeast(0),
                durationMs = 0,
                bufferedMs = 0,
                error = null,
                ended = false,
                buffering = true,
                subtitleTracks = listOf("off") + source.subtitles.map { s -> s.label },
                selectedSubtitle = if (source.subtitles.isNotEmpty()) source.subtitles.first().label else "off",
            )
        }
    }

    override fun play() = cmd(PlayerJson.cmdRaw("play"))

    override fun pause() = cmd(PlayerJson.cmdRaw("pause"))

    override fun seekTo(ms: Long, playAfter: Boolean) {
        cmd(PlayerJson.cmdNum("seek", "ms", ms.coerceAtLeast(0)))
        update { it.copy(positionMs = ms.coerceAtLeast(0), ended = false) }
    }

    override fun setSpeed(speed: Float) {
        cmd(PlayerJson.cmdNum("speed", "v", speed.toDouble()))
        update { it.copy(speed = speed) }
    }

    override fun setQuality(quality: String) {
        cmd(PlayerJson.cmd1("quality", "q", quality))
        update { it.copy(quality = quality) }
    }

    override fun setMuted(muted: Boolean) {
        cmd(PlayerJson.cmdBool("muted", "v", muted))
        update { it.copy(muted = muted) }
    }

    override fun setVolume(volume: Float) {
        val v = volume.coerceIn(0f, 1f)
        cmd(PlayerJson.cmdNum("volume", "v", v.toDouble()))
        update { it.copy(volume = v, muted = v <= 0f) }
    }

    override fun setLoop(loop: Boolean) {
        cmd(PlayerJson.cmdBool("loop", "v", loop))
        update { it.copy(loop = loop) }
    }

    override fun selectSubtitle(label: String) {
        cmd(PlayerJson.cmd1("subtitle", "label", label))
        update { it.copy(selectedSubtitle = label) }
    }

    override fun setSubtitleScale(scale: Float) {
        // caption styling lives in the web player's caption settings
    }

    override fun enterPip() {
        // WKWebView content cannot feed AVKit's PiP controller — the in-app
        // floating window (MiniPlayer) is the PiP path on iOS.
    }

    override fun exitPip() {
        // same as enterPip — user-driven outside the app
    }

    override fun release() {
        if (released) return
        released = true
        runCatching {
            webView.stopLoading()
            webView.configuration.userContentController.removeAllScriptMessageHandlers()
            bridgeHandler = null
        }
    }
}
