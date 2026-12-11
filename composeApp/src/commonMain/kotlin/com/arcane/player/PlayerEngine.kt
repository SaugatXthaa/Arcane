package com.arcane.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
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
)

data class SubtitleInfo(val label: String, val url: String, val lang: String? = null)

interface PlayerEngine {
    val state: StateFlow<PlayerState>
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
}

/** Shared reactive holder used by the UI. */
abstract class BasePlayerEngine : PlayerEngine {
    protected val _state = MutableStateFlow(PlayerState())
    override val state: StateFlow<PlayerState> = _state.asStateFlow()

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
