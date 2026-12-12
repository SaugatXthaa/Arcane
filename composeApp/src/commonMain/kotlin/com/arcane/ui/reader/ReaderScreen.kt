package com.arcane.ui.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.arcane.core.i18n.I18n
import com.arcane.core.store.ComicLibrary
import com.arcane.core.store.Settings
import com.arcane.core.store.nowMs
import com.arcane.core.theme.LocalArcaneColors
import com.arcane.data.mangadex.MdChapter
import com.arcane.data.mangadex.MdManga
import com.arcane.data.mangadex.chapterPages
import com.arcane.data.mangadex.chapters as mdChapters
import com.arcane.data.mangadex.manga as mdManga
import com.arcane.ui.components.WebIcon
import com.arcane.ui.manga.MANGA_DEFAULT_SOURCE
import com.arcane.ui.manga.MangaDl
import com.arcane.ui.manga.MangaHistoryEntry
import com.arcane.ui.manga.MangaReaderStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.time.TimeSource

/**
 * Reader — 1:1 port of the web manga reader (app/manga/read/page.tsx +
 * CurlReader.tsx + ClassicReader.tsx).
 *
 * Full-screen black shell with the sticky black/85 top bar (back chevron,
 * "{title} — Chapter {n}", "{page+1} / {total}" counter). Pages come from the
 * MangaDex at-home server; downloaded chapters flip the "offline ·" badge via
 * the manga dl store. Modes follow settings.mangaPageTurn:
 *   · curl (default) — drag-to-curl 3D page flip with fold geometry, tap
 *     zones, live RTL/LTR pill, auto-turn and e-ink grayscale
 *   · paged — swipe (18% width, RTL-aware) + HUD zoom +/− + page scrubber
 *   · scroll/webtoon — vertical strip with mangaGap gaps, scroll-spy
 *     progress and the end-of-chapter Close row
 * Resume opens at the saved manga-history page; closing writes progress back
 * (skipped in incognito).
 */

/** grayscale(1) contrast(1.08) — luminance coefficients scaled + contrast offset. */
private val EINK_MATRIX = ColorMatrix(
    floatArrayOf(
        0.2296f, 0.7724f, 0.0780f, 0f, -10.2f,
        0.2296f, 0.7724f, 0.0780f, 0f, -10.2f,
        0.2296f, 0.7724f, 0.0780f, 0f, -10.2f,
        0f, 0f, 0f, 1f, 0f,
    ),
)

