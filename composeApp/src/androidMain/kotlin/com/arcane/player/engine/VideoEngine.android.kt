package com.arcane.player

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioManager
import android.os.Build
import android.provider.Settings
import android.os.Handler
import android.os.Looper
import android.view.TextureView
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.WindowInsetsController
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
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
import com.arcane.ArcaneApp
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * VideoEngine actual — NATIVE Media3/ExoPlayer on Android (rebuild spec:
 * `androidMain/engine/VideoEngine.android.kt`). Every stream container
 * Android plays: progressive MP4 / MKV (Matroska) / WebM / TS / PS / FLV /
 * OGG / WAV / MP3 / FLAC with constant-bitrate seeking enabled, plus HLS
 * (.m3u8), DASH (.mpd) and SmoothStreaming — all seekable end to end.
 * Provider headers (Referer/Origin/User-Agent), speed, quality via track
 * selection, caption cues, audio tracks, loop — YouTube-player behavior.
 * No WebView anywhere.
 */
@UnstableApi
class ExoPlayerEngine(private val context: Context) : BaseVideoEngine() {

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
            .build(),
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
                .build(),
        )
        .setSeekBackIncrementMs(10_000)
        .setSeekForwardIncrementMs(10_000)
        .build()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var subtitles: List<SubtitleInfo> = emptyList()
    private var currentSource: PlayerSource? = null

    private val positionPoller = scope.launch {
        while (isActive) {
            delay(300)
            val s = _state.value
            val pos = exo.currentPosition
            val dur = exo.duration.coerceAtLeast(0)
            val buf = exo.bufferedPosition
            if (pos != s.positionMs || dur != s.durationMs || buf != s.bufferedMs) {
                update {
                    it.copy(
                        positionMs = pos,
                        durationMs = dur,
                        bufferedMs = buf,
                        ended = exo.playbackState == Player.STATE_ENDED,
                    )
                }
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
        lastSource = source
        currentSource = source
        subtitles = source.subtitles
        scope.launch(Dispatchers.Main) {
            runCatching {
                // Per-provider transport headers (Referer / Origin / User-Agent).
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
                        title = source.title,
                        episodeLabel = source.episodeLabel,
                        subtitleTracks = if (source.subtitles.isEmpty()) {
                            listOf("off")
                        } else {
                            listOf("off") + source.subtitles.map { s -> s.label }
                        },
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

    override fun enterPip() { tryEnterPip() }
    override fun exitPip() { }

    override fun release() {
        positionPoller.cancel()
        runCatching { exo.release() }
    }
}

/** Creates the platform player engine — NATIVE Media3/ExoPlayer on Android. */
@UnstableApi
actual fun createPlayerEngine(): PlayerEngine = ExoPlayerEngine(ArcaneApp.appContext())

/* ================================================================== */
/* Platform surface + system expects                                   */
/* ================================================================== */

@UnstableApi
@Composable
actual fun PlayerSurface(engine: PlayerEngine, modifier: Modifier) {
    val exoEngine = engine as? ExoPlayerEngine ?: return
    val zoom by exoEngine.zoomMode.collectAsState()

    var attachedView: TextureView? = remember { null }

    AndroidView(
        factory = { ctx ->
            val tv = TextureView(ctx)
            attachedView = tv
            exoEngine.lastTextureView = tv
            exoEngine.exo.setVideoTextureView(tv)
            tv
        },
        update = { tv ->
            if (attachedView !== tv) {
                attachedView = tv
                exoEngine.lastTextureView = tv
                exoEngine.exo.setVideoTextureView(tv)
            }
            val state = exoEngine.state.value
            val vw = state.videoW
            val vh = state.videoH
            val cw = tv.width
            val ch = tv.height
            if (cw > 0 && ch > 0 && vw > 0 && vh > 0) {
                val viewAspect = cw.toFloat() / ch
                val videoAspect = vw.toFloat() / vh
                val sx: Float
                val sy: Float
                when (zoom) {
                    "fill" -> {
                        val scale = (if (videoAspect > viewAspect) {
                            (ch.toFloat() / vh) / (cw.toFloat() / vw)
                        } else {
                            (cw.toFloat() / vw) / (ch.toFloat() / vh)
                        }).coerceAtLeast(1f)
                        sx = scale; sy = scale
                    }
                    "zoom" -> { sx = 1.6f; sy = 1.6f }
                    else -> { sx = 1f; sy = 1f }
                }
                tv.scaleX = sx
                tv.scaleY = sy
            }
        },
        modifier = modifier,
    )
}

actual fun setSystemBrightness(value: Float) {
    val activity = ArcaneApp.currentActivity ?: return
    runCatching {
        val lp = activity.window.attributes
        lp.screenBrightness = value.coerceIn(0.01f, 1f)
        activity.window.attributes = lp
    }
}

actual fun getSystemBrightness(): Float {
    val activity = ArcaneApp.currentActivity ?: return 0.5f
    return runCatching {
        activity.window.attributes.screenBrightness.takeIf { it >= 0f }
            ?: Settings.System.getInt(activity.contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f
    }.getOrDefault(0.5f)
}

actual fun setMediaVolume(value: Float) {
    val ctx = ArcaneApp.appContext()
    val am = ctx.getSystemService(android.content.Context.AUDIO_SERVICE) as? AudioManager ?: return
    val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    val target = (value.coerceIn(0f, 1f) * max).toInt()
    runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0) }
}

actual fun getMediaVolume(): Float {
    val ctx = ArcaneApp.appContext()
    val am = ctx.getSystemService(android.content.Context.AUDIO_SERVICE) as? AudioManager ?: return 0.7f
    val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    return am.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max
}

actual fun enterImmersiveFullscreen(mediaLandscape: Boolean) {
    val activity = ArcaneApp.currentActivity ?: return
    runCatching {
        activity.requestedOrientation = if (mediaLandscape) {
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        }
        val window = activity.window
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let { c ->
                c.hide(WindowInsets.Type.systemBars())
                c.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility =
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        }
        val lp = window.attributes
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        window.attributes = lp
    }
}

actual fun exitImmersiveFullscreen() {
    val activity = ArcaneApp.currentActivity ?: return
    runCatching {
        activity.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        val window = activity.window
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.show(WindowInsets.Type.systemBars())
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        }
        val lp = window.attributes
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT
        window.attributes = lp
    }
}

actual fun playerHaptic() {
    val activity = ArcaneApp.currentActivity ?: return
    runCatching {
        activity.window.decorView.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
    }
}

/* ---------------------------- v3.41 bridges ---------------------------- */

private var skipTone: android.media.ToneGenerator? = null

actual fun playSkipSound() {
    runCatching {
        val tg = skipTone ?: android.media.ToneGenerator(
            android.media.AudioManager.STREAM_MUSIC,
            (0.55f * 100).toInt().coerceIn(0, 100),
        ).also { skipTone = it }
        tg.startTone(android.media.ToneGenerator.TONE_PROP_BEEP, 120)
    }
}

actual fun copyToClipboard(label: String, text: String) {
    runCatching {
        val ctx = ArcaneApp.appContext()
        val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
            as? android.content.ClipboardManager ?: return
        cm.setPrimaryClip(android.content.ClipData.newPlainText(label.ifBlank { "ARCANE" }, text))
    }
}

actual fun getClipboardText(): String? = runCatching {
    val ctx = ArcaneApp.appContext()
    val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
        as? android.content.ClipboardManager ?: return@runCatching null
    cm.primaryClip?.getItemAt(0)?.text?.toString()
}.getOrNull()

actual fun shareText(title: String, text: String) {
    runCatching {
        val activity = ArcaneApp.currentActivity ?: ArcaneApp.appContext()
        val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(android.content.Intent.EXTRA_SUBJECT, title)
            putExtra(android.content.Intent.EXTRA_TEXT, text)
        }
        val chooser = android.content.Intent.createChooser(intent, title.ifBlank { "Share" })
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        activity.startActivity(chooser)
    }
}

/** Shareable URI for a downloaded file (FileProvider on N+, direct URI below). */
private fun downloadUri(filePath: String, mime: String): android.net.Uri {
    val f = java.io.File(filePath)
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
        androidx.core.content.FileProvider.getUriForFile(
            ArcaneApp.appContext(),
            ArcaneApp.appContext().packageName + ".downloads",
            f,
        )
    } else {
        @Suppress("DEPRECATION")
        android.net.Uri.fromFile(f)
    }
}

