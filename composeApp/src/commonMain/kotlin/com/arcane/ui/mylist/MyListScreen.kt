@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.arcane.ui.mylist

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.arcane.core.store.Lists
import com.arcane.core.store.LocalListEntry
import com.arcane.core.theme.LocalArcaneColors
import com.arcane.core.theme.YTRed

/**
 * Library — redesigned after SCANCORE's LibraryPage:
 * media switcher (Anime / Manga), search + sort + view toolbar,
 * category chips with counts (All / Watching / Plan to watch / On hold /
 * Completed / Dropped), CoverCard grid with the 4 px white continue bar,
 * compact grid with title-in-cover, list rows, and a long-press context
 * menu (move to list / remove). Everything else stays ARCANE's own dark
 * YouTube-style design.
 */

private data class LibEntry(
    val entry: LocalListEntry,
    val progressPct: Float,
    val progressLabel: String,
)

@Composable
fun MyListScreen(
    onOpenAnime: (Int) -> Unit,
    onOpenManga: (String) -> Unit = {},
) {
    val arcane = LocalArcaneColors.current
    var media by remember { mutableStateOf("anime") }          // anime | manga
    var query by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf("updates") }         // updates|recent|title|unread
    var view by remember { mutableStateOf("grid") }            // grid|compact|list
    var category by remember { mutableStateOf("all") }
    var all by remember { mutableStateOf(Lists.all()) }
    var menuFor by remember { mutableStateOf<LocalListEntry?>(null) }
    var sortMenu by remember { mutableStateOf(false) }
    var viewMenu by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { all = Lists.all() }

    val entries = remember(all, media, query, sort, category) {
        buildLibrary(all, media, query, sort, category)
    }

    val animeCount = all.count { it.type != "MANGA" }
    val mangaCount = all.count { it.type == "MANGA" }

    val categories = listOf(
        "all" to "All",
        "watching" to (if (media == "anime") "Watching" else "Reading"),
        "planning" to (if (media == "anime") "Plan to watch" else "Plan to read"),
        "paused" to "On hold",
        "completed" to "Completed",
        "dropped" to "Dropped",
    )

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).windowInsetsPadding(WindowInsets.statusBars)) {
        Column(Modifier.fillMaxSize()) {
            // ---- PageHeader ----
            Column(Modifier.padding(horizontal = 16.dp).padding(top = 14.dp)) {
                Text(
                    "Library",
                    color = MaterialTheme.colorScheme.onBackground,
                    fontSize = 22.sp, fontWeight = FontWeight.Bold,
                )
                val subtitle = if (media == "anime") "$animeCount saved" else "$mangaCount saved"
                Text(subtitle, color = arcane.secondaryText, fontSize = 13.sp)
            }
            Spacer(Modifier.height(10.dp))

            // ---- media switcher (Segmented) ----
            Row(
                Modifier.padding(horizontal = 16.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(50))
                    .background(arcane.chipBg),
            ) {
                listOf("anime" to "Anime", "manga" to "Manga").forEach { (id, label) ->
                    val selected = media == id
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(50))
                            .background(if (selected) MaterialTheme.colorScheme.onBackground else Color.Transparent)
                            .combinedClickable(onClick = { media = id })
                            .padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            label,
                            color = if (selected)
                                MaterialTheme.colorScheme.background
                            else MaterialTheme.colorScheme.onBackground,
                            fontSize = 13.sp, fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))

            // ---- toolbar: search + sort + view (scancore phone layout) ----
            Row(
                Modifier.padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.weight(1f)
                        .clip(RoundedCornerShape(50))
                        .background(arcane.chipBg)
                        .padding(horizontal = 14.dp, vertical = 0.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("🔍", color = arcane.secondaryText, fontSize = 13.sp)
                        androidx.compose.foundation.text.BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            textStyle = androidx.compose.ui.text.TextStyle(
                                color = MaterialTheme.colorScheme.onBackground,
                                fontSize = 13.sp,
                            ),
                            cursorBrush = Brush.verticalGradient(listOf(YTRed, YTRed)),
                            decorationBox = { inner ->
                                Box {
                                    if (query.isEmpty()) {
                                        Text(
                                            "Filter library",
                                            color = arcane.secondaryText, fontSize = 13.sp,
                                        )
                                    }
                                    inner()
                                }
                            },
                            modifier = Modifier.padding(start = 8.dp).padding(vertical = 10.dp),
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                ToolbarButton("↕") { sortMenu = true }
                Spacer(Modifier.width(8.dp))
                ToolbarButton(if (view == "grid") "▦" else if (view == "compact") "⊞" else "☰") { viewMenu = true }
            }
            Spacer(Modifier.height(10.dp))

            // ---- category chips (scancore ChipRow) ----
            Row(
                Modifier.fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Spacer(Modifier.width(8.dp))
                categories.forEach { (id, label) ->
                    val count = all.count {
                        val isManga = it.type == "MANGA"
                        (if (media == "anime") !isManga else isManga) &&
                            (id == "all" || it.status == id || (id == "watching" && it.status == "rewatching"))
                    }
                    Chip2(
                        label = label,
                        detail = count.toString(),
                        selected = category == id,
                        onClick = { category = id },
                    )
                }
                Spacer(Modifier.width(8.dp))
            }
            Spacer(Modifier.height(8.dp))

            // ---- content ----
            if (entries.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("☰", color = arcane.secondaryText, fontSize = 40.sp)
                        Spacer(Modifier.height(10.dp))
                        Text(
                            if (query.isNotEmpty()) "Nothing matches"
                            else "Nothing saved here yet",
                            color = MaterialTheme.colorScheme.onBackground,
                            fontSize = 16.sp, fontWeight = FontWeight.Medium,
                        )
                        Text(
                            "Open any series page and choose a list to keep it here.",
                            color = arcane.secondaryText, fontSize = 12.5.sp,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
            } else when (view) {
                "list" -> LazyColumn(Modifier.fillMaxSize()) {
                    items(entries, key = { it.entry.mediaId.toString() + it.entry.type }) { e ->
                        ListRow(e) { openEntry(e, onOpenAnime, onOpenManga) }
                    }
                    item { Spacer(Modifier.height(24.dp)) }
                }
                else -> LazyVerticalGrid(
                    columns = GridCells.Fixed(if (view == "grid") 2 else 3),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(entries, key = { it.entry.mediaId.toString() + it.entry.type }) { e ->
                        CoverCard(e, compact = view == "compact", onLongPress = { menuFor = e.entry }) {
                            openEntry(e, onOpenAnime, onOpenManga)
                        }
                    }
                    item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(3) }) {
                        Spacer(Modifier.height(24.dp))
                    }
                }
            }
        }

        // ---- long-press context menu (scancore SeriesMenu) ----
        menuFor?.let { target ->
            Box(
                Modifier.fillMaxSize()
                    .background(Color(0x66000000))
                    .combinedClickable(onClick = { menuFor = null }),
            )
            androidx.compose.material3.Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.align(Alignment.Center).width(260.dp),
            ) {
                Column(Modifier.padding(vertical = 6.dp)) {
                    Text(
                        target.title.ifEmpty { "Series" },
                        color = MaterialTheme.colorScheme.onBackground,
                        fontSize = 14.sp, fontWeight = FontWeight.Medium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    categories.filter { it.first != "all" }.forEach { (id, label) ->
                        Text(
                            "Move to $label",
                            color = MaterialTheme.colorScheme.onBackground,
                            fontSize = 14.sp,
                            modifier = Modifier.fillMaxWidth()
                                .combinedClickable {
                                    Lists.upsert(target.copy(status = id, updatedAt = com.arcane.core.store.nowMs()))
                                    all = Lists.all()
                                    menuFor = null
                                }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                    }
                    Text(
                        "Remove from library",
                        color = MaterialTheme.colorScheme.error,
                        fontSize = 14.sp,
                        modifier = Modifier.fillMaxWidth()
                            .combinedClickable {
                                Lists.remove(target.mediaId, target.type)
                                all = Lists.all()
                                menuFor = null
                            }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
            }
        }

        // ---- sort menu ----
        androidx.compose.material3.DropdownMenu(
            expanded = sortMenu,
            onDismissRequest = { sortMenu = false },
            modifier = Modifier.align(Alignment.TopEnd).padding(top = 150.dp, end = 12.dp),
        ) {
            listOf(
                "updates" to "New chapters first",
                "recent" to if (media == "anime") "Recently watched" else "Recently read",
                "title" to "Title A–Z",
                "unread" to if (media == "anime") "Most episodes" else "Most unread",
            ).forEach { (id, label) ->
                androidx.compose.material3.DropdownMenuItem(
                    text = {
                        Text(
                            label,
                            color = if (sort == id) YTRed else MaterialTheme.colorScheme.onBackground,
                            fontSize = 14.sp,
                        )
                    },
                    onClick = { sort = id; sortMenu = false },
                )
            }
        }
        // ---- view menu ----
        androidx.compose.material3.DropdownMenu(
            expanded = viewMenu,
            onDismissRequest = { viewMenu = false },
            modifier = Modifier.align(Alignment.TopEnd).padding(top = 150.dp, end = 12.dp),
        ) {
            listOf("grid" to "Grid", "compact" to "Compact grid", "list" to "List").forEach { (id, label) ->
                androidx.compose.material3.DropdownMenuItem(
                    text = {
                        Text(
                            label,
                            color = if (view == id) YTRed else MaterialTheme.colorScheme.onBackground,
                            fontSize = 14.sp,
                        )
                    },
                    onClick = { view = id; viewMenu = false },
                )
            }
        }
    }
}

private fun openEntry(e: LibEntry, onOpenAnime: (Int) -> Unit, onOpenManga: (String) -> Unit) {
    if (e.entry.type == "MANGA") onOpenManga(e.entry.mediaId.toString())
    else onOpenAnime(e.entry.mediaId)
}

@Composable
private fun ToolbarButton(icon: String, onClick: () -> Unit) {
    val arcane = LocalArcaneColors.current
    Box(
        Modifier.size(40.dp)
            .clip(RoundedCornerShape(50))
            .background(arcane.chipBg)
            .combinedClickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(icon, color = MaterialTheme.colorScheme.onBackground, fontSize = 15.sp)
    }
}

/** scancore Chip — pill with label + faint detail counter. */
@Composable
private fun Chip2(label: String, detail: String, selected: Boolean, onClick: () -> Unit) {
    val arcane = LocalArcaneColors.current
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) MaterialTheme.colorScheme.onBackground else arcane.chipBg)
            .combinedClickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            label,
            color = if (selected) MaterialTheme.colorScheme.background else MaterialTheme.colorScheme.onBackground,
            fontSize = 13.sp, fontWeight = FontWeight.Medium,
        )
        Text(
            detail,
            color = if (selected) MaterialTheme.colorScheme.background.copy(alpha = 0.7f) else arcane.secondaryText,
            fontSize = 11.sp,
        )
    }
}

