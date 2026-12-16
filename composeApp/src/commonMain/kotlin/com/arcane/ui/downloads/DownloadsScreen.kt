package com.arcane.ui.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.arcane.core.store.DownloadItem
import com.arcane.core.store.Settings
import com.arcane.core.theme.LocalArcaneColors
import com.arcane.downloads.DownloadManager
import com.arcane.player.copyToClipboard
import com.arcane.player.saveToGallery
import com.arcane.player.shareFile
import com.arcane.ui.components.LocalToast
import com.arcane.ui.components.WebBottomSheet
import com.arcane.ui.components.WebIcon
import com.arcane.ui.components.dec
import com.arcane.ui.components.rememberScrollHide
import com.arcane.ui.components.statusTitleTop

/**
 * Downloads — meTube browse-section-200 parity (meetube
 * item_video_card.xml + VideoCardAdapter.bindReadiness): one card GRID where
 * every download is a video card. Active downloads render the big "%"/speed
 * overlay on a dimmed+blurred thumbnail, done ones look like normal cards;
 * long-press opens the DownloadMenu (Resume / Pause / Retry / Cancel /
 * Delete / Delete all). No filter chips — meTube's tab has none.
 */

/** web mb() — GB 2 decimals / MB 1 decimal / KB 0 decimals, "" when empty. */
private fun mb(n: Long?): String {
    if (n == null || n <= 0) return ""
    if (n >= 1073741824L) return "${dec(n / 1073741824.0, 2)} GB"
    if (n >= 1048576L) return "${dec(n / 1048576.0, 1)} MB"
    return "${dec(n / 1024.0, 0)} KB"
}

private fun speedRow(item: DownloadItem): String? =
    if (item.state == "downloading" && item.speedBps >= 1024) {
        val bps = item.speedBps.toDouble()
        if (bps >= 1048576) "${dec(bps / 1048576.0, 1)} MB/s" else "${dec(bps / 1024.0, 0)} KB/s"
    } else null

private fun stateBadge(item: DownloadItem): String? = when (item.state) {
    "paused" -> "Paused"
    "failed" -> "Failed"
    "queued" -> "Starting…"   // "Queued" chip removed — items start instantly
    else -> null
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DownloadsScreen(
    onPlayOffline: (DownloadItem) -> Unit,
    onOpenAnime: (Int) -> Unit,
    onOpenHome: () -> Unit,
    onScrollHide: (Boolean) -> Unit,
) {
    val arcane = LocalArcaneColors.current
    val toast = LocalToast.current
    val gridState = rememberLazyGridState()
    val hideState = rememberScrollHide {
        gridState.firstVisibleItemIndex * 4096 + gridState.firstVisibleItemScrollOffset
    }
    LaunchedEffect(hideState.hidden) { onScrollHide(hideState.hidden) }

    val items by DownloadManager.items.collectAsState()
    // ytkace sorting: recent | title | size | progress (live downloads always first)
    val sortOrder = Settings.current.dlSortOrder
    val ordered = remember(items, sortOrder) {
        items.sortedWith(
            compareByDescending<DownloadItem> {
                when (it.state) {
                    "downloading", "queued", "paused", "failed" -> 1
                    else -> 0
                }
            }.thenComparator { a, b ->
                when (sortOrder) {
                    "title" -> a.title.lowercase().compareTo(b.title.lowercase())
                    "size" -> b.bytesTotal.compareTo(a.bytesTotal)
                    "progress" -> b.progressPct.compareTo(a.progressPct)
                    else -> b.createdAt.compareTo(a.createdAt)
                }
            },
        )
    }
    var menuItem by remember { mutableStateOf<DownloadItem?>(null) }
    val deletable = items.filter { it.state != "downloading" }

    Box(Modifier.fillMaxSize().background(arcane.bg)) {
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Fixed(2),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = statusTitleTop(), bottom = 96.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "title", span = { GridItemSpan(2) }) {
                Text(
                    "Downloads",
                    color = arcane.text,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
            }
            item(key = "sort", span = { GridItemSpan(2) }) {
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf("recent" to "Recent", "title" to "Title", "size" to "Size", "progress" to "Progress").forEach { (v, label) ->
                        val active = sortOrder == v
                        Text(
                            label,
                            color = if (active) arcane.bg else arcane.text,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clip(RoundedCornerShape(100.dp))
                                .background(if (active) arcane.text else arcane.surface)
                                .clickable { Settings.update { it.copy(dlSortOrder = v) } }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                        )
                    }
                }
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
                    // ytkace export set — share sheet / Photos / gallery
                    val filePath = current.outputPaths.lastOrNull().takeIf { !it.isNullOrBlank() }
                        ?: current.filePath.takeIf { it.isNotBlank() }
                    if (filePath != null) {
                        val isAudio = current.kind == "audio" || current.audio == "audio"
                        SheetActionRow("share-2", "Share file") {
                            val ok = com.arcane.player.shareFile(
                                "${current.title} · EP ${current.episode}",
                                filePath,
                                if (isAudio) "audio/mp4" else "video/mp4",
                            )
                            toast.show(if (ok) "Opening share sheet" else "Nothing to share")
                            menuItem = null
                        }
                        if (!isAudio) {
                            SheetActionRow("download", "Save to Photos / Gallery") {
                                val ok = saveToGallery("${current.title} EP${current.episode}", filePath, isVideo = true)
                                toast.show(if (ok) "Saving to Photos / Gallery" else "Storage denied")
                                menuItem = null
                            }
                        }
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
            }
        }
    }
}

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
                        when {
                            item.state == "paused" -> "Paused"
                            item.state == "queued" -> "Starting…"
                            item.progressPct > 0.01f -> "${item.progressPct.toInt()}%"
                            else -> "Starting…"
                        },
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
            if (done && (item.kind == "audio" || item.audio == "audio")) {
                Text(
                    "Audio",
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xE6000000))
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                )
            } else if (done && item.quality.isNotBlank() && item.quality != "auto") {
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
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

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
