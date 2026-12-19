package com.arcane.player.engine

/**
 * VideoEngineState — the sealed playback-state contract (rebuild spec:
 * `engine/VideoEngineState.kt // sealed class`). The native engines publish
 * a state stream through this type so the chrome (and any surface that
 * mirrors playback: mini window, PiP, lock screen) always knows the exact
 * engine stage without guessing from booleans.
 */
sealed class VideoEngineState {
    /** No source loaded yet. */
    data object Idle : VideoEngineState()

    /** Preparing the media (HLS playlist / DASH manifest / extractor sniff). */
    data object Loading : VideoEngineState()

    /** Media prepared but stalled — buffering mid-playback. */
    data object Buffering : VideoEngineState()

    /** Actively playing at [speed]. */
    data class Playing(val speed: Float = 1f) : VideoEngineState()

    /** Paused at [positionMs]. */
    data class Paused(val positionMs: Long = 0) : VideoEngineState()

    /** Playback reached the end of the media. */
    data object Ended : VideoEngineState()

    /** Playback failed — [message] is the human-readable reason. */
    data class Failed(val message: String) : VideoEngineState()
}

/** Live playback snapshot the engines keep in sync with the state stream. */
data class VideoEngineSnapshot(
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val bufferedMs: Long = 0,
    val speed: Float = 1f,
    val loop: Boolean = false,
)

/** One runtime event the engines emit (kept for surface-level consumers). */
sealed class VideoEngineEvent {
    data class SourceOpened(val kind: String) : VideoEngineEvent()
    data object FirstFrame : VideoEngineEvent()
    data object EndReached : VideoEngineEvent()
    data class Error(val message: String) : VideoEngineEvent()
}
