package com.arcane.player.gestures

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import com.arcane.player.ui.YouTubeDims

/**
 * SwipeGestures — the rebuild spec's swipe layer:
 *  · Swipe UP (velocity > 300dp/s) → enter fullscreen
 *  · Swipe DOWN in fullscreen → exit fullscreen (YouTube: slide down to exit)
 *
 * The detector works on vertical drags only; horizontal and pinch routing
 * stays in YouTubePlayer's main funnel so gestures never fight.
 */

/** Which vertical swipe fired — the fullscreen state machine consumes it. */
enum class SwipeDirection { UP, DOWN }

data class SwipeResult(val direction: SwipeDirection, val velocityDpPerSec: Float)

/**
 * Vertical swipe detector with the 300dp/s velocity threshold. Fires
 * [onSwipe] once per completed gesture when the velocity clears the limit.
 * Vertical drags are consumed so the horizontal seek-drag never engages.
 */
fun Modifier.swipeUpDownGestures(
    enabled: Boolean,
    onSwipe: (SwipeResult) -> Unit,
): Modifier = pointerInput(enabled) {
    if (!enabled) return@pointerInput
    val dens = density
    awaitEachGesture {
        val down = awaitFirstDown()
        val tracker = VelocityTracker()
        tracker.resetTracking()
        var totalDy = 0f
        var lastY = down.position.y
        while (true) {
            val event = awaitPointerEvent()
            val pressed = event.changes.filter { it.pressed }
            if (pressed.isEmpty()) {
                val velocity = tracker.calculateVelocity()
                val dpPerSec = velocity.y / dens
                val up = totalDy < 0f
                if (kotlin.math.abs(dpPerSec) >= YouTubeDims.swipeVelocity &&
                    kotlin.math.abs(totalDy) > 64f
                ) {
                    onSwipe(
                        SwipeResult(
                            direction = if (up) SwipeDirection.UP else SwipeDirection.DOWN,
                            velocityDpPerSec = kotlin.math.abs(dpPerSec),
                        ),
                    )
                }
                break
            }
            val change = pressed.first()
            val dy = change.position.y - lastY
            lastY = change.position.y
            totalDy += dy
            tracker.addPosition(change.uptimeMillis, change.position)
            // consume vertical movement so the horizontal seek funnel ignores it
            val pos = change.positionChange()
            if (pos.y != 0f) change.consume()
        }
    }
}

/** Which screen edge a pointer sits on — volume/brightness drag routing. */
enum class ScreenEdge { LEFT, RIGHT, NONE }

fun edgeOf(x: Float, width: Float, edgeZoneFraction: Float = 1f / 6f): ScreenEdge {
    val zone = width * edgeZoneFraction
    return when {
        x <= zone -> ScreenEdge.LEFT
        x >= width - zone -> ScreenEdge.RIGHT
        else -> ScreenEdge.NONE
    }
}

/** Drag delta → 0..1 step (negative dy = increase, YouTube direction). */
fun dragDeltaToFraction(deltaY: Float, heightPx: Float, current: Float): Float =
    (current - deltaY / maxOf(1f, heightPx) * 1.5f).coerceIn(0f, 1f)
