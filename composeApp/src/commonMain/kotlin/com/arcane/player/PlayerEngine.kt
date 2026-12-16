package com.arcane.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Player engine abstraction — native playback on both platforms:
 * Android = Media3/ExoPlayer, iOS = AVPlayer. All controls/gestures live in
 * shared Compose (same UX on both), matching the ytkace YouTube player.
 */

data class PlayerState(
    val playing: Boolean = false,
    val buffering: Boolean = true,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val bufferedMs: Long = 0,
    val speed: Float = 1f,
    val quality: String = "auto",
    val qualities: List<String> = listOf("auto", "1080p", "720p", "480p", "360p"),
    val muted: Boolean = false,
    val volume: Float = 1f,
    val loop: Boolean = false,
    val ended: Boolean = false,
    val error: String? = null,
    val videoW: Int = 0,
    val videoH: Int = 0,
    val audioTracks: List<String> = emptyList(),
    val selectedAudioTrack: String? = null,
    val subtitleTracks: List<String> = emptyList(),
    val selectedSubtitle: String = "off",
    val pipActive: Boolean = false,
    val fullscreen: Boolean = false,
)

data class PlayerSource(
    val url: String,
    val type: String = "hls",                // hls | mp4
    val headers: Map<String, String> = emptyMap(),
    val subtitles: List<SubtitleInfo> = emptyList(),
    val autoplay: Boolean = true,
    val startPositionMs: Long = 0,
    val title: String = "",
    val episodeLabel: String = "",
    // :ytplayer glue — skip-intro/outro windows (seconds), up-next flags and
    // the current server label rendered by the web player chrome
    val introWindow: Pair<Long, Long>? = null,
    val outroWindow: Pair<Long, Long>? = null,
    val hasNext: Boolean = false,
    val hasPrev: Boolean = false,
    val serverLabel: String = "",
    val audioLang: String = "sub",
)

data class SubtitleInfo(val label: String, val url: String, val lang: String? = null)

/** Events flowing out of the web player bridge to the app glue. */
sealed interface WebPlayerEvent {
    /** Player chrome is ready to receive commands. */
    data object Ready : WebPlayerEvent

    /** YouTube-style player actions. */
    data class Action(
        val action: String,   // minimize|closeTab|next|prev|ended|servers|like|dislike|save|comments|share|download|pipEntered
        val value: String? = null,
    ) : WebPlayerEvent

    /** Fullscreen enter/exit with the requested orientation. */
    data class Fullscreen(val on: Boolean, val orientation: String) : WebPlayerEvent

    /** Brightness/volume gesture — drives the system bridges live. */
    data class Gesture(val kind: String, val value: Float) : WebPlayerEvent

    data class ProgressSave(val positionMs: Long, val durationMs: Long) : WebPlayerEvent
    data class StreamError(val message: String) : WebPlayerEvent
    data object Haptic : WebPlayerEvent
}

interface PlayerEngine {
    val state: StateFlow<PlayerState>

    /** Bridge events from the :ytplayer web player (WebView engine). */
    val events: SharedFlow<WebPlayerEvent>
    /** fit | fill | zoom — surface render mode, PinchZoomLayout snap target. */
    val zoomMode: MutableStateFlow<String>
    fun setSource(source: PlayerSource)
    fun play()
    fun pause()
    fun togglePlayPause()
    fun seekTo(ms: Long, playAfter: Boolean = true)
    fun seekBy(deltaMs: Long)
    fun setSpeed(speed: Float)
    fun setQuality(quality: String)
    fun setMuted(muted: Boolean)
    fun setVolume(volume: Float)
    fun setLoop(loop: Boolean)
    fun selectSubtitle(label: String)
    fun setSubtitleScale(scale: Float)
    fun enterPip()
    fun exitPip()
    fun release()

    /** WebView engines only: which chrome the web player should draw.
     *  miniMode = docked in the floating mini window (video only);
     *  systemPip = the Android system PiP window is showing. */
    fun setEmbedConfig(miniMode: Boolean, systemPip: Boolean) {}
}

/** Shared reactive holder used by the UI. */
abstract class BasePlayerEngine : PlayerEngine {
    protected val _state = MutableStateFlow(PlayerState())
    override val state: StateFlow<PlayerState> = _state.asStateFlow()

    protected val _events = MutableSharedFlow<WebPlayerEvent>(extraBufferCapacity = 64)
    override val events: SharedFlow<WebPlayerEvent> = _events.asSharedFlow()

    protected suspend fun emit(event: WebPlayerEvent) {
        _events.emit(event)
    }

    protected fun tryEmit(event: WebPlayerEvent) {
        _events.tryEmit(event)
    }

    /** fit | fill | zoom — read by the platform video surface. */
    override val zoomMode = MutableStateFlow("fit")

    protected fun update(transform: (PlayerState) -> PlayerState) {
        _state.value = transform(_state.value)
    }

    override fun togglePlayPause() {
        if (state.value.playing) pause() else play()
    }

    override fun seekBy(deltaMs: Long) {
        val s = state.value
        val target = (s.positionMs + deltaMs).coerceIn(0, if (s.durationMs > 0) s.durationMs else Long.MAX_VALUE)
        seekTo(target, playAfter = s.playing || !s.ended)
    }
}

/**
 * PiP eligibility bridge — the player marks "a video is actively playing in
 * the watch page" so the Android activity can auto-enter system PiP when the
 * user presses Home (exact YouTube behavior). iOS auto-PiP is handled by
 * AVPictureInPictureController.canStartPictureInPictureAutomaticallyFromInline.
 */
object PipGate {
    var eligible: Boolean = false
    var aspect: Float = 16f / 9f
}

/** Platform video surface (AndroidView with ExoPlayer / UIKitView with AVPlayerLayer). */
@Composable
expect fun PlayerSurface(engine: PlayerEngine, modifier: Modifier)

/** Platform brightness control (system window brightness / iOS brightness). */
expect fun setSystemBrightness(value: Float)
expect fun getSystemBrightness(): Float

/** Platform media volume (Android STREAM_MUSIC / iOS MPVolumeView). */
expect fun setMediaVolume(value: Float)
expect fun getMediaVolume(): Float

/** Platform fullscreen: rotate + immersive (Android) / orientation lock (iOS). */
expect fun enterImmersiveFullscreen()
expect fun exitImmersiveFullscreen()

/** Platform PiP. */
expect fun tryEnterPip(): Boolean
expect fun isPipSupported(): Boolean

/** Haptic feedback on gestures. */
expect fun playerHaptic()
