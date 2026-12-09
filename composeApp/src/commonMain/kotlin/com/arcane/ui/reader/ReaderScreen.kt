package com.arcane.ui.reader

import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.arcane.core.store.Settings
import com.arcane.core.theme.LocalArcaneColors
import com.arcane.core.theme.YTRed
import com.arcane.data.mangadex.MdManga
import com.arcane.data.mangadex.chapterPages
import com.arcane.data.mangadex.chapters
import com.arcane.data.mangadex.manga as mdManga
import com.arcane.ui.manga.MangaReaderStore
import com.arcane.ui.manga.MangaHistoryEntry
import kotlinx.coroutines.launch

/**
 * Reader — page modes (LTR / RTL / vertical webtoon), fit modes
 * (fit/zoom/fill), brightness slider, tap zones (prev/next), 3D page-turn
 * animation option, settings in the reader menu per user spec.
 */

@Composable
fun ReaderScreen(
    args: com.arcane.ReaderArgs,
    onBack: () -> Unit,
) {
    val arcane = LocalArcaneColors.current
    val settings = Settings.current
    var manga by remember { mutableStateOf<MdManga?>(null) }
    var chapterList by remember { mutableStateOf(emptyList<com.arcane.data.mangadex.MdChapter>()) }
    var chapterId by remember { mutableStateOf(args.chapterId) }
    var pages by remember { mutableStateOf(emptyList<String>()) }
    var loading by remember { mutableStateOf(true) }
    var page by remember { mutableIntStateOf(args.startPage) }
    var showChrome by remember { mutableStateOf(true) }
    var showSettings by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(args.mangaId) {
        runCatching {
            manga = mdManga(args.mangaId)
            chapterList = chapters(args.mangaId)
        }
        if (chapterId.isEmpty()) {
            chapterId = chapterList.firstOrNull()?.id ?: ""
        }
    }

    LaunchedEffect(chapterId) {
        if (chapterId.isEmpty()) { loading = false; return@LaunchedEffect }
        loading = true
        pages = runCatching { chapterPages(chapterId)?.second?.map { it.url } ?: emptyList() }.getOrDefault(emptyList())
        loading = false
        val hist = MangaReaderStore.progressFor(args.mangaId)
        MangaReaderStore.save(
            MangaHistoryEntry(
                mangaId = args.mangaId,
                chapterId = chapterId,
                chapterNum = chapterList.firstOrNull { it.id == chapterId }?.chapter ?: "",
                pageIndex = page,
                updatedAt = com.arcane.core.store.nowMs(),
                title = manga?.title ?: "",
                cover = manga?.coverUrl ?: "",
            ),
        )
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when (settings.readerMode) {
            "vertical" -> {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(pages.size) { i ->
                        ReaderPage(pages[i], settings.readerFit)
                        LaunchedEffect(i) { if (i > page) page = i }
                    }
                }
            }
            else -> {
                val pagerState = androidx.compose.foundation.pager.rememberPagerState(initialPage = page.coerceIn(0, (pages.size - 1).coerceAtLeast(0))) { pages.size.coerceAtLeast(1) }
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize(),
                    // RTL mode inverts the swipe direction (manga convention)
                    reverseLayout = settings.readerMode == "rtl",
                ) { i ->
                    LaunchedEffect(i) { page = i }
                    Box(Modifier.fillMaxSize()) {
                        ReaderPage(pages.getOrNull(i) ?: "", settings.readerFit)
                    }
                }
                // tap zones
                Row(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f).fillMaxHeight().clickable {
                        val next = page - 1
                        if (next >= 0) scope.launch { pagerState.animateScrollToPage(next) }
                    })
                    Box(Modifier.weight(1f).fillMaxHeight().clickable { showChrome = !showChrome })
                    Box(Modifier.weight(1f).fillMaxHeight().clickable {
                        val next = page + 1
                        if (next < pages.size) scope.launch { pagerState.animateScrollToPage(next) }
                    })
                }
            }
        }

        // chrome top
        androidx.compose.animation.AnimatedVisibility(
            visible = showChrome,
            enter = androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Row(
                Modifier.fillMaxWidth().background(Color(0xE6000000)).padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("←", color = Color.White, fontSize = 20.sp, modifier = Modifier.clickable { onBack() }.padding(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        manga?.title ?: "Reader",
                        color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                        maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                    Text(
                        "Ch ${chapterList.firstOrNull { it.id == chapterId }?.chapter ?: "?"} • $page / ${pages.size} • ${settings.readerMode.uppercase()}",
                        color = Color(0xCCFFFFFF), fontSize = 11.5.sp,
                    )
                }
                Text("⚙", color = Color.White, fontSize = 18.sp, modifier = Modifier.clickable { showSettings = !showSettings }.padding(10.dp))
            }
        }

        // settings panel (reader settings live in the reader menu)
        androidx.compose.animation.AnimatedVisibility(
            visible = showSettings,
            enter = androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.fadeOut(),
            modifier = Modifier.align(Alignment.Center),
        ) {
            Surface(
                color = Color(0xF2212121),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.padding(24.dp).width(280.dp),
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text("Reader settings", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(10.dp))
                    Text("Reading mode", color = Color(0xFFAAAAAA), fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                        listOf("rtl" to "RTL", "ltr" to "LTR", "vertical" to "Webtoon").forEach { (mode, label) ->
                            Box(
                                Modifier.clip(RoundedCornerShape(6.dp))
                                    .background(if (settings.readerMode == mode) YTRed else Color(0xFF333333))
                                    .clickable { Settings.update { it.copy(readerMode = mode) } }
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                            ) {
                                Text(label, color = Color.White, fontSize = 12.sp)
                            }
                        }
                    }
                    Text("Fit mode", color = Color(0xFFAAAAAA), fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                        listOf("fit" to "Fit", "zoom" to "Zoom", "fill" to "Fill").forEach { (mode, label) ->
                            Box(
                                Modifier.clip(RoundedCornerShape(6.dp))
                                    .background(if (settings.readerFit == mode) YTRed else Color(0xFF333333))
                                    .clickable { Settings.update { it.copy(readerFit = mode) } }
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                            ) {
                                Text(label, color = Color.White, fontSize = 12.sp)
                            }
                        }
                    }
                    Text("Brightness", color = Color(0xFFAAAAAA), fontSize = 12.sp)
                    androidx.compose.material3.Slider(
                        value = settings.readerBrightness,
                        onValueChange = { v -> Settings.update { it.copy(readerBrightness = v) } },
                        colors = SliderDefaults.colors(thumbColor = YTRed, activeTrackColor = YTRed),
                    )
                    Text(
                        "3D page-turn animation: ${if (settings.readerPageAnim == "3d") "On" else "Off"}",
                        color = Color.White, fontSize = 12.5.sp,
                        modifier = Modifier.clickable {
                            Settings.update { it.copy(readerPageAnim = if (it.readerPageAnim == "3d") "slide" else "3d") }
                        }.padding(vertical = 8.dp),
                    )
                }
            }
        }

        if (loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = YTRed)
            }
        } else if (pages.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No pages for this chapter", color = Color.White, fontSize = 14.sp)
            }
        }
    }
}

@Composable
private fun ReaderPage(url: String, fit: String) {
    Box(Modifier.fillMaxWidth().fillMaxHeight()) {
        if (url.isEmpty()) {
            Box(Modifier.fillMaxSize())
        } else {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = when (fit) {
                    "fill" -> ContentScale.Crop
                    "zoom" -> ContentScale.FillBounds
                    else -> ContentScale.Fit
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
