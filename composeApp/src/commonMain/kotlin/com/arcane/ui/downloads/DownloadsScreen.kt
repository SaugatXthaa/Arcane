package com.arcane.ui.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import androidx.compose.ui.layout.ContentScale
import com.arcane.core.store.DownloadItem
import com.arcane.core.store.platformStorageBytesFree
import com.arcane.core.store.platformStorageBytesTotal
import com.arcane.core.store.dataDirPath
import com.arcane.core.theme.LocalArcaneColors
import com.arcane.core.theme.YTRed
import com.arcane.downloads.DownloadManager
import kotlinx.coroutines.delay
import okio.Path.Companion.toPath
import kotlin.math.roundToInt

/**
 * Downloads — redesigned after SCANCORE's DownloadsPage:
 * series-grouped expandable queue, per-item states (Waiting / % / error /
 * Saved <relative>), Retry / Download next / Stop-and-delete actions,
 * header counters ("n saved · 1.2 GB"), failed lane with Retry failed +
 * Clear failed, and the meetube-style storage rail. The engine underneath
 * is ARCANE v2 (meeteube parallel chunks + scancore resume disciplines).
 */

@Composable
fun DownloadsScreen(
    onPlayOffline: (DownloadItem) -> Unit = {},
) {
    val arcane = LocalArcaneColors.current
    val items by DownloadManager.items.collectAsState()
    val expanded = remember { mutableStateMapOf<String, Boolean>() }

    // live disk-size footer (refreshed every few seconds while visible)
    var sizeOnDisk by remember { mutableLongStateOf(0L) }
    LaunchedEffect(items.size, items.count { it.state == "downloading" }) {
        while (true) {
            sizeOnDisk = computeSizeOnDisk(items)
            delay(4000)
        }
    }

    val free = remember { platformStorageBytesFree(dataDirPath()) }
    val total = remember { platformStorageBytesTotal(dataDirPath()) }

    val groups = remember(items) { groupItems(items) }
    val doneCount = items.count { it.state == "done" }
    val failedCount = items.count { it.state == "failed" }
    val activeCount = items.count { it.state == "downloading" || it.state == "queued" }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).windowInsetsPadding(WindowInsets.statusBars)) {
        // ---- scancore PageHeader ----
        Column(Modifier.padding(horizontal = 16.dp).padding(top = 14.dp, bottom = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Downloads",
                    color = MaterialTheme.colorScheme.onBackground,
                    fontSize = 22.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                if (failedCount > 0) {
                    HeaderAction("Retry failed") {
                        items.filter { it.state == "failed" }.forEach { DownloadManager.retry(it) }
                    }
                }
                if (failedCount > 0) {
                    Spacer(Modifier.width(8.dp))
                    HeaderAction("Clear failed") { DownloadManager.clearFailed() }
                }
            }
            Spacer(Modifier.height(3.dp))
            val parts = buildList {
                if (doneCount > 0) add("$doneCount saved")
                if (activeCount > 0) add("$activeCount active")
                if (sizeOnDisk > 0) add(formatBytes(sizeOnDisk))
            }
            Text(
                parts.joinToString(" · ").ifEmpty { "Nothing downloading" },
                color = arcane.secondaryText, fontSize = 13.sp,
            )
        }

        Spacer(Modifier.height(4.dp))

        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("⤓", color = arcane.secondaryText, fontSize = 40.sp)
                    Spacer(Modifier.height(10.dp))
                    Text("No downloads yet", color = MaterialTheme.colorScheme.onBackground, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                    Text(
                        "On any episode page, press Download to save it for offline.\nDownloads open without a connection and resume on their own.",
                        color = arcane.secondaryText, fontSize = 12.5.sp, lineHeight = 18.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.padding(top = 8.dp).padding(horizontal = 40.dp),
                    )
                }
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                groups.forEach { group ->
                    val isOpen = expanded[group.title] ?: (group.hasActive)
                    item(key = "group-${group.title}") {
                        GroupRow(
                            group = group,
                            expanded = isOpen,
                            onToggle = { expanded[group.title] = !isOpen },
                            onDeleteAll = { DownloadManager.removeGroup(group.title) },
                            onRetryFailed = { group.failed.forEach { DownloadManager.retry(it) } },
                        )
                    }
                    if (isOpen) {
                        items(group.items.size, key = { "item-${group.items[it].id}" }) { i ->
                            ItemRow(
                                item = group.items[i],
                                nested = group.items.size > 1 || group.items[0].title != group.items[0].episodeTitle,
                                onPlay = { onPlayOffline(group.items[i]) },
                                onRetry = { DownloadManager.retry(group.items[i]) },
                                onNext = { DownloadManager.downloadNext(group.items[i]) },
                                onPause = { DownloadManager.pause(group.items[i]) },
                                onResume = { DownloadManager.resume(group.items[i]) },
                                onDelete = { DownloadManager.remove(group.items[i]) },
                            )
                        }
                    }
                }

                // ---- meetube StoragePage rail ----
                item {
                    StorageRail(free = free, total = total, sizeOnDisk = sizeOnDisk)
                    Spacer(Modifier.height(28.dp))
                }
            }
        }
    }
}

