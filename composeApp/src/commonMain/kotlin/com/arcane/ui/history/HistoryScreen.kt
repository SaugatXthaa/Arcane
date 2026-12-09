package com.arcane.ui.history

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.arcane.core.store.DataStore
import com.arcane.core.store.Progress
import com.arcane.core.store.Settings
import com.arcane.core.store.WatchProgress
import com.arcane.core.theme.LocalArcaneColors
import com.arcane.ui.components.EmojiAvatar
import com.arcane.ui.components.LocalToast
import com.arcane.ui.components.PageHeader
import com.arcane.ui.components.WebIcon
import kotlinx.datetime.Clock
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.todayIn
import kotlinx.datetime.toLocalDateTime
import kotlin.math.roundToInt

/**
 * Watch history — web /history parity, a full-screen route (PageHeader +
 * scroll). YouTube-style identity card with "View channel", the History
 * shelf (12 horizontal thumbs with EP badge + red progress), pause/clear
 * controls, search, and the full list grouped by day (Today / Yesterday /
 * {Mon D, YYYY}) with per-entry removal (filtered rewrite of
 * arcane_progress.json through the same serializer).
 */

private val MONTHS_SHORT = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

/** web dateAgoLabel — Today / Yesterday / "Dec 10, 2025" (device-local). */
private fun dateAgoLabel(ts: Long): String {
    val tz = TimeZone.currentSystemDefault()
    val d = Instant.fromEpochMilliseconds(ts).toLocalDateTime(tz).date
    val today = Clock.System.todayIn(tz)
    return when {
        d == today -> "Today"
        d == today.minus(1, DateTimeUnit.DAY) -> "Yesterday"
        else -> "${MONTHS_SHORT[d.monthNumber - 1]} ${d.dayOfMonth}, ${d.year}"
    }
}

/** web "watched {h:mm a}" — 12-h clock with AM/PM, device-local. */
private fun clockLabel(ts: Long): String {
    val ldt = Instant.fromEpochMilliseconds(ts).toLocalDateTime(TimeZone.currentSystemDefault())
    val h = ldt.hour % 12
    val h12 = if (h == 0) 12 else h
    val ampm = if (ldt.hour < 12) "AM" else "PM"
    return "$h12:${ldt.minute.toString().padStart(2, '0')} $ampm"
}

/** Progress has no remove API — rewrite arcane_progress.json minus the entry. */
private fun removeProgressEntry(anilistId: Int, episode: Int) {
    val rest = Progress.all().filterNot { it.anilistId == anilistId && it.episode == episode }
    val ser = kotlinx.serialization.builtins.ListSerializer(WatchProgress.serializer())
    DataStore.writeTextSync("arcane_progress.json", DataStore.json.encodeToString(ser, rest))
}

