package com.arcane.ui.schedule

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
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
import com.arcane.core.theme.YTRed
import com.arcane.core.theme.YTGreen
import com.arcane.data.calendar.CalendarDay
import com.arcane.data.calendar.CalendarEntry
import com.arcane.data.calendar.currentWeekStart
import com.arcane.data.calendar.fetchWeek
import com.arcane.data.calendar.weekDays
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn

/**
 * Schedule — the airing calendar with exact local times.
 * Day columns follow the DEVICE timezone (JST showtimes convert exactly),
 * "Aired"/"Upcoming" reflect the real epoch vs now, and day boundaries are
 * local — the Dec 8 → Dec 9 leak is impossible by construction.
 */

private val DOW = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

@Composable
fun ScheduleScreen(onOpenAnime: (Int) -> Unit) {
    val arcane = LocalArcaneColors.current
    val today: LocalDate = Clock.System.todayIn(TimeZone.currentSystemDefault())
    var weekOffset by remember { mutableIntStateOf(0) }
    var days by remember { mutableStateOf<List<CalendarDay>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var selectedDay by remember { mutableStateOf<LocalDate?>(null) }

    LaunchedEffect(weekOffset) {
        loading = days.isEmpty()
        val start = kotlinx.datetime.LocalDate.fromEpochDays(currentWeekStart(today).toEpochDays() + weekOffset)
        val nowSec = kotlinx.datetime.Clock.System.now().epochSeconds
        days = runCatching { fetchWeek(start, nowSec) }.getOrDefault(emptyList())
        loading = false
        if (selectedDay == null && weekOffset == 0) selectedDay = today
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).windowInsetsPadding(WindowInsets.statusBars)) {
        // header
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Schedule", color = MaterialTheme.colorScheme.onBackground, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text(
                "‹",
                color = MaterialTheme.colorScheme.onBackground, fontSize = 22.sp,
                modifier = Modifier.clickable { weekOffset -= 1 }.padding(8.dp),
            )
            Text(
                if (weekOffset == 0) "This week" else if (weekOffset < 0) "Past" else "Upcoming",
                color = arcane.secondaryText, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 6.dp),
            )
            Text(
                "›",
                color = MaterialTheme.colorScheme.onBackground, fontSize = 22.sp,
                modifier = Modifier.clickable { weekOffset += 1 }.padding(8.dp),
            )
        }

        // day selector
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val start = kotlinx.datetime.LocalDate.fromEpochDays(currentWeekStart(today).toEpochDays() + weekOffset)
            weekDays(start).forEach { date ->
                val isToday = date == today
                val isSelected = selectedDay == date
                val hasItems = days.firstOrNull { it.date == date }?.entries?.isNotEmpty() == true
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                        .background(
                            when {
                                isSelected -> YTRed
                                isToday -> arcane.chipSelectedBg
                                else -> arcane.chipBg
                            },
                        )
                        .clickable { selectedDay = date }
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        DOW[date.dayOfWeek.ordinal.coerceIn(0, 6)],
                        color = if (isSelected) Color.White else if (isToday) MaterialTheme.colorScheme.onBackground else arcane.secondaryText,
                        fontSize = 11.sp,
                        fontWeight = if (isSelected || isToday) FontWeight.Bold else FontWeight.Normal,
                    )
                    Text(
                        "${date.dayOfMonth}",
                        color = if (isSelected) Color.White else MaterialTheme.colorScheme.onBackground,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    if (hasItems) {
                        Box(Modifier.size(4.dp).clip(CircleShape).background(if (isSelected) Color.White else YTRed))
                    } else {
                        Spacer(Modifier.height(4.dp))
                    }
                }
            }
        }

        if (loading && days.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = YTRed)
            }
        } else {
            val viewDate = selectedDay ?: today
            val day = days.firstOrNull { it.date == viewDate }
            LazyColumn(Modifier.fillMaxSize()) {
                if (day == null || day.entries.isEmpty()) {
                    item {
                        Box(Modifier.fillMaxWidth().padding(vertical = 60.dp), contentAlignment = Alignment.Center) {
                            Text("No episodes on this day", color = arcane.secondaryText, fontSize = 14.sp)
                        }
                    }
                } else {
                    item {
                        Text(
                            "${DOW[viewDate.dayOfWeek.ordinal.coerceIn(0, 6)]}, ${viewDate.month.name.lowercase().replaceFirstChar { it.uppercase() }.take(3)} ${viewDate.dayOfMonth}" +
                                " — local time",
                            color = arcane.secondaryText, fontSize = 12.5.sp,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                    items(day.entries.size) { i ->
                        ScheduleRow(day.entries[i], onOpenAnime)
                    }
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}

@Composable
private fun ScheduleRow(entry: CalendarEntry, onOpenAnime: (Int) -> Unit) {
    val arcane = LocalArcaneColors.current
    val hh = entry.local.hour
    val mm = entry.local.minute
    Row(
        Modifier.fillMaxWidth().clickable { if (entry.mediaId > 0) onOpenAnime(entry.mediaId) }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // exact local time
        Column(Modifier.width(64.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                com.arcane.player.twoDigits(hh) + ":" + com.arcane.player.twoDigits(mm),
                color = MaterialTheme.colorScheme.onBackground,
                fontSize = 16.sp, fontWeight = FontWeight.Bold,
            )
            Text(
                if (entry.aired) "AIRED" else "UPCOMING",
                color = if (entry.aired) YTGreen else arcane.secondaryText,
                fontSize = 9.5.sp, fontWeight = FontWeight.Bold,
                letterSpacing = 0.6.sp,
            )
        }
        Box(
            Modifier.width(120.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)),
        ) {
            AsyncImage(
                model = entry.cover,
                contentDescription = entry.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().background(arcane.chipBg),
            )
        }
        Column(Modifier.padding(start = 12.dp)) {
            Text(
                entry.title,
                color = MaterialTheme.colorScheme.onBackground,
                fontSize = 14.sp, fontWeight = FontWeight.Medium,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Text(
                "Episode ${entry.episode}",
                color = if (entry.aired) YTGreen else YTRed,
                fontSize = 12.5.sp, fontWeight = FontWeight.Medium,
            )
        }
    }
}