/* ------------------------------------------------------------------ */

private class Group(
    val title: String,
    val cover: String,
    val items: List<DownloadItem>,
) {
    val hasActive = items.any { it.state == "downloading" || it.state == "queued" }
    val failed = items.filter { it.state == "failed" }
    val doneCount = items.count { it.state == "done" }
    val activeCount = items.count { it.state == "downloading" || it.state == "queued" }
    val totalPct: Float = run {
        val running = items.filter { it.state == "downloading" || it.state == "queued" }
        if (running.isEmpty()) 0f
        else running.map { it.progressPct }.average().toFloat()
    }
}

private fun groupItems(items: List<DownloadItem>): List<Group> {
    // scancore ordering: running, queued, failed, done — then newest first
    val rank = { s: String ->
        when (s) {
            "downloading" -> 0; "queued" -> 1; "failed" -> 2; else -> 3
        }
    }
    val sorted = items.sortedWith(
        compareBy({ rank(it.state) }, { -it.priority }, { -it.createdAt })
    )
    val bySeries = sorted.groupBy { it.title }
    return bySeries.map { (title, list) -> Group(title, list.firstOrNull { it.cover.isNotEmpty() }?.cover ?: "", list) }
        .sortedBy { g -> g.items.minOfOrNull { rank(it.state) * 1_000_000_000L - it.createdAt } ?: 0L }
}

@Composable
private fun HeaderAction(text: String, onClick: () -> Unit) {
    Text(
        text,
        color = YTRed, fontSize = 12.5.sp, fontWeight = FontWeight.Medium,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    )
}