actual fun shareFile(title: String, filePath: String, mime: String): Boolean = runCatching {
    val activity = ArcaneApp.currentActivity ?: return@runCatching false
    val uri = downloadUri(filePath, mime)
    val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
        type = mime.ifBlank { "video/mp4" }
        putExtra(android.content.Intent.EXTRA_SUBJECT, title)
        putExtra(android.content.Intent.EXTRA_STREAM, uri)
        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    val chooser = android.content.Intent.createChooser(intent, title.ifBlank { "Share" })
    activity.startActivity(chooser)
    true
}.getOrDefault(false)

actual fun saveToGallery(title: String, filePath: String, isVideo: Boolean): Boolean = runCatching {
    val ctx = ArcaneApp.appContext()
    val f = java.io.File(filePath)
    if (!f.exists()) return@runCatching false
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val values = android.content.ContentValues().apply {
            put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, title.ifBlank { f.name })
            put(
                android.provider.MediaStore.MediaColumns.MIME_TYPE,
                if (isVideo) "video/mp4" else "audio/mp4",
            )
            put(
                android.provider.MediaStore.MediaColumns.RELATIVE_PATH,
                if (isVideo) android.os.Environment.DIRECTORY_MOVIES + "/ARCANE"
                else android.os.Environment.DIRECTORY_MUSIC + "/ARCANE",
            )
        }
        val collection = if (isVideo) {
            android.provider.MediaStore.Video.Media.getContentUri(android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            android.provider.MediaStore.Audio.Media.getContentUri(android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY)
        }
        val uri = ctx.contentResolver.insert(collection, values) ?: return@runCatching false
        ctx.contentResolver.openOutputStream(uri)?.use { out ->
            f.inputStream().use { it.copyTo(out) }
        } ?: return@runCatching false
        true
    } else {
        @Suppress("DEPRECATION")
        val dir = android.os.Environment.getExternalStoragePublicDirectory(
            if (isVideo) android.os.Environment.DIRECTORY_MOVIES else android.os.Environment.DIRECTORY_MUSIC,
        )
        val target = java.io.File(dir, "ARCANE")
        target.mkdirs()
        val out = java.io.File(target, f.name)
        f.copyTo(out, overwrite = true)
        android.media.MediaScannerConnection.scanFile(ctx, arrayOf(out.path), null, null)
        true
    }
}.getOrDefault(false)

