package com.arcane.playback

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C.TRACK_TYPE_VIDEO
import androidx.media3.common.C.TRACK_TYPE_TEXT
<<<<<<< HEAD
=======
import androidx.media3.common.Tracks
>>>>>>> main
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import com.arcane.player.BasePlayerEngine
import com.arcane.player.PlayerSource
import com.arcane.player.PlayerState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Native ExoPlayer engine (Media3). Full HLS + MP4, provider headers, speed,
 * quality via track selection, subtitles, loop — YouTube-player behavior.
 */
@UnstableApi
class ExoPlayerEngine(private val context: Context) : BasePlayerEngine() {

    private companion object {
        const val DEFAULT_TRANSPORT_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 Chrome/140 Mobile Safari/537.36"
    }

    private val httpFactory: OkHttpDataSource.Factory = OkHttpDataSource.Factory(
        okhttp3.OkHttpClient.Builder()
            .connectTimeout(java.time.Duration.ofSeconds(20))
            .readTimeout(java.time.Duration.ofSeconds(60))
            .followRedirects(true)
            .build()
    ).setUserAgent(DEFAULT_TRANSPORT_UA)

    private val sourceFactory: androidx.media3.exoplayer.source.DefaultMediaSourceFactory by lazy {
        DefaultMediaSourceFactory(DataSource.Factory { httpFactory.createDataSource() })
    }

    val exo: ExoPlayer = ExoPlayer.Builder(context)
        .setTrackSelector(DefaultTrackSelector(context))
        .setMediaSourceFactory(sourceFactory)
        .setLoadControl(
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(30_000, 60_000, 1_000, 3_000)
                .build()
        )
        .setSeekBackIncrementMs(10_000)
        .setSeekForwardIncrementMs(10_000)
        .build()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var subtitles: List<com.arcane.player.SubtitleInfo> = emptyList()
    private var currentSource: PlayerSource? = null

    private val positionPoller = scope.launch {
        while (isActive) {
            delay(300)
            val s = _state.value
            val pos = exo.currentPosition
            val dur = exo.duration.coerceAtLeast(0)
            val buf = exo.bufferedPosition
            if (pos != s.positionMs || dur != s.durationMs || buf != s.bufferedMs) {
                update { it.copy(positionMs = pos, durationMs = dur, bufferedMs = buf, ended = exo.playbackState == Player.STATE_ENDED) }
            }
        }
    }

    init {
        exo.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                update { it.copy(playing = isPlaying, buffering = false) }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                update {
                    it.copy(
                        buffering = playbackState == Player.STATE_BUFFERING,
                        ended = playbackState == Player.STATE_ENDED,
                    )
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                update { it.copy(error = error.errorCodeName, buffering = false) }
            }

            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                update { it.copy(videoW = videoSize.width, videoH = videoSize.height) }
            }

            override fun onPlaybackParametersChanged(params: PlaybackParameters) {
                update { it.copy(speed = params.speed) }
            }
<<<<<<< HEAD
=======