/** scancore group row — 40x56 cover, title, mini bar + counters, chevron. */
@Composable
private fun GroupRow(
    group: Group,
    expanded: Boolean,
    onToggle: () -> Unit,
    onDeleteAll: () -> Unit,
    onRetryFailed: () -> Unit,
) {
    val arcane = LocalArcaneColors.current
    Row(
        Modifier.fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(40.dp).height(56.dp).clip(RoundedCornerShape(7.dp))) {
            AsyncImage(
                model = group.cover,
                contentDescription = group.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().background(arcane.chipBg),
            )
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(
                group.title,
                color = MaterialTheme.colorScheme.onBackground,
                fontSize = 14.sp, fontWeight = FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            val summary = buildList {
                add(if (group.doneCount == 1) "1 episode" else "${group.doneCount} episodes")
                if (group.activeCount > 0) add("downloading")
                if (group.failed.isNotEmpty()) add("${group.failed.size} failed")
            }
            Text(
                summary.joinToString(" · "),
                color = if (group.failed.isNotEmpty() && group.activeCount == 0 && group.doneCount == 0)
                    MaterialTheme.colorScheme.error else arcane.secondaryText,
                fontSize = 12.sp,
            )
            if (group.hasActive) {
                Spacer(Modifier.height(6.dp))
                Box(
                    Modifier.width(120.dp).height(4.dp)
                        .background(Color(0x33FFFFFF), RoundedCornerShape(2.dp)),
                ) {
                    Box(
                        Modifier.fillMaxHeight()
                            .fillMaxWidth(group.totalPct.coerceIn(0.02f, 1f))
                            .background(YTRed, RoundedCornerShape(2.dp)),
                    )
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (group.failed.isNotEmpty()) {
                Text(
                    "↻", color = YTRed, fontSize = 16.sp,
                    modifier = Modifier.clickable(onClick = onRetryFailed).padding(8.dp),
                )
            }
            Text(
                "🗑", color = arcane.secondaryText, fontSize = 13.sp,
                modifier = Modifier.clickable(onClick = onDeleteAll).padding(8.dp),
            )
            Text(
                if (expanded) "▾" else "▸",
                color = arcane.secondaryText, fontSize = 13.sp,
                modifier = Modifier.padding(start = 2.dp, end = 2.dp),
            )
        }
    }
}

/** scancore item row — status line + state-matched actions. */
@Composable
private fun ItemRow(
    item: DownloadItem,
    nested: Boolean,
    onPlay: () -> Unit,
    onRetry: () -> Unit,
    onNext: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onDelete: () -> Unit,
) {
    val arcane = LocalArcaneColors.current
    Row(
        Modifier.fillMaxWidth()
            .padding(start = if (nested) 40.dp else 16.dp, end = 16.dp, bottom = 6.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (nested) item.episodeTitle.ifEmpty { "Episode ${item.episode}" }
                    else "${item.title} · ${item.episodeTitle.ifEmpty { "Episode ${item.episode}" }}",
                    color = MaterialTheme.colorScheme.onBackground,
                    fontSize = 13.sp, fontWeight = FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (item.audio == "dub") {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "DUB",
                        color = Color(0xFF3EA6FF), fontSize = 9.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clip(RoundedCornerShape(4.dp))
                            .background(Color(0x1A3EA6FF)).padding(horizontal = 4.dp, vertical = 1.dp),
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            when (item.state) {
                "downloading" -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.fillMaxWidth(0.45f).height(4.dp).background(Color(0x33FFFFFF), RoundedCornerShape(2.dp))) {
                            Box(
                                Modifier.fillMaxHeight().fillMaxWidth(item.progressPct.coerceIn(0.01f, 1f))
                                    .background(YTRed, RoundedCornerShape(2.dp)),
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(
                            statusText(item),
                            color = arcane.secondaryText, fontSize = 12.sp,
                        )
                    }
                }
                "queued" -> {
                    Text(
                        if (DownloadManager.isWifiHolding(item)) "Waiting for Wi-Fi" else "Waiting",
                        color = arcane.secondaryText, fontSize = 12.sp,
                    )
                }
                "paused" -> {
                    Text(
                        "${(item.progressPct * 100).toInt()}% • Paused",
                        color = arcane.secondaryText, fontSize = 12.sp,
                    )
                }
                "failed" -> {
                    Text(
                        item.errorMsg.ifEmpty { "Failed" },
                        color = MaterialTheme.colorScheme.error, fontSize = 12.sp,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
                "done" -> {
                    Text(
                        "Saved ${relativeTime(item.createdAt)}${if (item.quality != "auto" && item.quality != "ask") " • ${item.quality}" else ""}",
                        color = arcane.secondaryText, fontSize = 12.sp,
                    )
                }
            }
        }
        // state-matched actions (scancore)
        when (item.state) {
            "downloading" -> {
                Text("⏸", color = arcane.secondaryText, fontSize = 15.sp,
                    modifier = Modifier.clickable(onClick = onPause).padding(8.dp))
            }
            "paused" -> {
                Text("▶", color = Color.White, fontSize = 15.sp,
                    modifier = Modifier.clickable(onClick = onResume).padding(8.dp))
            }
            "queued" -> {
                Text("↑", color = arcane.secondaryText, fontSize = 15.sp,
                    modifier = Modifier.clickable(onClick = onNext).padding(8.dp))
            }
            "failed" -> {
                Text("Retry", color = YTRed, fontSize = 12.5.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable(onClick = onRetry).padding(horizontal = 8.dp, vertical = 10.dp))
            }
            "done" -> {
                Text("Play", color = YTRed, fontSize = 12.5.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable(onClick = onPlay).padding(horizontal = 8.dp, vertical = 10.dp))
            }
        }
        Text(
            if (item.state == "downloading") "⏹" else "✕",
            color = arcane.secondaryText, fontSize = 14.sp,
            modifier = Modifier.clickable(onClick = onDelete).padding(8.dp),
        )
    }
}

@Composable
private fun StorageRail(free: Long, total: Long, sizeOnDisk: Long) {
    val arcane = LocalArcaneColors.current
    Column(Modifier.padding(horizontal = 16.dp).padding(top = 14.dp)) {
        Text("Storage", color = YTRed, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(8.dp))
        val usedFrac = if (total > 0) ((total - free).toFloat() / total).coerceIn(0f, 1f) else 0f
        Box(
            Modifier.fillMaxWidth().height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(Color(0x1FFFFFFF)),
        ) {
            Box(
                Modifier.fillMaxHeight().fillMaxWidth(usedFrac)
                    .clip(RoundedCornerShape(4.dp))
                    .background(
                        Brush.horizontalGradient(
                            listOf(YTRed.copy(alpha = 0.88f), YTRed.copy(alpha = 0.72f))
                        )
                    ),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "Used ${formatBytes(if (total > 0) total - free else 0)} of ${formatBytes(total)}" +
                (if (sizeOnDisk > 0) " • ARCANE downloads ${formatBytes(sizeOnDisk)}" else "") +
                " • Free ${formatBytes(free)}",
            color = arcane.secondaryText, fontSize = 12.sp,
        )
    }
}

/* ------------------------------------------------------------------ */

private fun computeSizeOnDisk(items: List<DownloadItem>): Long {
    var sum = 0L
    for (item in items) {
        when {
            item.kind == "file" && item.bytesTotal > 0 -> sum += item.bytesTotal
            item.kind == "hls" && item.segmentsTotal > 0 && item.state == "done" -> {
                sum += itemDirSize(item.id)
            }
            item.filePath.isNotEmpty() && item.state == "done" -> {
                sum += filePathSize(item.filePath)
            }
        }
    }
    return sum
}

private fun itemDirSize(itemId: String): Long = try {
    val dir = com.arcane.downloads.Files.itemDir(itemId)
    com.arcane.downloads.Files.fs.listRecursively(dir)
        .filter { com.arcane.downloads.Files.fs.metadata(it).isRegularFile }
        .sumOf { com.arcane.downloads.Files.sizeOf(it) }
} catch (_: Throwable) { 0L }

private fun filePathSize(path: String): Long = try {
    com.arcane.downloads.Files.sizeOf(path.toPath())
} catch (_: Throwable) { 0L }

fun formatBytes(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    val gb = bytes / (1024.0 * 1024 * 1024)
    if (gb >= 1.0) {
        val tenth = (gb * 10).roundToInt() / 10.0
        return "$tenth GB"
    }
    val mb = bytes / (1024.0 * 1024)
    if (mb >= 1.0) return "${mb.roundToInt()} MB"
    return "${(bytes / 1024.0).roundToInt()} KB"
}

fun relativeTime(ts: Long): String {
    if (ts <= 0) return "just now"
    val diff = (com.arcane.core.store.nowMs() - ts) / 1000
    return when {
        diff < 60 -> "just now"
        diff < 3600 -> "${diff / 60}m ago"
        diff < 86400 -> "${diff / 3600}h ago"
        else -> "${diff / 86400}d ago"
    }
}

fun statusText(item: DownloadItem): String {
    val pct = (item.progressPct * 100).toInt()
    val speed = if (item.speedBps > 0) " • ${formatBytes(item.speedBps)}/s" else ""
    val eta = if (item.etaSec > 0) " • ${etaLabel(item.etaSec)} left" else ""
    return "$pct%$speed$eta"
}

private fun etaLabel(sec: Long): String = when {
    sec < 60 -> "${sec}s"
    sec < 3600 -> "${sec / 60}m"
    else -> "${sec / 3600}h"
}
