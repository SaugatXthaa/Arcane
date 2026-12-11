package com.arcane.ui.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import com.arcane.ui.components.dec
import com.arcane.ui.components.LocalToast
import com.arcane.ui.components.WebChip
import com.arcane.ui.components.WebIcon
import com.arcane.ui.components.rememberScrollHide

/**
 * Downloads — YouTube download-page parity. Header with title + ⋯, filter
 * chips (All / Downloading / Finished), a storage summary card, live
 * "Downloading now" rows with progress + cancel, "Failed" rows with Retry,
 * and finished downloads grouped per series with YouTube-style episode
 * rows (thumbnail left, EP • quality • size meta, play + delete). Data
 * comes straight from the DownloadManager queue (queued/preparing/
 * downloading | failed | done) — the engine itself is untouched.
 */

/** web mb() — GB 2 decimals / MB 1 decimal / KB 0 decimals, "" when empty. */
private fun mb(n: Long?): String {
    if (n == null || n <= 0) return ""
    if (n >= 1073741824L) return "${dec(n / 1073741824.0, 2)} GB"
    if (n >= 1048576L) return "${dec(n / 1048576.0, 1)} MB"
    return "${dec(n / 1024.0, 0)} KB"
}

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

@Composable
fun DownloadsScreen(
    onPlayOffline: (DownloadItem) -> Unit,
    onOpenAnime: (Int) -> Unit,
    onOpenHome: () -> Unit,
    onScrollHide: (Boolean) -> Unit,
) {
    val arcane = LocalArcaneColors.current
    val toast = LocalToast.current
    val listState = rememberLazyListState()
    val hideState = rememberScrollHide(listState)
    LaunchedEffect(hideState.hidden) { onScrollHide(hideState.hidden) }

    val items by DownloadManager.items.collectAsState()
    val active = remember(items) {
        items.filter { it.state == "queued" || it.state == "preparing" || it.state == "downloading" || it.state == "remuxing" || it.state == "saving" }
    }
    val failed = remember(items) { items.filter { it.state == "failed" } }
    val series = remember(items) { buildSeries(items.filter { it.state == "done" }) }
    val doneCount = remember(items) { items.count { it.state == "done" } }
    val totalBytes = remember(items) { items.filter { it.state == "done" }.sumOf { it.bytesTotal } }

    // filter chips: All shows everything, Downloading only live/failed rows,
    // Finished only the completed library (YouTube chip parity)
    var filter by remember { mutableStateOf("all") }
    val showActive = filter == "all" || filter == "downloading"
    val showFinished = filter == "all" || filter == "finished"

    Box(Modifier.fillMaxSize().background(arcane.bg)) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 58.dp, bottom = 96.dp),
        ) {
            // ---- page title (first scroll item) ----
            item(key = "title") {
                Row(
                    Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Downloads",
                        color = arcane.text,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // ---- filter chips (YouTube parity) ----
            item(key = "chips") {
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    WebChip(label = "All", active = filter == "all") { filter = "all" }
                    WebChip(label = "Downloading${if (active.isNotEmpty() || failed.isNotEmpty()) " (${active.size + failed.size})" else ""}", active = filter == "downloading") { filter = "downloading" }
                    WebChip(label = "Finished${if (doneCount > 0) " ($doneCount)" else ""}", active = filter == "finished") { filter = "finished" }
                }
            }

            // ---- storage summary card ----
            if (showFinished && doneCount > 0) {
                item(key = "storage") {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(bottom = 16.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(arcane.surface)
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(40.dp).clip(CircleShape).background(arcane.surface2),
                            contentAlignment = Alignment.Center,
                        ) {
                            WebIcon("download", size = 20.dp, color = arcane.text)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                "$doneCount ${if (doneCount == 1) "episode" else "episodes"} offline",
                                color = arcane.text,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                if (totalBytes > 0) "${mb(totalBytes)} on this device • plays without a connection" else "Plays without a connection",
                                color = arcane.text2,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            // ---- active transfers ----
            if (showActive && active.isNotEmpty()) {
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
                    ActiveRow(item, pct, line) {
                        DownloadManager.remove(item)
                        toast.show("Download canceled")
                    }
                }
            }

            // ---- failed transfers ----
            if (showActive && failed.isNotEmpty()) {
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
                    FailedRow(
                        item = item,
                        onRetry = {
                            DownloadManager.retry(item)
                            toast.show("Retrying with a fresh link")
                        },
                        onRemove = { DownloadManager.remove(item) },
                    )
                }
            }

            // ---- downloaded series library ----
            if (showFinished) {
                item(key = "series-label") {
                    Text(
                        "Downloaded series",
                        color = arcane.text2,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(top = 20.dp, bottom = 8.dp),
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
                            // series header — YouTube channel-style row
                            Row(
                                Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    Modifier
                                        .size(width = 96.dp, height = 64.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(arcane.surface2)
                                        .clickable { onOpenAnime(group.anilistId) },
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
                            // episode rows — YouTube download list rows
                            group.eps.forEach { ep ->
                                EpisodeRow(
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
            }
        }
    }
}

/** Live download row — thumbnail, title • EP, status line, progress bar, cancel. */
@Composable
private fun ActiveRow(item: DownloadItem, pct: Int, line: String, onCancel: () -> Unit) {
    val arcane = LocalArcaneColors.current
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
                .clickable(onClick = onCancel),
            contentAlignment = Alignment.Center,
        ) {
            WebIcon("x", size = 16.dp, color = arcane.text2)
        }
    }
}

/** Failed row — thumbnail, title • EP, error text, Retry + delete. */
@Composable
private fun FailedRow(item: DownloadItem, onRetry: () -> Unit, onRemove: () -> Unit) {
    val arcane = LocalArcaneColors.current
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
                .clickable(onClick = onRetry)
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
                .clickable(onClick = onRemove),
            contentAlignment = Alignment.Center,
        ) {
            WebIcon("trash-2", size = 16.dp, color = arcane.text2)
        }
    }
}

/** Finished episode row — YouTube list style: thumb, EP • quality, size, delete. */
@Composable
private fun EpisodeRow(
    item: DownloadItem,
    onPlay: () -> Unit,
    onRemove: () -> Unit,
) {
    val arcane = LocalArcaneColors.current
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onPlay)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier
                .size(width = 120.dp, height = 68.dp)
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
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Color(0x99000000)),
                    contentAlignment = Alignment.Center,
                ) {
                    WebIcon("play", size = 16.dp, color = Color.White, filled = true)
                }
            }
            val q = item.quality.takeIf { it.isNotEmpty() && it != "auto" }
            if (q != null) {
                Text(
                    q,
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(4.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(0xCC000000))
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                )
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                "EP ${item.episode}",
                color = arcane.text,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val size = item.bytesTotal.takeIf { it > 0 }?.let { mb(it) } ?: "size unknown"
            Text(
                "$size • available offline",
                color = arcane.text2,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
        Box(
            Modifier
                .size(32.dp)
                .clip(CircleShape)
                .clickable(onClick = onRemove),
            contentAlignment = Alignment.Center,
        ) {
            WebIcon("trash-2", size = 16.dp, color = arcane.text2)
        }
    }
}
