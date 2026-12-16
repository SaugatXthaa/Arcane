package com.arcane.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

/**
 * The :ytplayer player — the 1:1 YouTube replica now running as the app's
 * default player on BOTH platforms. All chrome, gestures, settings sheets,
 * PiP floating-window behavior, lock pills, progress line and autoplay live
 * in the bundled web player (same-to-same with the reference recordings);
 * the native side owns the video surface (WebView engine), the system
 * bridges (brightness/volume/fullscreen/PiP/haptics) and the app glue
 * (next/prev episode, progress save, servers, downloads).
 *
 * The old native Compose player chrome (ArcanePlayer) is permanently
 * removed — this composable is the only player surface.
 */
@Composable
fun WebPlayer(
    engine: PlayerEngine,
    host: PlayerHost,
    modifier: Modifier = Modifier,
) {
    val state by engine.state.collectAsState()

    // PiP eligibility — Android auto-enters system PiP on Home press while
    // a video is actively playing (exact YouTube behavior).
    LaunchedEffect(state.playing, state.error) {
        PipGate.eligible = state.playing && state.error == null
    }
    LaunchedEffect(state.videoW, state.videoH) {
        if (state.videoW > 0 && state.videoH > 0) {
            PipGate.aspect = state.videoW.toFloat() / state.videoH.toFloat()
        } else {
            PipGate.aspect = 16f / 9f
        }
    }

    // Bridge events → app glue
    LaunchedEffect(engine) {
        engine.events.collect { event ->
            when (event) {
                is WebPlayerEvent.Action -> when (event.action) {
                    "minimize" -> {
                        // chevron-down: the engine is pooled — the watch page's
                        // dispose hands it to the floating mini window
                        if (state.fullscreen) {
                            exitImmersiveFullscreen()
                            host.onFullscreenChanged(false)
                        }
                        MiniPlayer.minimizePending = true
                        host.onBack()
                    }
                    "closeTab" -> {
                        // X / PiP close mark: close the playing tab completely
                        if (state.fullscreen) {
                            exitImmersiveFullscreen()
                            host.onFullscreenChanged(false)
                        }
                        host.onCloseTab()
                    }
                    "next" -> host.onNextEpisode()
                    "prev" -> host.onPrevEpisode()
                    "ended" -> host.onEpisodeEnded()
                    "servers" -> host.onServersClicked()
                    "like" -> host.onLikeToggle()
                    "dislike" -> host.onDislikeToggle()
                    "save" -> host.onSaveToList()
                    "comments" -> host.onCommentsClick()
                    "share" -> host.onShareClick()
                    "download" -> host.onDownloadClick()
                    "pipEntered" -> host.onPipEntered()
                }
                is WebPlayerEvent.Fullscreen -> {
                    if (event.on) {
                        if (event.orientation == "landscape") enterImmersiveFullscreen()
                        // portrait fullscreen keeps the phone upright — only
                        // the page reflows (host hides its chrome)
                        host.onFullscreenChanged(true)
                    } else {
                        exitImmersiveFullscreen()
                        host.onFullscreenChanged(false)
                    }
                }
                is WebPlayerEvent.Gesture -> when (event.kind) {
                    "brightness" -> setSystemBrightness(event.value.coerceIn(0.01f, 1f))
                    "volume" -> setMediaVolume(event.value.coerceIn(0f, 1f))
                }
                is WebPlayerEvent.ProgressSave ->
                    host.onProgressSave(event.positionMs, event.durationMs)
                is WebPlayerEvent.StreamError -> Unit // the player shows its own error chip
                WebPlayerEvent.Ready -> Unit // the engine already flushes pending sources
                WebPlayerEvent.Haptic -> playerHaptic()
            }
        }
    }

    Box(modifier.fillMaxSize().background(Color.Black)) {
        PlayerSurface(engine, Modifier.fillMaxSize())
    }

    DisposableEffect(engine) {
        onDispose {
            if (state.fullscreen) {
                exitImmersiveFullscreen()
                host.onFullscreenChanged(false)
            }
        }
    }
}
