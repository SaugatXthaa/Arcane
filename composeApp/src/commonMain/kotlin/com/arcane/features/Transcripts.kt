package com.arcane.features

import com.arcane.core.net.Http
import com.arcane.player.PlayerCues
import com.arcane.player.TimedCue

/**
 * Transcript — the full caption timeline of a video, rendered as a scrollable
 * list with copy and share actions (the ytkace "transcript button"). Lines
 * come from the video's active caption track (VTT/SRT) fetched through the
 * shared client; tapping a line seeks the player.
 */
object Transcripts {

    data class Line(val startSec: Double, val text: String)

    /** Fetch + parse the transcript for a caption track URL. */
    suspend fun load(url: String): List<Line> {
        if (url.isBlank()) return emptyList()
        return runCatching {
            val payload = Http.text(url, timeoutMs = 15_000)
            cuesToLines(PlayerCues.parse(payload))
        }.getOrDefault(emptyList())
    }

    fun cuesToLines(cues: List<TimedCue>): List<Line> =
        cues.map { cue -> Line(cue.startMs / 1000.0, cue.lines.joinToString(" ").trim()) }
            .filter { it.text.isNotEmpty() }

    /** The whole transcript as one copyable text block ("0:12 line" rows). */
    fun asText(lines: List<Line>): String =
        lines.joinToString("\n") { "${formatStamp(it.startSec)} ${it.text}" }

    fun formatStamp(sec: Double): String {
        val total = sec.toInt().coerceAtLeast(0)
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) "$h:${two(m)}:${two(s)}" else "$m:${two(s)}"
    }

    private fun two(n: Int): String = if (n < 10) "0$n" else "$n"
}
