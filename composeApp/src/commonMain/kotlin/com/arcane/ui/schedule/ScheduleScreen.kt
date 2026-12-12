package com.arcane.ui.schedule

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.arcane.core.theme.LocalArcaneColors
import com.arcane.data.anilist.AiringScheduleEdge
import com.arcane.data.anilist.fetchWeekSchedule
import com.arcane.ui.components.dec
import com.arcane.ui.components.rememberScrollHide
import com.arcane.ui.components.statusTitleTop
import kotlinx.coroutines.delay
import kotlinx.datetime.Clock
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.todayIn
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime

/**
 * Airing schedule — web /schedule parity, with the ANIME DAY BOUNDARY at
 * 02:00 local: a schedule day runs [02:00 → next-day 02:00), so episodes
 * airing between midnight and 02:00 stay on the PREVIOUS day's list (the
 * late-night convention) and "Wednesday" starts exactly with its 2 AM+ rows.
 * A 15-day strip (today-7 .. today+7) selects the day; the day loads via
 * AniList airingSchedules (epoch seconds) and each row re-checks "aired" vs
 * "upcoming" against the REAL airing instant every 30 s — never random.
 */

private const val DAY_START_HOUR = 2

/** The schedule-day containing `now`: before 02:00 local you are still on yesterday. */
private fun scheduleDayForNow(tz: TimeZone, now: Instant): LocalDate {
    val ldt = now.toLocalDateTime(tz)
    return if (ldt.hour < DAY_START_HOUR) ldt.date.minus(1, DateTimeUnit.DAY) else ldt.date
}

/** Epoch window [02:00 of d, 02:00 of d+1) in the device timezone (seconds). */
private fun scheduleWindow(d: LocalDate, tz: TimeZone): Pair<Long, Long> {
    val start = LocalDateTime(d, LocalTime(DAY_START_HOUR, 0)).toInstant(tz)
    val end = LocalDateTime(d.plus(1, DateTimeUnit.DAY), LocalTime(DAY_START_HOUR, 0)).toInstant(tz)
    return start.epochSeconds to end.epochSeconds
}

private val DOW_SHORT = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
private val DOW_LONG = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
private val MONTHS_SHORT = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
private val MONTHS_LONG = listOf(
    "January", "February", "March", "April", "May", "June",
    "July", "August", "September", "October", "November", "December",
)

/** web compactNumber — 1.2M / 845K style. */
private fun compact(n: Int?): String {
    if (n == null) return ""
    val d = n.toDouble()
    fun trim1(v: Double): String {
        val s = dec(v, 1)
        return if (s.endsWith(".0")) s.dropLast(2) else s
    }
    return when {
        n >= 1_000_000_000 -> "${trim1(d / 1e9)}B"
        n >= 1_000_000 -> "${trim1(d / 1e6)}M"
        n >= 1_000 -> "${trim1(d / 1e3)}K"
        else -> n.toString()
    }
}

/** web stripHtml — drop tags, unescape the common entities. */
private fun stripHtml(html: String?): String {
    if (html == null) return ""
    return html
        .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("</?(?!br)[^>]+>", RegexOption.IGNORE_CASE), "")
        .replace("&quot;", "\"")
        .replace("&#039;", "'")
        .replace("&apos;", "'")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .trim()
}

