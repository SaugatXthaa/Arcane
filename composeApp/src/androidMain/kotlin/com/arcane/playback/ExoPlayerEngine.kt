package com.arcane.playback

import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.extractor.DefaultExtractorsFactory
import com.arcane.player.BasePlayerEngine
import com.arcane.player.PlayerCue
import com.arcane.player.PlayerSource
import com.arcane.player.PlayerState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Native ExoPlayer engine (Media3). Every stream container Android plays:
 * progressive MP4 / MKV (Matroska) / WebM / TS / PS / FLV / OGG / WAV / MP3 /
 * FLAC / ADTS with constant-bitrate seeking enabled, plus HLS (.m3u8), DASH
 * (.mpd) and SmoothStreaming media sources — all seekable end to end.
 * Provider headers (Referer/Origin/User-Agent), speed, quality via track
 * selection, caption cues, audio tracks, loop — YouTube-player behavior.
 */
@UnstableApi
class ExoPlayerEngine(private val context: Context) : BasePlayerEngine() {

    private companion object {
        const val DEFAULT_TRANSPORT_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 Chrome/140 Mobile Safari/537.36"

        /** Media3 error codes → short human messages (the chrome shows this). */
        fun humanError(codeName: String): String = when {
            codeName.contains("SOURCE", true) || codeName.contains("IO", true) ->
                "Stream unreachable — network or CDN refused the request"
            codeName.contains("TIMEOUT", true) -> "Stream timed out"
            codeName.contains("Decode", true) || codeName.contains("FORMAT", true) ->
                "This device cannot decode the stream codec"
            codeName.contains("DRM", true) -> "Stream is DRM protected"
            else -> "Playback error ($codeName)"
        }
    }

    private val httpFactory: OkHttpDataSource.Factory = OkHttpDataSource.Factory(
        okhttp3.OkHttpClient.Builder()
            .connectTimeout(java.time.Duration.ofSeconds(20))
            .readTimeout(java.time.Duration.ofSeconds(60))
            .followRedirects(true)
            .build()
    ).setUserAgent(DEFAULT_TRANSPORT_UA)

    /** Progressive extractors — MKV/WebM/MP4/TS/… all seekable (CBR seeking on). */
    private val extractors = DefaultExtractorsFactory()
        .setConstantBitrateSeekingEnabled(true)
        .setTsExtractorTimestampSearchBytes(1_000_000)

    private val sourceFactory: DefaultMediaSourceFactory by lazy {
        DefaultMediaSourceFactory(DataSource.Factory { httpFactory.createDataSource() }, extractors)
    }

    /** Last attached TextureView — the "Capture screenshot" row grabs frames
     *  straight from it (TextureView.getBitmap). */
    var lastTextureView: android.view.TextureView? = null

