package com.arcane.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items as rowItems
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.arcane.core.store.ComicCategories
import com.arcane.core.store.ComicLibrary
import com.arcane.core.store.ComicLibraryEntry
import com.arcane.core.store.ListStatus
import com.arcane.core.store.Lists
import com.arcane.core.store.LocalListEntry
import com.arcane.core.theme.LocalArcaneColors
import com.arcane.ui.components.LocalToast
import com.arcane.ui.components.WebBottomSheet
import com.arcane.ui.components.WebIcon
import com.arcane.ui.components.rememberScrollHide
import kotlinx.coroutines.launch

/**
 * Library — scancore LibraryPage design (medium-gh/scancore
 * src/qml/pages/LibraryPage.qml + CoverCard.qml), replacing the old My List
 * tab entirely:
 *   · PageHeader "Library" + "N saved · M new chapters" + Check-for-updates
 *   · media switcher (Comics / Manga / Manhwa / Anime) — the Segmented row
 *   · filter search + sort menu + grid/list view row
 *   · category chips: All, Favourites, Reading/Watching, Plan, On hold,
 *     Completed, Dropped (scancore Router.libraryCategories, media-aware)
 *   · 2:3 CoverGrid cards with the "+N new chapters" badge and the 3px
 *     progress bar; long-press opens the series menu.
 * Comics/Manga/Manhwa entries live in ComicLibrary (Comick series); Anime
 * maps the existing watch lists onto the same card model.
 */

