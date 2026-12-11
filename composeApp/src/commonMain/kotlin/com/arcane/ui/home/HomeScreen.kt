package com.arcane.ui.home

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
<<<<<<< HEAD
=======
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
>>>>>>> main
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.arcane.core.i18n.I18n
import com.arcane.core.store.Settings
import com.arcane.core.store.nowMs
import com.arcane.core.theme.Glass
import com.arcane.core.theme.LocalArcaneColors
import com.arcane.data.anilist.AiringScheduleEdge
<<<<<<< HEAD
=======
import com.arcane.ui.shorts.ShortsItem
>>>>>>> main
import com.arcane.data.anilist.HomeFeed
import com.arcane.data.anilist.MEDIA_CARD
import com.arcane.data.anilist.Media
import com.arcane.data.anilist.fetchHomePage
import com.arcane.data.anilist.graphql
import com.arcane.data.anilist.searchAnime
import com.arcane.ui.components.CoverAvatar
import com.arcane.ui.components.WebChip
import com.arcane.ui.components.WebIcon
import com.arcane.ui.components.rememberScrollHide
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/**
 * Home — 1:1 port of the web app/page.tsx home feed.
 *
 * Top to bottom (web parity):
 *   1. genre ChipBar (first LazyColumn item): All/Action/… — active chip
 *      inverted, selecting one swaps the sections for a search grid
 *   2. hero banner — first airing-feed episode, 16:9 black box, gradient,
 *      "CC" glass pill top-right, "EP n" bottom-right, avatar + title + meta
 *   3. Trending (flame icon) — 2-col VideoCard grid, shuffled once per load
 *   4. New episodes — YouTube-style rows from the AniList airing schedule
 *   5. Popular — shuffled all-time popular grid
 *   6. Top 10 — rank badge "#{n}", NOT shuffled
 *   7. Discover more anime — endless paged trending feed + skeletons
 *   8. footer — the legal/credits block
 *   9. pull-to-refresh at scroll top (72dp threshold) refetches + reshuffles
 *
 * The top bar and bottom nav are rendered by AppRoot; this screen reports the
 * hide-on-scroll state through onScrollHide (web TopBar thresholds).
 */

private val HOME_JSON = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

/** One airing-schedule row (web AiringScheduleItem). */
private data class AiringItem(val episode: Int, val airingAt: Long, val media: Media)

/** Web BASE_GENRES — exact chip order. */
private val HOME_GENRES = listOf(
    "All", "Action", "Adventure", "Comedy", "Drama", "Fantasy", "Horror", "Romance",
    "Sci-Fi", "Sports", "Slice of Life", "Supernatural", "Mystery", "Thriller", "Music",
)

@Composable
fun HomeScreen(
    onOpenWatch: (Int, Int) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenVoice: () -> Unit,
    onOpenDetail: (Int) -> Unit,
<<<<<<< HEAD
=======
    onOpenShorts: (items: List<ShortsItem>, startIndex: Int, section: String) -> Unit,
>>>>>>> main
    onScrollHide: (Boolean) -> Unit,   // report top-bar hide state (AppRoot chrome)
) {
    val arcane = LocalArcaneColors.current
    val settings = Settings.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val chipScroll = rememberScrollState()
    val density = LocalDensity.current

    // hide-on-scroll thresholds live in rememberScrollHide (web TopBar/ChipBar)
    val hideState = rememberScrollHide(listState)
    LaunchedEffect(hideState.hidden) { onScrollHide(hideState.hidden) }

    fun tr(key: String): String = I18n.t(settings.language, key)

    var chip by remember { mutableStateOf("All") }
    var home by remember { mutableStateOf<HomeFeed?>(null) }
    var feed by remember { mutableStateOf<List<AiringItem>>(emptyList()) }
    var filtered by remember { mutableStateOf<List<Media>?>(null) }
    var loadingChip by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf<List<Media>>(emptyList()) }
    var morePage by remember { mutableIntStateOf(0) }
    var moreLoading by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var loadFailed by remember { mutableStateOf(false) }
    val pullPx = remember { mutableFloatStateOf(0f) }

    // shuffle once per load (web shuffle() on every refreshHome) — refresh counter key
    val trendingShuffled = remember(home, refreshTick) { home?.trending.orEmpty().shuffled() }
    val popularShuffled = remember(home, refreshTick) { home?.allTimePopular.orEmpty().shuffled() }
<<<<<<< HEAD
    val hero = feed.firstOrNull()
