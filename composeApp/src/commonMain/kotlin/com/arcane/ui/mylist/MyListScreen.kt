package com.arcane.ui.mylist

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import coil3.compose.AsyncImage
import com.arcane.core.store.ListStatus
import com.arcane.core.store.Lists
import com.arcane.core.store.LocalListEntry
import com.arcane.core.store.nowMs
import com.arcane.core.theme.LocalArcaneColors
import com.arcane.ui.components.LocalToast
import com.arcane.ui.components.WebChip
import com.arcane.ui.components.WebIcon
import com.arcane.ui.components.rememberScrollHide
import kotlinx.coroutines.launch

/**
 * My List — web /my-list parity. "My List" h1 + Import / export pill,
 * status chips with live counts (All / Watching / Plan to watch / Completed /
 * On hold / Dropped), 2-column EntryCard grid (16:9 cover, EP badge, status
 * pill, bottom progress bar, score/episode meta, "Watched next episode"),
 * per-card overflow menu (move to status / score 0-10 / remove) and the
 * AniList sync hook when a token is present.
 */

private val TABS = listOf(
    "all" to "All",
    "watching" to "Watching",
    "plan" to "Plan to watch",
    "completed" to "Completed",
    "on_hold" to "On hold",
    "dropped" to "Dropped",
)

/** web statusPillClass text colors (SaveToList.tsx). */
private fun statusTextColor(s: String): Color = when (s) {
    "watching" -> Color(0xFF22C55E)      // green-500
    "completed" -> Color(0xFF60A5FA)     // blue-400
    "plan" -> Color(0xFFEAB308)          // yellow-500
    "on_hold" -> Color(0xFFFB923C)       // orange-400
    "dropped" -> Color(0xFFF87171)       // red-400
    "rewatching" -> Color(0xFFC084FC)    // purple-400
    else -> Color(0xFF22C55E)
}

/** web statusPillClass backgrounds — {color}-700/20 family at 20% alpha. */
private fun statusBgColor(s: String): Color = when (s) {
    "watching" -> Color(0x3315803D)      // green-700 20%
    "completed" -> Color(0x331D4ED8)     // blue-700 20%
    "plan" -> Color(0x33CA8A04)          // yellow-600 20%
    "on_hold" -> Color(0x33EA580C)       // orange-600 20%
    "dropped" -> Color(0x33B91C1C)       // red-700 20%
    "rewatching" -> Color(0x337E22CE)    // purple-700 20%
    else -> Color(0x3315803D)
}

/** web status → AniList MediaListStatus. */
private fun anilistStatus(web: String): String = when (web) {
    "watching" -> "CURRENT"
    "completed" -> "COMPLETED"
    "plan" -> "PLANNING"
    "on_hold" -> "PAUSED"
    "dropped" -> "DROPPED"
    "rewatching" -> "REPEATING"
    else -> "CURRENT"
}

