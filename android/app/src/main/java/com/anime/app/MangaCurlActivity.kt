package com.anime.app

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import eu.wewox.pagecurl.ExperimentalPageCurlApi
import eu.wewox.pagecurl.config.PageCurlConfig
import eu.wewox.pagecurl.config.rememberPageCurlConfig
import eu.wewox.pagecurl.page.PageCurl
import eu.wewox.pagecurl.page.rememberPageCurlState
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * MangaCurlActivity — full-screen native manga reader with hardware-accelerated
 * 3D page-curl physics (Tachimanga parity, mirrored on iOS by UIPageViewController).
 *
 *   • PageCurl (io.github.oleksandrbalan:pagecurl) + Coil decode
 *     https:// / file:// / content:// / data:image/…;base64,… URIs
 *   • every page fills the screen on pure #000000, image ContentScale.Fit —
 *     the black letterbox curls together with the art
 *   • portrait / narrow → 1 page per curl · landscape / tablets / half-folded
 *     foldables → 2-page spread pairing with a center spine crease
 *   • RTL (Japanese manga) default: curling the left edge advances; live
 *     RTL/LTR toggle inside the HUD
 *   • pinch-to-zoom 1x–4x + double-tap 2.5x; curl drag is locked while zoomed
 *   • VOLUME_DOWN = next page, VOLUME_UP = previous page (system volume HUD
 *     suppressed by consuming the key events)
 *   • hands-free auto turn (3/5/8/12 s) with the same curl animation and
 *     Tachimanga smart pause (touch, zoom, HUD open, chapter end)
 */
@OptIn(ExperimentalPageCurlApi::class)
class MangaCurlActivity : ComponentActivity() {

    /** Set by the composable — lets onKeyDown drive the animated page curl. */
    internal var curlControls: CurlControls? = null
    internal var volumeTurnEnabled = true

    /** Deepest progress, kept fresh by the composable for the back-button path. */
    internal var lastKnownPage = 0
    internal var lastKnownRTL = true

