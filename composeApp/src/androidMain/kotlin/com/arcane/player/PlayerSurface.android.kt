package com.arcane.player

import com.arcane.playback.ExoPlayerEngine

import android.app.PictureInPictureParams
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.provider.Settings
import android.view.TextureView
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import com.arcane.ArcaneApp
import kotlin.math.max

/**
 * Android platform player surface — a TextureView driving the native
 * Media3/ExoPlayer video out (no WebView anywhere). The same TextureView
 * composition works in the watch page, the floating mini window and the
 * system PiP window; playback never restarts because the engine (not the
 * view) is pooled in WatchEnginePool.
 */
@UnstableApi
@Composable
actual fun PlayerSurface(engine: PlayerEngine, modifier: Modifier) {
    val exoEngine = engine as? ExoPlayerEngine ?: return
    val zoom by exoEngine.zoomMode.collectAsState()
    val context = LocalContext.current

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
                c.systemBarsBehavior = WindowInsetsControllerRetry.BEHAVIOR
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

private object WindowInsetsControllerRetry {
    const val BEHAVIOR = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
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

actual fun tryEnterPip(): Boolean {
    val activity = ArcaneApp.currentActivity ?: return false
    return runCatching {
        if (!isPipSupported()) return@runCatching false
        val aspect = PipGate.aspect.coerceIn(0.418f, 2.39f)
        val b = PictureInPictureParams.Builder()
            .setAspectRatio(android.util.Rational((aspect * 100).toInt().coerceAtLeast(42), 100))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) b.setAutoEnterEnabled(true)
        activity.enterPictureInPictureMode(b.build())
    }.getOrDefault(false)
}

actual fun isPipSupported(): Boolean = runCatching {
    ArcaneApp.appContext().packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
}.getOrDefault(false)

actual fun playerHaptic() {
    val activity = ArcaneApp.currentActivity ?: return
    runCatching {
        activity.window.decorView.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
    }
}

/* ------------------------------------------------------------------ */
/* v3.41 bridges — skip sound, clipboard, OS share sheet, gallery save, */
/* backup export (share sheet / Photos / Downloads).                    */
/* ------------------------------------------------------------------ */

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