    val exo: ExoPlayer = ExoPlayer.Builder(context)
        .setTrackSelector(DefaultTrackSelector(context))
        .setMediaSourceFactory(sourceFactory)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(),
            /* handleAudioFocus = */ true,
        )
        .setHandleAudioBecomingNoisy(true)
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
                update { it.copy(error = humanError(error.errorCodeName), buffering = false) }
            }

            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                update { it.copy(videoW = videoSize.width, videoH = videoSize.height) }
            }

            override fun onPlaybackParametersChanged(params: PlaybackParameters) {
                update { it.copy(speed = params.speed) }
            }

            override fun onCues(cueGroup: androidx.media3.common.text.CueGroup) {
                // Android path for caption cues: ExoPlayer parses external AND
                // embedded (HLS WebVTT) text tracks, the chrome draws them.
                val lines = cueGroup.cues.mapNotNull { c -> c.text?.toString()?.takeIf { it.isNotBlank() } }
                _cues.value = lines.map { PlayerCue(it) }
            }

            override fun onTracksChanged(tracks: Tracks) {
                // Quality rungs = the video's real resolutions, not a static list.
                val heights = tracks.groups
                    .filter { it.type == C.TRACK_TYPE_VIDEO && it.length > 0 }
                    .mapNotNull { g -> g.getTrackFormat(0).height.takeIf { h -> h > 0 } }
                    .distinct()
                    .sortedDescending()
                if (heights.isNotEmpty()) {
                    update { it.copy(qualities = listOf("auto") + heights.map { h -> "${h}p" }) }
                }
                // Text tracks: external subtitle labels + embedded stream labels.
                val textLabels = tracks.groups
                    .filter { it.type == C.TRACK_TYPE_TEXT && it.length > 0 }
                    .flatMap { g -> (0 until g.length).mapNotNull { i -> g.getTrackFormat(i).label } }
                    .filter { it.isNotBlank() }
                    .distinct()
                val external = subtitles.map { it.label }
                val merged = (external + textLabels).distinct()
                update {
                    it.copy(
                        subtitleTracks = if (merged.isEmpty()) listOf("off") else listOf("off") + merged,
                    )
                }
                // Audio tracks (by language label) for the audio sheet.
                val audioLabels = tracks.groups
                    .filter { it.type == C.TRACK_TYPE_AUDIO && it.length > 0 }
                    .mapNotNull { g ->
                        g.getTrackFormat(0).label?.takeIf { l -> l.isNotBlank() }
                            ?: g.getTrackFormat(0).language?.takeIf { l -> l.isNotBlank() }
                    }
                    .distinct()
                if (audioLabels.isNotEmpty()) update { it.copy(audioTracks = audioLabels) }
            }
        })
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
                // Mime hints: HLS/DASH/SS get their media source; EVERYTHING
                // else (mp4, mkv, webm, ts, mp3, local files…) is left to the
                // progressive extractors to sniff — no forced container.
                when (source.type.lowercase()) {
                    "hls", "m3u8" -> builder.setMimeType(MimeTypes.APPLICATION_M3U8)
                    "dash", "mpd" -> builder.setMimeType(MimeTypes.APPLICATION_MPD)
                    "ss", "smoothstreaming" -> builder.setMimeType(MimeTypes.APPLICATION_SS)
                    else -> Unit
                }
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
                        title = source.title,
                        episodeLabel = source.episodeLabel,
                        subtitleTracks = if (source.subtitles.isEmpty()) listOf("off") else listOf("off") + source.subtitles.map { s -> s.label },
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

    /** Quality via track selection (height match; "auto" = ABR). */
    override fun setQuality(quality: String) {
        scope.launch(Dispatchers.Main) {
            val height = quality.filter { it.isDigit() }.toIntOrNull()
            val selector = exo.trackSelector as? DefaultTrackSelector
            if (height == null) {
                selector?.parameters = selector.parameters.buildUpon()
                    .setForceHighestSupportedBitrate(false)
                    .clearOverridesOfType(C.TRACK_TYPE_VIDEO).build()
            } else {
                val tracks = exo.currentTracks.groups.filter { g -> g.type == C.TRACK_TYPE_VIDEO }
                var best: TrackSelectionOverride? = null
                for (g in tracks) {
                    val format = g.getTrackFormat(0)
                    if (format.height > 0 && kotlin.math.abs(format.height - height) <= 120) {
                        best = TrackSelectionOverride(g.mediaTrackGroup, 0)
                        break
                    }
                }
                selector?.parameters = selector.parameters.buildUpon()
                    .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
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

    /** Caption selection: exact-label track override first, language fallback. */
    override fun selectSubtitle(label: String) {
        scope.launch(Dispatchers.Main) {
            if (label == "off") {
                exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
                _cues.value = emptyList()
            } else {
                var applied = false
                for (g in exo.currentTracks.groups) {
                    if (g.type != C.TRACK_TYPE_TEXT) continue
                    val hit = (0 until g.length).any { i -> g.getTrackFormat(i).label == label }
                    if (hit) {
                        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                            .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, 0))
                            .build()
                        applied = true
                        break
                    }
                }
                if (!applied) {
                    exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                        .setPreferredTextLanguage(label).build()
                }
            }
            update { it.copy(selectedSubtitle = label) }
        }
    }

    override fun setSubtitleScale(scale: Float) { /* caption overlay styles in chrome */ }

    override fun enterPip() { com.arcane.player.tryEnterPip() }
    override fun exitPip() { }

    override fun release() {
        positionPoller.cancel()
        runCatching { exo.release() }
    }
}