@Composable
fun ScheduleScreen(
    onOpenAnime: (Int) -> Unit,
    onScrollHide: (Boolean) -> Unit,
) {
    val arcane = LocalArcaneColors.current
    val listState = rememberLazyListState()
    val hideState = rememberScrollHide(listState)
    LaunchedEffect(hideState.hidden) { onScrollHide(hideState.hidden) }

    val tz = remember { TimeZone.currentSystemDefault() }
    // schedule-day anchor (2 AM boundary): before 02:00 the app is still on yesterday
    val today = remember { scheduleDayForNow(tz, Clock.System.now()) }
    var selected by remember { mutableStateOf(today) }
    var items by remember { mutableStateOf<List<AiringScheduleEdge>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var now by remember { mutableLongStateOf(Clock.System.now().toEpochMilliseconds()) }
    // per-day cache — switching back to a day already viewed this session is
    // instant (no blackout, no reload); fresh data still loads behind it
    val dayCache = remember { mutableMapOf<LocalDate, List<AiringScheduleEdge>>() }

    val stripDays = remember(today) { (-7..7).map { today.plus(it, DateTimeUnit.DAY) } }
    val stripState = androidx.compose.foundation.lazy.rememberLazyListState()

    // keep the selected day chip in view (web scrollIntoView parity)
    LaunchedEffect(selected) {
        val idx = stripDays.indexOf(selected)
        if (idx >= 0) runCatching { stripState.scrollToItem(idx) }
    }

    // flip "upcoming" → "aired" live as each airing time passes (30 s cadence)
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = Clock.System.now().toEpochMilliseconds()
        }
    }

    // SCHEDULE DAY WINDOW: [02:00 local, next-day 02:00 local) — epoch SECONDS.
    // Cancellation-safe: runCatching used to catch the CancellationException
    // thrown when the user switches tabs/days mid-load and surface it as the
    // red "The coroutine scope left the composition" error on EVERY day.
    // Revisited days render from the cache instantly, then refresh in place.
    LaunchedEffect(selected) {
        items = dayCache[selected]
        error = null
        val (from, to) = scheduleWindow(selected, tz)
        try {
            val fresh = fetchWeekSchedule(from, to).sortedBy { e -> e.airingAt }
            dayCache[selected] = fresh
            items = fresh
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e // screen left composition or day switched — never an error
        } catch (e: Throwable) {
            // honest failure only when there is nothing cached to show
            if (items == null) {
                error = e.message?.takeIf { m -> m.isNotBlank() && !m.contains("coroutine", ignoreCase = true) }
                    ?: "Couldn't load the schedule — check your connection and try again."
            }
        }
    }

    Box(Modifier.fillMaxSize().background(arcane.bg)) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = statusTitleTop(), bottom = 96.dp),
        ) {
            // ---- page title (first scroll item) — same level as Home/Library ----
            item(key = "title") {
                Text(
                    "Airing schedule",
                    color = arcane.text,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(bottom = 20.dp),
                )
            }

            // ---- 15-day strip ----
            item(key = "strip") {
                androidx.compose.foundation.lazy.LazyRow(
                    state = stripState,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(end = 16.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    items(stripDays.size, key = { "d-$it" }) { di ->
                        val d = stripDays[di]
                        val isToday = d == today
                        val isActive = d == selected
                        val chipText = if (isActive) {
                            if (arcane.isDark) Color.Black else Color.White
                        } else arcane.text
                        Column(
                            Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (isActive) arcane.chipSelectedBg else arcane.chipBg.copy(alpha = 0.24f)
                                )
                                .clickable { selected = d }
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    DOW_SHORT[(d.dayOfWeek.ordinal + 1) - 1],
                                    color = chipText,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                                if (isToday) {
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        "today",
                                        color = chipText.copy(alpha = 0.7f),
                                        fontSize = 12.sp,
                                    )
                                }
                            }
                            Text(
                                "${MONTHS_SHORT[d.monthNumber - 1]} ${d.dayOfMonth}",
                                color = chipText.copy(alpha = 0.7f),
                                fontSize = 12.sp,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    }
                }
            }

            // ---- selected-day header ----
            item(key = "day-header") {
                Text(
                    "${DOW_LONG[selected.dayOfWeek.ordinal]}, " +
                        "${MONTHS_LONG[selected.monthNumber - 1]} ${selected.dayOfMonth}" +
                        "  ·  from 2:00 AM",
                    color = arcane.text2,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(top = 16.dp, bottom = 16.dp),
                )
            }

            // ---- error ----
            if (error != null) {
                item(key = "error") {
                    Text(
                        error ?: "",
                        color = Color(0xFFF87171),
                        fontSize = 14.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                    )
                }
            }

            // ---- loading skeletons ----
            if (items == null && error == null) {
                items(6, key = { "skel-$it" }) { i ->
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Box(
                            Modifier
                                .width(168.dp)
                                .aspectRatio(16f / 9f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(arcane.surface2),
                        )
                        Column(Modifier.weight(1f)) {
                            Box(
                                Modifier
                                    .fillMaxWidth(0.66f)
                                    .height(20.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(arcane.surface2),
                            )
                            Box(
                                Modifier
                                    .padding(top = 8.dp)
                                    .fillMaxWidth(0.33f)
                                    .height(16.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(arcane.surface2),
                            )
                        }
                    }
                }
            }

            // ---- schedule rows ----
            items?.let { list ->
                if (list.isEmpty()) {
                    item(key = "empty-day") {
                        Text(
                            "Nothing scheduled for this day.",
                            color = arcane.text2,
                            fontSize = 14.sp,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 64.dp),
                        )
                    }
                } else {
                    items(list.size, key = { "${list[it].media?.id ?: 0}-${list[it].episode}-$it" }) { i ->
                        ScheduleRow(list[i], now, onOpenAnime)
                    }
                }
            }

            item(key = "bottom-spacer") { Spacer(Modifier.height(16.dp)) }
        }
    }
}

/** one airing row — local 12-hour AM/PM time + aired/upcoming, cover with EP badge, info. */
@Composable
private fun ScheduleRow(
    edge: AiringScheduleEdge,
    nowMs: Long,
    onOpenAnime: (Int) -> Unit,
) {
    val arcane = LocalArcaneColors.current
    val media = edge.media ?: return
    val ldt = Instant.fromEpochSeconds(edge.airingAt).toLocalDateTime(TimeZone.currentSystemDefault())
    // 12-hour clock with AM/PM (user requirement) — "2:05 PM", "12:30 AM"
    val hour12 = when {
        ldt.hour == 0 -> 12
        ldt.hour > 12 -> ldt.hour - 12
        else -> ldt.hour
    }
    val ampm = if (ldt.hour < 12) "AM" else "PM"
    val time = "$hour12:${ldt.minute.toString().padStart(2, '0')} $ampm"
    val aired = edge.airingAt * 1000 <= nowMs

    Row(
        Modifier.fillMaxWidth().padding(bottom = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // time column
        Column(Modifier.width(78.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(time, color = arcane.text, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            Text(
                if (aired) "aired" else "upcoming",
                color = if (aired) Color(0xFF34D399) else arcane.text2,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            )
        }
        // cover + EP badge
        Box(
            Modifier
                .width(168.dp)
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(12.dp))
                .background(arcane.surface2)
                .clickable { onOpenAnime(media.id) },
        ) {
            AsyncImage(
                media.coverImage.best(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Text(
                "EP ${edge.episode}",
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(4.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color(0xCC000000))
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            )
        }
        // info
        Column(Modifier.weight(1f)) {
            Text(
                media.title.display(),
                color = arcane.text,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 21.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clickable { onOpenAnime(media.id) },
            )
            Text(
                "${compact(media.popularity)} views • ${media.studios?.main()?.firstOrNull() ?: "Unknown Studio"}",
                color = arcane.text2,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp),
            )
            Text(
                stripHtml(media.description).take(90) + "\u2026",
                color = arcane.text2,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}