actual fun exportTextFile(name: String, content: String): String? = runCatching {
    val ctx = ArcaneApp.appContext()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val values = android.content.ContentValues().apply {
            put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "application/json")
            put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS)
        }
        val uri = ctx.contentResolver.insert(
            android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            values,
        ) ?: return@runCatching null
        ctx.contentResolver.openOutputStream(uri)?.use { out ->
            out.write(content.toByteArray(Charsets.UTF_8))
        } ?: return@runCatching null
        "Downloads/$name"
    } else {
        val dir = java.io.File(ctx.filesDir, "exports").apply { mkdirs() }
        val f = java.io.File(dir, name)
        f.writeText(content)
        f.absolutePath
    }
}.getOrNull()

actual fun capturePlayerScreenshot(engine: PlayerEngine): Boolean = runCatching {
    val exo = engine as? ExoPlayerEngine ?: return false
    val tv = exo.lastTextureView ?: return false
    val bmp = tv.bitmap ?: return false
    val ctx = tv.context
    val dir = File(ctx.cacheDir, "screenshots").apply { mkdirs() }
    val out = File(dir, "arcane_${System.currentTimeMillis()}.png")
    out.outputStream().use { fos ->
        bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, fos)
    }
    val ok = saveToGallery("ARCANE screenshot", out.absolutePath, isVideo = false)
    out.delete()
    ok
}.getOrDefault(false)

/* ------------------------- OTG motion (accelerometer) ------------------------- */

private const val OTG_MOTION_SECONDS = 60
private const val OTG_MOTION_THRESHOLD = 1.6f

private object OtgMotionAndroid {
    var manager: SensorManager? = null
    var listener: SensorEventListener? = null
    var handler = Handler(Looper.getMainLooper())
    var onTrigger: (() -> Unit)? = null
    var motionSeconds = 0f
    var lastSampleAt = 0L
}

actual fun otgMotionStart(onTrigger: () -> Unit) {
    if (OtgMotionAndroid.listener != null) {
        OtgMotionAndroid.onTrigger = onTrigger
        return
    }
    val ctx = ArcaneApp.instance
    val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return
    val sensor = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
    OtgMotionAndroid.onTrigger = onTrigger
    OtgMotionAndroid.motionSeconds = 0f
    OtgMotionAndroid.lastSampleAt = 0L
    val l = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val now = System.currentTimeMillis()
            val last = OtgMotionAndroid.lastSampleAt
            OtgMotionAndroid.lastSampleAt = now
            if (last == 0L) return
            val dt = (now - last) / 1000f
            if (dt <= 0f || dt > 1f) return
            val magnitude = kotlin.math.sqrt(
                event.values[0] * event.values[0] +
                    event.values[1] * event.values[1] +
                    event.values[2] * event.values[2],
            )
            val deviation = kotlin.math.abs(magnitude - SensorManager.GRAVITY_EARTH)
            if (deviation > OTG_MOTION_THRESHOLD) {
                OtgMotionAndroid.motionSeconds += dt
                if (OtgMotionAndroid.motionSeconds >= OTG_MOTION_SECONDS) {
                    OtgMotionAndroid.motionSeconds = 0f
                    val cb = OtgMotionAndroid.onTrigger
                    if (cb != null) OtgMotionAndroid.handler.post { cb() }
                }
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }
    OtgMotionAndroid.listener = l
    OtgMotionAndroid.manager = sm
    sm.registerListener(l, sensor, SensorManager.SENSOR_DELAY_GAME)
}

actual fun otgMotionStop() {
    val l = OtgMotionAndroid.listener ?: return
    runCatching { OtgMotionAndroid.manager?.unregisterListener(l) }
    OtgMotionAndroid.listener = null
    OtgMotionAndroid.manager = null
    OtgMotionAndroid.motionSeconds = 0f
    OtgMotionAndroid.lastSampleAt = 0L
}
