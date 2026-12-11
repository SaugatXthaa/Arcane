package com.arcane.ui.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
<<<<<<< HEAD
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
=======
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
>>>>>>> main
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
<<<<<<< HEAD
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
=======
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
>>>>>>> main
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.arcane.core.store.DownloadItem
import com.arcane.core.theme.LocalArcaneColors
import com.arcane.downloads.DownloadManager
<<<<<<< HEAD
import com.arcane.ui.components.dec
import com.arcane.ui.components.LocalToast
import com.arcane.ui.components.WebIcon
import com.arcane.ui.components.rememberScrollHide

/**
 * Downloads — web /downloads parity. "Downloading now" cards with live
 * glass progress + size, "Failed" cards with Retry, "Downloaded series"
 * grouped per series with horizontal episode tiles that play offline, and
 * the "Find something to download" CTA. Data comes straight from the
 * DownloadManager queue (queued/preparing/downloading | failed | done).
=======
import com.arcane.ui.components.LocalToast
import com.arcane.ui.components.WebBottomSheet
import com.arcane.ui.components.WebIcon
import com.arcane.ui.components.dec
import com.arcane.ui.components.rememberScrollHide

/**
 * Downloads — meTube browse-section-200 parity (meetube
 * item_video_card.xml + VideoCardAdapter.bindReadiness): one card GRID where
 * every download is a video card. Active downloads render the big "%"/speed
 * overlay on a dimmed+blurred thumbnail, done ones look like normal cards;
 * long-press opens the DownloadMenu (Resume / Pause / Retry / Cancel /
 * Delete / Delete all). No filter chips — meTube's tab has none.
>>>>>>> main
 */

/** web mb() — GB 2 decimals / MB 1 decimal / KB 0 decimals, "" when empty. */
private fun mb(n: Long?): String {
    if (n == null || n <= 0) return ""
    if (n >= 1073741824L) return "${dec(n / 1073741824.0, 2)} GB"
    if (n >= 1048576L) return "${dec(n / 1048576.0, 1)} MB"
    return "${dec(n / 1024.0, 0)} KB"
}

<<<<<<< HEAD
private data class SeriesGroup(
    val anilistId: Int,
    val title: String,
    val cover: String,
    val eps: List<DownloadItem>,
)

/** group finished records per series (newest series first, episodes in order). */
private fun buildSeries(done: List<DownloadItem>): List<SeriesGroup> =
    done.groupBy { it.anilistId }
        .map { (id, eps) ->
            SeriesGroup(
                anilistId = id,
                title = eps.firstOrNull()?.title ?: "",
                cover = eps.firstOrNull { it.cover.isNotEmpty() }?.cover ?: "",
                eps = eps.sortedBy { it.episode },
            )
        }
        .sortedByDescending { g -> g.eps.maxOfOrNull { it.createdAt } ?: 0L }

=======
private fun speedRow(item: DownloadItem): String? =
    if (item.state == "downloading" && item.speedBps >= 1024) {
        val bps = item.speedBps.toDouble()
        if (bps >= 1048576) "${dec(bps / 1048576.0, 1)} MB/s" else "${dec(bps / 1024.0, 0)} KB/s"
    } else null

private fun stateBadge(item: DownloadItem): String? = when (item.state) {
    "paused" -> "Paused"
    "failed" -> "Failed"
    "queued" -> "Queued"
    else -> null
}