    /** Programmatic page-turn bridge between the key handler and Compose. */
    internal class CurlControls(
        private val scope: kotlinx.coroutines.CoroutineScope,
        private val state: eu.wewox.pagecurl.page.PageCurlState,
    ) {
        fun nextPage() {
            scope.launch { state.next() }
        }

        fun prevPage() {
            scope.launch { state.prev() }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        volumeTurnEnabled = MangaReaderSessionHolder.volumePageTurn

        // full-screen immersive black reader
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        window.setBackgroundDrawableResource(android.R.color.black)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                finishReader(lastKnownPage, lastKnownRTL)
            }
        })

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                MangaCurlScreen(activity = this)
            }
        }
    }

    /** Volume buttons turn pages silently — consuming the key suppresses the system HUD. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (volumeTurnEnabled) {
            when (keyCode) {
                KeyEvent.KEYCODE_VOLUME_DOWN -> {
                    curlControls?.nextPage()
                    return true
                }
                KeyEvent.KEYCODE_VOLUME_UP -> {
                    curlControls?.prevPage()
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    internal fun finishReader(lastPageIndex: Int = 0, isRTL: Boolean = true) {
        val data = Intent().apply {
            putExtra("lastPageIndex", lastPageIndex)
            putExtra("isRTL", isRTL)
        }
        setResult(Activity.RESULT_OK, data)
        MangaReaderSessionHolder.clear()
        finish()
    }

    override fun onDestroy() {
        curlControls = null
        MangaReaderSessionHolder.clear()
        super.onDestroy()
    }
}

@OptIn(ExperimentalPageCurlApi::class)
@Composable
fun MangaCurlScreen(activity: MangaCurlActivity) {
    val context = LocalContext.current
    val pages = MangaReaderSessionHolder.pages
    var isRTL by remember { mutableStateOf(MangaReaderSessionHolder.isRTL) }
    var hudVisible by remember { mutableStateOf(false) }
    var autoTurnActive by remember { mutableStateOf(false) }
    var autoTurnInterval by remember {
        mutableIntStateOf(
            MangaReaderSessionHolder.autoTurnIntervalSec
                .takeIf { it > 0 && it in intArrayOf(3, 5, 8, 12) }
                ?: 0
        )
    }
    var zoomed by remember { mutableStateOf(false) }
    var brightness by remember { mutableFloatStateOf(1f) }
    val scope = rememberCoroutineScope()

    // portrait-equivalent page index the curl slot maps to (for HUD + result)
    var pageIndex by remember { mutableIntStateOf(MangaReaderSessionHolder.startIndex) }
    val totalPages = pages.size

    val configuration = LocalConfiguration.current
    val screenWidthDp = configuration.screenWidthDp
    val screenHeightDp = configuration.screenHeightDp
    // landscape / tablets / half-folded foldables → two-page spread
    val spreadMode = screenWidthDp >= screenHeightDp
    val slots = if (spreadMode) (totalPages + 1) / 2 else totalPages

    val curlState = rememberPageCurlState(
        initialCurrent = if (spreadMode) MangaReaderSessionHolder.startIndex / 2 else MangaReaderSessionHolder.startIndex
    )

    // live-state refs captured ONCE by the tap lambda (reads resolve current
    // values at gesture time, so RTL / zoom / HUD always behave freshly)
    val rtlRef = remember { mutableStateOf(MangaReaderSessionHolder.isRTL) }
    val zoomRef = remember { mutableStateOf(false) }
    val hudRef = remember { mutableStateOf(false) }

    val config = rememberPageCurlConfig(
        // black underside with a faint translucent bleed-through of the
        // current page (matches the iOS isDoubleSided = false authentic curl)
        backPageColor = Color(0xFF0A0A0A),
        backPageContentAlpha = 0.12f,
        // stronger drop shadow for curl depth
        shadowAlpha = 0.4f,
        shadowRadius = 22.dp,
        // built-in half-screen taps are replaced by Tachimanga's exact
        // left-30% / center-40% / right-30% zones handled below
        tapForwardEnabled = false,
        tapBackwardEnabled = false,
        tapCustomEnabled = true,
        onCustomTap = { size: IntSize, offset: Offset ->
            val w = size.width.toFloat()
            // tap zones disabled: every tap toggles the HUD
            if (!MangaReaderSessionHolder.tapZones) {
                hudRef.value = !hudRef.value
                return@rememberPageCurlConfig true
            }
            when {
                zoomRef.value -> {
                    // zoomed in: every tap just toggles the HUD
                    hudRef.value = !hudRef.value
                    true
                }
                offset.x < w * 0.3f -> {
                    // left 30%: RTL → next · LTR → previous
                    if (rtlRef.value) scope.launch { curlState.next() } else scope.launch { curlState.prev() }
                    hudRef.value = false
                    true
                }
                offset.x > w * 0.7f -> {
                    // right 30%: RTL → previous · LTR → next
                    if (rtlRef.value) scope.launch { curlState.prev() } else scope.launch { curlState.next() }
                    hudRef.value = false
                    true
                }
                else -> {
                    hudRef.value = !hudRef.value
                    true
                }
            }
        },
    )

    // wire the key-handler bridge
    LaunchedEffect(Unit) {
        activity.curlControls = MangaCurlActivity.CurlControls(scope, curlState)
    }

    // ---- RTL / LTR: swap the drag start/end edges so the curl follows the
    // reading direction (RTL manga: grab the LEFT edge and sweep right to advance)
    LaunchedEffect(isRTL) {
        rtlRef.value = isRTL
        val leftHalf = Rect(0f, 0f, 0.5f, 1f)
        val rightHalf = Rect(0.5f, 0f, 1f, 1f)
        if (isRTL) {
            config.dragInteraction = PageCurlConfig.StartEndDragInteraction(
                forward = PageCurlConfig.StartEndDragInteraction.Config(start = leftHalf, end = rightHalf),
                backward = PageCurlConfig.StartEndDragInteraction.Config(start = rightHalf, end = leftHalf),
            )
        } else {
            config.dragInteraction = PageCurlConfig.StartEndDragInteraction()
        }
    }

    // ---- page-curl visual tuning lives in rememberPageCurlConfig above

    // ---- lock the curl drag while zoomed in (> 1.01) so drags pan the panel
    LaunchedEffect(zoomed) {
        zoomRef.value = zoomed
        config.dragForwardEnabled = !zoomed
        config.dragBackwardEnabled = !zoomed
    }

    // ---- keep currentIndex mapped between slot space and portrait page space
    LaunchedEffect(curlState.current, spreadMode) {
        val slot = curlState.current.coerceIn(0, maxOf(slots - 1, 0))
        pageIndex = if (spreadMode) (slot * 2).coerceAtMost(maxOf(totalPages - 1, 0)) else slot
    }

    // ---- on rotation, convert the persisted position between portrait page
    // index and landscape spread slot
    LaunchedEffect(spreadMode) {
        val current = curlState.current
        val target = if (spreadMode) current / 2 else current * 2
        curlState.snapTo(target.coerceIn(0, maxOf(slots - 1, 0)))
    }

    // ---- hands-free auto turn with Tachimanga smart pause + keep-awake
    LaunchedEffect(autoTurnActive, autoTurnInterval) {
        val window = activity.window
        if (autoTurnActive && autoTurnInterval > 0) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            while (isActive && autoTurnActive) {
                kotlinx.coroutines.delay(autoTurnInterval * 1000L)
                if (!isActive || !autoTurnActive) break
                if (curlState.current >= slots - 1) {
                    autoTurnActive = false // chapter end pauses hands-free turning
                    break
                }
                scope.launch { curlState.next() }
            }
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // ---- adjacent page preload (-1, +1, +2) so curls never flash.
    // Uses the SAME singleton ImageLoader AsyncImage draws with — a private
    // ImageLoader would warm a memory cache AsyncImage never reads.
    val imageLoader: ImageLoader = context.imageLoader
    LaunchedEffect(pageIndex) {
        intArrayOf(pageIndex - 1, pageIndex + 1, pageIndex + 2).forEach { index ->
            if (index >= 0 && index < pages.size) {
                imageLoader.enqueue(
                    ImageRequest.Builder(context)
                        .data(pages[index])
                        .memoryCacheKey(pages[index])
                        .build()
                )
            }
        }
    }

    // ---- brightness: local window override, automatically restored on close
    LaunchedEffect(brightness) {
        activity.window.attributes = activity.window.attributes.apply {
            screenBrightness = brightness
        }
    }

    // ---- any touch pauses hands-free turning (non-consuming observer)
    // handled by the root pointerInput below

    // keep the activity's back-button result fresh
    LaunchedEffect(pageIndex, isRTL) {
        activity.lastKnownPage = pageIndex
        activity.lastKnownRTL = isRTL
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    // a finger touched the page — pause hands-free turning
                    if (autoTurnActive) autoTurnActive = false
                }
            }
    ) {
        PageCurl(
            count = slots,
            state = curlState,
            config = config,
            modifier = Modifier.fillMaxSize(),
        ) { slot ->
            if (spreadMode) {
                SpreadPage(
                    pages = pages,
                    slot = slot,
                    isRTL = isRTL,
                    onZoomChanged = { zoomed = it },
                )
            } else {
                ZoomablePage(
                    source = pages.getOrNull(slot) ?: "",
                    onZoomChanged = { zoomed = it },
                )
            }
        }

        MangaReaderHud(
            visible = hudVisible,
            title = MangaReaderSessionHolder.title,
            pageIndex = pageIndex,
            totalPages = totalPages,
            isRTL = isRTL,
            zoomed = zoomed,
            autoTurnActive = autoTurnActive,
            autoTurnInterval = autoTurnInterval,
            brightness = brightness,
            onClose = {
                activity.finishReader(
                    lastPageIndex = pageIndex,
                    isRTL = isRTL,
                )
            },
            onToggleDirection = {
                isRTL = !isRTL
            },
            onScrub = { targetPage ->
                val slot = if (spreadMode) targetPage / 2 else targetPage
                scope.launch { curlState.snapTo(slot.coerceIn(0, maxOf(slots - 1, 0))) }
            },
            onToggleAutoTurn = {
                autoTurnActive = !autoTurnActive
            },
            onPickInterval = { seconds ->
                autoTurnInterval = seconds
                if (seconds > 0) autoTurnActive = true
            },
            onBrightness = { value ->
                brightness = value
            },
        )
    }

    // HUD visibility state mirrors the ref the tap lambda reads
    LaunchedEffect(hudVisible) {
        hudRef.value = hudVisible
    }
}

/**
 * One curl slot in portrait: full-black letterbox + ContentScale.Fit image in
 * a pinch-to-zoom container (1x–4x, double-tap 2.5x).
 *
 * The gesture layer only consumes pointer events while a pinch is in progress
 * (2+ pointers) or the page is zoomed in — single-finger drags at 1x pass
 * through unconsumed so the PageCurl drag underneath keeps turning pages.
 */
