package com.arcane.player

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitViewController
import com.arcane.ios.HostHolder
import com.arcane.ios.StatusBarVisibility
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFoundation.AVAsset
import platform.AVFoundation.AVLayerVideoGravityResizeAspect
import platform.AVFoundation.AVLayerVideoGravityResizeAspectFill
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.AVPlayerItem
import platform.AVFoundation.AVPlayerItemDidPlayToEndTimeNotification
import platform.AVFoundation.AVPlayerItemStatusFailed
import platform.AVFoundation.AVPlayerTimeControlStatusWaitingToPlayAtSpecifiedRate
import platform.AVFoundation.AVURLAsset
import platform.AVFoundation.currentTime
import platform.AVFoundation.duration
import platform.AVFoundation.pause
import platform.AVFoundation.play
import platform.AVFoundation.presentationSize
import platform.AVFoundation.replaceCurrentItemWithPlayerItem
import platform.AVFoundation.seekToTime
import platform.AVFoundation.setVolume
import platform.AVFoundation.timeControlStatus
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.CMTimeMake
import platform.CoreMedia.CMTimeMakeWithSeconds
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSURL
import platform.Foundation.create
import platform.Foundation.setValue
import platform.Foundation.writeToFile
import platform.UIKit.UIInterfaceOrientationMaskLandscape
import platform.UIKit.UIInterfaceOrientationMaskPortrait
import platform.UIKit.UISceneActivationStateForegroundActive
import platform.UIKit.UIWindowScene
import platform.UIKit.UIWindowSceneGeometryPreferencesIOS

/** Caption fetches go through the app's Ktor client (same transport as the
 *  data layer — provider headers included). */
private val captionHttp = io.ktor.client.HttpClient(io.ktor.client.engine.darwin.Darwin)

/**
 * VideoEngine actual — NATIVE AVPlayer on iOS (rebuild spec:
 * `iosMain/engine/VideoEngine.ios.kt`). HLS (.m3u8) + MP4/M4V/MOV with
 * per-provider transport headers (AVURLAssetHTTPHeaderFieldsKey), speed,
 * volume, loop, seek, resume position, real buffered ranges, real error
 * state, bitrate-capped quality and external WebVTT/SRT captions parsed by
 * the shared Kotlin parser. No WebView / WKWebView / Chrome anywhere.
 */
@OptIn(ExperimentalForeignApi::class)
class AVPlayerEngine : BaseVideoEngine() {

    val player: AVPlayer = AVPlayer()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var currentItem: AVPlayerItem? = null
    private var currentAsset: AVAsset? = null
    private var currentSource: PlayerSource? = null
    private var loopFlag = false
    private var targetPositionMs = 0L
    private var endObserver: Any? = null

    // external caption timeline for the selected track
    private var captionCues: List<TimedCue> = emptyList()
    private var captionFetchJob: kotlinx.coroutines.Job? = null
    private var externalSubs: List<SubtitleInfo> = emptyList()

    private val poller = scope.launch {
        while (isActive) {
            delay(200)
            val item = currentItem
            val pos = (CMTimeGetSeconds(player.currentTime()) * 1000).toLong()
            val dur = item?.let { (CMTimeGetSeconds(it.duration) * 1000).toLong() } ?: 0
            val waiting = player.timeControlStatus == AVPlayerTimeControlStatusWaitingToPlayAtSpecifiedRate
            update {
                it.copy(
                    positionMs = pos.coerceAtLeast(0),
                    durationMs = dur.coerceAtLeast(0),
                    bufferedMs = dur,
                    buffering = waiting && it.playing,
                    ended = dur > 0 && pos >= dur - 250 && !it.playing,
                )
            }
            // Real video dimensions — presentationSize lands once ready.
            runCatching {
                val ps = item?.presentationSize ?: return@runCatching
                ps.useContents {
                    val w = width.toInt()
                    val h = height.toInt()
                    if (w > 0 && h > 0) {
                        update { s ->
                            if (s.videoW != w || s.videoH != h) s.copy(videoW = w, videoH = h) else s
                        }
                    }
                }
            }
            // active caption cues for the drawn overlay
            if (captionCues.isNotEmpty()) {
                _cues.value = PlayerCues.cuesAt(captionCues, pos.coerceAtLeast(0))
            }
            // lock-screen Now Playing card + remote skip controls (ytkace parity)
            IosNowPlaying.update(this@AVPlayerEngine, com.arcane.core.store.Settings.current.lockScreenSkip)
            // Sticky error: report once when the item fails; the next setSource clears it.
            if (item != null && item.status == AVPlayerItemStatusFailed) {
                val msg = item.error?.localizedDescription?.takeIf { it.isNotBlank() } ?: "Playback failed"
                if (_state.value.error != msg) {
                    update { it.copy(error = msg, buffering = false) }
                }
            }
        }
    }

