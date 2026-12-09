package com.arcane.player

import com.arcane.playback.ExoPlayerEngine
import androidx.media3.common.util.UnstableApi

@UnstableApi
actual fun createPlayerEngine(): PlayerEngine = ExoPlayerEngine(com.arcane.ArcaneApp.appContext())