@Composable
fun ZoomablePage(source: String, onZoomChanged: (Boolean) -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pinchOrPanning = event.changes.size >= 2 || scale > 1.01f
                        if (pinchOrPanning && event.changes.none { it.isConsumed }) {
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            val newScale = (scale * zoomChange).coerceIn(1f, 4f)
                            if (newScale > 1.01f) {
                                offset = Offset(offset.x + panChange.x, offset.y + panChange.y)
                            } else {
                                offset = Offset.Zero
                            }
                            scale = newScale
                            onZoomChanged(newScale > 1.01f)
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        scale = if (scale > 1.01f) 1f else 2.5f
                        if (scale <= 1.01f) {
                            offset = Offset.Zero
                            onZoomChanged(false)
                        } else {
                            onZoomChanged(true)
                        }
                    }
                )
            }
    ) {
        AsyncImage(
            model = source,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
        )
    }
}

/**
 * One curl slot in landscape: two consecutive pages side by side with the
 * center spine crease. RTL renders the first-read (even) page on the right.
 */
@Composable
fun SpreadPage(
    pages: List<String>,
    slot: Int,
    isRTL: Boolean,
    onZoomChanged: (Boolean) -> Unit,
) {
    val leftIndex = slot * 2
    val rightIndex = leftIndex + 1
    val leftSource = pages.getOrNull(leftIndex) ?: ""
    val rightSource = pages.getOrNull(rightIndex) ?: ""

    // spreads are static two-page pairs — no zoom, curls stay enabled
    LaunchedEffect(Unit) { onZoomChanged(false) }

    Row(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(
                model = if (isRTL) rightSource else leftSource,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        }
        // spine crease
        Box(
            modifier = Modifier
                .width(2.dp)
                .fillMaxHeight()
                .background(Color(0x22FFFFFF)),
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(
                model = if (isRTL) leftSource else rightSource,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/**
 * Semi-transparent dark HUD overlay:
 *   • top bar — ✕ close, chapter title, live "X / Total" page counter
 *   • side panel — brightness slider (0.05–1.0 window override), RTL/LTR
 *     toggle, auto-turn play/pause + 3s/5s/8s/12s speed selector
 *   • bottom bar — interactive page scrubber
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MangaReaderHud(
    visible: Boolean,
    title: String,
    pageIndex: Int,
    totalPages: Int,
    isRTL: Boolean,
    zoomed: Boolean,
    autoTurnActive: Boolean,
    autoTurnInterval: Int,
    brightness: Float,
    onClose: () -> Unit,
    onToggleDirection: () -> Unit,
    onScrub: (Int) -> Unit,
    onToggleAutoTurn: () -> Unit,
    onPickInterval: (Int) -> Unit,
    onBrightness: (Float) -> Unit,
) {
    val scrim = Color.Black.copy(alpha = 0.55f)
    val content = Color.White.copy(alpha = 0.92f)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(scrim.copy(alpha = if (visible) scrim.alpha else 0f))
            .systemBarsPadding(),
    ) {
        if (visible) {
            // ---- top bar
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                IconButton(onClick = onClose) {
                    Text("✕", color = content, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
                Text(
                    text = title,
                    color = content,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "${pageIndex + 1} / $totalPages",
                    color = content,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }

            // ---- side panel (right edge)
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 14.dp, bottom = 76.dp),
            ) {
                // brightness row
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("☀", color = content, fontSize = 14.sp)
                    Slider(
                        value = brightness,
                        onValueChange = onBrightness,
                        valueRange = 0.05f..1f,
                        modifier = Modifier.width(120.dp),
                    )
                }
                // RTL / LTR toggle
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = content,
                    onClick = onToggleDirection,
                ) {
                    Text(
                        text = if (isRTL) "RTL" else "LTR",
                        color = Color.Black,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                    )
                }
                // auto-turn play / pause
                IconButton(onClick = onToggleAutoTurn) {
                    Text(
                        text = if (autoTurnActive) "⏸" else "▶",
                        color = content,
                        fontSize = 18.sp,
                    )
                }
                // interval selector
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    intArrayOf(3, 5, 8, 12).forEach { seconds ->
                        val selected = autoTurnInterval == seconds
                        Surface(
                            shape = RoundedCornerShape(11.dp),
                            color = if (selected) content else Color.Transparent,
                            border = if (selected) null else androidx.compose.foundation.BorderStroke(1.dp, content),
                            onClick = { onPickInterval(seconds) },
                        ) {
                            Text(
                                text = "${seconds}s",
                                color = if (selected) Color.Black else content,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }

            // ---- bottom bar: page scrubber
            Slider(
                value = (pageIndex + 1).toFloat(),
                onValueChange = { value ->
                    onScrub((value.toInt() - 1).coerceIn(0, maxOf(totalPages - 1, 0)))
                },
                valueRange = 1f..totalPages.coerceAtLeast(1).toFloat(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
    }
}