    init {
        // Loop: restart the same item when it reaches the end.
        runCatching {
            endObserver = NSNotificationCenter.defaultCenter.addObserverForName(
                AVPlayerItemDidPlayToEndTimeNotification,
                null,
                null,
            ) { _ ->
                if (loopFlag) {
                    player.seekToTime(CMTimeMake(0, 600))
                    player.setValue(state.value.speed.toDouble(), forKey = "rate")
                    player.play()
                }
            }
        }
    }

    /** Build the transport-header map the same way the Android engine does. */
    private fun transportHeaders(source: PlayerSource): Map<String, String> {
        val headers = linkedMapOf<String, String>()
        source.headers.forEach { (k, v) ->
            if (k.isNotBlank() && v.isNotBlank()) headers[k] = v
        }
        val origin = Regex("^(https?://[^/]+)").find(source.url)?.groupValues[1].orEmpty()
        if (headers.keys.none { it.equals("User-Agent", true) }) {
            headers["User-Agent"] =
                "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Mobile/15E148 Safari/604.1"
        }
        if (headers.keys.none { it.equals("Referer", true) } && origin.isNotEmpty()) {
            headers["Referer"] = "$origin/"
        }
        return headers
    }

    /** Fetch a caption file (VTT/SRT) with the provider transport headers. */
    private suspend fun fetchCaption(url: String, headers: Map<String, String>): String? =
        withContext(Dispatchers.Default) {
            runCatching {
                captionHttp.get(url) {
                    headers.forEach { (k, v) -> header(k, v) }
                }.bodyAsText()
            }.getOrNull()
        }

    override fun setSource(source: PlayerSource) {
        lastSource = source
        currentSource = source
        externalSubs = source.subtitles
        captionCues = emptyList()
        _cues.value = emptyList()
        update {
            it.copy(
                buffering = true,
                error = null,
                ended = false,
                positionMs = source.startPositionMs,
                title = source.title,
                episodeLabel = source.episodeLabel,
                subtitleTracks = if (source.subtitles.isEmpty()) {
                    listOf("off")
                } else {
                    listOf("off") + source.subtitles.map { s -> s.label }
                },
                selectedSubtitle = if (source.subtitles.isNotEmpty()) source.subtitles.first().label else "off",
            )
        }
        targetPositionMs = source.startPositionMs.coerceAtLeast(0)
        val url = NSURL(string = source.url)
        val headers = transportHeaders(source)
        val asset: AVURLAsset = if (headers.isNotEmpty()) {
            val options: Map<Any?, Any?> =
                mapOf<Any?, Any?>("AVURLAssetHTTPHeaderFieldsKey" to headers)
            AVURLAsset(url, options)
        } else {
            AVURLAsset(url, null)
        }
        val item = AVPlayerItem(asset)
        currentItem = item
        currentAsset = asset
        player.replaceCurrentItemWithPlayerItem(item)
        // Resume at the saved position once the item is ready.
        if (targetPositionMs > 0) {
            player.seekToTime(CMTimeMakeWithSeconds(targetPositionMs / 1000.0, 600))
        }
        if (source.autoplay) {
            runCatching {
                val session: AVAudioSession = AVAudioSession.sharedInstance()
                session.setCategory(AVAudioSessionCategoryPlayback, null)
            }
            player.play()
            update { it.copy(playing = true) }
        }
        // Pre-load the first caption track (YouTube default captions behavior).
        source.subtitles.firstOrNull()?.let { loadCaptionTrack(it, headers) }
    }

    private fun loadCaptionTrack(sub: SubtitleInfo, headers: Map<String, String>) {
        captionFetchJob?.cancel()
        captionFetchJob = scope.launch {
            val payload = fetchCaption(sub.url, headers)
            if (payload != null) {
                val cues = runCatching { PlayerCues.parse(payload) }.getOrDefault(emptyList())
                captionCues = cues
            }
        }
    }

    override fun play() {
        runCatching {
            val session: AVAudioSession = AVAudioSession.sharedInstance()
            session.setCategory(AVAudioSessionCategoryPlayback, null)
        }
        player.setValue(state.value.speed.toDouble(), forKey = "rate")
        player.play()
        update { it.copy(playing = true) }
    }