/** scancore CoverCard — 1.5 cover, +N badge, white continue bar, title below. */
@Composable
private fun CoverCard(e: LibEntry, compact: Boolean, onLongPress: () -> Unit, onClick: () -> Unit) {
    val arcane = LocalArcaneColors.current
    Column {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1.5f)
                .clip(RoundedCornerShape(if (compact) 10.dp else 14.dp))
                .background(arcane.chipBg)
                .combinedClickable(onClick = onClick, onLongClick = onLongPress),
        ) {
            AsyncImage(
                model = e.entry.cover,
                contentDescription = e.entry.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            // continue bar — 4 px white on scrim (scancore)
            if (e.progressPct > 0f) {
                Box(
                    Modifier.align(Alignment.BottomStart)
                        .padding(8.dp)
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color(0x73000000)),
                ) {
                    Box(
                        Modifier.fillMaxHeight()
                            .fillMaxWidth(e.progressPct.coerceIn(0.04f, 1f))
                            .clip(RoundedCornerShape(2.dp))
                            .background(Color.White),
                    )
                }
            }
            // title inside cover — compact grid (scancore gradient overlay)
            if (compact) {
                Box(
                    Modifier.fillMaxWidth()
                        .background(
                            Brush.verticalGradient(listOf(Color.Transparent, Color(0xD1000000)))
                        )
                        .align(Alignment.BottomCenter)
                        .padding(8.dp),
                ) {
                    Text(
                        e.entry.title.ifEmpty { "Series" },
                        color = Color.White,
                        fontSize = 12.sp, fontWeight = FontWeight.Medium, lineHeight = 14.sp,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (!compact) {
            Spacer(Modifier.height(10.dp))
            Text(
                e.entry.title.ifEmpty { "Series" },
                color = MaterialTheme.colorScheme.onBackground,
                fontSize = 14.sp, fontWeight = FontWeight.Medium, lineHeight = 16.sp,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                e.progressLabel,
                color = arcane.secondaryText,
                fontSize = 12.5.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** scancore CoverList row — 80 dp, 7-radius cover, 3 px monochrome bar. */
@Composable
private fun ListRow(e: LibEntry, onClick: () -> Unit) {
    val arcane = LocalArcaneColors.current
    Row(
        Modifier.fillMaxWidth()
            .combinedClickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(46.dp).height(64.dp).clip(RoundedCornerShape(7.dp))) {
            AsyncImage(
                model = e.entry.cover,
                contentDescription = e.entry.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().background(arcane.chipBg),
            )
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(
                e.entry.title.ifEmpty { "Series" },
                color = MaterialTheme.colorScheme.onBackground,
                fontSize = 14.sp, fontWeight = FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                e.progressLabel,
                color = arcane.secondaryText, fontSize = 12.5.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (e.progressPct > 0f) {
                Spacer(Modifier.height(6.dp))
                Box(
                    Modifier.width(220.dp).height(3.dp)
                        .clip(RoundedCornerShape(1.dp))
                        .background(Color(0x1FFFFFFF)),
                ) {
                    Box(
                        Modifier.fillMaxHeight()
                            .fillMaxWidth(e.progressPct.coerceIn(0.04f, 1f))
                            .clip(RoundedCornerShape(1.dp))
                            .background(MaterialTheme.colorScheme.onBackground),
                    )
                }
            }
        }
    }
}

/* ---------------- data shaping ---------------- */

private fun buildLibrary(
    all: List<LocalListEntry>,
    media: String,
    query: String,
    sort: String,
    category: String,
): List<LibEntry> {
    val scoped = all.filter { entry ->
        val isManga = entry.type == "MANGA"
        val inMedia = if (media == "anime") !isManga else isManga
        val inCategory = category == "all" ||
            entry.status == category ||
            (category == "watching" && entry.status == "rewatching")
        val inQuery = query.isBlank() ||
            entry.title.contains(query, ignoreCase = true)
        inMedia && inCategory && inQuery
    }
    val shaped = scoped.map { entry ->
        // real continue-progress from local watch history (anime) / reader (manga)
        val pct = if (entry.type == "MANGA") {
            // chapter totals vary per source — continue bar shows for anime only
            val mp = com.arcane.ui.manga.MangaReaderStore.progressFor(entry.mediaId.toString())
            0f
        } else {
            val wp = com.arcane.core.store.Progress.all()
                .filter { it.anilistId == entry.mediaId }
                .maxByOrNull { it.updatedAt }
            if (wp != null && wp.durationSec > 0) {
                (wp.positionSec / wp.durationSec).toFloat().coerceIn(0f, 1f)
            } else 0f
        }
        val label = when {
            entry.progress <= 0 -> if (entry.type == "MANGA") "Manga" else "Anime"
            entry.type == "MANGA" -> "Chapter ${entry.progress}"
            else -> "Episode ${entry.progress}"
        }
        LibEntry(entry, pct, label)
    }
    return when (sort) {
        "recent" -> shaped.sortedByDescending { it.entry.updatedAt }
        "title" -> shaped.sortedBy { it.entry.title.lowercase() }
        "unread" -> shaped.sortedByDescending { it.entry.progress }
        else -> shaped.sortedByDescending { it.entry.updatedAt }   // updates
    }
}
