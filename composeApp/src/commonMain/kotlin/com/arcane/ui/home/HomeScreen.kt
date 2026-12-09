package com.arcane.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arcane.core.theme.Glass
import com.arcane.core.theme.GlassSurface
import com.arcane.core.theme.LocalArcaneColors
import com.arcane.core.theme.YTRed
import com.arcane.data.anilist.fetchHomePage
import com.arcane.data.anilist.HomeFeed
import com.arcane.ui.components.AnimeCard
import com.arcane.ui.components.ChipsRow
import com.arcane.ui.components.ContinueRow
import com.arcane.ui.components.PosterCard
import com.arcane.ui.components.Rail
import com.arcane.core.store.Progress
import com.arcane.core.store.Settings

/**
 * Home — ARCANE's YouTube-style rail layout (website parity) with MeeTube's
 * floating liquid-glass chrome: brand pill + actions pill top bar, glass
 * chip segment track, watched-progress underline on continue cards, and the
 * polished 20 dp-radius card treatment.
 */

private val CHIPS = listOf(
    "All", "Trending", "This season", "Top rated", "Upcoming", "Ongoing", "Movies",
)

@Composable
fun HomeScreen(
    onOpenSearch: () -> Unit,
    onOpenAnime: (Int, Int) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val arcane = LocalArcaneColors.current
    var chip by remember { mutableStateOf("All") }
    var feed by remember { mutableStateOf<HomeFeed?>(null) }
    var loading by remember { mutableStateOf(true) }
    var refreshing by remember { mutableStateOf(false) }
    var refreshTick by remember { mutableIntStateOf(0) }
    val listState = rememberLazyListState()
    val watchProgress = remember(refreshTick) { Progress.all().sortedByDescending { it.updatedAt } }

    suspend fun load() {
        loading = feed == null
        runCatching { fetchHomePage(1) }.getOrNull()?.let { feed = it }
        loading = false
        refreshing = false
    }

    LaunchedEffect(refreshTick) { load() }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize()) {
            Spacer(Modifier.height(10.dp))

            ChipsRow(CHIPS, chip) { chip = it }

            if (loading && feed == null) {
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Spacer(Modifier.weight(1f))
                    CircularProgressIndicator(color = YTRed)
                    Spacer(Modifier.weight(1f))
                }
            } else {
                LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                    val f = feed ?: return@LazyColumn
                    // continue watching (local) — with watched-progress underline
                    if (watchProgress.isNotEmpty() && chip == "All") {
                        item {
                            Rail(header = "Continue watching") {
                                watchProgress.take(10).forEach { wp ->
                                    val mins = ((wp.durationSec - wp.positionSec) / 60).toInt().coerceAtLeast(0)
                                    Box(Modifier.width(260.dp)) {
                                        ContinueRow(
                                            title = wp.title.ifEmpty { "Episode ${wp.episode}" },
                                            cover = wp.cover,
                                            episode = wp.episode,
                                            pct = if (wp.durationSec > 0) (wp.positionSec / wp.durationSec).toFloat() else 0f,
                                            timeLeft = if (mins > 0) "$mins min" else "finishing",
                                            onClick = { onOpenAnime(wp.anilistId, wp.episode) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                    when (chip) {
                        "All" -> {
                            item {
                                Rail(header = "Trending now") {
                                    f.trending.take(14).forEach { m ->
                                        AnimeCard(
                                            id = m.id,
                                            title = m.title.display(),
                                            cover = m.coverImage.best(),
                                            subtitle = listOfNotNull(
                                                m.format?.lowercase()?.replaceFirstChar { it.uppercase() },
                                                m.episodes?.let { "$it ep" },
                                            ).joinToString(" • "),
                                            badge = m.averageScore?.let { "$it%" } ?: "",
                                            onClick = { onOpenAnime(m.id, 1) },
                                        )
                                    }
                                }
                            }
                            item {
                                Rail(header = "Popular this season") {
                                    f.popularThisSeason.take(14).forEach { m ->
                                        AnimeCard(
                                            id = m.id,
                                            title = m.title.display(),
                                            cover = m.coverImage.best(),
                                            subtitle = listOfNotNull(
                                                m.format?.lowercase()?.replaceFirstChar { it.uppercase() },
                                                m.episodes?.let { "$it ep" },
                                            ).joinToString(" • "),
                                            badge = m.averageScore?.let { "$it%" } ?: "",
                                            onClick = { onOpenAnime(m.id, 1) },
                                        )
                                    }
                                }
                            }
                            item {
                                Rail(header = "Ongoing") {
                                    f.ongoing.take(14).forEach { m ->
                                        AnimeCard(
                                            id = m.id, title = m.title.display(),
                                            cover = m.coverImage.best(),
                                            subtitle = m.nextAiringEpisode?.let {
                                                "EP ${it.episode} in ${it.timeUntilAiring / 3600}h"
                                            } ?: (m.episodes?.let { "$it ep" } ?: ""),
                                            onClick = { onOpenAnime(m.id, 1) },
                                        )
                                    }
                                }
                            }
                            item {
                                Rail(header = "Top rated") {
                                    f.topRated.take(14).forEach { m ->
                                        PosterCard(
                                            title = m.title.display(),
                                            cover = m.coverImage.best(),
                                            score = m.averageScore?.toString() ?: "",
                                            onClick = { onOpenAnime(m.id, 1) },
                                        )
                                    }
                                }
                            }
                            item {
                                Rail(header = "All-time popular") {
                                    f.allTimePopular.take(14).forEach { m ->
                                        PosterCard(
                                            title = m.title.display(),
                                            cover = m.coverImage.best(),
                                            score = m.averageScore?.toString() ?: "",
                                            onClick = { onOpenAnime(m.id, 1) },
                                        )
                                    }
                                }
                            }
                            item {
                                Rail(header = "Upcoming next season") {
                                    f.upcomingNextSeason.take(14).forEach { m ->
                                        PosterCard(
                                            title = m.title.display(),
                                            cover = m.coverImage.best(),
                                            subtitle = m.seasonYear?.toString() ?: "",
                                            onClick = { onOpenAnime(m.id, 1) },
                                        )
                                    }
                                }
                            }
                        }
                        "Trending" -> item {
                            FeedGrid(f.trending, onOpenAnime)
                        }
                        "This season" -> item {
                            FeedGrid(f.popularThisSeason, onOpenAnime)
                        }
                        "Top rated" -> item {
                            FeedGrid(f.topRated, onOpenAnime)
                        }
                        "Upcoming" -> item {
                            FeedGrid(f.upcomingNextSeason, onOpenAnime)
                        }
                        "Ongoing" -> item {
                            FeedGrid(f.ongoing, onOpenAnime)
                        }
                        "Movies" -> item {
                            FeedGrid(f.allTimePopular.filter { it.format == "MOVIE" }, onOpenAnime)
                        }
                    }
                    item { Spacer(Modifier.height(110.dp)) }   // clearance above the floating nav
                }
            }
        }

        // ---- MeeTube floating glass top bar (brand pill + actions pill) ----
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(top = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlassSurface(
                modifier = Modifier.height(44.dp),
                corner = 22.dp,
                tint = Glass.BarTint,
            ) {
                Row(
                    Modifier.padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(22.dp).clip(RoundedCornerShape(5.dp)).background(YTRed),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("A", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        "ARCANE",
                        color = MaterialTheme.colorScheme.onBackground,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = 0.6.sp,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
            GlassSurface(
                modifier = Modifier.height(44.dp),
                corner = 22.dp,
                tint = Glass.BarTint,
            ) {
                Row(
                    Modifier.padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "🎙",
                        fontSize = 17.sp,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier
                            .clickable { Settings.update { it }; onOpenSearch() }
                            .padding(8.dp),
                    )
                    Text(
                        "🔍",
                        fontSize = 17.sp,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.clickable { onOpenSearch() }.padding(8.dp),
                    )
                    Box(
                        Modifier.size(30.dp).padding(end = 4.dp)
                            .clip(androidx.compose.foundation.shape.CircleShape)
                            .background(YTRed).clickable { onOpenSettings() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("YOU", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // pull-to-refresh affordance (top) — tap to refresh
        androidx.compose.animation.AnimatedVisibility(
            visible = refreshing,
            enter = androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 64.dp),
        ) {
            CircularProgressIndicator(color = YTRed, strokeWidth = 3.dp, modifier = Modifier.padding(10.dp).size(28.dp))
        }
    }
}

/** Simple 3-column poster grid for chip-filtered feeds. */
@Composable
private fun FeedGrid(
    media: List<com.arcane.data.anilist.Media>,
    onOpen: (Int, Int) -> Unit,
) {
    Column(Modifier.padding(horizontal = 16.dp)) {
        media.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { m ->
                    PosterCard(
                        title = m.title.display(),
                        cover = m.coverImage.best(),
                        score = m.averageScore?.toString() ?: "",
                        width = 104.dp,
                        onClick = { onOpen(m.id, 1) },
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}
