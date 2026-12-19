package com.arcane.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import com.arcane.player.engine.VideoEngineSnapshot
import com.arcane.player.engine.VideoEngineState
import kotlinx.coroutines.flow.asStateFlow

/**
 * VideoEngine — the REBUILT player's engine contract (rebuild spec:
 * `engine/VideoEngine.kt // expect`). 100% native playback on both platforms:
 * Android = Media3/ExoPlayer, iOS = AVPlayer + AVPlayerLayer. All controls,
 * gestures and chrome live in shared Compose (YouTubePlayer.kt) — no WebView
 * and no web player anywhere in the playback path.
 *
 * Supported containers: HLS (.m3u8), DASH (.mpd), SmoothStreaming, MP4, MKV
 * (and every progressive container the platform extractors sniff). Features:
 * PiP, background audio, audio focus, external WebVTT/SRT captions, quality
 * track selection, speed, loop.
 */
interface VideoEngine {
    /** The reactive playback state the chrome renders. */
    val state: StateFlow<PlayerState>

    /** The sealed engine stage (VideoEngineState) kept in lockstep. */
    val engineState: StateFlow<VideoEngineState>

    /** Caption lines to draw right now (both engines feed this). */
    val activeCues: StateFlow<List<PlayerCue>>

    /** fit | fill | zoom — surface render mode, pinch snap target. */
    val zoomMode: MutableStateFlow<String>

    /** The sealed snapshot for external mirrors (lock screen / Now Playing). */
    val snapshot: StateFlow<VideoEngineSnapshot>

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

    /** Retry the current source after a playback error (the error card's
     *  Retry button) — re-prepares the same media at the same position. */
    fun retry()
}

/** Shared reactive base — the platform engines extend this. */
abstract class BaseVideoEngine : VideoEngine {
    protected val _state = MutableStateFlow(PlayerState())
    override val state: StateFlow<PlayerState> = _state.asStateFlow()

    protected val _engineState = MutableStateFlow<VideoEngineState>(VideoEngineState.Idle)
    override val engineState: StateFlow<VideoEngineState> = _engineState.asStateFlow()

    protected val _cues = MutableStateFlow<List<PlayerCue>>(emptyList())
    override val activeCues: StateFlow<List<PlayerCue>> = _cues.asStateFlow()

    override val zoomMode = MutableStateFlow("fit")

    protected val _snapshot = MutableStateFlow(VideoEngineSnapshot())
    override val snapshot: StateFlow<VideoEngineSnapshot> = _snapshot.asStateFlow()

    /** Update the PlayerState AND derive the sealed engine stage + snapshot. */
    protected fun update(transform: (PlayerState) -> PlayerState) {
        val next = transform(_state.value)
        _state.value = next
        _snapshot.value = VideoEngineSnapshot(
            positionMs = next.positionMs,
            durationMs = next.durationMs,
            bufferedMs = next.bufferedMs,
            speed = next.speed,
            loop = next.loop,
        )
        _engineState.value = when {
            next.error != null -> VideoEngineState.Failed(next.error)
            next.ended -> VideoEngineState.Ended
            next.buffering -> VideoEngineState.Buffering
            next.playing -> VideoEngineState.Playing(next.speed)
            next.durationMs > 0 -> VideoEngineState.Paused(next.positionMs)
            else -> VideoEngineState.Loading
        }
    }

    override fun togglePlayPause() {
        if (state.value.playing) pause() else play()
    }

    override fun seekBy(deltaMs: Long) {
        val s = state.value
        val target = (s.positionMs + deltaMs).coerceIn(0, if (s.durationMs > 0) s.durationMs else Long.MAX_VALUE)
        seekTo(target, playAfter = s.playing || !s.ended)
    }

    /** The last source handed to [setSource] — powers [retry]. */
    protected var lastSource: PlayerSource? = null

    override fun retry() {
        val src = lastSource ?: return
        setSource(src.copy(startPositionMs = state.value.positionMs))
    }
}

/** Back-compat name — the app's WatchEnginePool and page glue type against this. */
typealias PlayerEngine = VideoEngine

/**
 * Android system PiP bridge: MainActivity flips [active] when the activity
 * enters/leaves picture-in-picture. AppRoot renders the video surface ONLY
 * (no app chrome) while the system PiP window shows the activity — exact
 * YouTube PiP behavior with the native renderer.
 */
object SystemPip {
    var active by mutableStateOf(false)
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

/* ================= platform expects (spec structure) ================= */

/** Creates the platform engine (ExoPlayer on Android / AVPlayer on iOS). */
expect fun createPlayerEngine(): PlayerEngine

/** Platform video surface (AndroidView+ExoPlayer / UIKitView+AVPlayerLayer). */
@Composable
expect fun PlayerSurface(engine: PlayerEngine, modifier: Modifier)

/** Platform brightness control (system window brightness / iOS brightness). */
expect fun setSystemBrightness(value: Float)
expect fun getSystemBrightness(): Float

/** Platform media volume (Android STREAM_MUSIC / iOS AVPlayer volume). */
expect fun setMediaVolume(value: Float)
expect fun getMediaVolume(): Float

/** Platform fullscreen: rotate + immersive (Android) / geometry request (iOS). */
expect fun enterImmersiveFullscreen(mediaLandscape: Boolean)
expect fun exitImmersiveFullscreen()

/** Platform PiP (PiPController.kt actuals). */
expect fun tryEnterPip(): Boolean
expect fun isPipSupported(): Boolean

/** Haptic feedback on seek/speed changes (accessibility spec). */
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
 * "Capture screenshot" row). Android: TextureView.getBitmap → gallery.
 * iOS: AVAssetImageGenerator → Photos. Returns true on success.
 */
expect fun capturePlayerScreenshot(engine: PlayerEngine): Boolean

/**
 * On-the-go motion tracker — 60 seconds of accumulated movement auto-activates
 * on-the-go while a video plays and the setting is on.
 */
expect fun otgMotionStart(onTrigger: () -> Unit)
expect fun otgMotionStop()

/** Save a downloaded file into the system gallery / Photos. True on success. */
expect fun saveToGallery(title: String, filePath: String, isVideo: Boolean): Boolean

/** Write text into a user-visible export location; returns the path. */
expect fun exportTextFile(name: String, content: String): String?