@Composable
fun ReaderScreen(
    args: com.arcane.ui.ReaderArgs,
    onBack: () -> Unit,
) {
    val arcane = LocalArcaneColors.current
    val settings = Settings.current
    val lang = settings.language
    val eInk = settings.mangaEInk
    val mode = settings.mangaPageTurn

    var manga by remember { mutableStateOf<MdManga?>(null) }
    var chapterList by remember { mutableStateOf<List<MdChapter>>(emptyList()) }
    var chapterId by remember { mutableStateOf(args.chapterId) }
    var pages by remember { mutableStateOf<List<String>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var offline by remember { mutableStateOf(false) }
    var page by remember { mutableIntStateOf(0) }
    var resumeIndex by remember { mutableIntStateOf(-1) }
    var reloadKey by remember { mutableIntStateOf(0) }
    var hud by remember { mutableStateOf(true) }
    var isRTL by remember { mutableStateOf(settings.mangaReadingDirection == "rtl") }
    var zoom by remember { mutableFloatStateOf(1f) }

    /* deep links (MyListScreen / results) open the reader with an empty chapter */
    LaunchedEffect(chapterList) {
        if (chapterId.isEmpty() && chapterList.isNotEmpty()) chapterId = chapterList.first().id
    }

    LaunchedEffect(args.mangaId) {
        if (args.mangaId.isEmpty()) return@LaunchedEffect
        runCatching {
            if (args.mangaId.startsWith("comick:")) {
                // Comick catalogue series (scancore lane) — chapters come from
                // /comic/<hid>/chapters and pages resolve through mdid/at-home
                // or Comick's own md_images
                val hid = args.mangaId.removePrefix("comick:")
                val entry = com.arcane.data.comick.details(hid)
                manga = entry?.let {
                    MdManga(
                        id = args.mangaId,
                        title = it.title,
                        coverUrl = it.cover,
                        altTitles = it.altTitles,
                    )
                }
                val lang = I18n.mangaLangsFor(settings.language).firstOrNull() ?: "en"
                val fetched = com.arcane.data.comick.chapters(hid, lang = lang, maxChapters = 1000)
                chapterList = fetched.orEmpty().map {
                    MdChapter(
                        id = it.hid,
                        chapter = it.chapter,
                        title = it.title,
                        translatedLanguage = it.lang,
                        scanlationGroup = it.group,
                    )
                }
            } else {
                manga = mdManga(args.mangaId)
                chapterList = mdChapters(args.mangaId, I18n.mangaLangsFor(settings.language).first())
            }
        }
    }

    LaunchedEffect(chapterId, reloadKey) {
        if (chapterId.isEmpty()) {
            loading = false
            return@LaunchedEffect
        }
        loading = true
        error = null
        offline = false
        pages = emptyList()
        // REAL offline first: a downloaded chapter loads its stored page
        // images straight from disk (no network at all) — the v3.33 build
        // only measured bytes, so this path never actually existed
        val stored = if (MangaDl.isOffline(args.mangaId, chapterId)) {
            com.arcane.ui.manga.MangaDlEngine.localPagePaths(args.mangaId, chapterId)
        } else emptyList()
        val urls: List<String> = if (stored.isNotEmpty()) {
            stored
        } else if (args.mangaId.startsWith("comick:")) {
            // title + chapter number unlock the MangaDex-match fallback lane
            // (Comick now gates md_images for many series — verified live)
            val comickChapter = com.arcane.data.comick.ComickChapter(hid = chapterId)
            val knownNum = chapterList.firstOrNull { it.id == chapterId }?.chapter
                ?: comickChapter.chapter
            val resolved = runCatching {
                com.arcane.data.comick.chapterPages(
                    comickChapter.copy(chapter = knownNum ?: comickChapter.chapter),
                    fallbackTitle = manga?.title,
                    fallbackLang = I18n.mangaLangsFor(settings.language).firstOrNull() ?: "en",
                )
            }.getOrNull()
            resolved?.map { it.url } ?: emptyList()
        } else {
            val fetched = runCatching { chapterPages(chapterId) }.getOrNull()
            fetched?.second?.map { it.url } ?: emptyList()
        }
        if (urls.isEmpty()) {
            error = "Failed to load chapter"
            loading = false
            return@LaunchedEffect
        }
        pages = urls
        offline = MangaDl.isOffline(args.mangaId, chapterId)
        val hist = MangaReaderStore.progressFor(args.mangaId)
        val histPage = if (hist != null && hist.chapterId == chapterId) hist.page else 0
        page = maxOf(histPage, args.startPage).coerceIn(0, urls.size - 1)
        resumeIndex = page
        loading = false
    }

    fun saveProgress(p: Int) {
        if (args.mangaId.isEmpty() || chapterId.isEmpty() || pages.isEmpty()) return
        if (settings.mangaIncognito) return
        MangaReaderStore.save(
            MangaHistoryEntry(
                id = args.mangaId,
                title = manga?.title ?: args.mangaId,
                cover = manga?.coverUrl ?: "",
                chapterId = chapterId,
                chapterNumber = chapterList.firstOrNull { it.id == chapterId }?.chapter ?: "",
                page = p,
                total = pages.size,
                updatedAt = nowMs(),
                sourceId = MANGA_DEFAULT_SOURCE,
            ),
        )
        // Library sync — scancore keeps reading progress on the library row,
        // so the Library tab's progress bar and "Chapter N" subtitle stay live
        if (args.mangaId.startsWith("comick:")) {
            val ch = chapterList.firstOrNull { it.id == chapterId }
            val num = ch?.chapter?.toFloatOrNull() ?: -1f
            val completed = p >= pages.size - 1
            runCatching {
                ComicLibrary.saveProgress(
                    seriesId = args.mangaId,
                    unitKey = chapterId,
                    unitTitle = "Chapter ${ch?.chapter ?: ""}",
                    unitNumber = num,
                    percent = (p + 1f) / pages.size,
                    completed = completed,
                    media = when (ComicLibrary.get(args.mangaId)?.type) {
                        "Manga" -> "manga"
                        "Manhwa" -> "manhwa"
                        else -> "comic"
                    },
                    title = manga?.title ?: "",
                    cover = manga?.coverUrl ?: "",
                )
                // opening a chapter clears its "+N new chapters" badge
                ComicLibrary.markRead(args.mangaId)
            }
        }
    }

    val saver = rememberUpdatedState { saveProgress(page) }
    DisposableEffect(Unit) { onDispose { saver.value() } }

    val idx = chapterList.indexOfFirst { it.id == chapterId }
    val next = if (idx >= 0 && idx < chapterList.size - 1) chapterList[idx + 1] else null
    val total = pages.size
    val title2 = (manga?.title?.takeIf { it.isNotEmpty() } ?: I18n.t(lang, "manga_title")) +
        (currentChapterLabel(chapterList, chapterId, lang))

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when (mode) {
            "paged" -> PagedSurface(
                pages = pages,
                index = page,
                zoom = zoom,
                isRTL = isRTL,
                eInk = eInk,
                tapZones = settings.mangaTapZones,
                onPage = { page = it },
                onToggleHud = { hud = !hud },
            )
            "scroll", "webtoon" -> ScrollSurface(
                pages = pages,
                index = page,
                startIndex = resumeIndex,
                title = title2,
                gapDp = settings.mangaGap,
                eInk = eInk,
                onPage = { page = it },
                onToggleHud = { hud = !hud },
                onClose = {
                    saveProgress(pages.size - 1)
                    onBack()
                },
            )
            else -> CurlSurface(
                pages = pages,
                index = page,
                isRTL = isRTL,
                eInk = eInk,
                tapZones = settings.mangaTapZones,
                autoTurnSec = settings.mangaAutoTurnSec,
                onPage = { page = it },
                onToggleHud = { hud = !hud },
                onToggleRtl = { isRTL = !isRTL },
            )
        }

        /* sticky top bar — black/85 */
        Row(
            Modifier
                .fillMaxWidth()
                .background(Color(0xD9000000))
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(100.dp))
                    .clickable {
                        saveProgress(page)
                        onBack()
                    },
                contentAlignment = Alignment.Center,
            ) {
                WebIcon("chevron-left", size = 22.dp, color = Color.White)
            }
            Text(
                title2,
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            )
            Text(
                (if (offline) "offline · " else "") + if (total > 0) "${page + 1} / $total" else "",
                color = Color(0xB3FFFFFF),
                fontSize = 11.sp,
            )
        }

        /* HUD — page scrubber (+ RTL pill / zoom) for curl & paged */
        AnimatedVisibility(
            visible = hud && total > 0 && (mode == "curl" || mode == "paged"),
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color(0x00000000), Color(0xD9000000))))
                    .padding(horizontal = 20.dp, vertical = 16.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (mode == "curl") {
                        Text(
                            if (isRTL) "RTL" else "LTR",
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(100.dp))
                                .border(0.5.dp, Color(0x66FFFFFF), RoundedCornerShape(100.dp))
                                .clickable { isRTL = !isRTL }
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    if (mode == "paged") {
                        Text(
                            "+",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(100.dp))
                                .border(0.5.dp, Color(0x66FFFFFF), RoundedCornerShape(100.dp))
                                .clickable { zoom = (zoom + 0.25f).coerceAtMost(3f) }
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "−",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(100.dp))
                                .border(0.5.dp, Color(0x66FFFFFF), RoundedCornerShape(100.dp))
                                .clickable { zoom = (zoom - 0.25f).coerceAtLeast(1f) }
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Slider(
                    value = (page + 1).toFloat().coerceIn(1f, total.toFloat()),
                    onValueChange = { v -> page = (v.toInt() - 1).coerceIn(0, total - 1) },
                    valueRange = 1f..total.toFloat(),
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = Color.White,
                        inactiveTrackColor = Color(0x40FFFFFF),
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { contentDescription = "Page scrubber" },
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("1", color = Color(0xB3FFFFFF), fontSize = 11.sp)
                    Text("${page + 1} / $total", color = Color(0xB3FFFFFF), fontSize = 11.sp)
                    Text("$total", color = Color(0xB3FFFFFF), fontSize = 11.sp)
                }
            }
        }

        if (loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(
                        color = Color(0x99FFFFFF),
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(26.dp),
                    )
                    Text(I18n.t(lang, "manga_loading"), color = Color(0x99FFFFFF), fontSize = 13.sp)
                }
            }
        } else if (error != null) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Column(
                    Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(arcane.surface)
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        error ?: "",
                        color = Color(0xB3FFFFFF),
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            I18n.t(lang, "common_retry"),
                            color = arcane.text,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clip(RoundedCornerShape(100.dp))
                                .background(arcane.surface2)
                                .clickable { reloadKey++ }
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                        if (next != null) {
                            Text(
                                "Try next chapter",
                                color = arcane.text,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(100.dp))
                                    .background(arcane.surface2)
                                    .clickable {
                                        zoom = 1f
                                        chapterId = next.id
                                    }
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun currentChapterLabel(chapterList: List<MdChapter>, chapterId: String, lang: String): String {
    val c = chapterList.firstOrNull { it.id == chapterId } ?: return ""
    return " — ${I18n.t(lang, "manga_chapter")} ${c.chapter ?: "?"}"
}

/* ==================== curl mode (3D page flip) ==================== */

@Composable
private fun CurlSurface(
    pages: List<String>,
    index: Int,
    isRTL: Boolean,
    eInk: Boolean,
    tapZones: Boolean,
    autoTurnSec: Int,
    onPage: (Int) -> Unit,
    onToggleHud: () -> Unit,
    onToggleRtl: () -> Unit,
) {
    val scope = rememberCoroutineScope()

    // flip machinery
    var phase by remember { mutableStateOf("idle") } // idle|drag|anim
    var fold by remember { mutableFloatStateOf(0f) }
    var leafUrl by remember { mutableStateOf<String?>(null) }
    var underUrl by remember { mutableStateOf<String?>(null) }
    var dir by remember { mutableIntStateOf(1) }
    var showHint by remember { mutableStateOf(true) }

    // drag bookkeeping
    var dragX0 by remember { mutableFloatStateOf(0f) }
    var dragY0 by remember { mutableFloatStateOf(0f) }
    var dragLastX by remember { mutableFloatStateOf(0f) }
    var dragLastY by remember { mutableFloatStateOf(0f) }
    var dragActive by remember { mutableStateOf(false) }
    var startMark by remember { mutableStateOf(TimeSource.Monotonic.markNow()) }
    var boxW by remember { mutableIntStateOf(0) }

    // params stay fresh inside the gesture closure
    val curPages by rememberUpdatedState(pages)
    val curIndex by rememberUpdatedState(index)
    val curRTL by rememberUpdatedState(isRTL)
    val curTapZones by rememberUpdatedState(tapZones)
    val curEInk by rememberUpdatedState(eInk)
    val curOnPage by rememberUpdatedState(onPage)
    val curOnToggleHud by rememberUpdatedState(onToggleHud)

    fun cornerOff() {
        showHint = false
        scope.launch {
            delay(8000)
            showHint = true
        }
    }

    fun resetFlip() {
        phase = "idle"
        leafUrl = null
        underUrl = null
        fold = 0f
        cornerOff()
    }

    /** Begin a flip: leaf = the moving page, under = the revealed page. */
    fun beginFlip(fwd: Boolean): Boolean {
        val ps = curPages
        val i = curIndex
        if (fwd) {
            val target = i + 1
            if (target > ps.size - 1) return false
            leafUrl = ps[i]
            underUrl = ps[target]
        } else {
            val target = i - 1
            if (target < 0) return false
            leafUrl = ps[target]
            underUrl = ps[i]
        }
        dir = if (fwd) 1 else -1
        fold = 0f
        phase = "drag"
        cornerOff()
        return true
    }

    fun commitFlip() {
        val nextIdx = (curIndex + dir).coerceIn(0, curPages.size - 1)
        resetFlip()
        curOnPage(nextIdx)
    }

    /** 320ms eased settle — the paper lands. */
    fun animateTo(target: Float, done: () -> Unit) {
        if (curEInk) {
            fold = target
            done()
            return
        }
        phase = "anim"
        scope.launch {
            val start = fold
            val t0 = withFrameNanos { it }
            while (true) {
                val t = withFrameNanos { it }
                val p = ((t - t0) / 320_000_000.0).toFloat().coerceIn(0f, 1f)
                val eased = 1f - (1f - p).pow(3)
                fold = start + (target - start) * eased
                if (p >= 1f) break
            }
            done()
        }
    }

    fun cancelFlip() = animateTo(0f) { resetFlip() }

    /** One animated curl from a tap / auto-turn. */
    fun startCurl(fwd: Boolean) {
        if (phase != "idle") return
        if (!beginFlip(fwd)) return
        scope.launch {
            withFrameNanos { }
            withFrameNanos { }
            animateTo(1f) { commitFlip() }
        }
    }

    fun handleTap(x: Float) {
        val w = boxW.toFloat().coerceAtLeast(1f)
        if (!curTapZones) {
            curOnToggleHud()
            return
        }
        if (x < w * 0.3f) {
            startCurl(curRTL) // left 30%: RTL → next, LTR → prev
        } else if (x > w * 0.7f) {
            startCurl(!curRTL) // right 30%: RTL → prev, LTR → next
        } else {
            curOnToggleHud()
        }
    }

    // auto-turn every settings.mangaAutoTurnSec when > 0
    LaunchedEffect(autoTurnSec, pages.size) {
        if (autoTurnSec > 0 && pages.isNotEmpty()) {
            while (true) {
                delay(autoTurnSec * 1000L)
                startCurl(true)
            }
        }
    }

    val einkFilter = if (eInk) ColorFilter.colorMatrix(EINK_MATRIX) else null
    val hintAlpha = rememberInfiniteTransition(label = "corner-hint").animateFloat(
        initialValue = 0.35f,
        targetValue = 0.75f,
        animationSpec = infiniteRepeatable(tween(1600), RepeatMode.Reverse),
        label = "corner-hint-alpha",
    )

    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { boxW = it.width }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { pos ->
                        dragX0 = pos.x
                        dragY0 = pos.y
                        dragLastX = pos.x
                        dragLastY = pos.y
                        dragActive = false
                        startMark = TimeSource.Monotonic.markNow()
                    },
                    onDrag = { change, _ ->
                        if (!change.isConsumed) {
                            change.consume()
                            dragLastX = change.position.x
                            dragLastY = change.position.y
                            val dx = change.position.x - dragX0
                            val dy = change.position.y - dragY0
                            if (!dragActive) {
                                if (abs(dx) >= 12f && abs(dx) >= abs(dy) * 1.1f) {
                                    val fwd = if (curRTL) dx > 0f else dx < 0f
                                    if (beginFlip(fwd)) dragActive = true
                                }
                            }
                            if (dragActive) {
                                val w = boxW.toFloat().coerceAtLeast(1f)
                                // the paper tracks the thumb 1:1 across 70% of the width
                                fold = (abs(change.position.x - dragX0) / (w * 0.7f)).coerceIn(0f, 1f)
                            }
                        }
                    },
                    onDragEnd = {
                        if (!dragActive) {
                            handleTap(dragX0)
                        } else {
                            val w = boxW.toFloat().coerceAtLeast(1f)
                            val dx = abs(dragLastX - dragX0)
                            val dt = startMark.elapsedNow().inWholeMilliseconds
                            val fast = dx > w * 0.16f && dt < 280L
                            val far = fold > 0.45f
                            if (far || fast) animateTo(1f) { commitFlip() } else cancelFlip()
                        }
                    },
                    onDragCancel = {
                        if (dragActive) cancelFlip() else handleTap(dragX0)
                    },
                )
            },
    ) {
        val spineRight = isRTL
        val angle = fold * 180f
        val sign = if (spineRight) -1f else 1f
        val shadow = if (eInk) 0f else sin(fold * PI).toFloat() * 0.5f
        val leaf = leafUrl
        val under = underUrl
        val leafVisible = phase != "idle" && leaf != null

        // under layer — the revealed page
        AsyncImage(
            model = under ?: pages.getOrNull(index) ?: "",
            contentDescription = null,
            contentScale = ContentScale.Fit,
            colorFilter = einkFilter,
            modifier = Modifier.fillMaxSize(),
        )

        // spine shading while flipping
        if (leafVisible && shadow > 0.02f) {
            Box(
                Modifier
                    .align(if (spineRight) Alignment.CenterEnd else Alignment.CenterStart)
                    .fillMaxHeight()
                    .fillMaxWidth(0.16f)
                    .background(
                        if (spineRight) {
                            Brush.horizontalGradient(
                                0f to Color.Transparent,
                                1f to Color.Black.copy(alpha = shadow),
                            )
                        } else {
                            Brush.horizontalGradient(
                                0f to Color.Black.copy(alpha = shadow),
                                1f to Color.Transparent,
                            )
                        },
                    ),
            )
        }

        // the curling leaf — front face + mirrored back face around the spine
        if (leafVisible && leaf != null) {
            val black32 = Color(0x52000000)
            val frontBrush = if (!spineRight) {
                Brush.horizontalGradient(0f to black32, 0.55f to Color.Transparent)
            } else {
                Brush.horizontalGradient(0f to Color.Transparent, 0.45f to black32, 1f to black32)
            }
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        transformOrigin = TransformOrigin(if (spineRight) 1f else 0f, 0.5f)
                        rotationY = sign * angle
                        cameraDistance = 640f
                    },
            ) {
                // front face
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = if (angle > 90f) 0f else 1f },
                ) {
                    AsyncImage(
                        model = leaf,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        colorFilter = einkFilter,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Box(
                        Modifier
                            .fillMaxSize()
                            .graphicsLayer { alpha = min(0.9f, angle / 140f) }
                            .background(frontBrush),
                    )
                }
                // back face (paper bleed-through, mirrored)
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            rotationY = 180f
                            alpha = if (angle > 90f) 1f else 0f
                        }
                        .background(if (eInk) Color(0xFFF2F2F0) else Color(0xFFEFE9DD)),
                ) {
                    AsyncImage(
                        model = leaf,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        colorFilter = einkFilter,
                        alpha = 0.25f,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { scaleX = -1f },
                    )
                }
            }
        }

        // idle corner-curl hint — invites the first flip
        if (phase == "idle" && showHint && !eInk && !leafVisible) {
            Box(
                Modifier
                    .align(if (spineRight) Alignment.BottomStart else Alignment.BottomEnd)
                    .fillMaxWidth(0.18f)
                    .fillMaxHeight(0.18f)
                    .graphicsLayer { alpha = hintAlpha.value }
                    .drawBehind {
                        val cx = if (spineRight) 0f else size.width
                        drawRect(
                            Brush.radialGradient(
                                listOf(Color(0x24FFFFFF), Color.Transparent),
                                center = Offset(cx, size.height),
                                radius = size.maxDimension * 1.2f,
                            ),
                        )
                    },
            )
        }

        // drag hint
        if (phase == "drag") {
            Text(
                if (fold > 0.45f) "release to flip" else "drag past mid-page to turn",
                color = Color(0xB3FFFFFF),
                fontSize = 10.sp,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 54.dp)
                    .clip(RoundedCornerShape(100.dp))
                    .background(Color(0x66000000))
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
    }
}