@Composable
fun LibraryScreen(
    onOpenAnime: (Int) -> Unit,
    onOpenComic: (String) -> Unit,
    onOpenReaderComic: (String, String) -> Unit,
    onScrollHide: (Boolean) -> Unit,
) {
    val arcane = LocalArcaneColors.current
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    val gridState = rememberLazyGridState()
    val hideState = rememberScrollHide {
        gridState.firstVisibleItemIndex * 4096 + gridState.firstVisibleItemScrollOffset
    }
    LaunchedEffect(hideState.hidden) { onScrollHide(hideState.hidden) }

    // scancore state lives in 5 settings — media, category, view, sort
    var media by remember { mutableStateOf("comic") }
    var category by remember { mutableStateOf("all") }
    var view by remember { mutableStateOf("grid") }          // grid | compact | list
    var sort by remember { mutableStateOf("updates") }       // unread | updates | recent | added | title
    var filter by remember { mutableStateOf("") }
    var libraryTick by remember { mutableIntStateOf(0) }
    var checking by remember { mutableStateOf(false) }
    var menuEntry by remember { mutableStateOf<ComicLibraryEntry?>(null) }
    var sortMenu by remember { mutableStateOf(false) }
    var listMenuFor by remember { mutableStateOf<LocalListEntry?>(null) }

    val comics = remember(libraryTick, media, category, filter, sort) {
        val list = ComicLibrary.entries(if (media == "anime") null else media)
        val filtered = when (category) {
            "all" -> list
            "favourites" -> list.filter { it.favourite }
            else -> list.filter { it.category == category }
        }
        val searched = if (filter.isBlank()) filtered else filtered.filter {
            it.title.contains(filter, ignoreCase = true) || it.altTitles.any { t -> t.contains(filter, ignoreCase = true) }
        }
        when (sort) {
            "unread" -> searched.sortedByDescending { it.newUnits }
            "recent" -> searched.sortedByDescending { it.progressAt }
            "added" -> searched.sortedByDescending { it.addedAt }
            "title" -> searched.sortedBy { it.title.lowercase() }
            else -> searched // updates — ComicLibrary default order (scancore's)
        }
    }

    // anime media — the watch lists mapped onto the scancore card model
    val animeEntries = remember(libraryTick, media, category, filter, sort) {
        if (media != "anime") emptyList() else {
            val catMap = mapOf(
                "reading" to "watching", "planned" to "plan",
                "paused" to "on_hold", "completed" to "completed", "dropped" to "dropped",
            )
            val list = Lists.all().filter { it.type == "ANIME" }
            val filtered = when (category) {
                "all" -> list
                "favourites" -> list.filter { it.score >= 9 }
                else -> list.filter { it.status == (catMap[category] ?: category) }
            }
            val searched = if (filter.isBlank()) filtered else filtered.filter { it.title.contains(filter, ignoreCase = true) }
            when (sort) {
                "recent" -> searched.sortedByDescending { it.updatedAt }
                "added" -> searched.sortedByDescending { it.updatedAt }
                "title" -> searched.sortedBy { it.title.lowercase() }
                "unread" -> searched.sortedByDescending { it.progress }
                else -> searched.sortedByDescending { it.updatedAt }
            }
        }
    }

    val totalSaved = remember(libraryTick) {
        ComicLibrary.entries(null).size + Lists.all().count { it.type == "ANIME" }
    }
    val newChapters = remember(libraryTick) { ComicLibrary.entries(null).sumOf { it.newUnits } }

    // scancore "Check for updates" — recounts newer chapters for every series
    fun checkForUpdates() {
        if (checking) return
        checking = true
        scope.launch {
            var found = 0
            val entries = ComicLibrary.entries(null)
            for (entry in entries) {
                val hid = entry.seriesId.removePrefix("comick:")
                val chs = runCatching {
                    com.arcane.data.comick.chapters(hid, lang = "en", maxChapters = 100)
                }.getOrNull().orEmpty()
                if (chs.isNotEmpty()) {
                    val lastRead = entry.unitNumber.takeIf { it >= 0 }
                    val newCount = if (lastRead != null) {
                        chs.count { (it.chapter?.toFloatOrNull() ?: -1f) > lastRead }
                    } else chs.size
                    if (newCount > 0) found += newCount
                    ComicLibrary.applyUpdateCheck(entry.seriesId, newCount, chs.firstOrNull()?.chapter ?: entry.knownLatest)
                }
            }
            libraryTick++
            checking = false
            toast.show(
                if (found > 0) "$found new chapter${if (found == 1) "" else "s"} found"
                else "Everything is up to date",
            )
        }
    }

    Column(Modifier.fillMaxSize().background(arcane.bg)) {
        // ---- PageHeader (scancore PageHeader.qml): title + subtitle + action ----
        Row(
            Modifier.fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Library", color = arcane.text, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                Text(
                    buildString {
                        append("$totalSaved saved")
                        if (newChapters > 0) append(" · $newChapters new chapters")
                    },
                    color = arcane.text2,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(arcane.surface)
                    .clickable { checkForUpdates() },
                contentAlignment = Alignment.Center,
            ) {
                if (checking) {
                    CircularProgressIndicator(color = arcane.text, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                } else {
                    WebIcon("refresh", size = 18.dp, color = arcane.text)
                }
            }
        }

        // ---- media switcher (Segmented: Comics / Manga / Manhwa / Anime) ----
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(12.dp))
                .background(arcane.surface).padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            listOf("comic" to "Comics", "manga" to "Manga", "manhwa" to "Manhwa", "anime" to "Anime").forEach { (id, label) ->
                val active = media == id
                Text(
                    label,
                    color = if (active) arcane.brandText else arcane.text2,
                    fontSize = 13.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (active) arcane.brand else Color.Transparent)
                        .clickable { media = id; category = "all" }
                        .padding(vertical = 9.dp),
                )
            }
        }

        // ---- search + sort + view row ----
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                Modifier.weight(1f).clip(RoundedCornerShape(100.dp)).background(arcane.surface)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WebIcon("search", size = 15.dp, color = arcane.text2)
                BasicTextField(
                    value = filter,
                    onValueChange = { filter = it },
                    singleLine = true,
                    textStyle = TextStyle(color = arcane.text, fontSize = 13.sp),
                    cursorBrush = SolidColor(arcane.text),
                    decorationBox = { inner ->
                        Box {
                            if (filter.isEmpty()) {
                                Text("Filter library", color = arcane.text2.copy(alpha = 0.7f), fontSize = 13.sp)
                            }
                            inner()
                        }
                    },
                    modifier = Modifier.padding(start = 8.dp).fillMaxWidth(),
                )
            }
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(arcane.surface)
                    .clickable { sortMenu = true },
                contentAlignment = Alignment.Center,
            ) {
                WebIcon("arrow-up-down", size = 17.dp, color = arcane.text)
            }
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(arcane.surface)
                    .clickable { view = if (view == "list") "grid" else "list" },
                contentAlignment = Alignment.Center,
            ) {
                WebIcon(if (view == "list") "layout-grid" else "list-view", size = 17.dp, color = arcane.text)
            }
        }

        // ---- category chips (All · Favourites · scancore lists) ----
        val chips = listOf(
            "all" to "All",
            "favourites" to "Favourites",
            "reading" to ComicCategories.label("reading", media == "anime"),
            "planned" to ComicCategories.label("planned", media == "anime"),
            "paused" to ComicCategories.label("paused", media == "anime"),
            "completed" to ComicCategories.label("completed", media == "anime"),
            "dropped" to ComicCategories.label("dropped", media == "anime"),
        )
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(horizontal = 16.dp),
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        ) {
            rowItems(chips) { (id, label) ->
                val n = if (media == "anime") {
                    val catMap = mapOf("reading" to "watching", "planned" to "plan", "paused" to "on_hold")
                    when (id) {
                        "all" -> animeEntries.size
                        "favourites" -> animeEntries.size
                        else -> animeEntries.count { it.status == (catMap[id] ?: id) }
                    }
                } else {
                    val list = ComicLibrary.entries(media)
                    when (id) {
                        "all" -> list.size
                        "favourites" -> list.count { it.favourite }
                        else -> list.count { it.category == id }
                    }
                }
                val labelText = if (id == "all") "$label ($n)" else "$label ($n)"
                Row {
                    com.arcane.ui.components.WebChip(
                        label = labelText,
                        active = category == id,
                        onClick = { category = id },
                    )
                }
            }
        }

        // ---- the grid / list ----
        val isEmpty = (media == "anime" && animeEntries.isEmpty()) || (media != "anime" && comics.isEmpty())
        if (isEmpty) {
            Column(
                Modifier.fillMaxSize().padding(horizontal = 40.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box(
                    Modifier.size(72.dp).clip(CircleShape).background(arcane.surface),
                    contentAlignment = Alignment.Center,
                ) {
                    WebIcon("library", size = 30.dp, color = arcane.text2)
                }
                Text(
                    if (filter.isNotBlank()) "Nothing matches" else "Your library is empty",
                    color = arcane.text,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 14.dp),
                )
                Text(
                    if (filter.isNotBlank()) "Try a different filter."
                    else "Add comics, manga and manhwa from the Manga tab, or anime from any watch page.",
                    color = arcane.text2,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        } else {
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Adaptive(minSize = if (view == "list") 300.dp else 112.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 100.dp),
                horizontalArrangement = Arrangement.spacedBy(if (view == "list") 0.dp else 10.dp),
                verticalArrangement = Arrangement.spacedBy(if (view == "list") 0.dp else 12.dp),
            ) {
                if (media == "anime") {
                    gridItems(animeEntries, key = { "anime-${it.mediaId}" }) { entry ->
                        AnimeLibraryCard(
                            entry, view,
                            onClick = { onOpenAnime(entry.mediaId) },
                            onLongClick = { listMenuFor = entry },
                        )
                    }
                } else {
                    gridItems(comics, key = { it.seriesId }) { entry ->
                        ComicLibraryCard(
                            entry, view,
                            onClick = { onOpenComic(entry.seriesId) },
                            onLongClick = { menuEntry = entry },
                        )
                    }
                }
            }
        }
    }

    // ---- sort menu (scancore sort dropdown) ----
    if (sortMenu) {
        WebBottomSheet(visible = true, onDismiss = { sortMenu = false }, title = "Sort") {
            listOf(
                "unread" to "Most unread",
                "updates" to "New chapters first",
                "recent" to "Recently read",
                "added" to "Recently added",
                "title" to "Title A–Z",
            ).forEach { (id, label) ->
                LibraryCheckRow(label, sort == id) {
                    sort = id
                    sortMenu = false
                }
            }
        }
    }

    // ---- series menu (Router.seriesMenu: continue / move to list / favourite / remove) ----
    menuEntry?.let { entry ->
        WebBottomSheet(visible = true, onDismiss = { menuEntry = null }, title = entry.title) {
            if (entry.unitKey.isNotBlank()) {
                LibraryCheckRow("Continue reading", false) {
                    menuEntry = null
                    onOpenReaderComic(entry.seriesId, entry.unitKey)
                }
            }
            ComicCategories.KEYS.forEach { key ->
                LibraryCheckRow(
                    "Move to ${ComicCategories.label(key, entry.media == "anime")}",
                    entry.category == key,
                ) {
                    ComicLibrary.setCategory(entry.seriesId, key)
                    libraryTick++
                    menuEntry = null
                }
            }
            LibraryCheckRow(
                if (entry.favourite) "Remove favourite" else "Add to favourites",
                entry.favourite,
            ) {
                ComicLibrary.toggleFavourite(entry.seriesId)
                libraryTick++
                menuEntry = null
            }
            LibraryCheckRow("Remove from library", false) {
                ComicLibrary.remove(entry.seriesId)
                libraryTick++
                menuEntry = null
                toast.show("Removed from your library")
            }
        }
    }
    listMenuFor?.let { entry ->
        WebBottomSheet(visible = true, onDismiss = { listMenuFor = null }, title = entry.title.ifEmpty { "Anime" }) {
            ComicCategories.KEYS.forEach { key ->
                val mapped = mapOf(
                    "reading" to "watching", "planned" to "plan",
                    "paused" to "on_hold", "completed" to "completed", "dropped" to "dropped",
                )[key] ?: key
                LibraryCheckRow(
                    "Move to ${ComicCategories.label(key, true)}",
                    entry.status == mapped,
                ) {
                    Lists.upsert(entry.copy(status = mapped))
                    libraryTick++
                    listMenuFor = null
                }
            }
            LibraryCheckRow("Remove from library", false) {
                Lists.remove(entry.mediaId, entry.type)
                libraryTick++
                listMenuFor = null
            }
        }
    }
}

