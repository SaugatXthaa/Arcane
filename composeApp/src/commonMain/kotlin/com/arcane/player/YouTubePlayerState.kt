package com.arcane.player

/**
 * YouTubePlayerState — the rebuilt player's shared state models (rebuild
 * spec: `player/YouTubePlayerState.kt`). Every field below is consumed by
 * the chrome (YouTubePlayer.kt), the engines (VideoEngine actuals) and the
 * watch/offline pages.
 */

/** Live playback state mirrored from the engine. */
data class PlayerState(
    val playing: Boolean = false,
    val buffering: Boolean = true,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val bufferedMs: Long = 0,
    val speed: Float = 1f,
    val quality: String = "auto",
    val qualities: List<String> = listOf("auto", "1080p", "720p", "480p", "360p", "240p"),
    val muted: Boolean = false,
    val volume: Float = 1f,
    val loop: Boolean = false,
    val ended: Boolean = false,
    val error: String? = null,
    val videoW: Int = 0,
    val videoH: Int = 0,
    val audioTracks: List<String> = emptyList(),
    val selectedAudioTrack: String? = null,
    val subtitleTracks: List<String> = emptyList(),
    val selectedSubtitle: String = "off",
    val pipActive: Boolean = false,
    val fullscreen: Boolean = false,
    // media metadata for lock-screen / now-playing surfaces (iOS)
    val title: String = "",
    val episodeLabel: String = "",
)

/** What the chrome hands the engine — HLS / DASH / SS / MP4 / MKV / file. */
data class PlayerSource(
    val url: String,
    val type: String = "hls",                // hls | dash | ss | mp4 | mkv | file | auto
    val headers: Map<String, String> = emptyMap(),
    val subtitles: List<SubtitleInfo> = emptyList(),
    val autoplay: Boolean = true,
    val startPositionMs: Long = 0,
    val title: String = "",
    val episodeLabel: String = "",
    // skip-intro/outro windows (seconds), up-next flags and the current
    // server label rendered by the player chrome
    val introWindow: Pair<Long, Long>? = null,
    val outroWindow: Pair<Long, Long>? = null,
    val hasNext: Boolean = false,
    val hasPrev: Boolean = false,
    val serverLabel: String = "",
    val audioLang: String = "sub",
)

data class SubtitleInfo(val label: String, val url: String, val lang: String? = null)

/** One active caption line — the engines push the cues for NOW here. */
data class PlayerCue(val text: String)

/** One chapter segment on the seekbar (Intro / title / Outro windows). */
data class PlayerChapter(val startSec: Double, val endSec: Double, val title: String)

/** Settings sheet pages — exactly the official YouTube app's sheet. */
enum class PlayerSettingsPage { MAIN, QUALITY, SPEED, CAPTIONS, AUDIO, SLEEP, MORE, ONTHEGO }

/** Gesture ripple entry for the double-tap seek feedback. */
data class DtapRipple(val forward: Boolean, val sec: Int, val at: Long)

/* ------------------------------ helpers ------------------------------ */

/** "1:23:45" / "12:34" — the seekbar timestamp format. */
fun formatTime(ms: Long): String {
    val totalSec = (ms.coerceAtLeast(0) / 1000).toInt()
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) "$h:${twoPad(m)}:${twoPad(s)}" else "$m:${twoPad(s)}"
}

private fun twoPad(n: Int): String = if (n < 10) "0$n" else "$n"

/** "Normal" for 1.0 — the settings sheet speed label. */
fun speedLabel(s: Float): String = when {
    abs1(s - 1f) < 0.01f -> "Normal"
    abs1(s - 0.25f) < 0.01f -> "0.25x"
    abs1(s - 0.5f) < 0.01f -> "0.5x"
    abs1(s - 0.75f) < 0.01f -> "0.75x"
    abs1(s - 1.25f) < 0.01f -> "1.25x"
    abs1(s - 1.5f) < 0.01f -> "1.5x"
    abs1(s - 2f) < 0.01f -> "2x"
    else -> formatSpeed(s)
}

private fun abs1(v: Float): Float = if (v < 0) -v else v

/** Common-main speed text (no String.format on Kotlin/Native). */
private fun formatSpeed(s: Float): String {
    val hundredth = kotlin.math.round(s * 100).toInt()
    val whole = hundredth / 100
    val frac = hundredth % 100
    return if (frac == 0) "${whole}x" else "$whole.${if (frac < 10) "0$frac" else "$frac"}x"
}

/** Human quality label — "Auto" for auto, "1080p" etc otherwise. */
fun qualityLabel(q: String): String = when (q) {
    "auto" -> "Auto"
    else -> q
}

/**
 * Chapters from the intro/outro skip windows (Spec: chapter markers as small
 * white dots on the seekbar at timestamps).
 */
fun buildPlayerChapters(
    introWin: Pair<Long, Long>?,
    outroWin: Pair<Long, Long>,
    durationMs: Long,
    episodeTitle: String,
): List<PlayerChapter> {
    val durSec = durationMs / 1000.0
    if (durSec <= 0.0) return emptyList()
    val intro = introWin?.takeIf { it.second > it.first && it.first / 1000.0 < durSec }
    val outro = outroWin.takeIf {
        it.second > it.first && it.first / 1000.0 < durSec &&
            (intro == null || it.first != intro.first)
    }
    val introEnd = intro?.second?.div(1000.0)
    val outroStart = outro?.first?.div(1000.0)
    return when {
        introEnd != null && outroStart != null && outroStart > introEnd -> listOf(
            PlayerChapter(0.0, introEnd, "Intro"),
            PlayerChapter(introEnd, outroStart, episodeTitle),
            PlayerChapter(outroStart, durSec, "Outro"),
        )
        introEnd != null -> listOf(
            PlayerChapter(0.0, introEnd, "Intro"),
            PlayerChapter(introEnd, durSec, episodeTitle),
        )
        outroStart != null -> listOf(
            PlayerChapter(0.0, outroStart, episodeTitle),
            PlayerChapter(outroStart, durSec, "Outro"),
        )
        else -> listOf(PlayerChapter(0.0, durSec, episodeTitle))
    }
}
