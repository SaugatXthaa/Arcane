package com.arcane.data.calendar

import com.arcane.data.anilist.AiringScheduleEdge
import com.arcane.data.anilist.fetchWeekSchedule
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.datetime.toInstant

/**
 * Calendar engine — the exact timezone fix.
 *
 * Every AniList airing time is a UTC epoch second (JST showtimes). We NEVER
 * string-parse dates or shift by fixed offsets: each entry is converted to
 * the DEVICE's local timezone with kotlinx-datetime, bucketed into local
 * calendar days, and aired/upcoming is decided by comparing the real epoch
 * against "now" — so a past day can never show "upcoming" and a Dec 8
 * episode can never leak into Dec 9.
 */

data class CalendarEntry(
    val epochSec: Long,
    val local: LocalDateTime,
    val episode: Int,
    val mediaId: Int,
    val title: String,
    val cover: String,
    val aired: Boolean,
)

data class CalendarDay(
    val date: LocalDate,
    val entries: MutableList<CalendarEntry>,
)

private val LOCAL_TZ: TimeZone = TimeZone.currentSystemDefault()

/** Bucket a week of airing entries into LOCAL calendar days. */
fun buildLocalWeek(edges: List<AiringScheduleEdge>, nowEpochSec: Long, weekStart: LocalDate): List<CalendarDay> {
    val days = mutableListOf<CalendarDay>()
    for (i in 0 until 7) {
        val date = LocalDate.fromEpochDays(weekStart.toEpochDays() + i)
        days.add(CalendarDay(date, mutableListOf()))
    }
    val byDate = days.associateBy { it.date }
    for (e in edges) {
        val local = Instant.fromEpochSeconds(e.airingAt).toLocalDateTime(LOCAL_TZ)
        val date = local.date
        val day = byDate[date] ?: continue
        day.entries.add(
            CalendarEntry(
                epochSec = e.airingAt,
                local = local,
                episode = e.episode,
                mediaId = e.media?.id ?: 0,
                title = e.media?.title?.display() ?: "",
                cover = e.media?.coverImage?.best() ?: "",
                aired = e.airingAt <= nowEpochSec,   // REAL time comparison
            ),
        )
    }
    days.forEach { d -> d.entries.sortBy { it.epochSec } }
    return days
}

/** The local week containing `today` (Monday-based). */
fun currentWeekStart(today: LocalDate): LocalDate =
    LocalDate.fromEpochDays(today.toEpochDays() - today.dayOfWeek.ordinal)

fun weekDays(weekStart: LocalDate): List<LocalDate> =
    (0 until 7).map { LocalDate.fromEpochDays(weekStart.toEpochDays() + it) }

/** Fetch + build one week (any offset from the current week). */
suspend fun fetchWeek(weekStart: LocalDate, nowEpochSec: Long): List<CalendarDay> {
    val startInstant = weekStartAt(weekStart)
    val endInstant = weekStartAt(LocalDate.fromEpochDays(weekStart.toEpochDays() + 7))
    val edges = runCatching {
        fetchWeekSchedule(startInstant.epochSeconds, endInstant.epochSeconds)
    }.getOrDefault(emptyList())
    return buildLocalWeek(edges, nowEpochSec, weekStart)
}

private fun weekStartAt(date: LocalDate): Instant {
    // start of LOCAL day → exact epoch
    val dt = kotlinx.datetime.LocalDateTime(date, kotlinx.datetime.LocalTime(0, 0))
    return dt.toInstant(LOCAL_TZ)
}

