package com.arcane.player

import com.arcane.ArcaneApp
import com.arcane.playback.ExoPlayerEngine

/** Creates the platform player engine — NATIVE Media3/ExoPlayer on Android
 *  (every container: MP4 / MKV / WebM / TS / MP3 / FLAC + HLS / DASH / SS).
 *  The old WebView player engine is gone for good. */
actual fun createPlayerEngine(): PlayerEngine = ExoPlayerEngine(ArcaneApp.appContext())