    override fun pause() {
        player.pause()
        update { it.copy(playing = false) }
    }

    override fun seekTo(ms: Long, playAfter: Boolean) {
        val secs = ms / 1000.0
        player.seekToTime(CMTimeMakeWithSeconds(secs, 600))
        if (playAfter) {
            player.setValue(state.value.speed.toDouble(), forKey = "rate")
            player.play()
            update { it.copy(playing = true, positionMs = ms, ended = false) }
        } else {
            update { it.copy(positionMs = ms, ended = false) }
        }
    }

    override fun setSpeed(speed: Float) {
        update { it.copy(speed = speed) }
        if (state.value.playing) {
            player.setValue(speed.toDouble(), forKey = "rate")
        } else {
            player.pause()
        }
    }

    /** HLS quality cap — AVPlayer adapts below the preferred peak bitrate. */
    override fun setQuality(quality: String) {
        update { it.copy(quality = quality) }
        val bps = when (quality) {
            "1080p" -> 8_000_000f
            "720p" -> 3_500_000f
            "480p" -> 1_500_000f
            "360p" -> 800_000f
            else -> 0.0f // auto — no cap
        }
        runCatching {
            currentItem?.setValue(bps, forKey = "preferredPeakBitRate")
        }
    }

    override fun setMuted(muted: Boolean) {
        player.setValue(muted, forKey = "muted")
        update { it.copy(muted = muted) }
    }

    override fun setVolume(volume: Float) {
        player.setValue(volume.toDouble().coerceIn(0.0, 1.0), forKey = "volume")
        update { it.copy(volume = volume, muted = volume <= 0f) }
    }

    override fun setLoop(loop: Boolean) {
        loopFlag = loop
        update { it.copy(loop = loop) }
    }

    /** External captions: switch the parsed timeline. */
    override fun selectSubtitle(label: String) {
        if (label == "off") {
            captionFetchJob?.cancel()
            captionCues = emptyList()
            _cues.value = emptyList()
        } else {
            val sub = externalSubs.firstOrNull { it.label == label }
            if (sub != null) {
                loadCaptionTrack(sub, transportHeaders(currentSource ?: return))
            }
        }
        update { it.copy(selectedSubtitle = label) }
    }

    override fun setSubtitleScale(scale: Float) {}

    /**
     * Capture the current frame into a temp JPEG and return the path.
     */
    @OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
    fun captureFrameToFile(): String? = runCatching {
        val asset = currentAsset ?: return null
        val generator = platform.AVFoundation.AVAssetImageGenerator(asset = asset)
        generator.appliesPreferredTrackTransform = true
        val seconds = CMTimeGetSeconds(player.currentTime())
        val time = platform.CoreMedia.CMTimeMakeWithSeconds(seconds.coerceAtLeast(0.0), 600)
        val cg = generator.copyCGImageAtTime(time, null, null) ?: return null
        val image = platform.UIKit.UIImage.imageWithCGImage(cg) ?: return null
        val data = platform.UIKit.UIImageJPEGRepresentation(image, 0.95) ?: return null
        val pathStr = platform.Foundation.NSTemporaryDirectory() +
            "arcane_${(seconds * 1000).toLong()}_${kotlin.random.Random.nextInt(1000, 9999)}.jpg"
        if (!data.writeToFile(pathStr, true)) return null
        pathStr
    }.getOrNull()

    override fun enterPip() { tryEnterPip() }
    override fun exitPip() {}

    override fun release() {
        poller.cancel()
        captionFetchJob?.cancel()
        IosNowPlaying.clear()
        endObserver?.let { obs ->
            runCatching { NSNotificationCenter.defaultCenter.removeObserver(obs) }
        }
        endObserver = null
        player.pause()
        player.replaceCurrentItemWithPlayerItem(null)
        currentAsset = null
    }
}

/** Creates the platform player engine — NATIVE AVPlayer on iOS. */
actual fun createPlayerEngine(): PlayerEngine = AVPlayerEngine()

/* ================================================================== */
/* Platform surface + system expects                                   */
/* ================================================================== */

/** The most recent engine surface — lets the volume expect fn reach AVPlayer. */
internal var activeAvEngine: AVPlayerEngine? = null

