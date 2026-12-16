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
            exoEngine.exo.setVideoTextureView(tv)
            tv
        },
        update = { tv ->
            if (attachedView !== tv) {
                attachedView = tv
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

actual fun enterImmersiveFullscreen() {
    val activity = ArcaneApp.currentActivity ?: return
    runCatching {
        activity.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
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
