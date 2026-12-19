package com.arcane.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.arcane.player.ui.YouTubeDims

/**
 * YouTubeMiniPlayer — the floating in-app miniplayer store (rebuild spec:
 * `player/YouTubeMiniPlayer.kt`). YouTube/PiP parity for BOTH platforms.
 *
 * Spec matched:
 *  · Shrink while playing → 320dp × 180dp window (16:9)
 *  · Position: bottom-right with the 16dp margin
 *  · Tap → restore the watch page; drag → reposition
 *  · Close button (X) → close completely (never expand back)
 *
 * The watch page hands its still-playing engine to this store when the user
 * taps the player's chevron-down (or the PiP button, or swipes the portrait
 * player down): AppRoot then renders a draggable, pinch-resizable floating
 * window over ANY tab while audio+video keep playing (WatchEnginePool keeps
 * the engine alive across back navigation). Tapping the window re-opens the
 * watch page on the same episode; the engine's lastUrl guard resumes instead
 * of restarting.
 */
object MiniPlayer {
    /** Set by the player right before host.onBack(); consumed by the watch page. */
    var minimizePending = false

    /** Floating window visible over the tab scaffold / non-watch routes. */
    var active by mutableStateOf(false)

    var mediaId: Int = 0
    var episode: Int = 1
    var title: String = ""
    var epLabel: String = ""

    /** Last drag position + width (dp) — remembered across tab switches.
     *  Default = the spec's 320dp-wide 16:9 window. */
    var posX by mutableFloatStateOf(Float.NaN)
    var posY by mutableFloatStateOf(Float.NaN)
    var widthDp by mutableFloatStateOf(YouTubeDims.miniPlayerWidth.value)

    fun activate(mediaId: Int, episode: Int, title: String, epLabel: String) {
        this.mediaId = mediaId
        this.episode = episode
        this.title = title
        this.epLabel = epLabel
        active = true
    }

    fun dismiss() {
        active = false
        minimizePending = false
    }
}
