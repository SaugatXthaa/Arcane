package com.arcane.player

/** Creates the platform player engine (ExoPlayer on Android, AVPlayer on iOS). */
expect fun createPlayerEngine(): PlayerEngine