/** meTube/scancore choice row — check gutter + label, 20dp padding. */
@Composable
private fun LibraryCheckRow(label: String, checked: Boolean, onClick: () -> Unit) {
    val arcane = LocalArcaneColors.current
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
            if (checked) WebIcon("check", size = 18.dp, color = arcane.text)
        }
        Text(label, color = arcane.text, fontSize = 15.sp, modifier = Modifier.padding(start = 8.dp))
    }
}

/* ---------------- cards (CoverCard.qml parity) ---------------- */

private fun formatChapter(n: Float): String =
    if (n == n.toLong().toFloat()) n.toLong().toString() else n.toString()

private fun ComicLibraryEntry.subtitle(): String = when {
    unitNumber >= 0 -> "Chapter ${formatChapter(unitNumber)}"
    type.isNotBlank() -> type
    else -> "Comic"
}

/** Comic/manga/manhwa library card — 2:3 cover, +N badge, progress bar. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ComicLibraryCard(entry: ComicLibraryEntry, view: String, onClick: () -> Unit, onLongClick: () -> Unit) {
    val arcane = LocalArcaneColors.current
    if (view == "list") {
        Row(
            Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .padding(horizontal = 4.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LibraryCover(entry.cover, Modifier.width(52.dp).height(78.dp), title = entry.title)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(entry.title, color = arcane.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    entry.subtitle(),
                    color = arcane.text2, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
                if (entry.percent >= 0f) {
                    Box(
                        Modifier.padding(top = 6.dp).fillMaxWidth(0.5f).height(3.dp)
                            .clip(RoundedCornerShape(2.dp)).background(arcane.text.copy(alpha = 0.2f)),
                    ) {
                        Box(
                            Modifier.fillMaxHeight().fillMaxWidth(entry.percent.coerceIn(0.04f, 1f))
                                .background(arcane.brand),
                        )
                    }
                }
            }
            if (entry.newUnits > 0) NewChaptersBadge(entry.newUnits)
        }
    } else {
        Column(Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)) {
            LibraryCover(
                entry.cover,
                Modifier.fillMaxWidth().aspectRatio(2f / 3f),
                badge = entry.newUnits.takeIf { it > 0 },
                progress = entry.percent.takeIf { it >= 0f },
                titleInside = view == "compact",
                title = entry.title,
            )
            if (view == "grid") {
                Text(
                    entry.title,
                    color = arcane.text,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = 15.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 6.dp),
                )
                Text(
                    entry.subtitle(),
                    color = arcane.text2,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 1.dp),
                )
            }
        }
    }
}

/** Anime library card (CoverCard with Episode subtitle). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AnimeLibraryCard(entry: LocalListEntry, view: String, onClick: () -> Unit, onLongClick: () -> Unit) {
    val arcane = LocalArcaneColors.current
    val progress = if (entry.episodes > 0) (entry.progress.toFloat() / entry.episodes).coerceIn(0f, 1f) else -1f
    if (view == "list") {
        Row(
            Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .padding(horizontal = 4.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LibraryCover(entry.cover, Modifier.width(52.dp).height(78.dp), title = entry.title)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(
                    entry.title.ifEmpty { "Anime ${entry.mediaId}" },
                    color = arcane.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (entry.progress > 0) "Episode ${entry.progress}" else ListStatus.label(entry.status),
                    color = arcane.text2, fontSize = 12.sp, maxLines = 1,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            if (entry.score > 0) {
                Text("${entry.score}", color = arcane.text2, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    } else {
        Column(Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)) {
            LibraryCover(
                entry.cover,
                Modifier.fillMaxWidth().aspectRatio(2f / 3f),
                progress = progress.takeIf { it >= 0f },
                titleInside = view == "compact",
                title = entry.title,
            )
            if (view == "grid") {
                Text(
                    entry.title.ifEmpty { "Anime ${entry.mediaId}" },
                    color = arcane.text,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = 15.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 6.dp),
                )
                Text(
                    if (entry.progress > 0) "Episode ${entry.progress}" else ListStatus.label(entry.status),
                    color = arcane.text2,
                    fontSize = 11.sp,
                    maxLines = 1,
                    modifier = Modifier.padding(top = 1.dp),
                )
            }
        }
    }
}

@Composable
private fun NewChaptersBadge(n: Int) {
    val arcane = LocalArcaneColors.current
    Text(
        "+$n",
        color = arcane.brandText,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.clip(RoundedCornerShape(11.dp))
            .background(arcane.brand)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/** scancore Cover.qml: 2:3 cover, hairline ring, +N accent badge, 3px progress bar. */
