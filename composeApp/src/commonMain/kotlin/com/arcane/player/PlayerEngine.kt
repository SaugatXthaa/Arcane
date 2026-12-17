package com.arcane.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Player engine abstraction — native playback on both platforms:
 * Android = Media3/ExoPlayer, iOS = AVPlayer. All controls/gestures live in
 * shared Compose (the same YouTube-replica chrome on both), no WebView and
 * no web player anywhere in the playback path.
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
    // media metadata for lock-screen / now-playing surfaces (iOS)
    val title: String = "",
    val episodeLabel: String = "",
)

data class PlayerSource(
    val url: String,
    val type: String = "hls",                // hls | dash | ss | mp4 | mkv | file | auto
    val headers: Map<String, String> = emptyMap(),
    val subtitles: List<SubtitleInfo> = emptyList(),
    val autoplay: Boolean = true,
    val startPositionMs: Long = 0,
    val title: String = "",
    val episodeLabel: String = "",
    // skip-intro/outro windows (seconds), up-next flags and the current
    // server label rendered by the player chrome
    val introWindow: Pair<Long, Long>? = null,
    val outroWindow: Pair<Long, Long>? = null,
    val hasNext: Boolean = false,
    val hasPrev: Boolean = false,
    val serverLabel: String = "",
    val audioLang: String = "sub",
)

data class SubtitleInfo(val label: String, val url: String, val lang: String? = null)

/** One active caption line — the engines push the cues for NOW here. */
data class PlayerCue(val text: String)

/**
 * Android system PiP bridge: MainActivity flips [active] when the activity
 * enters/leaves picture-in-picture. AppRoot renders the video surface ONLY
 * (no app chrome) while the system PiP window shows the activity — exact
 * YouTube PiP behavior with the native renderer.
 */
object SystemPip {
    var active by mutableStateOf(false)
}

interface PlayerEngine {
    val state: StateFlow<PlayerState>

    /** Caption lines to draw right now (both engines feed this). */
    val activeCues: StateFlow<List<PlayerCue>>
    /** fit | fill | zoom — surface render mode, pinch snap target. */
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

    protected val _cues = MutableStateFlow<List<PlayerCue>>(emptyList())
    override val activeCues: StateFlow<List<PlayerCue>> = _cues.asStateFlow()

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

/** Platform media volume (Android STREAM_MUSIC / iOS AVPlayer volume). */
expect fun setMediaVolume(value: Float)
expect fun getMediaVolume(): Float

/** Platform fullscreen: rotate + immersive (Android) / orientation lock (iOS).
 *  mediaLandscape: landscape media rotates to landscape (YouTube fullscreen);
 *  portrait media keeps the phone upright (spec). */
expect fun enterImmersiveFullscreen(mediaLandscape: Boolean)
expect fun exitImmersiveFullscreen()

/** Platform PiP. */
expect fun tryEnterPip(): Boolean
expect fun isPipSupported(): Boolean

/** Haptic feedback on gestures. */
expect fun playerHaptic()

/** Short skip-confirmation sound (SponsorBlock skip notice). */
expect fun playSkipSound()

/** Clipboard write (share links, transcript copy). */
expect fun copyToClipboard(label: String, text: String)

/** Clipboard read (backup restore paste). */
expect fun getClipboardText(): String?

/** Native OS share sheet with text (share at current time). */
expect fun shareText(title: String, text: String)

/** Native OS share sheet pointing at a downloaded file (share-sheet export). */
expect fun shareFile(title: String, filePath: String, mime: String): Boolean

/**
 * Capture the current video frame and save it as an image (the player's
 * "Capture screenshot" row). Returns true on success.
 * Android: TextureView.getBitmap → gallery. iOS: AVAssetImageGenerator → Photos.
 */
expect fun capturePlayerScreenshot(engine: PlayerEngine): Boolean

/**
 * On-the-go motion tracker — 60 seconds of accumulated movement (walking,
 * running…) auto-activates on-the-go while a video plays and the setting is
 * on. [onTrigger] fires once per accumulated 60s on the main thread.
 */
expect fun otgMotionStart(onTrigger: () -> Unit)
expect fun otgMotionStop()

/** Save a downloaded file into the system gallery / Photos. True on success. */
expect fun saveToGallery(title: String, filePath: String, isVideo: Boolean): Boolean

/** Write text into a user-visible export location; returns the path (backup export). */
expect fun exportTextFile(name: String, content: String): String?