            override fun onTracksChanged(tracks: Tracks) {
                // meTube quality sheet parity: the rungs are the video's real
                // resolutions, not a static list
                val heights = tracks.groups
                    .filter { it.type == TRACK_TYPE_VIDEO && it.length > 0 }
                    .mapNotNull { g -> g.getTrackFormat(0).height.takeIf { h -> h > 0 } }
                    .distinct()
                    .sortedDescending()
                if (heights.isNotEmpty()) {
                    update { it.copy(qualities = listOf("auto") + heights.map { h -> "${h}p" }) }
                }
            }
>>>>>>> main
        })
    }

    fun attachSurface(videoSurface: Any?) {
        when (videoSurface) {
            is android.view.Surface -> exo.setVideoSurface(videoSurface)
            is androidx.media3.ui.PlayerView -> exo.setVideoSurfaceView(null)
        }
    }

    override fun setSource(source: PlayerSource) {
        currentSource = source
        subtitles = source.subtitles
        scope.launch(Dispatchers.Main) {
            runCatching {
                // Per-provider transport headers (Referer / Origin / User-Agent).
                // Without these, most provider CDNs answer 403 and the player
                // loops through "switching server…" forever.
                val requestHeaders = linkedMapOf<String, String>()
                source.headers.forEach { (k, v) ->
                    if (k.isNotBlank() && v.isNotBlank()) requestHeaders[k] = v
                }
                val origin = originOf(source.url)
                if (requestHeaders.keys.none { it.equals("User-Agent", true) }) {
                    requestHeaders["User-Agent"] = DEFAULT_TRANSPORT_UA
                }
                if (requestHeaders.keys.none { it.equals("Referer", true) } && origin.isNotEmpty()) {
                    requestHeaders["Referer"] = "$origin/"
                }
                httpFactory.setDefaultRequestProperties(requestHeaders)

                val subs = source.subtitles.map { sub ->
                    MediaItem.SubtitleConfiguration.Builder(android.net.Uri.parse(sub.url))
                        .setMimeType(guessSubtitleMime(sub.url))
                        .setLabel(sub.label)
                        .setLanguage(sub.lang ?: "en")
                        .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                        .build()
                }

                val meta = MediaMetadata.Builder()
                    .setTitle(source.title.ifEmpty { "ARCANE" })
                    .setArtist(source.episodeLabel)
                    .build()

                val builder = MediaItem.Builder()
                    .setUri(source.url)
                    .setMediaMetadata(meta)
                if (subs.isNotEmpty()) builder.setSubtitleConfigurations(subs)
                val mime = if (source.type == "mp4") MimeTypes.VIDEO_MP4 else MimeTypes.APPLICATION_M3U8
                builder.setMimeType(mime)
                val item = builder.build()

                exo.setMediaItem(item, source.startPositionMs.coerceAtLeast(0))
                exo.repeatMode = if (_state.value.loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
                exo.prepare()
                exo.playWhenReady = source.autoplay
                update {
                    it.copy(
                        positionMs = source.startPositionMs,
                        durationMs = 0,
                        bufferedMs = 0,
                        error = null,
                        ended = false,
                        buffering = true,
                        quality = it.quality,
                        subtitleTracks = listOf("off") + source.subtitles.map { s -> s.label },
                        selectedSubtitle = if (source.subtitles.isNotEmpty()) source.subtitles.firstOrNull()?.label ?: "off" else "off",
                    )
                }
            }
        }
    }

    private fun originOf(url: String): String {
        val m = Regex("^(https?://[^/]+)").find(url) ?: return ""
        return m.groupValues[1]
    }

    private fun guessSubtitleMime(url: String): String = when {
        url.contains(".vtt") -> MimeTypes.TEXT_VTT
        url.contains(".srt") -> MimeTypes.APPLICATION_SUBRIP
        else -> MimeTypes.TEXT_VTT
    }

    override fun play() {
        scope.launch(Dispatchers.Main) { exo.play() }
    }

    override fun pause() {
        scope.launch(Dispatchers.Main) { exo.pause() }
    }

    override fun seekTo(ms: Long, playAfter: Boolean) {
        scope.launch(Dispatchers.Main) {
            exo.seekTo(ms.coerceAtLeast(0))
            if (playAfter) exo.play()
            update { it.copy(positionMs = ms.coerceAtLeast(0), ended = false) }
        }
    }

    override fun setSpeed(speed: Float) {
        scope.launch(Dispatchers.Main) {
            exo.setPlaybackSpeed(speed)
            update { it.copy(speed = speed) }
        }
    }

    /** Quality via HLS track selection (height match; "auto" = ABR). */
    override fun setQuality(quality: String) {
        scope.launch(Dispatchers.Main) {
            val height = quality.filter { it.isDigit() }.toIntOrNull()
            val selector = exo.trackSelector as? DefaultTrackSelector
            if (height == null) {
                selector?.parameters = selector.parameters.buildUpon()
                    .setForceHighestSupportedBitrate(false)
                    .clearOverridesOfType(TRACK_TYPE_VIDEO).build()
            } else {
                val tracks = exo.currentTracks.groups.filter { g -> g.type == TRACK_TYPE_VIDEO }
                var best: TrackSelectionOverride? = null
                for (g in tracks) {
                    val format = g.getTrackFormat(0)
                    if (format.height > 0 && kotlin.math.abs(format.height - height) <= 120) {
                        best = TrackSelectionOverride(g.mediaTrackGroup, 0)
                        break
                    }
                }
                selector?.parameters = selector.parameters.buildUpon()
                    .clearOverridesOfType(TRACK_TYPE_VIDEO)
                    .apply { best?.let { addOverride(it) } }
                    .build()
            }
            update { it.copy(quality = quality) }
        }
    }

    override fun setMuted(muted: Boolean) {
        scope.launch(Dispatchers.Main) {
            exo.volume = if (muted) 0f else _state.value.volume
            update { it.copy(muted = muted) }
        }
    }

    override fun setVolume(volume: Float) {
        scope.launch(Dispatchers.Main) {
            exo.volume = volume.coerceIn(0f, 2f)
            update { it.copy(volume = volume, muted = volume <= 0f) }
        }
    }

    override fun setLoop(loop: Boolean) {
        scope.launch(Dispatchers.Main) {
            exo.repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            update { it.copy(loop = loop) }
        }
    }

    override fun selectSubtitle(label: String) {
        scope.launch(Dispatchers.Main) {
            val selector = exo.trackSelector as? DefaultTrackSelector
            if (label == "off") {
                selector?.parameters = selector.parameters.buildUpon()
                    .setTrackTypeDisabled(TRACK_TYPE_TEXT, true).build()
            } else {
                selector?.parameters = selector.parameters.buildUpon()
                    .setTrackTypeDisabled(TRACK_TYPE_TEXT, false)
                    .setPreferredTextLanguage(label).build()
            }
            update { it.copy(selectedSubtitle = label) }
        }
    }

    override fun setSubtitleScale(scale: Float) { /* view-side caption styling */ }

    override fun enterPip() { com.arcane.player.tryEnterPip() }
    override fun exitPip() { }

    override fun release() {
        positionPoller.cancel()
        runCatching { exo.release() }
    }
}
