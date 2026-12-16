package com.arcane.player

import com.arcane.playback.WebViewPlayerEngine

/** Creates the platform player engine — the bundled :ytplayer web player
 *  rendered in a WKWebView on iOS (AVPlayer engine permanently removed). */
actual fun createPlayerEngine(): PlayerEngine = WebViewPlayerEngine()
