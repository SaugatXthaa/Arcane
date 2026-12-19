package com.arcane.player

import android.app.PictureInPictureParams
import android.content.pm.PackageManager
import android.os.Build
import android.util.Rational
import com.arcane.ArcaneApp

/**
 * PiPController — the Android system picture-in-picture bridge (rebuild spec:
 * `androidMain/engine/PiPController.kt`). YouTube parity: the aspect ratio
 * comes from [PipGate] (the real video), auto-enter on Home while playing,
 * and the PiP window shows the activity's video surface only (no chrome).
 */
object AndroidPipController {

    /** True when the device supports system PiP. */
    fun isSupported(): Boolean = runCatching {
        ArcaneApp.appContext().packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    }.getOrDefault(false)

    /** Enter system PiP with the live video aspect (clamped to Android bounds). */
    fun enter(): Boolean {
        val activity = ArcaneApp.currentActivity ?: return false
        return runCatching {
            if (!isSupported()) return@runCatching false
            val aspect = PipGate.aspect.coerceIn(0.418f, 2.39f)
            val b = PictureInPictureParams.Builder()
                .setAspectRatio(Rational((aspect * 100).toInt().coerceAtLeast(42), 100))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) b.setAutoEnterEnabled(true)
            activity.enterPictureInPictureMode(b.build())
        }.getOrDefault(false)
    }
}

actual fun tryEnterPip(): Boolean = AndroidPipController.enter()

actual fun isPipSupported(): Boolean = AndroidPipController.isSupported()