@Composable
private fun LibraryCover(
    cover: String,
    modifier: Modifier = Modifier,
    badge: Int? = null,
    progress: Float? = null,
    titleInside: Boolean = false,
    title: String = "",
) {
    val arcane = LocalArcaneColors.current
    Box(modifier.clip(RoundedCornerShape(10.dp)).background(arcane.surface)) {
        if (cover.isNotEmpty()) {
            AsyncImage(
                cover,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(Modifier.fillMaxSize().padding(10.dp), contentAlignment = Alignment.Center) {
                Text(
                    title.take(28),
                    color = arcane.text2,
                    fontSize = 12.sp,
                    lineHeight = 15.sp,
                    textAlign = TextAlign.Center,
                )
            }
        }
        // inset ring — 0 0 0 1px #ffffff0f
        Box(Modifier.fillMaxSize().border(0.5.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(10.dp)))
        // compact: title-on-cover gradient (titlesInside)
        if (titleInside) {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0.45f to Color.Transparent,
                        1f to Color(0xD2000000),
                    ),
                ),
            )
            Text(
                title,
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 14.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart).padding(8.dp),
            )
        }
        // "+N" unread badge — top-right, accent pill (CoverCard badgeFor)
        if (badge != null && badge > 0) {
            Text(
                "+$badge",
                color = arcane.brandText,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.TopEnd)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(arcane.brand)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        // progress bar — 3px translucent-white on the cover foot
        if (progress != null) {
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp)
                    .background(Color.Black.copy(alpha = 0.45f)),
            ) {
                Box(
                    Modifier.fillMaxHeight()
                        .fillMaxWidth(progress.coerceIn(0.04f, 1f))
                        .background(Color.White),
                )
            }
        }
    }
}
