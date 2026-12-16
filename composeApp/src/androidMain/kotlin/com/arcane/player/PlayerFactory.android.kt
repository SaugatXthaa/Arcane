package com.arcane.player

import com.arcane.playback.WebViewPlayerEngine

/** Creates the platform player engine — the bundled :ytplayer web player
 *  rendered in a WebView on Android (ExoPlayer engine permanently removed). */
actual fun createPlayerEngine(): PlayerEngine = WebViewPlayerEngine(com.arcane.ArcaneApp.appContext())
