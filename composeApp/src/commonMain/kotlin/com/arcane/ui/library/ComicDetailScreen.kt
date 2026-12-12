package com.arcane.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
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
import com.arcane.core.store.ComicLibrary
import com.arcane.core.store.nowMs
import com.arcane.core.theme.LocalArcaneColors
import com.arcane.data.comick.ComickChapter
import com.arcane.data.comick.ComickEntry
import com.arcane.data.comick.chapters as comickChapters
import com.arcane.data.comick.details as comickDetails
import com.arcane.ui.components.LocalToast
import com.arcane.ui.components.WebIcon
import com.arcane.ui.components.rememberScrollHide
import com.arcane.ui.manga.MangaDl
import com.arcane.ui.manga.MangaDlEntry

/**
 * Comic / manga / manhwa detail — the Comick series page behind the
 * scancore catalogue. 2:3 cover, metadata row, save-to-library (the
 * scancore Library feed), chapter list with per-chapter offline download
 * (chapters mirrored on MangaDex download through the shared engine).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ComicDetailScreen(
    hid: String,
    onBack: () -> Unit,
    onOpenReader: (String, String) -> Unit,   // (seriesId "ck:<hid>", chapterHid)
) {
    val arcane = LocalArcaneColors.current
    val toast = LocalToast.current
    val listState = rememberLazyListState()
    val hideState = rememberScrollHide(listState)

    var entry by remember { mutableStateOf<ComickEntry?>(null) }
    var chs by remember { mutableStateOf<List<ComickChapter>?>(null) }
    var error by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    var detailRetry by remember { mutableIntStateOf(0) }
    var descOpen by remember { mutableStateOf(false) }

    val seriesId = "comick:$hid"
    val saved = remember(tick) { ComicLibrary.get(seriesId) }
    val progress = remember(tick) {
        com.arcane.ui.manga.MangaReaderStore.progressFor("comick:$hid")
    }

    LaunchedEffect(hid, detailRetry) {
        error = false
        entry = comickDetails(hid)
        if (entry == null) error = true
    }
    LaunchedEffect(hid) {
        chs = comickChapters(hid, lang = "en", maxChapters = 1000)
    }

    fun toggleLibrary() {
        val e = entry ?: return
        if (saved != null) {
            ComicLibrary.remove(seriesId)
            toast.show("Removed from your library")
        } else {
            ComicLibrary.upsert(
                com.arcane.core.store.ComicLibraryEntry(
                    seriesId = seriesId,
                    media = when (e.type) {
                        "Manga" -> "manga"
                        "Manhwa" -> "manhwa"
                        else -> "comic"
                    },
                    type = e.type,
                    title = e.title,
                    altTitles = e.altTitles.take(6),
                    cover = e.cover,
                    category = "reading",
                    addedAt = nowMs(),
                    knownLatest = e.lastChapter,
                ),
            )
            toast.show("Added to your library")
        }
        tick++
    }

    fun downloadChapter(ch: ComickChapter) {
        val e = entry ?: return
        // every chapter downloads in-app: MangaDex mirror when one exists,
        // Comick's own md_images otherwise (the engine detects the Comick
        // source from the mangaId prefix)
        MangaDl.enqueueAll(
            listOf(
                MangaDlEntry(
                    key = "ck:$hid:${ch.hid}",
                    mangaId = "comick:$hid",
                    mangaTitle = e.title,
                    cover = e.cover,
                    chapterId = ch.hid,
                    chapter = ch.chapter ?: "",
                ),
            ),
        )
        toast.show("Downloading chapter ${ch.chapter ?: ""}")
        tick++
    }

    Column(Modifier.fillMaxSize().background(arcane.bg)) {
        // ---- header (status-bar aware — the old build drew the back chevron
        //      and "Add to library" up under the clock: "goes above of the top side") ----
        Row(
            Modifier.fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(40.dp).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
                WebIcon("chevron-left", size = 22.dp, color = arcane.text)
            }
            Text(
                entry?.title ?: "Series",
                color = arcane.text,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(end = 8.dp),
            )
            Box(
                Modifier.clip(RoundedCornerShape(100.dp))
                    .background(if (saved != null) arcane.brand else arcane.surface)
                    .clickable { toggleLibrary() }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                Text(
                    if (saved != null) "In library" else "Add to library",
                    color = if (saved != null) arcane.brandText else arcane.text,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        when {
            entry == null && !error -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = arcane.text, strokeWidth = 2.dp, modifier = Modifier.size(36.dp))
                }
            }
            error -> {
                Column(
                    Modifier.fillMaxSize().padding(40.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    WebIcon("wifi-off", size = 30.dp, color = arcane.text2)
                    Text("Couldn't load this series", color = arcane.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 12.dp))
                    Text(
                        "Comick's catalogue is unreachable right now.",
                        color = arcane.text2, fontSize = 13.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Text(
                        "Retry",
                        color = arcane.brandText,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .padding(top = 16.dp)
                            .clip(RoundedCornerShape(100.dp))
                            .background(arcane.brand)
                            .clickable { detailRetry++ }
                            .padding(horizontal = 22.dp, vertical = 10.dp),
                    )
                }
            }
            else -> {
                val e = entry!!
                LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 110.dp)) {
                    // ---- hero: 2:3 cover + meta ----
                    item {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                            AsyncImage(
                                e.cover,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.width(120.dp).aspectRatio(2f / 3f)
                                    .clip(RoundedCornerShape(12.dp)).background(arcane.surface),
                            )
                            Column(Modifier.padding(start = 14.dp).weight(1f)) {
                                Text(
                                    e.title,
                                    color = arcane.text,
                                    fontSize = 19.sp,
                                    fontWeight = FontWeight.Bold,
                                    lineHeight = 23.sp,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val meta = listOf(
                                    e.type.ifBlank { null },
                                    e.status.ifBlank { null },
                                    e.year.takeIf { it > 0 }?.toString(),
                                    if (e.chapterCount > 0) "${e.chapterCount} chapters" else null,
                                ).filterNotNull()
                                if (meta.isNotEmpty()) {
                                    Text(
                                        meta.joinToString(" · "),
                                        color = arcane.text2,
                                        fontSize = 13.sp,
                                        modifier = Modifier.padding(top = 6.dp),
                                    )
                                }
                                if (e.rating.isNotBlank()) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(top = 6.dp),
                                    ) {
                                        WebIcon("thumbs-up", size = 13.dp, color = arcane.text2)
                                        Text(
                                            " ${e.rating} rating",
                                            color = arcane.text2,
                                            fontSize = 13.sp,
                                        )
                                    }
                                }
                                if (progress != null && progress.chapterId.isNotBlank()) {
                                    Text(
                                        "Reading chapter ${progress.chapterNumber.ifEmpty { "…" }}",
                                        color = arcane.brand,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(top = 8.dp)
                                            .clickable { onOpenReader("comick:$hid", progress.chapterId) },
                                    )
                                }
                            }
                        }
                    }
                    // ---- description ----
                    if (e.description.isNotBlank()) {
                        item {
                            Text(
                                e.description,
                                color = arcane.text2,
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                                maxLines = if (descOpen) Int.MAX_VALUE else 4,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                                    .clickable { descOpen = !descOpen },
                            )
                        }
                    }
                    // ---- genres ----
                    if (e.genres.isNotEmpty()) {
                        item {
                            Text(
                                e.genres.take(10).joinToString("  ") { "#${it.replace(" ", "")}" },
                                color = arcane.brand,
                                fontSize = 12.sp,
                                lineHeight = 17.sp,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                            )
                        }
                    }
                    // ---- chapters header ----
                    item {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "Chapters",
                                color = arcane.text,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                when (val c = chs) {
                                    null -> "…"
                                    else -> "${c.size}"
                                },
                                color = arcane.text2,
                                fontSize = 13.sp,
                            )
                        }
                    }
                    when (val list = chs) {
                        null -> item {
                            Row(
                                Modifier.fillMaxWidth().padding(24.dp),
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                CircularProgressIndicator(color = arcane.text, strokeWidth = 2.dp, modifier = Modifier.size(30.dp))
                            }
                        }
                        else -> {
                            if (list.isEmpty()) {
                                item {
                                    Text(
                                        "No chapters found for this series yet.",
                                        color = arcane.text2,
                                        fontSize = 13.sp,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                    )
                                }
                            } else {
                                items(list.take(100), key = { it.hid }) { ch ->
                                    ChapterRow(
                                        ch = ch,
                                        isRead = progress?.chapterId == ch.hid,
                                        offline = MangaDl.isOffline("comick:$hid", ch.hid),
                                        downloading = MangaDl.queuedFor("comick:$hid").contains(ch.hid),
                                        onOpen = { onOpenReader("comick:$hid", ch.hid) },
                                        onDownload = { downloadChapter(ch) },
                                    )
                                }
                                if (list.size > 100) {
                                    item {
                                        Text(
                                            "Showing the first 100 of ${list.size} chapters",
                                            color = arcane.text2,
                                            fontSize = 12.sp,
                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChapterRow(
    ch: ComickChapter,
    isRead: Boolean,
    offline: Boolean,
    downloading: Boolean,
    onOpen: () -> Unit,
    onDownload: () -> Unit,
) {
    val arcane = LocalArcaneColors.current
    val title = buildString {
        append("Chapter ${ch.chapter ?: "—"}")
        ch.volume?.takeIf { it.isNotBlank() }?.let { append(" · Vol. $it") }
        ch.title?.takeIf { it.isNotBlank() }?.let { append(" · $it") }
    }
    val meta = listOfNotNull(ch.group, ch.createdAt?.take(10)).joinToString(" · ")
    Row(
        Modifier.fillMaxWidth().combinedClickable(onClick = onOpen, onLongClick = onDownload)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                color = if (isRead) arcane.text2 else arcane.text,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (meta.isNotBlank()) {
                Text(meta, color = arcane.text2, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 1.dp))
            }
        }
        if (offline) {
            Text(
                "Offline",
                color = arcane.brand,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(end = 8.dp),
            )
        }
        // download button on EVERY chapter — "Web only" is gone: chapters
        // without a MangaDex mirror download through Comick's md_images and
        // open in the reader in-app either way
        Box(
            Modifier.size(36.dp).clip(RoundedCornerShape(100.dp))
                .clickable(onClick = onDownload),
            contentAlignment = Alignment.Center,
        ) {
            WebIcon(
                if (downloading) "refresh" else if (offline) "check" else "download",
                size = 18.dp,
                color = if (offline) arcane.brand else arcane.text,
            )
        }
    }
}
