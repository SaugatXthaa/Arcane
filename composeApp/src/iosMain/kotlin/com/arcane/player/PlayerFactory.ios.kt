package com.arcane.player

import com.arcane.playback.AVPlayerEngine

/** Creates the platform player engine — NATIVE AVPlayer on iOS (HLS + MP4
 *  via AVFoundation, external WebVTT/SRT captions via the shared parser).
 *  The old WebView player engine is gone for good. */
actual fun createPlayerEngine(): PlayerEngine = AVPlayerEngine()