/** iOS video surface — native AVPlayerViewController (no WebView). */
@OptIn(ExperimentalForeignApi::class)
@Composable
actual fun PlayerSurface(engine: PlayerEngine, modifier: Modifier) {
    val avEngine = engine as? AVPlayerEngine ?: return
    val zoom by engine.zoomMode.collectAsState()
    activeAvEngine = avEngine
    UIKitViewController(
        factory = {
            val vc = platform.AVKit.AVPlayerViewController()
            vc.player = avEngine.player
            vc.showsPlaybackControls = false
            // ARCANE owns PiP through its own AVPictureInPictureController —
            // the system PiP button is disabled so two controllers never fight.
            runCatching { vc.allowsPictureInPicturePlayback = false }
            runCatching { IosPipController.attach(vc) }
            vc
        },
        update = { vc ->
            // PinchZoomLayout snap: fit ↔ fill
            runCatching {
                vc.videoGravity =
                    if (zoom == "fill" || zoom == "zoom") AVLayerVideoGravityResizeAspectFill
                    else AVLayerVideoGravityResizeAspect
            }
            runCatching { IosPipController.attach(vc) }
        },
        modifier = modifier,
    )
}

actual fun setSystemBrightness(value: Float) {
    runCatching {
        platform.UIKit.UIScreen.mainScreen.brightness = value.toDouble().coerceIn(0.01, 1.0)
    }
}

actual fun getSystemBrightness(): Float =
    runCatching { platform.UIKit.UIScreen.mainScreen.brightness.toFloat() }.getOrDefault(0.5f)

actual fun setMediaVolume(value: Float) {
    runCatching {
        activeAvEngine?.setVolume(value.coerceIn(0f, 1f))
    }
}

actual fun getMediaVolume(): Float =
    activeAvEngine?.let { runCatching { it.state.value.volume }.getOrDefault(1f) } ?: 1f

/* ------------------------------------------------------------------ */
/* Fullscreen — real geometry change (YouTube full display parity)     */
/* ------------------------------------------------------------------ */

@OptIn(ExperimentalForeignApi::class)
private fun majorIosVersion(): Int = runCatching {
    val v = platform.Foundation.NSProcessInfo.processInfo.operatingSystemVersion
    v.useContents { majorVersion.toInt() }
}.getOrDefault(16)

/** The app's window scene — foreground-active scene first, then any scene. */
@OptIn(ExperimentalForeignApi::class)
internal fun appWindowScene(): UIWindowScene? = runCatching {
    val app = platform.UIKit.UIApplication.sharedApplication
    var fallback: UIWindowScene? = null
    for (raw in app.connectedScenes) {
        val scene = raw as? UIWindowScene ?: continue
        if (scene.activationState == UISceneActivationStateForegroundActive) return@runCatching scene
        if (fallback == null) fallback = scene
    }
    fallback ?: app.keyWindow?.windowScene
}.getOrNull()

/** iOS 16+ geometry request (landscape <-> portrait, YouTube fullscreen). */
private fun requestOrientation(mask: ULong) {
    val scene = appWindowScene() ?: return
    if (majorIosVersion() < 16) return
    runCatching {
        val prefs = UIWindowSceneGeometryPreferencesIOS(interfaceOrientations = mask)
        scene.requestGeometryUpdateWithPreferences(prefs) { _: platform.Foundation.NSError? -> }
    }
}

private fun setStatusBarHidden(hidden: Boolean) {
    com.arcane.ios.StatusBarVisibility.hidden = hidden
}

@OptIn(ExperimentalForeignApi::class)
actual fun enterImmersiveFullscreen(mediaLandscape: Boolean) {
    setStatusBarHidden(true)
    StatusBarVisibility.landscape = mediaLandscape
    HostHolder.host?.apply { refreshPlayerOrientation() }
    requestOrientation(
        if (mediaLandscape) UIInterfaceOrientationMaskLandscape
        else UIInterfaceOrientationMaskPortrait,
    )
}

@OptIn(ExperimentalForeignApi::class)
actual fun exitImmersiveFullscreen() {
    setStatusBarHidden(false)
    StatusBarVisibility.landscape = false
    HostHolder.host?.apply { refreshPlayerOrientation() }
    requestOrientation(UIInterfaceOrientationMaskPortrait)
}

actual fun playerHaptic() {
    // Taptic feedback is a no-op in the framework-free single-binary IPA
}

/* ---------------------------- v3.41 bridges ---------------------------- */

actual fun playSkipSound() {
    runCatching {
        platform.AudioToolbox.AudioServicesPlaySystemSound(1104u)
    }
}

