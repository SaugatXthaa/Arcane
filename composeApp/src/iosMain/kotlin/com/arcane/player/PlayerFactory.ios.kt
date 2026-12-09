package com.arcane.player

import com.arcane.playback.AVPlayerEngine

actual fun createPlayerEngine(): PlayerEngine = AVPlayerEngine()