/* ==================== paged mode ==================== */

@Composable
private fun PagedSurface(
    pages: List<String>,
    index: Int,
    zoom: Float,
    isRTL: Boolean,
    eInk: Boolean,
    tapZones: Boolean,
    onPage: (Int) -> Unit,
    onToggleHud: () -> Unit,
) {
    var boxW by remember { mutableIntStateOf(0) }
    var dragX0 by remember { mutableFloatStateOf(0f) }
    var dragY0 by remember { mutableFloatStateOf(0f) }
    var dragLastX by remember { mutableFloatStateOf(0f) }
    var dragLastY by remember { mutableFloatStateOf(0f) }

    val curPages by rememberUpdatedState(pages)
    val curIndex by rememberUpdatedState(index)
    val curRTL by rememberUpdatedState(isRTL)
    val curTapZones by rememberUpdatedState(tapZones)
    val curOnPage by rememberUpdatedState(onPage)
    val curOnToggleHud by rememberUpdatedState(onToggleHud)
    val einkFilter = if (eInk) ColorFilter.colorMatrix(EINK_MATRIX) else null

    fun go(delta: Int) {
        val n = (curIndex + delta).coerceIn(0, curPages.size - 1)
        if (n != curIndex) curOnPage(n)
    }

    fun handleTap(x: Float) {
        val w = boxW.toFloat().coerceAtLeast(1f)
        if (!curTapZones) {
            curOnToggleHud()
            return
        }
        if (x < w * 0.3f) {
            go(if (curRTL) 1 else -1)
        } else if (x > w * 0.7f) {
            go(if (curRTL) -1 else 1)
        } else {
            curOnToggleHud()
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { boxW = it.width }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { pos ->
                        dragX0 = pos.x
                        dragY0 = pos.y
                        dragLastX = pos.x
                        dragLastY = pos.y
                    },
                    onDrag = { change, _ ->
                        if (!change.isConsumed) {
                            change.consume()
                            dragLastX = change.position.x
                            dragLastY = change.position.y
                        }
                    },
                    onDragEnd = {
                        val w = boxW.toFloat().coerceAtLeast(1f)
                        val dx = dragLastX - dragX0
                        val dy = dragLastY - dragY0
                        if (abs(dx) > 14f && abs(dx) > abs(dy) && abs(dx) >= w * 0.18f) {
                            // RTL-aware swipe
                            go(if (curRTL) (if (dx > 0f) 1 else -1) else (if (dx < 0f) 1 else -1))
                        } else {
                            handleTap(dragX0)
                        }
                    },
                    onDragCancel = { },
                )
            },
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = zoom
                    scaleY = zoom
                },
        ) {
            AsyncImage(
                model = pages.getOrNull(index) ?: "",
                contentDescription = "Page ${index + 1}",
                contentScale = ContentScale.Fit,
                colorFilter = einkFilter,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/* ==================== scroll / webtoon mode ==================== */

@Composable
private fun ScrollSurface(
    pages: List<String>,
    index: Int,
    startIndex: Int,
    title: String,
    gapDp: Int,
    eInk: Boolean,
    onPage: (Int) -> Unit,
    onToggleHud: () -> Unit,
    onClose: () -> Unit,
) {
    val listState = rememberLazyListState()
    val einkFilter = if (eInk) ColorFilter.colorMatrix(EINK_MATRIX) else null
    val curOnPage by rememberUpdatedState(onPage)
    val curOnToggleHud by rememberUpdatedState(onToggleHud)
    val total = pages.size

    // scroll-spy progress
    LaunchedEffect(pages) {
        snapshotFlow { listState.firstVisibleItemIndex }.collect { i ->
            curOnPage(i.coerceIn(0, (pages.size - 1).coerceAtLeast(0)))
        }
    }
    // resume: jump to the saved page once
    LaunchedEffect(pages, startIndex) {
        if (startIndex > 0 && pages.isNotEmpty()) {
            listState.scrollToItem(min(startIndex, pages.size - 1))
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures { curOnToggleHud() }
            },
        contentPadding = PaddingValues(bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        items(pages.size) { i ->
            Box(Modifier.fillMaxWidth().padding(bottom = gapDp.dp)) {
                AsyncImage(
                    model = pages[i],
                    contentDescription = "Page ${i + 1}",
                    contentScale = ContentScale.FillWidth,
                    colorFilter = einkFilter,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (i == 0) {
                    Text(
                        title,
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0x66000000))
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
        }
        item(key = "end") {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 32.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Close",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(100.dp))
                        .background(Color(0x1FFFFFFF))
                        .clickable { onClose() }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )
                Text(
                    "${(index + 1).coerceAtMost(total)} / $total",
                    color = Color(0x99FFFFFF),
                    fontSize = 12.sp,
                )
            }
        }
    }
}
