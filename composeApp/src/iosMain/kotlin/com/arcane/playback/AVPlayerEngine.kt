package com.arcane.playback

import com.arcane.player.BasePlayerEngine
import com.arcane.player.PlayerSource
import kotlinx.cinterop.ExperimentalForeignApi
<<<<<<< HEAD
=======
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryPlayback
>>>>>>> main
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * iOS player engine — native AVPlayer (no WebView). HLS + MP4 with per-provider
 * transport headers (Referer / Origin / User-Agent via AVURLAssetHTTPHeaderFieldsKey),
 * speed, volume, loop, seek, resume position, real error/buffering state, and
 * bitrate-capped quality — YouTube-player behavior parity with the Android engine.
 */
@OptIn(ExperimentalForeignApi::class)
class AVPlayerEngine : BasePlayerEngine() {

    val player: AVPlayer = AVPlayer()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var currentItem: AVPlayerItem? = null
    private var loopFlag = false
    private var targetPositionMs = 0L
    private var endObserver: Any? = null

    private val poller = scope.launch {
        while (isActive) {
            delay(300)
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
                    ended = dur > 0 && pos >= dur - 250,
                )
            }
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

    @OptIn(ExperimentalForeignApi::class)
    override fun setSource(source: PlayerSource) {
        update {
            it.copy(
                buffering = true,
                error = null,
                ended = false,
                positionMs = source.startPositionMs,
                subtitleTracks = listOf("off") + source.subtitles.map { s -> s.label },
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
        player.replaceCurrentItemWithPlayerItem(item)
        // Resume at the saved position once the item is ready.
        if (targetPositionMs > 0) {
            player.seekToTime(CMTimeMakeWithSeconds(targetPositionMs / 1000.0, 600))
        }
        if (source.autoplay) {
            player.play()
            update { it.copy(playing = true) }
        }
    }

    override fun play() {
<<<<<<< HEAD
=======
        // playback audio session — required for PiP and correct routing
        runCatching {
            // category alone is enough — iOS implicitly activates the session
            // on playback, and the playback category routes through the
            // ringer/none path so audio never mutes on silent switch
            val session: AVAudioSession = AVAudioSession.sharedInstance()
            session.setCategory(AVAudioSessionCategoryPlayback, null)
        }
>>>>>>> main
        player.setValue(state.value.speed.toDouble(), forKey = "rate")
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
        update { it.copy(positionMs = ms, ended = false) }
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

    override fun selectSubtitle(label: String) {
        update { it.copy(selectedSubtitle = label) }
    }

    override fun setSubtitleScale(scale: Float) {}

    override fun enterPip() { com.arcane.player.tryEnterPip() }
    override fun exitPip() {}

    override fun release() {
        poller.cancel()
        endObserver?.let { obs ->
            runCatching { NSNotificationCenter.defaultCenter.removeObserver(obs) }
        }
        endObserver = null
        player.pause()
        player.replaceCurrentItemWithPlayerItem(null)
    }
}