@Composable
fun HistoryScreen(
    onBack: () -> Unit,
    onOpenWatch: (Int, Int) -> Unit,
    onOpenProfile: () -> Unit,
) {
    val arcane = LocalArcaneColors.current
    val toast = LocalToast.current
    val settings = Settings.current

    var entries by remember { mutableStateOf(Progress.all().sortedByDescending { it.updatedAt }) }
    var q by remember { mutableStateOf("") }
    var paused by remember { mutableStateOf(settings.pauseHistory) }

    fun refresh() { entries = Progress.all().sortedByDescending { it.updatedAt } }

    val filtered = remember(entries, q) {
        if (q.isBlank()) entries
        else entries.filter { it.title.lowercase().contains(q.trim().lowercase()) }
    }
    val groups = remember(filtered) { filtered.groupBy { dateAgoLabel(it.updatedAt) } }

    Column(
        Modifier
            .fillMaxSize()
            .background(arcane.bg)
            .windowInsetsPadding(WindowInsets.statusBars),
    ) {
        PageHeader(title = "History", onBack = onBack)

        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 40.dp)
                .padding(horizontal = 16.dp),
        ) {
            // ---- identity card — YouTube account header ----
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(arcane.surface)
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                EmojiAvatar(settings.profileAvatar, size = 56.dp)
                Column(Modifier.weight(1f)) {
                    Text(
                        settings.profileName.ifEmpty { "Guest" },
                        color = arcane.text,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val handle = (settings.profileName.ifEmpty { "guest" }).lowercase().replace(Regex("\\s+"), "")
                    val account = settings.anilistUserName.ifEmpty { settings.malUserName }.ifEmpty { "local account" }
                    Text(
                        "@$handle · $account",
                        color = arcane.text2,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Text(
                    "View channel",
                    color = arcane.text,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(100.dp))
                        .background(arcane.bg)
                        .clickable { onOpenProfile() }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }

            // ---- History shelf — horizontal 12 thumbs ----
            if (filtered.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "History",
                        color = arcane.text,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .clickable { toast.show("Showing all watch history below") },
                        contentAlignment = Alignment.Center,
                    ) {
                        WebIcon("chevron-right", size = 18.dp, color = arcane.text2)
                    }
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    filtered.take(12).forEach { h ->
                        Column(Modifier.width(150.dp)) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(16f / 9f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(arcane.surface2)
                                    .clickable { onOpenWatch(h.anilistId, h.episode) },
                            ) {
                                AsyncImage(
                                    h.cover,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                                Text(
                                    "EP ${h.episode}",
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(6.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(Color(0xCC000000))
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                                // red watched progress — YouTube history row parity
                                Box(
                                    Modifier
                                        .align(Alignment.BottomStart)
                                        .fillMaxWidth()
                                        .height(3.dp)
                                        .background(Color(0x40FFFFFF)),
                                ) {
                                    val pct = (h.positionSec / (if (h.durationSec > 0) h.durationSec else 1.0))
                                        .coerceIn(0.0, 1.0)
                                    Box(
                                        Modifier
                                            .fillMaxHeight()
                                            .fillMaxWidth(pct.toFloat())
                                            .background(arcane.redProgress),
                                    )
                                }
                            }
                            Text(
                                h.title,
                                color = arcane.text,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                lineHeight = 16.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                            Text(
                                dateAgoLabel(h.updatedAt),
                                color = arcane.text2,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    }
                }
            }

            // ---- All watch history header + controls ----
            Row(
                Modifier.fillMaxWidth().padding(top = 32.dp, bottom = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "All watch history",
                    color = arcane.text,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Row(
                    Modifier
                        .clip(RoundedCornerShape(100.dp))
                        .background(arcane.surface)
                        .clickable {
                            Settings.update { it.copy(pauseHistory = !it.pauseHistory) }
                            paused = Settings.current.pauseHistory
                            toast.show(if (paused) "Watch history paused" else "Watch history on")
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    WebIcon(if (paused) "x" else "clock", size = 15.dp, color = arcane.text)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (paused) "Paused" else "Pause",
                        color = arcane.text,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    "Clear all",
                    color = arcane.text,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(100.dp))
                        .background(arcane.surface)
                        .clickable {
                            DataStore.writeTextSync("arcane_progress.json", "[]")
                            refresh()
                            toast.show("Watch history cleared")
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }

            // ---- search field ----
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .clip(RoundedCornerShape(100.dp))
                    .border(1.dp, arcane.line, RoundedCornerShape(100.dp))
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                WebIcon("search", size = 18.dp, color = arcane.text2)
                BasicTextField(
                    value = q,
                    onValueChange = { q = it },
                    singleLine = true,
                    textStyle = TextStyle(color = arcane.text, fontSize = 16.sp),
                    cursorBrush = Brush.verticalGradient(listOf(arcane.text, arcane.text)),
                    decorationBox = { inner ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (q.isEmpty()) {
                                Text("Search watch history", color = arcane.text2, fontSize = 16.sp)
                            }
                            inner()
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
            }

            // ---- grouped list / empty ----
            if (groups.isEmpty()) {
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 80.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        "No watch history yet",
                        color = arcane.text,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        "Episodes you play will appear here so you can pick up where you left off.",
                        color = arcane.text2,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 12.dp).padding(horizontal = 24.dp),
                    )
                }
            } else {
                groups.forEach { (label, list) ->
                    Column(Modifier.fillMaxWidth().padding(top = 24.dp)) {
                        Text(
                            label,
                            color = arcane.text,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(bottom = 12.dp),
                        )
                        list.forEachIndexed { idx, h ->
                            if (idx > 0) {
                                Box(Modifier.fillMaxWidth().height(1.dp).background(arcane.line))
                            }
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                Box(
                                    Modifier
                                        .width(140.dp)
                                        .aspectRatio(16f / 9f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(arcane.surface2)
                                        .clickable { onOpenWatch(h.anilistId, h.episode) },
                                ) {
                                    AsyncImage(
                                        h.cover,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                    Text(
                                        "EP ${h.episode}",
                                        color = Color.White,
                                        fontSize = 12.sp,
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(4.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(Color(0xCC000000))
                                            .padding(horizontal = 4.dp, vertical = 1.dp),
                                    )
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        h.title,
                                        color = arcane.text,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Medium,
                                        lineHeight = 20.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.clickable { onOpenWatch(h.anilistId, h.episode) },
                                    )
                                    Text(
                                        "Episode ${h.episode}",
                                        color = arcane.text2,
                                        fontSize = 14.sp,
                                        modifier = Modifier.padding(top = 4.dp),
                                    )
                                    Box(
                                        Modifier
                                            .padding(top = 8.dp)
                                            .width(160.dp)
                                            .height(4.dp)
                                            .clip(RoundedCornerShape(2.dp))
                                            .background(arcane.text.copy(alpha = 0.2f)),
                                    ) {
                                        val pct = (h.positionSec / (if (h.durationSec > 0) h.durationSec else 1.0))
                                            .coerceIn(0.0, 1.0)
                                        Box(
                                            Modifier
                                                .fillMaxHeight()
                                                .fillMaxWidth(pct.toFloat())
                                                .background(arcane.redProgress),
                                        )
                                    }
                                    val minLeft = ((h.durationSec - h.positionSec) / 60).roundToInt().coerceAtLeast(0)
                                    Text(
                                        "$minLeft min left • watched ${clockLabel(h.updatedAt)}",
                                        color = arcane.text2,
                                        fontSize = 12.sp,
                                        modifier = Modifier.padding(top = 4.dp),
                                    )
                                }
                                Box(
                                    Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .clickable {
                                            removeProgressEntry(h.anilistId, h.episode)
                                            refresh()
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    WebIcon("more-vertical", size = 18.dp, color = arcane.text)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
