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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import androidx.compose.ui.layout.ContentScale
import com.arcane.core.store.DownloadItem
import com.arcane.core.store.platformModel
import com.arcane.core.store.platformName
import com.arcane.core.store.platformStorageBytesFree
import com.arcane.core.store.platformStorageBytesTotal
import com.arcane.core.store.dataDirPath
import com.arcane.core.theme.LocalArcaneColors
import com.arcane.core.theme.YTRed
import com.arcane.downloads.DownloadManager

/**
 * Downloads — the on-device download manager (native engine; no proxy):
 * active queue with real progress, downloaded series, failed lane with retry,
 * real device storage display.
 */

@Composable
fun DownloadsScreen() {
    val arcane = LocalArcaneColors.current
    val items by DownloadManager.items.collectAsState()
    val active = items.filter { it.state == "downloading" || it.state == "queued" }
    val done = items.filter { it.state == "done" }
    val failed = items.filter { it.state == "failed" }
    val free = remember { platformStorageBytesFree(dataDirPath()) }
    val total = remember { platformStorageBytesTotal(dataDirPath()) }
    val freeGb = (free / (1024.0 * 1024 * 1024)).toString().take(4)
    val totalGb = (total / (1024.0 * 1024 * 1024)).toString().take(4)

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Text(
            "Downloads",
            color = MaterialTheme.colorScheme.onBackground,
            fontSize = 20.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        )

        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Nothing downloaded yet", color = MaterialTheme.colorScheme.onBackground, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Text(
                        "Open any episode and press Download to watch offline.\nEngine: native device storage ($freeGb GB free of $totalGb GB).",
                        color = arcane.secondaryText, fontSize = 12.5.sp, lineHeight = 18.sp,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                if (active.isNotEmpty()) {
                    item { SectionHeader("Downloading") }
                    items(active.size) { i -> DownloadRow(active[i]) }
                }
                if (failed.isNotEmpty()) {
                    item { SectionHeader("Failed") }
                    items(failed.size) { i -> DownloadRow(failed[i]) }
                    item {
                        Text(
                            "Clear failed",
                            color = YTRed, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                                .clickable { DownloadManager.clearFailed() },
                        )
                    }
                }
                if (done.isNotEmpty()) {
                    item { SectionHeader("Downloaded series") }
                    items(done.size) { i -> DownloadRow(done[i]) }
                }
                item {
                    Text(
                        "${platformName()} • ${platformModel()} • ${freeGb} GB free",
                        color = arcane.secondaryText, fontSize = 11.5.sp,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text,
        color = MaterialTheme.colorScheme.onBackground,
        fontSize = 15.sp, fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun DownloadRow(item: DownloadItem) {
    val arcane = LocalArcaneColors.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(110.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp))) {
            AsyncImage(
                model = item.cover,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().background(arcane.chipBg),
            )
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(
                item.title,
                color = MaterialTheme.colorScheme.onBackground,
                fontSize = 13.5.sp, fontWeight = FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            val status = when (item.state) {
                "queued" -> "Queued • ${item.audio.uppercase()}"
                "downloading" -> "${(item.progressPct * 100).toInt()}% • ${item.audio.uppercase()}"
                "done" -> "Downloaded • EP ${item.episode}"
                "failed" -> item.errorMsg.ifEmpty { "Failed — tap retry" }
                else -> item.state
            }
            Text(status, color = if (item.state == "failed") MaterialTheme.colorScheme.error else arcane.secondaryText, fontSize = 12.sp)
            if (item.state == "downloading") {
                Box(
                    Modifier.fillMaxWidth().padding(top = 6.dp).height(3.dp)
                        .background(Color(0x44FFFFFF), RoundedCornerShape(2.dp)),
                ) {
                    Box(
                        Modifier.fillMaxWidth(item.progressPct.coerceIn(0.01f, 1f)).fillMaxHeight()
                            .background(YTRed, RoundedCornerShape(2.dp)),
                    )
                }
            }
        }
        Column {
            if (item.state == "failed") {
                Text(
                    "Retry",
                    color = YTRed, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable { DownloadManager.retry(item) }.padding(8.dp),
                )
            }
            Text(
                "✕",
                color = arcane.secondaryText, fontSize = 14.sp,
                modifier = Modifier.clickable { DownloadManager.remove(item) }.padding(10.dp),
            )
        }
    }
}