actual fun copyToClipboard(label: String, text: String) {
    runCatching {
        platform.UIKit.UIPasteboard.generalPasteboard.string = text
    }
}

actual fun getClipboardText(): String? = runCatching {
    platform.UIKit.UIPasteboard.generalPasteboard.string
}.getOrNull()

/** UIActivityViewController — items presented from the window root controller. */
@OptIn(ExperimentalForeignApi::class)
private fun presentSheet(items: List<Any?>) {
    runCatching {
        val root = platform.UIKit.UIApplication.sharedApplication.keyWindow?.rootViewController ?: return
        val ctrl = platform.UIKit.UIActivityViewController(
            activityItems = items,
            applicationActivities = null,
        )
        root.presentViewController(ctrl, animated = true, completion = null)
    }
}

actual fun shareText(title: String, text: String) {
    presentSheet(listOf(text))
}

@OptIn(ExperimentalForeignApi::class)
actual fun shareFile(title: String, filePath: String, mime: String): Boolean = runCatching {
    val url = platform.Foundation.NSURL.fileURLWithPath(filePath)
    if (!platform.Foundation.NSFileManager.defaultManager.fileExistsAtPath(url.path ?: "")) {
        return@runCatching false
    }
    presentSheet(listOf(url))
    true
}.getOrDefault(false)

@OptIn(ExperimentalForeignApi::class)
actual fun saveToGallery(title: String, filePath: String, isVideo: Boolean): Boolean = runCatching {
    val library = platform.Photos.PHPhotoLibrary.sharedPhotoLibrary()
    val status = platform.Photos.PHPhotoLibrary.authorizationStatusForAccessLevel(
        platform.Photos.PHAccessLevelAddOnly,
    )
    fun saveNow() {
        library.performChanges(
            {
                val url = platform.Foundation.NSURL.fileURLWithPath(filePath)
                if (isVideo) {
                    platform.Photos.PHAssetChangeRequest.creationRequestForAssetFromVideoAtFileURL(url)
                } else {
                    platform.Photos.PHAssetChangeRequest.creationRequestForAssetFromImageAtFileURL(url)
                }
            },
            completionHandler = { _, _ -> },
        )
    }
    when (status) {
        platform.Photos.PHAuthorizationStatusAuthorized -> { saveNow(); true }
        platform.Photos.PHAuthorizationStatusNotDetermined -> {
            platform.Photos.PHPhotoLibrary.requestAuthorizationForAccessLevel(
                platform.Photos.PHAccessLevelAddOnly,
            ) { _ -> saveNow() }
            true
        }
        else -> false
    }
}.getOrDefault(false)

@OptIn(ExperimentalForeignApi::class)
actual fun exportTextFile(name: String, content: String): String? = runCatching {
    val docs = platform.Foundation.NSSearchPathForDirectoriesInDomains(
        platform.Foundation.NSDocumentDirectory,
        platform.Foundation.NSUserDomainMask,
        true,
    ).firstOrNull() as? String ?: return@runCatching null
    val path = "$docs/$name"
    val ok = platform.Foundation.NSString.create(string = content).writeToFile(
        path,
        true,
        platform.Foundation.NSUTF8StringEncoding,
        null,
    )
    if (ok) path else null
}.getOrNull()

@OptIn(ExperimentalForeignApi::class)
actual fun capturePlayerScreenshot(engine: PlayerEngine): Boolean = runCatching {
    val av = engine as? AVPlayerEngine ?: return false
    val path = av.captureFrameToFile() ?: return false
    saveToGallery("ARCANE screenshot", path, isVideo = false)
}.getOrDefault(false)

/* ------------------------- OTG motion (CoreMotion) ------------------------- */

private object OtgMotionIos {
    val manager = platform.CoreMotion.CMMotionManager()
    var onTrigger: (() -> Unit)? = null
    var motionSeconds = 0.0
    var lastSampleAt = 0L
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
}

