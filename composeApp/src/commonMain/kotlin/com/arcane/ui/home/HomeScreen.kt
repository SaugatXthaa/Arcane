package com.arcane.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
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
import com.arcane.core.store.Lists
import com.arcane.core.store.LocalListEntry
import com.arcane.core.store.Progress
import com.arcane.core.store.WatchProgress
import com.arcane.core.store.nowMs
import com.arcane.core.theme.LocalArcaneColors
import com.arcane.data.anilist.HomeFeed
import com.arcane.data.anilist.Media
import com.arcane.data.anilist.anilistToken
import com.arcane.data.anilist.fetchHomePage
import com.arcane.data.anilist.saveMediaListEntry
import com.arcane.ui.components.YtBookmarkIcon
import com.arcane.ui.components.YtLogoMark
import com.arcane.ui.components.YtMicIcon
import com.arcane.ui.components.YtMoreIcon
import com.arcane.ui.components.YtPlayGlyph
import com.arcane.ui.components.YtSearchIcon
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Home — the ARCANE home rebuilt to the real YouTube feed layout:
 *
 *   [ARCANE ▶ logo]                    [mic] [search]
 *   Home   Trending   This season  …  (text tabs, red underline)
 *   ┌──────────────────────────────────────────┐
 *   │ full-width 16:9 thumbnail   [EP badge]   │
 *   │ ▬▬▬▬▬ watch progress (continue items) ▬▬ │
 *   └──────────────────────────────────────────┘
 *   (o) @Studio                    🔖  ⋯
 *       Title up to two lines, bold
 *       ▷ 4.3M • 2024
 *
 * Header + tabs collapse on scroll down (YouTube hide-on-scroll).
 * The floating glass nav capsule lives in AppRoot — untouched.
 */

