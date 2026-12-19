package com.arcane.player

/**
 * WebVTT / SRT subtitle parsing — the rebuilt player's cue timeline. Shared
 * by both platform engines so the caption overlay renders identically on
 * Android and iOS: the engine parses an external track once (background) and
 * then serves the cues for the current playback position from this timeline.
 */
data class TimedCue(val startMs: Long, val endMs: Long, val lines: List<String>)

object PlayerCues {

    /** Pick the cues overlapping [positionMs], rendered bottom-to-top. */
    fun cuesAt(cues: List<TimedCue>, positionMs: Long): List<PlayerCue> =
        cues.filter { positionMs >= it.startMs && positionMs < it.endMs }
            .sortedBy { it.startMs }
            .flatMap { it.lines.map { line -> PlayerCue(line) } }

    /** Parse a .vtt or .srt payload (detected by content, not extension). */
    fun parse(payload: String): List<TimedCue> =
        if (payload.trimStart().startsWith("WEBVTT")) parseVtt(payload) else parseSrt(payload)

    fun parseVtt(payload: String): List<TimedCue> {
        val out = mutableListOf<TimedCue>()
        val blocks = payload.replace("\r\n", "\n").replace("\r", "\n").split("\n\n")
        for (block in blocks) {
            val lines = block.split("\n").filter { it.isNotBlank() }
            if (lines.isEmpty()) continue
            if (lines.first().trim().startsWith("WEBVTT") || lines.first().trim().startsWith("NOTE")) continue
            val timeLine = lines.firstOrNull { "->" in it } ?: continue
            val (start, end) = parseTimeRange(timeLine) ?: continue
            val textLines = lines.dropWhile { it != timeLine }.drop(1)
                .filter { it.isNotBlank() }
                .map { it.replace(Regex("<[^>]+>"), "").trim() }
                .filter { it.isNotEmpty() }
            if (textLines.isNotEmpty()) out += TimedCue(start, end, textLines)
        }
        return out.sortedBy { it.startMs }
    }

    fun parseSrt(payload: String): List<TimedCue> {
        val out = mutableListOf<TimedCue>()
        val blocks = payload.replace("\r\n", "\n").replace("\r", "\n").split("\n\n")
        for (block in blocks) {
            val lines = block.split("\n").filter { it.isNotBlank() }
            if (lines.isEmpty()) continue
            val timeLine = lines.firstOrNull { "->" in it } ?: continue
            val (start, end) = parseTimeRange(timeLine) ?: continue
            val textLines = lines.dropWhile { it != timeLine }.drop(1)
                .map { it.replace(Regex("<[^>]+>"), "").trim() }
                .filter { it.isNotEmpty() }
            if (textLines.isNotEmpty()) out += TimedCue(start, end, textLines)
        }
        return out.sortedBy { it.startMs }
    }

    /** "00:01:24.120 --> 00:01:26.600" / "00:01:24,120 --> ..." (settings tail ignored). */
    private fun parseTimeRange(line: String): Pair<Long, Long>? {
        val m = Regex("(\\d{1,2}:\\d{1,2}:\\d{1,2}[.,]\\d{1,3}|\\d{1,2}:\\d{1,2}[.,]\\d{1,3})\\s*-->\\s*(\\d{1,2}:\\d{1,2}:\\d{1,2}[.,]\\d{1,3}|\\d{1,2}:\\d{1,2}[.,]\\d{1,3})")
            .find(line) ?: return null
        val start = parseStamp(m.groupValues[1]) ?: return null
        val end = parseStamp(m.groupValues[2]) ?: return null
        return start to end
    }

    private fun parseStamp(stamp: String): Long? {
        val norm = stamp.replace(',', '.')
        val parts = norm.split(":")
        return runCatching {
            when (parts.size) {
                3 -> {
                    val (h, m, s) = parts
                    ((h.toLong() * 3600 + m.toLong() * 60) * 1000) + (s.toDouble() * 1000).toLong()
                }
                2 -> {
                    val (m, s) = parts
                    (m.toLong() * 60 * 1000) + (s.toDouble() * 1000).toLong()
                }
                else -> null
            }
        }.getOrNull()
    }
}
