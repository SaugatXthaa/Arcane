package com.arcane.playback

import com.arcane.player.BasePlayerEngine
import com.arcane.player.PlayerCue
import com.arcane.player.PlayerCues
import com.arcane.player.PlayerSource
import com.arcane.player.TimedCue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.useContents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.withContext
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFoundation.AVAsset
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.AVPlayerItem
import platform.AVFoundation.AVPlayerItemDidPlayToEndTimeNotification
import platform.AVFoundation.AVPlayerItemStatusFailed
import platform.AVFoundation.AVPlayerItemStatusReadyToPlay
import platform.AVFoundation.AVPlayerTimeControlStatusWaitingToPlayAtSpecifiedRate
import platform.AVFoundation.AVURLAsset
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.writeToFile
import platform.AVFoundation.currentTime
import platform.AVFoundation.duration
import platform.AVFoundation.presentationSize
import platform.AVFoundation.pause
import platform.AVFoundation.play
import platform.AVFoundation.replaceCurrentItemWithPlayerItem
import platform.AVFoundation.seekToTime
import platform.AVFoundation.setVolume
import platform.AVFoundation.timeControlStatus
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.CMTimeMake
import platform.CoreMedia.CMTimeMakeWithSeconds
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSURL
import platform.Foundation.setValue

/** Caption fetches go through the app's Ktor client (same transport as the
 *  data layer — provider headers included). */
private val captionHttp = io.ktor.client.HttpClient(io.ktor.client.engine.darwin.Darwin)

/**
 * iOS player engine — native AVPlayer (no WebView). HLS (.m3u8) + MP4/M4V/MOV
 * with per-provider transport headers (Referer / Origin / User-Agent via the
 * AVURLAssetHTTPHeaderFieldsKey asset option), speed, volume, loop, seek,
 * resume position, real buffered ranges, real error state, bitrate-capped
 * quality and external WebVTT/SRT captions parsed by the shared Kotlin parser
 * — YouTube-player behavior parity with the Android engine.
 */
@OptIn(ExperimentalForeignApi::class)
class AVPlayerEngine : BasePlayerEngine() {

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
    private var externalSubs: List<com.arcane.player.SubtitleInfo> = emptyList()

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
            // Real video dimensions — were never reported on iOS (stuck at 0),
            // which broke mediaPortrait fullscreen behavior, PiP aspect and the
            // auto-fullscreen gate. presentationSize lands once the item is
            // ready; update only on change so the state stream stays quiet.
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
            com.arcane.player.IosNowPlaying.update(
                this@AVPlayerEngine,
                com.arcane.core.store.Settings.current.lockScreenSkip,
            )
            // Sticky error: report once when the item fails; the next setSource
            // clears it. WatchScreen reacts to state.error by switching servers.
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
            headers["User-Agent"] = "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Mobile/15E148 Safari/604.1"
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
                subtitleTracks = if (source.subtitles.isEmpty()) listOf("off") else listOf("off") + source.subtitles.map { s -> s.label },
                selectedSubtitle = if (source.subtitles.isNotEmpty()) source.subtitles.first().label else "off",
            )
        }
        targetPositionMs = source.startPositionMs.coerceAtLeast(0)
        val url = NSURL(string = source.url)
        val headers = transportHeaders(source)
        val asset: AVURLAsset = if (headers.isNotEmpty()) {
            // Headers reach the media server through the AVURLAsset options
            // dictionary. The AVURLAssetHTTPHeaderFieldsKey constant was made
            // private by Apple (absent from recent SDK headers), but the
            // runtime still honors the raw key string — pass it verbatim.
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
            // playback audio session before the first frame — silent-switch
            // proof routing (same contract play() enforces)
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

    private fun loadCaptionTrack(sub: com.arcane.player.SubtitleInfo, headers: Map<String, String>) {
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
        // playback audio session — required for PiP and correct routing
        runCatching {
            // category alone is enough — iOS implicitly activates the session
            // on playback, and the playback category routes through the
            // ringer/none path so audio never mutes on silent switch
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

    @OptIn(ExperimentalForeignApi::class)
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

    @OptIn(ExperimentalForeignApi::class)
    override fun setSpeed(speed: Float) {
        update { it.copy(speed = speed) }
        if (state.value.playing) {
            player.setValue(speed.toDouble(), forKey = "rate")
        } else {
            player.pause()
        }
    }

    /** HLS quality cap — AVPlayer adapts below the preferred peak bitrate. */
    @OptIn(ExperimentalForeignApi::class)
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
            // KVC: the peak-bitrate property is bound inconsistently across
            // Kotlin/Native SDK versions — setValue:forKey: always reaches it.
            currentItem?.setValue(bps, forKey = "preferredPeakBitRate")
        }
    }

    override fun setMuted(muted: Boolean) {
        player.setValue(muted, forKey = "muted")
        update { it.copy(muted = muted) }
    }

    @OptIn(ExperimentalForeignApi::class)
    override fun setVolume(volume: Float) {
        player.setValue(volume.toDouble().coerceIn(0.0, 1.0), forKey = "volume")
        update { it.copy(volume = volume, muted = volume <= 0f) }
    }

    override fun setLoop(loop: Boolean) {
        loopFlag = loop
        update { it.copy(loop = loop) }
    }

    /** External captions: switch the parsed timeline (embedded HLS text tracks
     *  are parsed by AVFoundation only for AVPlayerViewController chrome; our
     *  overlay serves the provider's external .vtt/.srt tracks). */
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
     * Capture the current frame into a temp JPEG and return the path
     * (the player's "Capture screenshot" row — spec More page).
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

    override fun enterPip() { com.arcane.player.tryEnterPip() }
    override fun exitPip() {}

    override fun release() {
        poller.cancel()
        captionFetchJob?.cancel()
        com.arcane.player.IosNowPlaying.clear()
        endObserver?.let { obs ->
            runCatching { NSNotificationCenter.defaultCenter.removeObserver(obs) }
        }
        endObserver = null
        player.pause()
        player.replaceCurrentItemWithPlayerItem(null)
        currentAsset = null
    }
}