@Composable
fun MyListScreen(
    onOpenAnime: (Int) -> Unit,
    onOpenManga: (String) -> Unit,
    onOpenDetail: (Int) -> Unit,
    onOpenImportExport: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenSchedule: () -> Unit,
    onOpenHome: () -> Unit,
    onScrollHide: (Boolean) -> Unit,
) {
    val arcane = LocalArcaneColors.current
    val listState = rememberLazyListState()
    val hideState = rememberScrollHide(listState)
    LaunchedEffect(hideState.hidden) { onScrollHide(hideState.hidden) }

    var tab by remember { mutableStateOf("all") }
    var entries by remember { mutableStateOf(Lists.all()) }
    fun refresh() { entries = Lists.all() }

    val counts = remember(entries) {
        val c = mutableMapOf<String, Int>("all" to entries.size)
        for (e in entries) {
            val s = ListStatus.normalize(e.status)
            c[s] = (c[s] ?: 0) + 1
        }
        c
    }
    val sorted = remember(entries, tab) {
        entries
            .filter { tab == "all" || ListStatus.normalize(it.status) == tab }
            .sortedByDescending { it.updatedAt }
    }
    val rows = remember(sorted) { sorted.chunked(2) }

    Box(Modifier.fillMaxSize().background(arcane.bg)) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 58.dp, bottom = 96.dp),
        ) {
            // ---- header row: "My List" + Import / export pill ----
            item(key = "header") {
                Row(
                    Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "My List",
                        color = arcane.text,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        "Import / export",
                        color = arcane.text,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(100.dp))
                            .background(arcane.surface)
                            .clickable { onOpenImportExport() }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }

            // ---- status chips with live counts ----
            item(key = "tabs") {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TABS.forEach { (id, label) ->
                        val count = counts[id] ?: 0
                        val text = if (count > 0) "$label ($count)" else label
                        WebChip(label = text, active = tab == id) { tab = id }
                    }
                }
            }

            // ---- Library rows (YouTube You/Library list-row parity) ----
            item(key = "tiles") {
                Column(Modifier.padding(bottom = 20.dp)) {
                    LibraryRow("history", "History", "Episodes you've watched, newest first") { onOpenHistory() }
                    LibraryRow("download", "Downloads", "Episodes saved on this device") { onOpenDownloads() }
                    LibraryRow("calendar", "Schedule", "Airing calendar from 2:00 AM") { onOpenSchedule() }
                    LibraryRow("file-json", "Import / Export", "Back up or restore your lists") { onOpenImportExport() }
                }
            }

            if (sorted.isEmpty()) {
                // ---- empty state ----
                item(key = "empty") {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 96.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            "Your list is empty",
                            color = arcane.text,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            "Save anime with the \u201CSave\u201D button on any watch page. Your progress, statuses and scores stay on this device.",
                            color = arcane.text2,
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 12.dp).padding(horizontal = 24.dp),
                        )
                        Box(
                            Modifier
                                .padding(top = 24.dp)
                                .clip(RoundedCornerShape(100.dp))
                                .background(arcane.brand)
                                .clickable { onOpenHome() }
                                .padding(horizontal = 20.dp, vertical = 8.dp),
                        ) {
                            Text(
                                "Find something to watch",
                                color = arcane.brandText,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
            } else {
                // ---- 2-column EntryCard grid (chunked rows) ----
                items(rows.size, key = { "row-$it" }) { i ->
                    val pair = rows[i]
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = 32.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        EntryCard(pair[0], Modifier.weight(1f), onOpenAnime, onOpenDetail) { refresh() }
                        if (pair.size > 1) {
                            EntryCard(pair[1], Modifier.weight(1f), onOpenAnime, onOpenDetail) { refresh() }
                        } else {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

/** web EntryCard — cover, badges, progress bar, meta, next-episode button, overflow menu. */
@Composable
private fun EntryCard(
    entry: LocalListEntry,
    modifier: Modifier = Modifier,
    onOpenAnime: (Int) -> Unit,
    onOpenDetail: (Int) -> Unit,
    onUpdated: () -> Unit,
) {
    val arcane = LocalArcaneColors.current
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    var menuOpen by remember { mutableStateOf(false) }
    val status = ListStatus.normalize(entry.status)

    fun update(transform: (LocalListEntry) -> LocalListEntry) {
        val next = transform(entry).copy(updatedAt = nowMs())
        Lists.upsert(next)
        // optional AniList sync when signed in (web pushEntryChange)
        if (com.arcane.data.anilist.anilistToken != null) {
            scope.launch {
                runCatching {
                    com.arcane.data.anilist.saveMediaListEntry(
                        next.mediaId,
                        anilistStatus(ListStatus.normalize(next.status)),
                        next.progress,
                    )
                }
            }
        }
        onUpdated()
    }

    val progressFraction =
        (entry.progress.toFloat() / (if (entry.episodes > 0) entry.episodes else 9999)).coerceIn(0f, 1f)
    val epLabel = if (entry.episodes > 0) entry.episodes.toString() else "?"

    Column(modifier) {
        // ---- cover ----
        var coverFailed by remember(entry.mediaId) { mutableStateOf(false) }
        val showCoverFallback = entry.cover.isBlank() || coverFailed
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(12.dp))
                .background(arcane.surface2)
                .clickable { onOpenAnime(entry.mediaId) },
        ) {
            if (!showCoverFallback) {
                AsyncImage(
                    entry.cover,
                    contentDescription = entry.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                    onState = { state ->
                        if (state is coil3.compose.AsyncImagePainter.State.Error) coverFailed = true
                    },
                )
            } else {
                // No cover / failed load — never render a silent blank box.
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        entry.title.trim().take(1).uppercase().ifEmpty { "A" },
                        color = arcane.text2,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            // {progress}/{episodes||?} EP — bottom-right
            Text(
                "${entry.progress}/$epLabel EP",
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
            // status pill — top-left
            Text(
                ListStatus.label(status),
                color = statusTextColor(status),
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 6.dp, top = 6.dp)
                    .clip(RoundedCornerShape(100.dp))
                    .background(statusBgColor(status))
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            )
            // bottom progress bar — brand on white/30
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(4.dp)
                    .background(Color(0x4DFFFFFF)),
            ) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(progressFraction)
                        .background(arcane.brand),
                )
            }
        }

        // ---- title / meta / actions ----
        Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(
                    entry.title,
                    color = arcane.text,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 22.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable { onOpenDetail(entry.mediaId) },
                )
                Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (entry.score > 0) {
                        Text("\u2605", color = arcane.text2, fontSize = 13.sp)
                        Spacer(Modifier.width(3.dp))
                        Text("${entry.score}", color = arcane.text2, fontSize = 13.sp)
                        Spacer(Modifier.width(10.dp))
                    }
                    Text("Ep ${entry.progress}", color = arcane.text2, fontSize = 13.sp)
                }
                Row(
                    Modifier
                        .padding(top = 8.dp)
                        .clip(RoundedCornerShape(100.dp))
                        .background(arcane.surface)
                        .border(0.5.dp, arcane.line, RoundedCornerShape(100.dp))
                        .clickable { update { it.copy(progress = it.progress + 1) } }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    WebIcon("plus", size = 18.dp, color = arcane.text)
                    Spacer(Modifier.width(5.dp))
                    Text(
                        "Watched next episode",
                        color = arcane.text,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
            Box(
                Modifier
                    .padding(start = 4.dp)
                    .size(32.dp)
                    .clip(CircleShape)
                    .clickable { menuOpen = !menuOpen },
                contentAlignment = Alignment.Center,
            ) {
                WebIcon("more-vertical", size = 20.dp, color = arcane.text)
            }

            // ---- overflow menu (move to / score / remove) ----
            if (menuOpen) {
                Popup(
                    alignment = Alignment.TopEnd,
                    offset = with(density) { IntOffset(0, 38.dp.roundToPx()) },
                    onDismissRequest = { menuOpen = false },
                    properties = PopupProperties(focusable = true),
                ) {
                    Column(
                        Modifier
                            .width(208.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (arcane.isDark) Color(0xEE1C1C1C) else Color(0xEEFFFFFF))
                            .border(0.5.dp, arcane.line, RoundedCornerShape(12.dp))
                            .padding(vertical = 8.dp),
                    ) {
                        ListStatus.ALL.filter { it != status }.forEach { s ->
                            Text(
                                "Move to ${ListStatus.label(s)}",
                                color = arcane.text,
                                fontSize = 14.sp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        update { it.copy(status = s) }
                                        menuOpen = false
                                    }
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(arcane.line),
                        )
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                            Text("Score", color = arcane.text2, fontSize = 12.sp)
                            Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                listOf(0, 2, 4, 6, 8, 10).forEach { s ->
                                    Box(
                                        Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .background(if (entry.score == s) arcane.brand else arcane.surface2)
                                            .clickable {
                                                update { it.copy(score = s) }
                                                menuOpen = false
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            "$s",
                                            color = if (entry.score == s) arcane.brandText else arcane.text,
                                            fontSize = 11.sp,
                                        )
                                    }
                                }
                            }
                        }
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(arcane.line),
                        )
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    Lists.remove(entry.mediaId)
                                    toast.show("Removed from your list")
                                    menuOpen = false
                                    onUpdated()
                                }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            WebIcon("trash-2", size = 15.dp, color = Color(0xFFF87171))
                            Spacer(Modifier.width(8.dp))
                            Text("Remove from list", color = Color(0xFFF87171), fontSize = 14.sp)
                        }
                    }
                }
            }
        }
    }
}


/** YouTube You/Library list row — icon left, label + subline, chevron right. */
@Composable
private fun LibraryRow(icon: String, label: String, sub: String, onClick: () -> Unit) {
    val arcane = LocalArcaneColors.current
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(arcane.surface)
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(38.dp).clip(RoundedCornerShape(10.dp))
                .background(arcane.chipBg.copy(alpha = 0.35f)),
            contentAlignment = Alignment.Center,
        ) {
            WebIcon(icon, size = 18.dp, color = arcane.text)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                label,
                color = arcane.text,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                sub,
                color = arcane.text2,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 1.dp),
            )
        }
        WebIcon("chevron-right", size = 18.dp, color = arcane.text2)
    }
    Spacer(Modifier.height(8.dp))
}
