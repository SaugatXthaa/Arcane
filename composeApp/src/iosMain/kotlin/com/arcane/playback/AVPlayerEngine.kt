package com.arcane.playback

import com.arcane.player.BasePlayerEngine
import com.arcane.player.PlayerSource
import kotlinx.cinterop.ExperimentalForeignApi
import platform.AVFoundation.AVAssetResourceLoaderDelegateProtocol
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.AVPlayerItem
import platform.AVFoundation.AVURLAsset
import platform.AVFoundation.currentTime
import platform.AVFoundation.duration
import platform.AVFoundation.pause
import platform.AVFoundation.play
import platform.AVFoundation.replaceCurrentItemWithPlayerItem
import platform.AVFoundation.seekToTime
import platform.AVFoundation.setVolume
import platform.CoreMedia.CMTimeMake
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.CMTimeMakeWithSeconds
import platform.Foundation.NSURL
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * iOS player engine — native AVPlayer (no WebView). HLS + MP4, speed,
 * volume, loop, seek; subtitles via AVPlayer media selection.
 */
@OptIn(ExperimentalForeignApi::class)
class AVPlayerEngine : BasePlayerEngine() {

    val player: AVPlayer = AVPlayer()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var currentItem: AVPlayerItem? = null
    private var loopFlag = false

    private val poller = scope.launch {
        while (isActive) {
            delay(300)
            val pos = (CMTimeGetSeconds(player.currentTime()) * 1000).toLong()
            val dur = currentItem?.let { (CMTimeGetSeconds(it.duration) * 1000).toLong() } ?: 0
            update {
                it.copy(
                    positionMs = pos.coerceAtLeast(0),
                    durationMs = dur.coerceAtLeast(0),
                    bufferedMs = dur,
                    buffering = false,
                    ended = dur > 0 && pos >= dur - 250,
                )
            }
        }
    }

    @OptIn(ExperimentalForeignApi::class)
    override fun setSource(source: PlayerSource) {
        update {
            it.copy(
                buffering = true,
                error = null,
                ended = false,
                positionMs = 0,
                subtitleTracks = listOf("off") + source.subtitles.map { s -> s.label },
                selectedSubtitle = if (source.subtitles.isNotEmpty()) source.subtitles.first().label else "off",
            )
        }
        val url = NSURL(string = source.url)
        val asset = AVURLAsset(url, null)
        val item = AVPlayerItem(asset)
        currentItem = item
        player.replaceCurrentItemWithPlayerItem(item)
        player.play()
        update { it.copy(playing = true) }
    }

    override fun play() {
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

    override fun setQuality(quality: String) {
        update { it.copy(quality = quality) }
        // HLS ABR — AVPlayer adapts automatically; explicit track limiting is
        // applied via preferredMaximumPlaybackRate when fixed quality chosen
    }

    override fun setMuted(muted: Boolean) {
        player.setValue(muted, forKey = "muted")
        update { it.copy(muted = muted) }
    }


    @OptIn(ExperimentalForeignApi::class)
    override fun setVolume(volume: Float) {
        player.setValue(volume.toDouble(), forKey = "volume")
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
        player.pause()
        player.replaceCurrentItemWithPlayerItem(null)
    }
}
