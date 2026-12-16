package com.arcane

import android.app.PictureInPictureParams
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.arcane.ui.App

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            App()
        }
    }

    /**
     * YouTube parity: pressing Home/Gesture-Home while an episode is playing
     * drops the app straight into system PiP (the floating player window).
     * The player marks eligibility via PipGate while the watch page is up.
     */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (!com.arcane.player.PipGate.eligible) return
        runCatching {
            if (!packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)) return
            val aspect = com.arcane.player.PipGate.aspect
                .coerceIn(0.418f, 2.39f)          // Android PiP aspect bounds
            val b = PictureInPictureParams.Builder()
                .setAspectRatio(Rational((aspect * 100).toInt().coerceAtLeast(42), 100))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) b.setAutoEnterEnabled(true)
            enterPictureInPictureMode(b.build())
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        // the WebView engine renders minimal PiP chrome inside the system
        // PiP window (YouTube PiP parity)
        (com.arcane.ui.watch.WatchEnginePool.engineOrNull() as? com.arcane.playback.WebViewPlayerEngine)
            ?.setEmbedConfig(miniMode = false, systemPip = isInPictureInPictureMode)
        if (!isInPictureInPictureMode) {
            // exited PiP: restore normal chrome
            (com.arcane.ui.watch.WatchEnginePool.engineOrNull() as? com.arcane.playback.WebViewPlayerEngine)
                ?.setEmbedConfig(miniMode = false, systemPip = false)
        }
    }
}