=======
>>>>>>> main

    // fresh fetch every time — native skips the web session snapshot cache
    suspend fun loadAll() {
        val h = runCatching { fetchHomePage(1) }.getOrNull()
        home = h
        // Every section empty = the catalog could not be reached at all
        // (device can't reach AniList directly AND the site relay failed).
        // Surface the honest retry state instead of an endless skeleton.
        loadFailed = h == null || (
            h.trending.isEmpty() && h.popularThisSeason.isEmpty() &&
                h.upcomingNextSeason.isEmpty() && h.allTimePopular.isEmpty() &&
                h.topRated.isEmpty() && h.ongoing.isEmpty()
            )
        val items = runCatching { fetchAiringFeed(Settings.current.adultEcchi) }.getOrDefault(emptyList())
        val seen = mutableSetOf<Int>()
        feed = items.filter { seen.add(it.media.id) }.shuffled().take(12)
        refreshing = false
    }

    LaunchedEffect(refreshTick) { loadAll() }

    fun loadMore() {
        if (moreLoading || chip != "All") return
        moreLoading = true
        val next = morePage + 1
        scope.launch {
            val page = runCatching { discoverPage(next, Settings.current.adultEcchi) }.getOrDefault(emptyList())
            val seen = more.map { it.id }.toMutableSet()
            more = more + page.filter { seen.add(it.id) }
            morePage = next
            moreLoading = false
        }
    }

    // kick the first discover page once the home feed is in
    LaunchedEffect(home) {
        if (home != null && more.isEmpty() && !moreLoading) loadMore()
    }

    // infinite scroll — near the end of the list, load the next page
    LaunchedEffect(listState) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
            .distinctUntilChanged()
            .collect { last ->
                if (last < 0 || moreLoading || chip != "All" || more.isEmpty()) return@collect
                val total = listState.layoutInfo.totalItemsCount
                if (last >= total - 3) loadMore()
            }
    }

    fun selectGenre(id: String) {
        chip = id
        if (id == "All") {
            filtered = null
            return
        }
        loadingChip = true
        scope.launch {
            filtered = runCatching { searchGenre(id, Settings.current.adultEcchi) }.getOrDefault(emptyList())
            loadingChip = false
        }
    }

    // pull-to-refresh geometry (web PullToRefresh: threshold 72, max 110)
    val maxPullPx = with(density) { 110.dp.toPx() }
    val thresholdPx = with(density) { 72.dp.toPx() }
    val minShowPx = with(density) { 6.dp.toPx() }

    // the top bar pads the status-bar strip, so the list clears the FULL bar
    val statusTopDp = with(density) { WindowInsets.statusBars.getTop(density).toDp() }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // web home grid: grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 — phone width
        // is ALWAYS a single full-width column (the 2-col layout is the app's own
        // invention and visibly differs from the site)
        val gridCols = when {
            maxWidth >= 1024.dp -> 3
            maxWidth >= 640.dp -> 2
            else -> 1
        }
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val pointerId = down.id
                            var pulling = false
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == pointerId }
                                if (change == null || !change.pressed) break
                                val dy = change.positionChange().y
                                val atTop = listState.firstVisibleItemIndex == 0 &&
                                    listState.firstVisibleItemScrollOffset <= 2
                                if (!refreshing && dy > 0f && atTop) {
                                    pulling = true
                                    pullPx.floatValue = (pullPx.floatValue + dy).coerceIn(0f, maxPullPx)
                                } else if (pulling && dy < 0f) {
                                    pulling = false
                                    pullPx.floatValue = 0f
                                }
                                if (event.changes.none { it.pressed }) break
                            }
                            // release: past the threshold → refetch everything fresh
                            if (!refreshing && pullPx.floatValue >= thresholdPx) {
                                pullPx.floatValue = 0f
                                refreshing = true
                                refreshTick++
                            } else {
                                pullPx.floatValue = 0f
                            }
                        }
                    }
                },
            contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 58.dp + statusTopDp, bottom = 96.dp),
        ) {
            // ---- 1. genre chip bar (first item) ----
            item(key = "chips") {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(chipScroll)
                        .padding(start = 4.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    HOME_GENRES.forEach { g ->
                        WebChip(
                            label = if (g == "All") tr("home_all") else g,
                            active = g == chip,
                        ) { selectGenre(g) }
                    }
                }
            }

            // ---- 1b. OTA update notice — REMOVED from the feed per product
            //      decision: update availability now lives in Settings → You
            //      ("ARCANE x.y.z available" row + Check for Updates).

            if (chip != "All") {
                // ---- genre search grid replaces all sections ----
                if (loadingChip) {
                    item(key = "genre_skel") { GridSkeleton(cols = gridCols) }
                } else {
                    val list = filtered.orEmpty()
                    if (list.isEmpty()) {
                        item(key = "genre_empty") {
                            Text(
                                tr("home_no_items"),
                                color = arcane.text2,
                                fontSize = 14.sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp),
                            )
                        }
                    } else {
                        list.chunked(gridCols).forEachIndexed { i, row ->
                            item(key = "g$i") {
                                GridRow(row, cols = gridCols, onWatch = { id -> onOpenWatch(id, 1) }, onDetail = onOpenDetail)
                            }
                        }
                    }
                }
            } else {
                val h = home
                if (h == null) {
                    // ---- initial skeleton: hero box + 8 card skeletons ----
                    item(key = "skel") {
                        Column {
                            SkeletonBox(
                                Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(16.dp)),
                            )
                            Spacer(Modifier.height(28.dp))
                            GridSkeleton(cols = gridCols)
                        }
                    }
                } else if (loadFailed) {
                    // ---- catalog unreachable after every lane: retry, never a
                    // dead-end skeleton (same honest state the schedule uses) ----
                    item(key = "home_error") {
                        Column(
                            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 48.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            WebIcon("globe", size = 34.dp, color = arcane.text2)
                            Text(
                                "Couldn't reach the catalog. Check your connection and try again.",
                                color = arcane.text2,
                                fontSize = 14.sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(top = 14.dp),
                            )
                            Box(
                                Modifier
                                    .padding(top = 18.dp)
                                    .clip(RoundedCornerShape(100.dp))
                                    .background(arcane.surface)
                                    .clickable { refreshing = true; refreshTick++ }
                                    .padding(horizontal = 22.dp, vertical = 9.dp),
                            ) {
                                Text(
                                    "Retry",
                                    color = arcane.text,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }
                } else {
<<<<<<< HEAD
                    // ---- 2. hero banner (first airing-feed item) ----
                    item(key = "hero") {
                        hero?.let {
                            HeroBanner(
                                it,
                                onWatch = { id, ep -> onOpenWatch(id, ep) },
                                onDetail = onOpenDetail,
                            )
                        }
                    }

                    // ---- 3. Trending (flame) ----
                    item(key = "hdr_trending") { SectionHeader(tr("home_trending"), flame = true) }
                    trendingShuffled.take(16).chunked(gridCols).forEachIndexed { i, row ->
                        item(key = "t$i") {
                            GridRow(row, cols = gridCols, onWatch = { id -> onOpenWatch(id, 1) }, onDetail = onOpenDetail)
                        }
                    }

                    // ---- 4. New episodes (airing schedule rows) ----
                    if (feed.isNotEmpty()) {
                        item(key = "gap_feed") { Spacer(Modifier.height(24.dp)) }
                        item(key = "hdr_feed") { SectionHeader(tr("home_new_episodes")) }
                        feed.forEachIndexed { i, ep ->
                            item(key = "f${ep.media.id}:${ep.episode}") {
                                Column {
                                    FeedRow(
                                        ep,
                                        hideSpoilers = settings.hideSpoilers,
                                        onWatch = { id, ep -> onOpenWatch(id, ep) },
                                    )
                                    if (i < feed.lastIndex) {
                                        Box(Modifier.fillMaxWidth().height(0.5.dp).background(arcane.line))
                                    }
                                }
=======
                    // ---- YouTube home pattern: WIDE blocks interleaved with
                    //      SHORTS shelves — some wide content, then a shorts
                    //      shelf (Trending), wide again, shorts (Top 10),
                    //      wide again, shorts (New episodes), then the endless
                    //      wide discover feed. 2-column portrait-card grid per
                    //      the reference recording (titles UNDER the cards).

                    // ---- 1. Popular — first wide block ----
                    if (popularShuffled.isNotEmpty()) {
                        popularShuffled.take(4).chunked(gridCols).forEachIndexed { i, row ->
                            item(key = "p1-$i") {
                                GridRow(row, cols = gridCols, onWatch = { id -> onOpenWatch(id, 1) }, onDetail = onOpenDetail)
>>>>>>> main
                            }
                        }
                    }

<<<<<<< HEAD
                    // ---- 5. Popular ----
                    item(key = "gap_popular") { Spacer(Modifier.height(24.dp)) }
                    item(key = "hdr_popular") { SectionHeader(tr("home_popular")) }
                    popularShuffled.take(16).chunked(gridCols).forEachIndexed { i, row ->
                        item(key = "p$i") {
                            GridRow(row, cols = gridCols, onWatch = { id -> onOpenWatch(id, 1) }, onDetail = onOpenDetail)
                        }
                    }

                    // ---- 6. Top 10 (rank badges, NOT shuffled) ----
                    item(key = "gap_top") { Spacer(Modifier.height(24.dp)) }
                    item(key = "hdr_top") { SectionHeader(tr("home_top10")) }
                    h.topRated.take(10).chunked(gridCols).forEachIndexed { i, row ->
                        item(key = "top$i") {
                            GridRow(
                                row,
                                cols = gridCols,
                                firstRank = i * gridCols,
                                onWatch = { id -> onOpenWatch(id, 1) },
                                onDetail = onOpenDetail,
=======
                    // ---- 2. TRENDING — shorts shelf ----
                    if (trendingShuffled.isNotEmpty()) {
                        item(key = "hdr_trending") { ShortsSectionHeader(tr("home_trending")) }
                        item(key = "rail_trending") {
                            ShortsGrid(
                                items = trendingShuffled.take(6).map { m ->
                                    ShortsItem(
                                        mediaId = m.id,
                                        episode = 1,
                                        title = m.title.display(),
                                        cover = m.coverImage.best(),
                                        backdrop = m.bannerImage ?: m.coverImage.best(),
                                        studio = m.studios?.main()?.firstOrNull() ?: "Unknown Studio",
                                        views = "${compactNumber(m.popularity)} views",
                                        badge = if (m.status == "RELEASING") "TRENDING" else null,
                                        isMovie = m.format == "MOVIE",
                                    )
                                },
                                section = tr("home_trending"),
                                onOpenShorts = onOpenShorts,
                            )
                        }
                    }

                    // ---- 3. Popular — second wide block ----
                    item(key = "gap_pop2") { Spacer(Modifier.height(16.dp)) }
                    if (popularShuffled.size > 4) {
                        popularShuffled.drop(4).take(4).chunked(gridCols).forEachIndexed { i, row ->
                            item(key = "p2-$i") {
                                GridRow(row, cols = gridCols, onWatch = { id -> onOpenWatch(id, 1) }, onDetail = onOpenDetail)
                            }
                        }
                    }

                    // ---- 4. TOP 10 — shorts shelf with rank badges ----
                    if (h.topRated.isNotEmpty()) {
                        item(key = "gap_top") { Spacer(Modifier.height(16.dp)) }
                        item(key = "hdr_top") { ShortsSectionHeader(tr("home_top10")) }
                        item(key = "rail_top") {
                            ShortsGrid(
                                items = h.topRated.take(6).mapIndexed { idx, m ->
                                    ShortsItem(
                                        mediaId = m.id,
                                        episode = 1,
                                        title = m.title.display(),
                                        cover = m.coverImage.best(),
                                        backdrop = m.bannerImage ?: m.coverImage.best(),
                                        studio = m.studios?.main()?.firstOrNull() ?: "Unknown Studio",
                                        views = "${compactNumber(m.popularity)} views",
                                        badge = "#${idx + 1}",
                                        isMovie = m.format == "MOVIE",
                                    )
                                },
                                section = tr("home_top10"),
                                onOpenShorts = onOpenShorts,
>>>>>>> main
                            )
                        }
                    }

<<<<<<< HEAD
=======
                    // ---- 5. Popular — third wide block ----
                    item(key = "gap_pop3") { Spacer(Modifier.height(16.dp)) }
                    if (popularShuffled.size > 8) {
                        popularShuffled.drop(8).take(4).chunked(gridCols).forEachIndexed { i, row ->
                            item(key = "p3-$i") {
                                GridRow(row, cols = gridCols, onWatch = { id -> onOpenWatch(id, 1) }, onDetail = onOpenDetail)
                            }
                        }
                    }

                    // ---- 6. NEW EPISODES — shorts shelf with EP badges ----
                    if (feed.isNotEmpty()) {
                        item(key = "gap_feed") { Spacer(Modifier.height(16.dp)) }
                        item(key = "hdr_feed") { ShortsSectionHeader(tr("home_new_episodes")) }
                        item(key = "rail_feed") {
                            ShortsGrid(
                                items = feed.take(6).map { ep ->
                                    ShortsItem(
                                        mediaId = ep.media.id,
                                        episode = ep.episode,
                                        title = ep.media.title.display(),
                                        cover = ep.media.coverImage.best(),
                                        backdrop = ep.media.bannerImage ?: ep.media.coverImage.best(),
                                        studio = ep.media.studios?.main()?.firstOrNull() ?: "Unknown Studio",
                                        views = "${compactNumber(ep.media.popularity)} views",
                                        badge = "EP ${ep.episode}",
                                        isMovie = ep.media.format == "MOVIE",
                                    )
                                },
                                section = tr("home_new_episodes"),
                                onOpenShorts = onOpenShorts,
                            )
                        }
                    }

                    // ---- 7. Popular — remainder, wide ----
                    item(key = "gap_pop4") { Spacer(Modifier.height(16.dp)) }
                    if (popularShuffled.size > 12) {
                        item(key = "hdr_popular") { SectionHeader(tr("home_popular")) }
                        popularShuffled.drop(12).chunked(gridCols).forEachIndexed { i, row ->
                            item(key = "p4-$i") {
                                GridRow(row, cols = gridCols, onWatch = { id -> onOpenWatch(id, 1) }, onDetail = onOpenDetail)
                            }
                        }
                    }

>>>>>>> main
                    // ---- 7. Discover more anime (endless paged feed) ----
                    item(key = "gap_discover") { Spacer(Modifier.height(24.dp)) }
                    item(key = "hdr_discover") { SectionHeader(tr("home_discover")) }
                    if (more.isEmpty()) {
                        item(key = "disc_skel") { GridSkeleton(rows = 3, cols = gridCols) }
                    } else {
                        more.chunked(gridCols).forEachIndexed { i, row ->
                            item(key = "d$i") {
                                GridRow(row, cols = gridCols, onWatch = { id -> onOpenWatch(id, 1) }, onDetail = onOpenDetail)
                            }
                        }
                    }
                    item(key = "sentinel") {
                        Box(
                            Modifier.fillMaxWidth().padding(vertical = 32.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (moreLoading) {
                                CircularProgressIndicator(
                                    color = arcane.text2,
                                    strokeWidth = 2.5.dp,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                    }

                    // ---- 8. Footer ----
                    item(key = "footer") { Footer() }
                }
            }
        }

        // ---- 9. pull-to-refresh indicator, pinned at the top ----
        if (refreshing || pullPx.floatValue > minShowPx) {
            val spin = rememberInfiniteTransition(label = "ptr")
            val rot by spin.animateFloat(
                0f, 360f,
                infiniteRepeatable(tween(850, easing = LinearEasing)),
                label = "rot",
            )
            Box(Modifier.align(Alignment.TopCenter).padding(top = 10.dp)) {
                val rotation = if (refreshing) rot else (pullPx.floatValue / maxPullPx) * 240f
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(arcane.surface2)
                        .graphicsLayer { rotationZ = rotation },
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(Modifier.size(18.dp)) {
                        drawArc(
                            color = arcane.text2,
                            startAngle = -90f,
                            sweepAngle = 290f,
                            useCenter = false,
                            style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round),
                        )
                    }
                }
            }
        }
    }
}

/* ---------------------------------------------------------------- */
/* Sections & rows                                                   */
/* ---------------------------------------------------------------- */

/** Section title row — 17px bold, optional flame icon (web SectionHeader). */
@Composable
private fun SectionHeader(title: String, flame: Boolean = false) {
    val arcane = LocalArcaneColors.current
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (flame) {
            WebIcon("flame", size = 22.dp, color = arcane.text)
            Spacer(Modifier.width(8.dp))
        }
        Text(title, color = arcane.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
    }
}

<<<<<<< HEAD
/** One grid row of VideoCards — 1-col phone (web), 2-col sm, 3-col lg. */
@Composable
private fun GridRow(
    row: List<Media>,
    cols: Int,
    firstRank: Int? = null,
    onWatch: (Int) -> Unit,
    onDetail: (Int) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        row.forEachIndexed { i, m ->
            VideoCard(m, firstRank?.plus(i), Modifier.weight(1f), onWatch, onDetail)
        }
        repeat((cols - row.size).coerceAtLeast(0)) {
            Spacer(Modifier.weight(1f))
        }
    }
    Spacer(Modifier.height(28.dp))
}

/* ---------------------------------------------------------------- */
/* Hero banner                                                       */
/* ---------------------------------------------------------------- */

@Composable
private fun HeroBanner(item: AiringItem, onWatch: (Int, Int) -> Unit, onDetail: (Int) -> Unit) {
    val arcane = LocalArcaneColors.current
    val m = item.media
    val mins = ((nowMs() / 1000 - item.airingAt) / 60).toInt()
    val hours = mins / 60
    val ago = when {
        mins < 1 -> "just now"
        mins < 60 -> "$mins mins ago"
        mins < 1440 -> if (hours == 1) "1 hour ago" else "$hours hours ago"
        else -> "${mins / 1440} days ago"
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp).padding(bottom = 20.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(16.dp))
                .background(Color.Black)
                .clickable { onWatch(m.id, item.episode) },
        ) {
            AsyncImage(
                m.bannerImage ?: m.coverImage.best(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            // bg-gradient-to-t from-black/70 via-black/10 to-black/30
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(listOf(Color(0x4D000000), Color(0x1A000000), Color(0xB3000000))),
                ),
            )
            LensPill(Modifier.align(Alignment.TopEnd).padding(12.dp), hPad = 8.dp, vPad = 4.dp) {
                WebIcon("subtitles", size = 16.dp, color = Color.White, strokeWidth = 2.dp)
                Text("CC", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
            LensPill(Modifier.align(Alignment.BottomEnd).padding(12.dp), hPad = 8.dp, vPad = 4.dp) {
                Text("EP ${item.episode}", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Row(
            Modifier.padding(top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CoverAvatar(m.coverImage.best(), 38.dp) { onDetail(m.id) }
            Column(Modifier.weight(1f)) {
                Text(
                    "${m.title.display()}: Episode ${item.episode}",
                    color = arcane.text,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = 22.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${m.studios?.main()?.firstOrNull() ?: "Unknown studio"} • ${compactNumber(m.popularity)} views • $ago",
                    color = arcane.text2,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}

/* ---------------------------------------------------------------- */
/* New episodes rows                                                 */
/* ---------------------------------------------------------------- */

@Composable
private fun FeedRow(item: AiringItem, hideSpoilers: Boolean, onWatch: (Int, Int) -> Unit) {
    val arcane = LocalArcaneColors.current
    val m = item.media
    val mins = (((nowMs() / 1000 - item.airingAt) / 60).toInt()).coerceAtLeast(1)
    val ago = when {
        mins < 60 -> "$mins mins ago"
        mins < 1440 -> "${mins / 60} hours ago"
        else -> "${mins / 1440} days ago"
    }
    val label = formatLabel(m.format)
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onWatch(m.id, item.episode) }
            .padding(horizontal = 4.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier
                .width(150.dp)
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(12.dp))
                .background(arcane.surface2),
        ) {
            AsyncImage(
                m.coverImage.best(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Text(
                "EP ${item.episode}",
                color = Color.White,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(4.dp)
                    .background(Color(0xCC000000))
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            )
            if (hideSpoilers) {
                Box(
                    Modifier.fillMaxSize().background(Color(0xCC000000)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "Episode ${item.episode}",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                "${m.title.display()}: Episode ${item.episode}",
                color = arcane.text,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 20.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                m.studios?.main()?.firstOrNull() ?: "Unknown studio",
                color = arcane.text2,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp),
            )
            Text(
                if (label.isEmpty()) ago else "$ago • $label",
                color = arcane.text2,
                fontSize = 13.sp,
            )
        }
    }
}

/* ---------------------------------------------------------------- */
/* VideoCard (YouTube-style grid card)                               */
/* ---------------------------------------------------------------- */

=======
/** YouTube Shorts shelf header — title left, ⋯ overflow right. */
@Composable
private fun ShortsSectionHeader(title: String) {
    val arcane = LocalArcaneColors.current
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, color = arcane.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        WebIcon("more-vertical", size = 18.dp, color = arcane.text2)
    }
}

/**
 * YouTube Shorts shelf — 2-COLUMN GRID of 9:16 portrait cards (2 visible
 * columns per row, titles UNDER the cards like the reference recording),
 * badge chip (rank / EP / TRENDING) on the card's top-left corner. Tap
 * opens the full-screen vertical pager at that index.
 */
@Composable
private fun ShortsGrid(
    items: List<ShortsItem>,
    section: String,
    onOpenShorts: (List<ShortsItem>, Int, String) -> Unit,
) {
    val arcane = LocalArcaneColors.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        items.chunked(2).forEachIndexed { rowIdx, row ->
            Row(
                Modifier.fillMaxWidth().padding(bottom = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                row.forEachIndexed { colIdx, item ->
                    val idx = rowIdx * 2 + colIdx
                    Column(
                        Modifier.weight(1f)
                            .clickable { onOpenShorts(items, idx, section) },
                    ) {
                        Box(
                            Modifier.fillMaxWidth().aspectRatio(9f / 16f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(arcane.surface2),
                        ) {
                            AsyncImage(
                                item.cover,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                            if (item.badge != null) {
                                Text(
                                    item.badge,
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.align(Alignment.TopStart).padding(6.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(
                                            if (item.badge.startsWith("#")) Color(0xE6E50915)
                                            else Color(0x8C000000),
                                        )
                                        .padding(horizontal = 6.dp, vertical = 3.dp),
                                )
                            }
                        }
                        Text(
                            item.title,
                            color = arcane.text,
                            fontSize = 13.sp,
                            lineHeight = 17.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 6.dp, start = 2.dp),
                        )
                    }
                }
                if (row.size < 2) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** YouTube-style wide card: 16:9 thumb, avatar, 2-line title, meta, 3-dot. */
>>>>>>> main
@Composable
private fun VideoCard(
    m: Media,
    rank: Int?,
    modifier: Modifier = Modifier,
    onWatch: (Int) -> Unit,
    onDetail: (Int) -> Unit,
) {
    val arcane = LocalArcaneColors.current
    Column(modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(12.dp))
                .background(arcane.surface2)
                .clickable { onWatch(m.id) },
        ) {
            AsyncImage(
                m.bannerImage ?: m.coverImage.best(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            if (m.status == "RELEASING") {
                LensPill(Modifier.align(Alignment.TopStart).padding(8.dp), hPad = 6.dp, vPad = 2.dp) {
                    Text("AIRING", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            if (rank != null && rank < 10) {
                // corner rank badge — black-on-inverse (web bg-txt text-bg)
                Text(
                    "#${rank + 1}",
                    color = arcane.bg,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .clip(RoundedCornerShape(bottomEnd = 8.dp))
                        .background(arcane.text)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            LensPill(Modifier.align(Alignment.BottomEnd).padding(4.dp), hPad = 4.dp, vPad = 2.dp) {
                Text(badgeText(m), color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Row(
            Modifier.padding(top = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CoverAvatar(m.coverImage.best(), 36.dp) { onDetail(m.id) }
            Column(Modifier.weight(1f)) {
                Text(
                    m.title.display(),
                    color = arcane.text,
                    fontSize = 14.sp,
<<<<<<< HEAD
                    fontWeight = FontWeight.Medium,
=======
                    fontWeight = FontWeight.SemiBold,
>>>>>>> main
                    lineHeight = 19.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable { onWatch(m.id) },
                )
                Text(
<<<<<<< HEAD
                    m.studios?.main()?.firstOrNull() ?: "Unknown Studio",
=======
                    "${m.studios?.main()?.firstOrNull() ?: "Unknown Studio"} • ${viewLine(m)}",
>>>>>>> main
                    color = arcane.text2,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
<<<<<<< HEAD
                Text(viewLine(m), color = arcane.text2, fontSize = 13.sp)
=======
            }
            Box(
                Modifier.size(22.dp).clickable { onDetail(m.id) },
                contentAlignment = Alignment.Center,
            ) {
                WebIcon("more-vertical", size = 18.dp, color = arcane.text2)
>>>>>>> main
            }
        }
    }
}

<<<<<<< HEAD
=======
/** One grid row of VideoCards — 1-col phone (web), 2-col sm, 3-col lg. */
@Composable
private fun GridRow(
    row: List<Media>,
    cols: Int,
    firstRank: Int? = null,
    onWatch: (Int) -> Unit,
    onDetail: (Int) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        row.forEachIndexed { i, m ->
            VideoCard(m, firstRank?.plus(i), Modifier.weight(1f), onWatch, onDetail)
        }
        repeat((cols - row.size).coerceAtLeast(0)) {
            Spacer(Modifier.weight(1f))
        }
    }
    Spacer(Modifier.height(28.dp))
}

>>>>>>> main
/* ---------------------------------------------------------------- */
/* Footer                                                            */
/* ---------------------------------------------------------------- */

@Composable
private fun Footer() {
    val arcane = LocalArcaneColors.current
    Column(Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 16.dp)) {
        Box(Modifier.fillMaxWidth().height(0.5.dp).background(arcane.line))
        Column(Modifier.padding(start = 4.dp, end = 4.dp, top = 24.dp, bottom = 24.dp)) {
            Text("ARCANE", color = arcane.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(
                "ARCANE does not host, upload, or store any video content. Streams come from the providers you " +
                    "configure. Anime titles, artwork, and metadata are fetched from the public AniList and " +
                    "MyAnimeList catalogs and belong to their respective owners.",
                color = arcane.text2,
                fontSize = 12.sp,
                lineHeight = 18.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
            Text(
                "Catalog metadata: AniList API • MyAnimeList — your lists, history and settings stay on this device.",
                color = arcane.text2,
                fontSize = 12.sp,
                lineHeight = 18.sp,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

/* ---------------------------------------------------------------- */
/* Small shared widgets                                              */
/* ---------------------------------------------------------------- */

/** glass-lens pill — translucent black + hairline rim, rounded-full. */
@Composable
private fun LensPill(
    modifier: Modifier = Modifier,
    hPad: Dp = 8.dp,
    vPad: Dp = 4.dp,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier
            .clip(RoundedCornerShape(100.dp))
            .background(Color(0x73000000))
            .border(0.5.dp, Glass.Stroke, RoundedCornerShape(100.dp))
            .padding(horizontal = hPad, vertical = vPad),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        content = content,
    )
}

@Composable
private fun SkeletonBox(modifier: Modifier = Modifier) {
    val arcane = LocalArcaneColors.current
    val transition = rememberInfiniteTransition(label = "shimmer")
    val pulse by transition.animateFloat(
        0.35f, 1f,
        infiniteRepeatable(tween(700, easing = LinearEasing), RepeatMode.Reverse),
        label = "pulse",
    )
    Box(modifier.background(arcane.surface)) {
        Box(Modifier.fillMaxSize().alpha(pulse).background(arcane.surface2))
    }
}

/** Grid skeleton — n rows of YouTube-style card skeletons (web GridSkeleton). */
@Composable
private fun GridSkeleton(rows: Int = 4, cols: Int = 1) {
    Column(verticalArrangement = Arrangement.spacedBy(28.dp)) {
        repeat(rows) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                repeat(cols) { SkeletonCard(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun SkeletonCard(modifier: Modifier = Modifier) {
    Column(modifier) {
        SkeletonBox(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)))
        Row(
            Modifier.padding(top = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SkeletonBox(Modifier.size(36.dp).clip(CircleShape))
            Column(Modifier.weight(1f)) {
                SkeletonBox(Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(4.dp)))
                SkeletonBox(
                    Modifier.padding(top = 6.dp).fillMaxWidth(0.66f).height(12.dp).clip(RoundedCornerShape(4.dp)),
                )
            }
        }
    }
}

/* ---------------------------------------------------------------- */
/* Formatting helpers                                                */
/* ---------------------------------------------------------------- */

/** Bottom-right thumbnail badge: "{n} EP" | "Movie" | "Airing". */
private fun badgeText(m: Media): String =
    m.episodes?.let { "$it EP" } ?: if (m.format == "MOVIE") "Movie" else "Airing"

/** "{compact(popularity)} views" + " • {seasonYear}". */
private fun viewLine(m: Media): String {
    val views = "${compactNumber(m.popularity)} views"
    return m.seasonYear?.let { "$views • $it" } ?: views
}

<<<<<<< HEAD
/** Web formatLabel: TV Series / TV Short / Movie / Special / OVA / ONA / Music. */
private fun formatLabel(f: String?): String = when (f) {
    "TV" -> "TV Series"
    "TV_SHORT" -> "TV Short"
    "MOVIE" -> "Movie"
    "SPECIAL" -> "Special"
    "OVA" -> "OVA"
    "ONA" -> "ONA"
    "MUSIC" -> "Music"
    else -> ""
}

=======
>>>>>>> main
/** compactNumber — ≥1e9 B, ≥1e6 M, ≥1e3 K, trailing ".0" stripped. */
private fun compactNumber(n: Int?): String {
    val v = n ?: return "0"
    fun frac(x: Double): String {
        val s = (kotlin.math.round(x * 10) / 10.0).toString()
        return if (s.endsWith(".0")) s.dropLast(2) else s
    }
    return when {
        v >= 1_000_000_000 -> frac(v / 1_000_000_000.0) + "B"
        v >= 1_000_000 -> frac(v / 1_000_000.0) + "M"
        v >= 1_000 -> frac(v / 1_000.0) + "K"
        else -> v.toString()
    }
}

/* ---------------------------------------------------------------- */
/* Data (graphql — query style copied from web lib/anilist.ts)        */
/* ---------------------------------------------------------------- */

/** Episodes aired within ±72h, newest first (web getEpisodeFeed style). */
private suspend fun fetchAiringFeed(adult: Boolean): List<AiringItem> {
    val now = nowMs() / 1000
    val from = now - 72 * 3600
    val to = now + 72 * 3600
    val q = """
      query (${"$"}from: Int, ${"$"}to: Int) {
        Page(perPage: 50) {
          airingSchedules(airingAt_greater: ${"$"}from, airingAt_lesser: ${"$"}to, sort: TIME_DESC) {
            episode airingAt timeUntilAiring
            media { $MEDIA_CARD }
          }
        }
      }
    """
    val data = graphql(q, JsonObject(mapOf("from" to JsonPrimitive(from), "to" to JsonPrimitive(to)))) ?: return emptyList()
    val page = data["Page"]?.jsonObject ?: return emptyList()
    val edges = page["airingSchedules"]?.jsonArray?.mapNotNull { e ->
        runCatching { HOME_JSON.decodeFromJsonElement(AiringScheduleEdge.serializer(), e.jsonObject) }.getOrNull()
    } ?: emptyList()
    return edges
        .filter { edge ->
            val m = edge.media
            m != null && m.format != "MUSIC" && (adult || m.isAdult != true)
        }
        .mapNotNull { edge -> edge.media?.let { AiringItem(edge.episode, edge.airingAt, it) } }
}

/** One paged trending feed for the endless discover grid (web getFeedPage). */
private suspend fun discoverPage(page: Int, adult: Boolean): List<Media> {
    val q = """
      query (${"$"}page: Int, ${"$"}adult: Boolean) {
        Page(page: ${"$"}page, perPage: 24) {
          media(type: ANIME, sort: TRENDING_DESC, isAdult: ${"$"}adult) { $MEDIA_CARD }
        }
      }
    """
    fun parse(data: JsonObject?): List<Media> {
        val p = data?.get("Page")?.jsonObject ?: return emptyList()
        return p["media"]?.jsonArray
            ?.mapNotNull { e -> runCatching { HOME_JSON.decodeFromJsonElement(Media.serializer(), e.jsonObject) }.getOrNull() }
            ?.filter { it.format != "MUSIC" }
            ?: emptyList()
    }
    val normal = parse(graphql(q, JsonObject(mapOf("page" to JsonPrimitive(page), "adult" to JsonPrimitive(false)))))
    if (!adult) return normal
    // adult ON → normal + adult content merged together (never adult-only)
    val seen = normal.map { it.id }.toMutableSet()
    return normal + parse(
        graphql(q, JsonObject(mapOf("page" to JsonPrimitive(page), "adult" to JsonPrimitive(true)))),
    ).filter { seen.add(it.id) }
}

/** Genre filter grid data (web searchMedia genre filter + adult merge). */
private suspend fun searchGenre(genre: String, adult: Boolean): List<Media> {
    val normal = runCatching { searchAnime(query = "", genre = genre, sort = "POPULARITY_DESC").first }
        .getOrDefault(emptyList())
    if (!adult) return normal
    val q = """
      query (${"$"}genre: String, ${"$"}sort: [MediaSort]) {
        Page(page: 1, perPage: 30) {
          media(type: ANIME, genre: ${"$"}genre, sort: ${"$"}sort, isAdult: true) { $MEDIA_CARD }
        }
      }
    """
    val adultList = runCatching {
        val data = graphql(
            q,
            JsonObject(mapOf(
                "genre" to JsonPrimitive(genre),
                "sort" to JsonArray(listOf(JsonPrimitive("POPULARITY_DESC"))),
            )),
        )
        val p = data?.get("Page")?.jsonObject
        p?.get("media")?.jsonArray
            ?.mapNotNull { e -> runCatching { HOME_JSON.decodeFromJsonElement(Media.serializer(), e.jsonObject) }.getOrNull() }
            ?: emptyList()
    }.getOrDefault(emptyList())
    val seen = normal.map { it.id }.toMutableSet()
    return normal + adultList.filter { seen.add(it.id) }
}