@OptIn(ExperimentalFoundationApi::class)
>>>>>>> main
@Composable
fun DownloadsScreen(
    onPlayOffline: (DownloadItem) -> Unit,
    onOpenAnime: (Int) -> Unit,
    onOpenHome: () -> Unit,
    onScrollHide: (Boolean) -> Unit,
) {
    val arcane = LocalArcaneColors.current
    val toast = LocalToast.current
<<<<<<< HEAD
    val listState = rememberLazyListState()
    val hideState = rememberScrollHide(listState)
    LaunchedEffect(hideState.hidden) { onScrollHide(hideState.hidden) }

    val items by DownloadManager.items.collectAsState()
    val active = remember(items) {
        items.filter { it.state == "queued" || it.state == "preparing" || it.state == "downloading" }
    }
    val failed = remember(items) { items.filter { it.state == "failed" } }
    val series = remember(items) { buildSeries(items.filter { it.state == "done" }) }

    Box(Modifier.fillMaxSize().background(arcane.bg)) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 58.dp, bottom = 96.dp),
        ) {
            // ---- page title (first scroll item) ----
            item(key = "title") {
=======
    val gridState = rememberLazyGridState()
    val hideState = rememberScrollHide {
        gridState.firstVisibleItemIndex * 4096 + gridState.firstVisibleItemScrollOffset
    }
    LaunchedEffect(hideState.hidden) { onScrollHide(hideState.hidden) }

    val items by DownloadManager.items.collectAsState()
    // meTube ordering: live downloads first (newest first), then finished cards
    val ordered = remember(items) {
        items.sortedWith(
            compareByDescending<DownloadItem> {
                when (it.state) {
                    "downloading", "queued", "paused", "failed" -> 1
                    else -> 0
                }
            }.thenByDescending { it.createdAt },
        )
    }
    var menuItem by remember { mutableStateOf<DownloadItem?>(null) }
    val deletable = items.filter { it.state != "downloading" }

    Box(Modifier.fillMaxSize().background(arcane.bg)) {
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Fixed(2),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 58.dp, bottom = 96.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "title", span = { GridItemSpan(2) }) {
>>>>>>> main
                Text(
                    "Downloads",
                    color = arcane.text,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
<<<<<<< HEAD
                    modifier = Modifier.padding(top = 24.dp, bottom = 16.dp),
                )
            }

            // ---- active transfers ----
            if (active.isNotEmpty()) {
                item(key = "active-label") {
                    Text(
                        "Downloading now",
                        color = arcane.text2,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
                items(active.size, key = { "act-${active[it].id}" }) { i ->
                    val item = active[i]
                    var line = when (item.state) {
                        "queued" -> "Queued"
                        "preparing" -> "Preparing download"
                        "remuxing" -> "Merging"
                        "saving" -> "Finalizing"
                        else -> "Downloading"
                    }
                    val size = when {
                        item.bytesTotal > 0 && item.bytesDownloaded > 0 ->
                            "${mb(item.bytesDownloaded)} / ${mb(item.bytesTotal)}"
                        item.bytesDownloaded > 0 -> mb(item.bytesDownloaded)
                        else -> ""
                    }
                    if (size.isNotEmpty()) line += " • $size"
                    if (item.audio != "sub") {
                        line += when (item.audio) {
                            "dub" -> " • English dub"
                            "hardsub" -> " • Hardsub"
                            else -> " • Sub"
                        }
                    }
                    val pct = if (item.state == "preparing") 3 else (item.progressPct * 100).toInt()

                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(arcane.surface)
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            Modifier
                                .size(width = 80.dp, height = 56.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(arcane.surface2),
                        ) {
                            if (item.cover.isNotEmpty()) {
                                AsyncImage(
                                    item.cover,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    item.title,
                                    color = arcane.text,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    "• EP${item.episode}",
                                    color = arcane.text2,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Spacer(Modifier.weight(1f))
                                Text(
                                    "$pct%",
                                    color = arcane.text,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            Text(
                                line,
                                color = arcane.text2,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                            Box(
                                Modifier
                                    .padding(top = 8.dp)
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(arcane.text.copy(alpha = 0.2f)),
                            ) {
                                Box(
                                    Modifier
                                        .fillMaxHeight()
                                        .fillMaxWidth((pct / 100f).coerceIn(0.02f, 1f))
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(arcane.text),
                                )
                            }
                        }
                        Box(
                            Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .clickable {
                                    DownloadManager.remove(item)
                                    toast.show("Download canceled")
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            WebIcon("trash-2", size = 16.dp, color = arcane.text2)
                        }
                    }
                }
            }

            // ---- failed transfers ----
            if (failed.isNotEmpty()) {
                item(key = "failed-label") {
                    Text(
                        "Failed",
                        color = arcane.text2,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
                    )
                }
                items(failed.size, key = { "fail-${failed[it].id}" }) { i ->
                    val item = failed[i]
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(arcane.surface)
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            Modifier
                                .size(width = 80.dp, height = 56.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(arcane.surface2),
                        ) {
                            if (item.cover.isNotEmpty()) {
                                AsyncImage(
                                    item.cover,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    item.title,
                                    color = arcane.text,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    "• EP${item.episode}",
                                    color = arcane.text2,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            Text(
                                item.errorMsg.ifEmpty { "Download failed" },
                                color = Color(0xFFEF4444),
                                fontSize = 11.sp,
                                lineHeight = 14.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                        Row(
                            Modifier
                                .clip(RoundedCornerShape(100.dp))
                                .background(arcane.text)
                                .clickable {
                                    DownloadManager.retry(item)
                                    toast.show("Retrying with a fresh link")
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            WebIcon("rotate-cw", size = 16.dp, color = arcane.bg)
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "Retry",
                                color = arcane.bg,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Box(
                            Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .clickable { DownloadManager.remove(item) },
                            contentAlignment = Alignment.Center,
                        ) {
                            WebIcon("trash-2", size = 16.dp, color = arcane.text2)
                        }
                    }
                }
            }

            // ---- downloaded series library ----
            item(key = "series-label") {
                Text(
                    "Downloaded series",
                    color = arcane.text2,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(top = 24.dp, bottom = 8.dp),
                )
            }
            if (series.isEmpty()) {
                item(key = "series-empty") {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(arcane.surface)
                            .padding(horizontal = 16.dp, vertical = 40.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        WebIcon("download", size = 28.dp, color = arcane.text2)
                        Text(
                            "Nothing downloaded yet",
                            color = arcane.text,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(top = 12.dp),
                        )
                        Text(
                            "Open any episode and press Download — finished episodes appear here and play offline, even without a connection.",
                            color = arcane.text2,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            } else {
                items(series.size, key = { "series-${series[it].anilistId}" }) { i ->
                    val group = series[i]
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(arcane.surface),
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                Modifier
                                    .size(width = 96.dp, height = 64.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(arcane.surface2),
                            ) {
                                if (group.cover.isNotEmpty()) {
                                    AsyncImage(
                                        group.cover,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    group.title,
                                    color = arcane.text,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.clickable { onOpenAnime(group.anilistId) },
                                )
                                val n = group.eps.size
                                val total = mb(group.eps.sumOf { it.bytesTotal })
                                Text(
                                    "$n ${if (n == 1) "episode" else "episodes"}" +
                                        (if (total.isNotEmpty()) " • $total" else ""),
                                    color = arcane.text2,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                            Box(
                                Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        group.eps.forEach { DownloadManager.remove(it) }
                                        toast.show("Series downloads removed")
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                WebIcon("trash-2", size = 16.dp, color = arcane.text2)
                            }
                        }
                        Box(Modifier.fillMaxWidth().height(1.dp).background(arcane.line))
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            group.eps.forEach { ep ->
                                EpisodeTile(
                                    item = ep,
                                    onPlay = { onPlayOffline(ep) },
                                    onRemove = {
                                        DownloadManager.remove(ep)
                                        toast.show("Download removed")
                                    },
                                )
                            }
                        }
                    }
                }
            }

            // ---- bottom CTA ----
            item(key = "cta") {
                Box(
                    Modifier
                        .padding(top = 16.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(100.dp))
                        .background(arcane.surface)
                        .clickable { onOpenHome() }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "Find something to download",
                        color = arcane.text,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
                Spacer(Modifier.height(16.dp))
=======
                    modifier = Modifier.padding(top = 24.dp, bottom = 6.dp),
                )
            }
            if (ordered.isEmpty()) {
                item(key = "empty", span = { GridItemSpan(2) }) {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 80.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier.size(84.dp).clip(CircleShape)
                                .background(arcane.surface),
                            contentAlignment = Alignment.Center,
                        ) {
                            WebIcon("download", size = 36.dp, color = arcane.text2)
                        }
                        Text(
                            "Nothing downloaded yet",
                            color = arcane.text,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 18.dp),
                        )
                        Text(
                            "Open any episode, tap Download, and it will play offline when it finishes.",
                            color = arcane.text2,
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center,
                            lineHeight = 18.sp,
                            modifier = Modifier.padding(top = 6.dp).padding(horizontal = 36.dp),
                        )
                        Text(
                            "Find something to download",
                            color = Color.Black,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .padding(top = 20.dp)
                                .clip(RoundedCornerShape(100.dp))
                                .background(arcane.text)
                                .combinedClickable(onClick = onOpenHome)
                                .padding(horizontal = 20.dp, vertical = 11.dp),
                        )
                    }
                }
            }
            gridItems(items = ordered, key = { it.id }) { item ->
                DownloadCard(
                    item = item,
                    onClick = {
                        if (item.state == "done") onPlayOffline(item)
                        else if (item.state == "failed") menuItem = item
                    },
                    onLongClick = { menuItem = item },
                )
            }
        }

        // ---- meTube DownloadMenu (context actions on one download) ----
        menuItem?.let { sel ->
            val current = items.firstOrNull { it.id == sel.id } ?: sel
            WebBottomSheet(visible = true, onDismiss = { menuItem = null }, title = current.title.ifEmpty { "Download" }) {
                when (current.state) {
                    "downloading", "queued" -> SheetActionRow("pause", "Pause download") {
                        DownloadManager.pause(current); toast.show("Paused"); menuItem = null
                    }
                    "paused", "failed" -> SheetActionRow("refresh", if (current.state == "failed") "Retry" else "Resume") {
                        DownloadManager.retry(current); toast.show("Resuming"); menuItem = null
                    }
                }
                if (current.state == "done") {
                    SheetActionRow("play", "Play offline") {
                        menuItem = null
                        onPlayOffline(current)
                    }
                }
                SheetActionRow("trash-2", "Delete download") {
                    DownloadManager.remove(current)
                    toast.show("Download deleted")
                    menuItem = null
                }
                if (deletable.size > 1) {
                    SheetActionRow("trash-2", "Delete all downloads", destructive = true) {
                        deletable.forEach { DownloadManager.remove(it) }
                        toast.show("All downloads deleted")
                        menuItem = null
                    }
                }
                Text(
                    "${current.title.ifEmpty { "Download" }} · EP ${current.episode} · ${current.quality} · ${mb(current.bytesTotal)}",
                    color = arcane.text2,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
>>>>>>> main
            }
        }
    }
}

<<<<<<< HEAD
/** web episode tile — thumb with play overlay, EP • quality, delete, offline caption. */
@Composable
private fun EpisodeTile(
    item: DownloadItem,
    onPlay: () -> Unit,
    onRemove: () -> Unit,
) {
    val arcane = LocalArcaneColors.current
    Column(Modifier.width(210.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(8.dp))
                .background(arcane.surface2)
                .clickable(onClick = onPlay),
        ) {
            if (item.cover.isNotEmpty()) {
                AsyncImage(
                    item.cover,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color(0x99000000)),
                    contentAlignment = Alignment.Center,
                ) {
                    WebIcon("play", size = 18.dp, color = Color.White, filled = true)
                }
            }
        }
        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            val quality = if (item.quality.isNotEmpty() && item.quality != "auto") " • ${item.quality}" else ""
            Text(
                "EP${item.episode}$quality",
                color = arcane.text,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Box(
                Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onRemove),
                contentAlignment = Alignment.Center,
            ) {
                WebIcon("trash-2", size = 14.dp, color = arcane.text2)
            }
        }
        val size = item.bytesTotal.takeIf { it > 0 }?.let { mb(it) } ?: "size unknown"
        Text(
            "$size • offline copy",
            color = arcane.text2,
            fontSize = 11.sp,
=======
/** meTube VideoCardAdapter.bindReadiness overlay: dimmed+frosted thumb, %/s, badges. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DownloadCard(
    item: DownloadItem,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val arcane = LocalArcaneColors.current
    val active = item.state == "downloading" || item.state == "queued" || item.state == "paused"
    val done = item.state == "done"
    Column(Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(12.dp))
                .background(arcane.surface),
        ) {
            if (item.cover.isNotEmpty()) {
                AsyncImage(
                    model = item.cover,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                        .graphicsLayer { alpha = if (active) 0.4f else 1f }
                        .blur(if (active) 8.dp else 0.dp),
                )
            }
            // big progress overlay (video_download_progress)
            if (active) {
                Column(
                    Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        if (item.state == "paused") "Paused" else "${item.progressPct.toInt()}%",
                        color = Color.White,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    speedRow(item)?.let {
                        Text(it, color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp)
                    }
                    if (item.state != "paused" && item.segmentsTotal > 0) {
                        Text(
                            "Segment ${item.segmentsDone}/${item.segmentsTotal}",
                            color = Color.White.copy(alpha = 0.7f),
                            fontSize = 11.sp,
                        )
                    }
                }
            } else if (item.state == "failed") {
                Box(
                    Modifier.align(Alignment.Center).size(46.dp).clip(CircleShape)
                        .background(Color(0xB3000000)),
                    contentAlignment = Alignment.Center,
                ) {
                    WebIcon("wifi-off", size = 20.dp, color = Color.White)
                }
            } else if (done) {
                Box(
                    Modifier.align(Alignment.Center).size(46.dp).clip(CircleShape)
                        .background(Color(0xB3000000)),
                    contentAlignment = Alignment.Center,
                ) {
                    WebIcon("play", size = 20.dp, color = Color.White, filled = true)
                }
            }
            // state badge — video_badge
            stateBadge(item)?.let { badge ->
                Text(
                    badge,
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.TopStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(
                            when (item.state) {
                                "failed" -> Color(0xE6C62828)
                                "paused" -> Color(0xE6555555)
                                else -> Color(0xE6000000)
                            },
                        )
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                )
            }
            if (done && item.quality.isNotBlank() && item.quality != "auto") {
                Text(
                    item.quality,
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xE6000000))
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                )
            }
            // resume progress line
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .height(3.dp)
                    .background(Color.White.copy(alpha = if (done) 0.15f else 0.3f)),
            ) {
                Box(
                    Modifier.fillMaxHeight()
                        .fillMaxWidth(if (item.progressPct > 0.01f) item.progressPct / 100f else 0f)
                        .background(arcane.brand),
                )
            }
        }
        Text(
            "${item.title} · EP ${item.episode}",
            color = arcane.text,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            lineHeight = 18.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp),
        )
        val meta = buildString {
            if (item.errorMsg.isNotEmpty() && item.state == "failed") append(item.errorMsg.take(48))
            else {
                append(item.episodeTitle.ifEmpty { "Offline" })
                val size = mb(item.bytesTotal)
                if (size.isNotEmpty()) append(" · $size")
            }
        }
        Text(
            meta,
            color = arcane.text2,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
>>>>>>> main
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}
<<<<<<< HEAD
=======

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SheetActionRow(icon: String, label: String, destructive: Boolean = false, onClick: () -> Unit) {
    val arcane = LocalArcaneColors.current
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WebIcon(icon, size = 20.dp, color = if (destructive) Color(0xFFE5533D) else arcane.text)
        Text(
            label,
            color = if (destructive) Color(0xFFE5533D) else arcane.text,
            fontSize = 15.sp,
            modifier = Modifier.padding(start = 14.dp),
        )
    }
}
>>>>>>> main
