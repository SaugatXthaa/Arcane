package com.arcane

import android.app.PictureInPictureParams
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.arcane.features.DeepLink
import com.arcane.ui.App

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // deep link — cold start via arcane://watch?… or https://arcane.app/watch?…
        intent?.dataString?.let { DeepLink.handle(it) }
        setContent {
            App()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // deep link — warm start (singleTask launch mode routes here)
        intent.dataString?.let { DeepLink.handle(it) }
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
        // While the system PiP window shows the activity, AppRoot renders the
        // NATIVE video surface only (no app chrome) — exact YouTube PiP.
        com.arcane.player.SystemPip.active = isInPictureInPictureMode
    }
}