private val HOME_TABS = listOf(
    "All", "Trending", "This season", "Top rated", "Upcoming", "Ongoing", "Movies",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onOpenSearch: () -> Unit,
    onOpenVoice: () -> Unit,
    onOpenAnime: (Int, Int) -> Unit,
) {
    val arcane = LocalArcaneColors.current
    val accent = arcane.accent
    var tab by remember { mutableStateOf("All") }
    var feed by remember { mutableStateOf<HomeFeed?>(null) }
    var loading by remember { mutableStateOf(true) }
    var refreshing by remember { mutableStateOf(false) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var listTick by remember { mutableIntStateOf(0) }
    var menuMedia by remember { mutableStateOf<Media?>(null) }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val watchProgress = remember(refreshTick) { Progress.all().sortedByDescending { it.updatedAt } }
    val savedIds = remember(refreshTick, listTick) {
        Lists.all().filter { it.type == "ANIME" }.map { it.mediaId }.toSet()
    }

    suspend fun load() {
        loading = feed == null
        runCatching { fetchHomePage(1) }.getOrNull()?.let { feed = it }
        loading = false
        refreshing = false
    }

    LaunchedEffect(refreshTick) { load() }

    // YouTube hide-on-scroll: top chrome collapses when scrolling down,
    // returns the instant the user scrolls back up.
    var headerVisible by remember { mutableStateOf(true) }
    var lastScrollY by remember { mutableIntStateOf(0) }
    LaunchedEffect(listState) {
        snapshotFlow { listState.firstVisibleItemIndex * 1_000_000 + listState.firstVisibleItemScrollOffset }
            .distinctUntilChanged()
            .collect { y ->
                when {
                    y - lastScrollY > 12 -> { headerVisible = false; lastScrollY = y }
                    lastScrollY - y > 12 -> { headerVisible = true; lastScrollY = y }
                }
            }
    }

    fun saveTo(mediaId: Int, m: Media, local: String, remote: String) {
        Lists.upsert(
            LocalListEntry(
                mediaId = mediaId,
                status = local,
                updatedAt = nowMs(),
                title = m.title.display(),
                cover = m.coverImage.best(),
                type = "ANIME",
            ),
        )
        if (anilistToken != null) {
            scope.launch { runCatching { saveMediaListEntry(mediaId, remote) } }
        }
        listTick++
    }

    fun removeSave(mediaId: Int) {
        Lists.remove(mediaId, "ANIME")
        listTick++
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize()) {
            // ---- collapsible top chrome (flat YouTube header + tab row) ----
            AnimatedVisibility(
                visible = headerVisible,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.background)
                        .windowInsetsPadding(WindowInsets.statusBars),
                ) {
                    // brand row — flat, no pills (same-to-same YouTube header)
                    Row(
                        Modifier.fillMaxWidth().height(50.dp).padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        YtLogoMark(accent)
                        Spacer(Modifier.width(7.dp))
                        Text(
                            "ARCANE",
                            color = MaterialTheme.colorScheme.onBackground,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.4).sp,
                        )
                        Spacer(Modifier.weight(1f))
                        Box(
                            Modifier.size(42.dp).clickable { onOpenVoice() },
                            contentAlignment = Alignment.Center,
                        ) { YtMicIcon(MaterialTheme.colorScheme.onBackground) }
                        Box(
                            Modifier.size(42.dp).clickable { onOpenSearch() },
                            contentAlignment = Alignment.Center,
                        ) { YtSearchIcon(MaterialTheme.colorScheme.onBackground) }
                    }

                    // category tab row — text tabs with the red underline
                    LazyRow(
                        modifier = Modifier.fillMaxWidth().height(44.dp),
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp),
                    ) {
                        items(HOME_TABS.size) { i ->
                            val label = HOME_TABS[i]
                            val selected = label == tab
                            Box(Modifier.fillMaxHeight()) {
                                Column(
                                    Modifier.align(Alignment.Center),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Text(
                                        label,
                                        color = if (selected) MaterialTheme.colorScheme.onBackground else arcane.secondaryText,
                                        fontSize = 14.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    )
                                }
                                if (selected) {
                                    Box(
                                        Modifier
                                            .align(Alignment.BottomStart)
                                            .fillMaxWidth()
                                            .height(3.dp)
                                            .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                                            .background(accent),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            val currentFeed = feed
            if (currentFeed == null) {
                if (loading) {
                    Column(
                        Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Spacer(Modifier.weight(1f))
                        CircularProgressIndicator(color = accent)
                        Spacer(Modifier.weight(1f))
                    }
                } else {
                    Column(
                        Modifier.fillMaxSize().padding(horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Spacer(Modifier.weight(1f))
                        Text(
                            "Couldn't load the feed",
                            color = MaterialTheme.colorScheme.onBackground,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Check your connection and try again",
                            color = arcane.secondaryText,
                            fontSize = 13.sp,
                        )
                        TextButton(onClick = { refreshTick++ }) { Text("Retry", color = accent) }
                        Spacer(Modifier.weight(1f))
                    }
                }
            } else {
                val f = currentFeed
                val cont = if (tab == "All") watchProgress.take(8) else emptyList()
                val contIds = cont.map { it.anilistId }.toSet()
                val mediaList = mediaFeedFor(f, tab).filter { it.id !in contIds }

                    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                        cont.forEach { wp ->
                            item(key = "c${wp.anilistId}:${wp.episode}") {
                                ContinueFeedCard(wp, accent) { onOpenAnime(wp.anilistId, wp.episode) }
                            }
                        }
                        mediaList.forEach { m ->
                            item(key = "m${m.id}") {
                                MediaFeedCard(
                                    m = m,
                                    accent = accent,
                                    saved = m.id in savedIds,
                                    onToggleSave = {
                                        if (m.id in savedIds) removeSave(m.id) else saveTo(m.id, m, "planning", "PLANNING")
                                    },
                                    onMenu = { menuMedia = m },
                                    onOpen = { onOpenAnime(m.id, 1) },
                                )
                            }
                        }
                        item { Spacer(Modifier.height(118.dp)) }   // clearance above the floating nav
                    }
                }
            }

        // pull-to-refresh affordance (top) — tap the brand row to refresh
        androidx.compose.animation.AnimatedVisibility(
            visible = refreshing,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            CircularProgressIndicator(
                color = accent,
                strokeWidth = 3.dp,
                modifier = Modifier.padding(top = 8.dp).size(28.dp),
            )
        }

        // ---- My List action sheet (⋯ on each feed card) ----
        menuMedia?.let { target ->
            ModalBottomSheet(
                onDismissRequest = { menuMedia = null },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = if (arcane.isDark) Color(0xFF282828) else Color.White,
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 28.dp),
                ) {
                    Text(
                        target.title.display(),
                        color = MaterialTheme.colorScheme.onBackground,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(12.dp))
                    SheetRow("Plan to watch", arcane) { saveTo(target.id, target, "planning", "PLANNING"); menuMedia = null }
                    SheetRow("Watching", arcane) { saveTo(target.id, target, "watching", "CURRENT"); menuMedia = null }
                    SheetRow("Completed", arcane) { saveTo(target.id, target, "completed", "COMPLETED"); menuMedia = null }
                    if (target.id in savedIds) {
                        SheetRow("Remove from My List", arcane) { removeSave(target.id); menuMedia = null }
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetRow(label: String, arcane: com.arcane.core.theme.ArcaneColors, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable { onClick() }
            .padding(vertical = 14.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        YtBookmarkIcon(filled = false, color = arcane.secondaryText)
        Spacer(Modifier.width(16.dp))
        Text(label, color = MaterialTheme.colorScheme.onBackground, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}

/* ---------------------------------------------------------------- */
/* Feed cards                                                        */
/* ---------------------------------------------------------------- */

@Composable
private fun MediaFeedCard(
    m: Media,
    accent: Color,
    saved: Boolean,
    onToggleSave: () -> Unit,
    onMenu: () -> Unit,
    onOpen: () -> Unit,
) {
    val badge = m.episodes?.let { "$it EP" } ?: when {
        m.format == "MOVIE" -> "Movie"
        m.status == "RELEASING" -> "Airing"
        else -> ""
    }
    FeedCard(
        title = m.title.display(),
        thumb = m.bannerImage ?: m.coverImage.best(),
        badge = badge,
        progress = null,
        avatarUrl = m.coverImage.best(),
        handle = m.studios?.main()?.firstOrNull()?.let { "@$it" } ?: "@AniList",
        views = compactViews(m.popularity),
        extra = m.seasonYear?.toString() ?: m.startDate?.year?.toString() ?: "",
        saved = saved,
        showActions = true,
        accent = accent,
        onToggleSave = onToggleSave,
        onMenu = onMenu,
        onClick = onOpen,
    )
}

@Composable
private fun ContinueFeedCard(wp: WatchProgress, accent: Color, onOpen: () -> Unit) {
    val remaining = ((wp.durationSec - wp.positionSec) / 60.0).coerceAtLeast(1.0).toInt()
    FeedCard(
        title = wp.title.ifEmpty { "Episode ${wp.episode}" },
        thumb = wp.cover,
        badge = "EP ${wp.episode}",
        progress = if (wp.durationSec > 0) (wp.positionSec / wp.durationSec).toFloat() else null,
        avatarUrl = wp.cover,
        handle = "Continue watching",
        views = "",
        extra = "$remaining min left",
        saved = false,
        showActions = false,
        accent = accent,
        onClick = onOpen,
    )
}

/**
 * The YouTube video card, one-to-one: full-width square-cornered 16:9
 * thumbnail, dark duration badge bottom-right, thin red watch-progress bar,
 * bold two-line title, round channel avatar + grey meta lines, and grey
 * action icons on the right.
 */
@Composable
private fun FeedCard(
    title: String,
    thumb: String,
    badge: String,
    progress: Float?,
    avatarUrl: String,
    handle: String,
    views: String,
    extra: String,
    saved: Boolean,
    showActions: Boolean,
    accent: Color,
    onToggleSave: () -> Unit = {},
    onMenu: () -> Unit = {},
    onClick: () -> Unit = {},
) {
    val arcane = LocalArcaneColors.current
    val onBg = MaterialTheme.colorScheme.onBackground
    Column(Modifier.fillMaxWidth().clickable { onClick() }) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(arcane.chipBg),
        ) {
            AsyncImage(
                model = thumb,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            if (badge.isNotEmpty()) {
                Text(
                    badge,
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .background(Color(0xB3000000), RoundedCornerShape(4.dp))
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                )
            }
            if (progress != null && progress > 0.005f) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(Color(0x4DFFFFFF)),
                ) {
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(progress.coerceIn(0.02f, 1f))
                            .background(accent),
                    )
                }
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(36.dp).clip(CircleShape).background(arcane.chipBg)) {
                if (avatarUrl.isNotEmpty()) {
                    AsyncImage(
                        model = avatarUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Column(Modifier.weight(1f).padding(start = 11.dp, end = 6.dp)) {
                Text(
                    title,
                    color = onBg,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 19.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (handle.isNotEmpty()) {
                    Text(
                        handle,
                        color = arcane.secondaryText,
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                if (views.isNotEmpty() || extra.isNotEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 1.dp)) {
                        if (views.isNotEmpty()) {
                            YtPlayGlyph(arcane.secondaryText, Modifier.size(9.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(views, color = arcane.secondaryText, fontSize = 12.5.sp)
                        }
                        if (extra.isNotEmpty()) {
                            Spacer(Modifier.width(if (views.isEmpty()) 0.dp else 5.dp))
                            Text(
                                if (views.isEmpty()) extra else "• $extra",
                                color = arcane.secondaryText,
                                fontSize = 12.5.sp,
                            )
                        }
                    }
                }
            }
            if (showActions) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(40.dp).clickable { onToggleSave() },
                        contentAlignment = Alignment.Center,
                    ) {
                        YtBookmarkIcon(filled = saved, color = if (saved) onBg else arcane.secondaryText)
                    }
                    Box(
                        Modifier.size(40.dp).clickable { onMenu() },
                        contentAlignment = Alignment.Center,
                    ) {
                        YtMoreIcon(arcane.secondaryText)
                    }
                }
            }
        }
    }
}

/* ---------------------------------------------------------------- */
/* Feed composition                                                  */
/* ---------------------------------------------------------------- */

/** Feed for the selected tab; de-duplicated, adult-filtered upstream. */
private fun mediaFeedFor(f: HomeFeed, tab: String): List<Media> {
    val base: List<Media> = when (tab) {
        "Trending" -> f.trending
        "This season" -> f.popularThisSeason
        "Top rated" -> f.topRated
        "Upcoming" -> f.upcomingNextSeason
        "Ongoing" -> f.ongoing
        "Movies" -> f.allTimePopular.filter { it.format == "MOVIE" }
        else -> interleaveHome(f)
    }
    val seen = mutableSetOf<Int>()
    return base.filter { seen.add(it.id) }
}

/** YouTube-style variety: rotate the shelves into one mixed feed. */
private fun interleaveHome(f: HomeFeed): List<Media> {
    val pools = listOf(
        f.trending.take(14),
        f.popularThisSeason.take(14),
        f.ongoing.take(14),
        f.topRated.take(14),
        f.allTimePopular.take(14),
    )
    val seen = mutableSetOf<Int>()
    val out = mutableListOf<Media>()
    val maxLen = pools.maxOf { it.size }
    for (i in 0 until maxLen) {
        for (pool in pools) {
            val m = pool.getOrNull(i) ?: continue
            if (seen.add(m.id)) out.add(m)
        }
    }
    return out
}

/** 4.3M / 285K / 912 — YouTube view-count compact format. */
private fun compactViews(n: Int?): String {
    val v = n ?: return ""
    fun frac(x: Double): String {
        val rounded = (x * 10).toInt() / 10.0
        val s = rounded.toString()
        return if (s.endsWith(".0")) s.dropLast(2) else s
    }
    return when {
        v >= 1_000_000 -> frac(v / 1_000_000.0) + "M"
        v >= 1_000 -> frac(v / 1_000.0) + "K"
        else -> v.toString()
    }
}
