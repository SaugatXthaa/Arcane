package com.arcane.ui.shorts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.arcane.core.store.Lists
import com.arcane.core.store.nowMs
import com.arcane.core.theme.Glass
import com.arcane.core.theme.LocalArcaneColors
import com.arcane.core.store.LocalListEntry
import com.arcane.ui.components.LocalToast
import com.arcane.ui.components.WebIcon

/**
 * Shorts — MeeTube/YouTube-style full-screen vertical feed for the home
 * rails (Top 10 / Trending / Aired Today). Snap vertical pager, ambient
 * blurred backdrop, right rail of circular glass actions (list / detail /
 * share / watch), bottom-left title + meta + white "Watch now" pill, top
 * back pill + section title, hairline progress. One shared CMP codebase —
 * identical on Android and iOS.
 */

/** One page in the shorts feed (built from home data; nothing serializable). */
data class ShortsItem(
    val mediaId: Int,
    val episode: Int,
    val title: String,
    val cover: String,
    val backdrop: String,
    val studio: String,
    val views: String,
    val badge: String? = null,       // "#1" rank / "EP 4" / "AIRING"
    val isMovie: Boolean = false,
    // AniStation-card parity (reference IMG_6484): the format ("TV"/"ONA")
    // and the release-year ("2026") pills drawn INSIDE the card, under the
    // in-card title. seasonYear comes straight from AniList (correct year).
    val year: Int? = null,
    val format: String? = null,
)

@Composable
fun ShortsScreen(
    items: List<ShortsItem>,
    startIndex: Int,
    section: String,
    onBack: () -> Unit,
    onWatch: (mediaId: Int, episode: Int) -> Unit,
    onDetail: (mediaId: Int) -> Unit,
) {
    val pagerState = rememberPagerState(initialPage = startIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))) {
        items.size
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        VerticalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            key = { page -> page },
        ) { page ->
            val item = items.getOrNull(page)
            if (item != null) ShortsPage(item, onWatch = onWatch, onDetail = onDetail)
        }

        // ---- top chrome: back pill + section title ----
        // statusBarsPadding keeps the pill BELOW the clock — previously the
        // Trending/Top 10/New episodes header drew up inside the status bar
        Row(
            Modifier.fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color(0x99000000), Color.Transparent)))
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.clip(RoundedCornerShape(100.dp))
                    .background(Color(0x66121212))
                    .border(0.5.dp, Glass.Stroke, RoundedCornerShape(100.dp))
                    .clickable { onBack() }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WebIcon("arrow-left", size = 18.dp, color = Color.White)
                Spacer(Modifier.width(8.dp))
                Text(section, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
        }

        // ---- bottom hairline progress (pager position) ----
        Box(
            Modifier.align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 10.dp)
                .height(2.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Color(0x33FFFFFF)),
        ) {
            if (items.isNotEmpty()) {
                Box(
                    Modifier.fillMaxWidth((pagerState.currentPage + 1f) / items.size)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color.White),
                )
            }
        }
    }
}

@Composable
private fun ShortsPage(
    item: ShortsItem,
    onWatch: (Int, Int) -> Unit,
    onDetail: (Int) -> Unit,
) {
    val toast = LocalToast.current
    val clipboard = LocalClipboardManager.current
    var inList by remember(item.mediaId) { mutableStateOf(Lists.get(item.mediaId) != null) }

    Box(Modifier.fillMaxSize()) {
        // ambient backdrop: blurred banner/poster edge-to-edge
        AsyncImage(
            item.backdrop.ifBlank { item.cover },
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().blur(42.dp),
        )
        Box(Modifier.fillMaxSize().background(Color(0x4D000000)))
        // center the poster in its 9:16 frame (the "short")
        Box(
            Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.fillMaxHeight(0.86f).aspectRatio(9f / 16f)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0xFF0B0B0B))
                    .clickable { onWatch(item.mediaId, item.episode) },
            ) {
                AsyncImage(
                    item.cover,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                // play glyph
                Box(
                    Modifier.align(Alignment.Center).size(52.dp).clip(CircleShape)
                        .background(Color(0x66000000))
                        .border(1.dp, Color(0x59FFFFFF), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    WebIcon("play", size = 22.dp, color = Color.White)
                }
                if (item.badge != null) {
                    Text(
                        item.badge,
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.align(Alignment.TopStart).padding(10.dp)
                            .clip(RoundedCornerShape(100.dp))
                            .background(if (item.badge.startsWith("#")) Color(0xE6E50915) else Color(0x73000000))
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                    )
                }
            }
        }
        // scrims
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(listOf(Color(0x33000000), Color.Transparent, Color(0xCC000000))),
            ),
        )

        // ---- bottom-left: title + meta + actions ----
        Column(
            Modifier.align(Alignment.BottomStart).padding(start = 18.dp, end = 96.dp, bottom = 34.dp),
        ) {
            Text(
                item.title,
                color = Color.White,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 23.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "${item.studio} • ${item.views}" + if (item.isMovie) " • Movie" else "",
                color = Color(0xCCFFFFFF),
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp),
            )
            Row(
                Modifier.padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier.clip(RoundedCornerShape(100.dp)).background(Color.White)
                        .clickable { onWatch(item.mediaId, item.episode) }
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    WebIcon("play", size = 15.dp, color = Color.Black)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (item.isMovie) "Watch movie" else "Watch EP ${item.episode}",
                        color = Color(0xFF0F0F0F),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Row(
                    Modifier.clip(RoundedCornerShape(100.dp)).background(Color(0x24FFFFFF))
                        .border(0.5.dp, Color(0x40FFFFFF), RoundedCornerShape(100.dp))
                        .clickable { onDetail(item.mediaId) }
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                ) {
                    Text("Details", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
            }
        }

        // ---- right rail: circular glass actions ----
        Column(
            Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 44.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            RailButton(if (inList) "check" else "plus", if (inList) "In list" else "Add") {
                if (inList) {
                    Lists.remove(item.mediaId)
                    inList = false
                    toast.show("Removed from My List")
                } else {
                    Lists.upsert(
                        LocalListEntry(
                            mediaId = item.mediaId,
                            status = "watching",
                            progress = (item.episode - 1).coerceAtLeast(0),
                            updatedAt = nowMs() / 1000,
                            title = item.title,
                            cover = item.cover,
                            episodes = 0,
                        ),
                    )
                    inList = true
                    toast.show("Added to My List")
                }
            }
            RailButton("info", "Details") { onDetail(item.mediaId) }
            RailButton("share", "Share") {
                clipboard.setText(AnnotatedString("https://anilist.co/anime/${item.mediaId}"))
                toast.show("Address copied to clipboard!")
            }
        }
    }
}

@Composable
private fun RailButton(icon: String, label: String, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(46.dp).clip(CircleShape)
                .background(Color(0x2EFFFFFF))
                .border(0.5.dp, Glass.Stroke, CircleShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            WebIcon(icon, size = 21.dp, color = Color.White)
        }
        Text(
            label,
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(top = 5.dp),
        )
    }
}