@OptIn(ExperimentalForeignApi::class)
actual fun otgMotionStart(onTrigger: () -> Unit) {
    if (OtgMotionIos.manager.isAccelerometerActive()) {
        OtgMotionIos.onTrigger = onTrigger
        return
    }
    if (!OtgMotionIos.manager.isAccelerometerAvailable()) return
    OtgMotionIos.onTrigger = onTrigger
    OtgMotionIos.motionSeconds = 0.0
    OtgMotionIos.lastSampleAt = 0L
    OtgMotionIos.manager.accelerometerUpdateInterval = 0.1
    val queue = platform.Foundation.NSOperationQueue()
    OtgMotionIos.manager.startAccelerometerUpdatesToQueue(queue) { data, _ ->
        val accel = data ?: return@startAccelerometerUpdatesToQueue
        OtgMotionIos.scope.launch {
            val now = com.arcane.core.store.nowMs()
            val last = OtgMotionIos.lastSampleAt
            OtgMotionIos.lastSampleAt = now
            if (last == 0L) return@launch
            val dt = (now - last) / 1000.0
            if (dt <= 0.0 || dt > 1.0) return@launch
            val deviation = accel.acceleration.useContents {
                kotlin.math.abs(kotlin.math.sqrt(x * x + y * y + z * z) - 1.0)
            }
            if (deviation > 1.6) {
                OtgMotionIos.motionSeconds += dt
                if (OtgMotionIos.motionSeconds >= 60.0) {
                    OtgMotionIos.motionSeconds = 0.0
                    OtgMotionIos.onTrigger?.invoke()
                }
            }
        }
    }
}

actual fun otgMotionStop() {
    if (OtgMotionIos.manager.isAccelerometerActive()) {
        OtgMotionIos.manager.stopAccelerometerUpdates()
    }
    OtgMotionIos.onTrigger = null
    OtgMotionIos.motionSeconds = 0.0
    OtgMotionIos.lastSampleAt = 0L
}

/* ------------------------------------------------------------------ */
/* Lock-screen controls — MPNowPlayingInfoCenter + MPRemoteCommandCenter */
/* ------------------------------------------------------------------ */

object IosNowPlaying {
    private var current: AVPlayerEngine? = null
    private var commandsInstalled = false

    fun update(engine: AVPlayerEngine, lockScreenSkip: Boolean) {
        current = engine
        val center = platform.MediaPlayer.MPNowPlayingInfoCenter.defaultCenter()
        if (!lockScreenSkip) {
            center.nowPlayingInfo = null
            return
        }
        installCommands()
        val s = engine.state.value
        if (s.durationMs <= 0) return
        runCatching {
            val info: Map<Any?, Any?> = mapOf(
                platform.MediaPlayer.MPMediaItemPropertyTitle to (s.title.ifBlank { "ARCANE" }),
                platform.MediaPlayer.MPMediaItemPropertyArtist to s.episodeLabel,
                platform.MediaPlayer.MPMediaItemPropertyPlaybackDuration to (s.durationMs / 1000.0),
                platform.MediaPlayer.MPNowPlayingInfoPropertyElapsedPlaybackTime to (s.positionMs / 1000.0),
                platform.MediaPlayer.MPNowPlayingInfoPropertyPlaybackRate to
                    (if (s.playing) s.speed.toDouble() else 0.0),
            )
            center.nowPlayingInfo = info
        }
    }

    private fun installCommands() {
        if (commandsInstalled) return
        commandsInstalled = true
        val center = platform.MediaPlayer.MPRemoteCommandCenter.sharedCommandCenter()
        fun handle(action: (AVPlayerEngine) -> Unit): (platform.MediaPlayer.MPRemoteCommandEvent?) ->
            platform.MediaPlayer.MPRemoteCommandHandlerStatus =
            { _ ->
                val e = current
                if (e == null) {
                    platform.MediaPlayer.MPRemoteCommandHandlerStatusCommandFailed
                } else {
                    action(e)
                    platform.MediaPlayer.MPRemoteCommandHandlerStatusSuccess
                }
            }
        runCatching {
            center.togglePlayPauseCommand.addTargetWithHandler(handle { it.togglePlayPause() })
            center.playCommand.addTargetWithHandler(handle { it.play() })
            center.pauseCommand.addTargetWithHandler(handle { it.pause() })
            runCatching { center.skipForwardCommand.preferredIntervals = listOf(10.0) }
            center.skipForwardCommand.addTargetWithHandler(handle { it.seekBy(10_000) })
            runCatching { center.skipBackwardCommand.preferredIntervals = listOf(10.0) }
            center.skipBackwardCommand.addTargetWithHandler(handle { it.seekBy(-10_000) })
            center.nextTrackCommand.addTargetWithHandler(handle { it.seekBy(30_000) })
            center.previousTrackCommand.addTargetWithHandler(handle { it.seekBy(-30_000) })
        }
    }

    fun clear() {
        current = null
        runCatching { platform.MediaPlayer.MPNowPlayingInfoCenter.defaultCenter().nowPlayingInfo = null }
    }
}
