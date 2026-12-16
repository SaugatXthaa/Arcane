package com.arcane.player

import android.app.PictureInPictureParams
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.arcane.ArcaneApp
import com.arcane.playback.WebViewPlayerEngine

/**
 * Android platform player surface — hosts the WebViewPlayerEngine's WebView
 * (the bundled :ytplayer replica). The same WebView instance is re-parented
 * between the watch page, the floating mini window and system PiP, so
 * playback never restarts.
 */
@Composable
actual fun PlayerSurface(engine: PlayerEngine, modifier: Modifier) {
    val webEngine = engine as? WebViewPlayerEngine ?: return
    val context = LocalContext.current
    // keep a stable reference so the view is not re-created on recomposition
    val view = remember(webEngine) { webEngine.webView }

    AndroidView(
        factory = { ctx ->
            view.parent?.let { parent ->
                (parent as? ViewGroup)?.removeView(view)
            }
            // WebView must be created with an activity-ish context; if the
            // engine's context differs, re-create is not needed — the pool
            // keeps one engine per app process.
            ctx
            view
        },
        update = { v ->
            v.parent?.let { parent ->
                (parent as? ViewGroup)?.removeView(v)
            }
        },
        modifier = modifier,
        onRelease = { v ->
            // do NOT destroy the pooled WebView on leaving the watch page —
            // the floating mini window may re-attach it
            v.parent?.let { parent ->
                (parent as? ViewGroup)?.removeView(v)
            }
        },
    )
}

/* ------------------------------------------------------------------ */
/* System bridges — brightness / volume / fullscreen / PiP / haptics    */
/* (engine-agnostic: used by the :ytplayer web player on both platforms) */
/* ------------------------------------------------------------------ */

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
            ?: android.provider.Settings.System.getInt(
                activity.contentResolver,
                android.provider.Settings.System.SCREEN_BRIGHTNESS,
            ) / 255f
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
