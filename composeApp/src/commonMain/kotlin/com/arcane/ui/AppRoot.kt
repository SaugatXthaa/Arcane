package com.arcane.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.round
import com.arcane.core.CrashBox
import kotlin.math.roundToInt
import com.arcane.core.store.DownloadItem
import com.arcane.core.store.Settings
import com.arcane.core.theme.ArcaneTheme
import com.arcane.core.theme.LocalArcaneColors
import com.arcane.player.MiniPlayer
import com.arcane.player.PlayerSurface
import com.arcane.ui.components.*
import com.arcane.ui.home.HomeScreen
import com.arcane.ui.manga.MangaScreen
import com.arcane.ui.schedule.ScheduleScreen
import com.arcane.ui.downloads.DownloadsScreen
import com.arcane.ui.library.LibraryScreen
import com.arcane.ui.library.ComicDetailScreen
import com.arcane.ui.settings.SettingsPageScreen
import com.arcane.ui.watch.WatchScreen
import com.arcane.ui.reader.ReaderScreen
import com.arcane.ui.shorts.ShortsScreen
import com.arcane.ui.shorts.ShortsItem
import com.arcane.ui.history.HistoryScreen
import com.arcane.ui.profile.ProfileScreen
import com.arcane.ui.results.ResultsScreen
import com.arcane.ui.detail.DetailScreen
import com.arcane.ui.settings.SettingsPageScreen
import com.arcane.player.OfflinePlayerScreen

/** Watch-page navigation argument. */
data class WatchArgs(val mediaId: Int, val episode: Int = 1, val startAtMs: Long = 0)

/** Reader navigation argument. */
data class ReaderArgs(val mangaId: String, val chapterId: String, val startPage: Int = 0)

/** Route stack — null = tab scaffold (home root). */
sealed class Route {
    data class WatchRoute(val args: WatchArgs) : Route()
    data class ReaderRoute(val args: ReaderArgs) : Route()
    data class OfflineRoute(val item: DownloadItem) : Route()
    data class DetailRoute(val mediaId: Int) : Route()
    data object HistoryRoute : Route()
    data object ProfileRoute : Route()
    data class ResultsRoute(val query: String = "", val genre: String = "", val voice: Boolean = false) : Route()
    data class ShortsRoute(val items: List<ShortsItem>, val startIndex: Int, val section: String) : Route()
    data class SettingsRoute(val page: String) : Route()
    data class ComicRoute(val hid: String) : Route()
}

/**
 * App root — web-version shell: hide-on-scroll top bar (logo/search/mic/bell),
 * six-tab floating glass nav, tab scaffold, route stack overlays (watch,
 * reader, detail, history, profile, results, settings sub-pages), the global
 * toast and the download mini card. One shared codebase (KMP/CMP), identical
 * on Android and iOS.
 */
@Composable
fun App() {
    val settings = Settings.current
    var crashReport by remember { mutableStateOf(CrashBox.collect()) }
    LaunchedEffect(Unit) { CrashBox.markStage("compose") }
    ArcaneTheme(mode = settings.themeMode, accentId = settings.accentPalette) {
        val toast = remember { ToastController() }
        val backStack = remember { mutableStateListOf<Route>() }

        LaunchedEffect(Unit) { CrashBox.markStage("ui-ready") }

        fun push(r: Route) = backStack.add(r)
        fun pop() = backStack.removeLastOrNull()

        val tab = remember { mutableStateOf("home") }

        fun openWatch(mediaId: Int, ep: Int = 1, startAtMs: Long = 0) = push(Route.WatchRoute(WatchArgs(mediaId, ep, startAtMs)))

        // ---- deep links (ytkace "open links directly") — a shared
        //      arcane://watch?v=…&ep=…&t=… link lands straight on the watch
        //      page, replacing any current route so back never walks the
        //      stale stack; consumed exactly once. ----
        val pendingLink = com.arcane.features.DeepLink.pending.value
        LaunchedEffect(pendingLink) {
            val link = pendingLink ?: return@LaunchedEffect
            com.arcane.features.DeepLink.consume()
            val watch = com.arcane.features.DeepLink.parseWatch(link) ?: return@LaunchedEffect
            val (v, ep, startAt) = watch
            backStack.clear()
            openWatch(v, ep, startAt)
        }
        // YouTube season-switch parity: selecting another SERIES swaps the
        // current watch page in place (back exits the player instead of
        // stepping back through every visited series)
        fun openWatchReplace(mediaId: Int, ep: Int = 1, startAtMs: Long = 0) {
            if (backStack.isNotEmpty()) backStack.removeAt(backStack.lastIndex)
            backStack.add(Route.WatchRoute(WatchArgs(mediaId, ep, startAtMs)))
        }
        fun openReader(mangaId: String, chapterId: String, page: Int = 0) = push(Route.ReaderRoute(ReaderArgs(mangaId, chapterId, page)))
        // voice=true opens the YouTube-style full-screen "Speak now" voice
        // search overlay (mic in the top bar and on the search page)
        fun openSearch(query: String = "", voice: Boolean = false) = push(Route.ResultsRoute(query, voice = voice))

        CompositionLocalProvider(LocalToast provides toast) {
            // logo tap → fast scroll the home feed back to the very top
            var homeScrollTopTick by remember { mutableIntStateOf(0) }
            Box(Modifier.fillMaxSize().background(com.arcane.core.theme.LocalArcaneColors.current.bg)) {
                // ---- tab scaffold — ALWAYS COMPOSED (state preservation).
                // Previously a pushed route REPLACED the tab in composition,
                // so going back threw away every loaded feed, the shuffle
                // and the scroll position (blackout + full reload). The tab
                // now stays alive underneath the route overlays. ----
                TabScaffold(
                    tab = tab,
                    homeScrollTopTick = homeScrollTopTick,
                    onLogoTap = { homeScrollTopTick++ },
                    push = { r -> push(r) },
                    openWatch = { id, ep -> openWatch(id, ep) },
                    openSearch = { q, voice -> openSearch(q, voice) },
                    openReader = { a, b -> openReader(a, b) },
                )

                // ---- route overlays — the WHOLE stack stays composed so
                // back is instant: the page behind is exactly where the user
                // left it (no blackout, no refresh). Refreshes happen only on
                // the 10-minute cadence (HomeScreen) or a manual pull.
                // Single rule: a covered watch page renders nothing — only
                // the TOP watch page owns the player engine; uncovering
                // re-attaches the pooled engine (unchanged v3.36 behavior).
                backStack.forEachIndexed { i, r ->
                    key(i) {
                        if (r !is Route.WatchRoute || i == backStack.lastIndex) {
                            Box(Modifier.fillMaxSize()) {
                                RouteScreen(
                                    r = r,
                                    push = { x -> push(x) },
                                    pop = { pop() },
                                    openWatch = { id, ep -> openWatch(id, ep) },
                                    openWatchReplace = { id, ep -> openWatchReplace(id, ep) },
                                    openSearch = { q, voice -> openSearch(q, voice) },
                                    openReader = { a, b -> openReader(a, b) },
                                )
                            }
                        } else {
                            Box(Modifier.fillMaxSize()) // inert placeholder under a pushed route
                        }
                    }
                }

                ToastHost(toast)
            }

            // ---- floating miniplayer (YouTube PiP parity) — floats above
            //      everything except when the watch page itself is open ----
            FloatingMiniPlayerOverlay(
                hidden = backStack.lastOrNull() is Route.WatchRoute,
                onReopen = { id, ep -> openWatch(id, ep) },
            )

            // ---- Quick Setup (ytkace parity): first-launch one-tap defaults ----
            QuickSetupOverlay()

            // Crash report from the previous run — shown once, dismissed clears it.
            crashReport?.let { report ->
                androidx.compose.ui.window.Dialog(onDismissRequest = { CrashBox.clear(); crashReport = null }) {
                    androidx.compose.material3.Surface(
                        color = com.arcane.core.theme.LocalArcaneColors.current.surface,
                        contentColor = com.arcane.core.theme.LocalArcaneColors.current.text,
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                    ) {
                        Column(Modifier.padding(16.dp)) {
                            Text("Previous launch crashed", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            Spacer(Modifier.height(8.dp))
                            Text(report, fontSize = 11.sp, lineHeight = 15.sp)
                            Spacer(Modifier.height(12.dp))
                            androidx.compose.material3.TextButton(
                                onClick = { CrashBox.clear(); crashReport = null },
                                modifier = Modifier.align(Alignment.End),
                            ) { Text("Dismiss") }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Tab scaffold (root) — the six-tab shell: tab content, home top bar,
 * floating bottom nav. ALWAYS COMPOSED so every tab keeps its loaded
 * content, shuffle and scroll position while route overlays cover it.
 */
@Composable
private fun TabScaffold(
    tab: androidx.compose.runtime.MutableState<String>,
    homeScrollTopTick: Int,
    onLogoTap: () -> Unit,
    push: (Route) -> Unit,
    openWatch: (Int, Int) -> Unit,
    openSearch: (String, Boolean) -> Unit,
    openReader: (String, String) -> Unit,
) {
    var scrollHidden by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        when (tab.value) {
            "manga" -> MangaScreen(
                onOpenSearch = { openSearch("", false) },
                onOpenReader = { mangaId, chapterId -> openReader(mangaId, chapterId) },
                onOpenManga = { id -> openReader(id, "") },
                onOpenSettings = { push(Route.SettingsRoute("manga")) },
                onScrollHide = { scrollHidden = it },
                onOpenComic = { hid -> push(Route.ComicRoute(hid)) },
            )
            "schedule" -> ScheduleScreen(
                onOpenAnime = { id -> openWatch(id, 1) },
                onScrollHide = { scrollHidden = it },
            )
            "library" -> LibraryScreen(
                onOpenAnime = { id -> openWatch(id, 1) },
                onOpenComic = { hid -> push(Route.ComicRoute(hid)) },
                onOpenReaderComic = { seriesId, chapterId -> openReader(seriesId, chapterId) },
                onScrollHide = { scrollHidden = it },
            )
            "downloads" -> DownloadsScreen(
                onPlayOffline = { item -> push(Route.OfflineRoute(item)) },
                onOpenAnime = { id -> push(Route.DetailRoute(id)) },
                onOpenHome = { tab.value = "home"; scrollHidden = false },
                onScrollHide = { scrollHidden = it },
            )
            "you" -> SettingsPageScreen(
                page = "hub",
                onBack = { },
                onOpenPage = { p -> push(Route.SettingsRoute(p)) },
                onOpenHistory = { push(Route.HistoryRoute) },
                onOpenProfile = { push(Route.ProfileRoute) },
            )
            else -> HomeScreen(
                onOpenWatch = { id, ep -> openWatch(id, ep) },
                onOpenSearch = { openSearch("", false) },
                onOpenVoice = { openSearch("", true) },
                onOpenDetail = { id -> push(Route.DetailRoute(id)) },
                onOpenShorts = { items, startIndex, section ->
                    push(Route.ShortsRoute(items, startIndex, section))
                },
                onScrollHide = { scrollHidden = it },
                scrollToTopTick = homeScrollTopTick,
            )
        }

        // ---- web chrome over the tab content ----
        // HOME ONLY: the logo/search/bell chrome renders on the
        // home tab; every other tab draws its own page header
        if (tab.value == "home") {
            WebTopBar(
                visible = !scrollHidden,
                onOpenSearch = { openSearch("", false) },
                onOpenVoice = { openSearch("", true) },
                onLogoTap = onLogoTap,
            )
        }
        if (tab.value == "you") {
            // You page draws its own large title under the status bar
        }
        // (the old DownloadMiniCard floating pill was removed —
        //  the user asked for no download pill floating over
        //  the tabs while a download runs; live progress lives
        //  in the Downloads tab itself)
        WebBottomNav(
            modifier = Modifier.align(Alignment.BottomCenter),
            currentId = tab.value,
            visible = !scrollHidden,
            onSelect = { id ->
                tab.value = id
                scrollHidden = false
            },
        )
    }
}

/**
 * One route screen — the pushed overlays (watch, reader, shorts, detail,
 * results, settings, history, profile, comic). The whole backStack stays
 * composed (App), so going back never reloads the page behind.
 */
@Composable
private fun RouteScreen(
    r: Route,
    push: (Route) -> Unit,
    pop: () -> Unit,
    openWatch: (Int, Int) -> Unit,
    openWatchReplace: (Int, Int) -> Unit,
    openSearch: (String, Boolean) -> Unit,
    openReader: (String, String) -> Unit,
) {
    when (r) {
        is Route.OfflineRoute -> OfflinePlayerScreen(item = r.item, onBack = pop)
        is Route.ReaderRoute -> ReaderScreen(args = r.args, onBack = pop)
        is Route.WatchRoute -> WatchScreen(
            mediaId = r.args.mediaId,
            episode = r.args.episode,
            startAtMs = r.args.startAtMs,
            onBack = pop,
            onOpenMedia = { id -> openWatch(id, 1) },
            onOpenDetail = { id -> openWatch(id, 1) },
            onOpenSearch = { q -> openSearch(q, false) },
            onOpenSettings = { page -> push(Route.SettingsRoute(page)) },
            onSwitchSeries = { id, ep -> openWatchReplace(id, ep) },
        )
        is Route.ShortsRoute -> ShortsScreen(
            items = r.items,
            startIndex = r.startIndex,
            section = r.section,
            onBack = pop,
            onWatch = { id, ep -> openWatch(id, ep) },
            onDetail = { id -> push(Route.DetailRoute(id)) },
        )
        is Route.DetailRoute -> DetailScreen(
            mediaId = r.mediaId,
            onBack = pop,
            onOpenWatch = { id, ep -> openWatch(id, ep) },
        )
        is Route.HistoryRoute -> HistoryScreen(
            onBack = pop,
            onOpenWatch = { id, ep -> openWatch(id, ep) },
            onOpenProfile = { push(Route.ProfileRoute) },
        )
        is Route.ProfileRoute -> ProfileScreen(
            onBack = pop,
            onOpenSettings = { page -> push(Route.SettingsRoute(page)) },
        )
        is Route.ResultsRoute -> ResultsScreen(
            initialQuery = r.query,
            initialGenre = r.genre,
            startInVoice = r.voice,
            onBack = pop,
            onOpenWatch = { id, ep -> openWatch(id, ep) },
            onOpenDetail = { id -> push(Route.DetailRoute(id)) },
            onOpenManga = { id -> openReader(id, "") },
        )
        is Route.ComicRoute -> ComicDetailScreen(
            hid = r.hid,
            onBack = pop,
            onOpenReader = { seriesId, chapterId -> openReader(seriesId, chapterId) },
        )
        is Route.SettingsRoute -> SettingsPageScreen(
            page = r.page,
            onBack = pop,
            onOpenPage = { p -> push(Route.SettingsRoute(p)) },
            onOpenHistory = { push(Route.HistoryRoute) },
            onOpenProfile = { push(Route.ProfileRoute) },
        )
    }
}

/**
 * Floating miniplayer — the in-app PiP window (YouTube parity, both
 * platforms). A draggable + PINCH-RESIZABLE card that keeps playing the
 * watch page's still-alive engine over any tab. YouTube parity:
 *  - pinch RESIZES the window box (0.55x–2.02x of the base, max ≈ 95% of
 *    the screen width like the reference) with a springy rubber-band settle;
 *  - drag moves it; dropping it on the cross mark lights the cross up and
 *    CLOSES THE PLAYING TAB COMPLETELY (never expands);
 *  - tap the video body reopens the watch page on the same episode;
 *  - play/pause + close circles inside.
 */
@Composable
private fun FloatingMiniPlayerOverlay(hidden: Boolean, onReopen: (Int, Int) -> Unit) {
    val arcane = LocalArcaneColors.current
    val toast = LocalToast.current
    if (hidden) return
    if (!MiniPlayer.active) return
    val engine = com.arcane.ui.watch.WatchEnginePool.engineOrNull()
    if (engine == null) {
        MiniPlayer.dismiss()
        return
    }

    // the engine is docked into this window: the pooled native engine keeps
    // playing; this window draws the floating chrome (play/close circles)
    // itself and the video surface attaches straight to the engine

    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val maxWidthPx = constraints.maxWidth.toFloat()
        val maxHeightPx = constraints.maxHeight.toFloat()

        // YouTube full-open size: the window pinches between 174dp-ish small
        // and ≈95% of the screen width (reference 12-14-26).
        val winMinPx = with(density) { 140.dp.toPx() }
        val winMaxPx = maxWidthPx * 0.95f
        val winBasePx = with(density) { 180.dp.toPx() }.coerceIn(winMinPx, winMaxPx)

        // the pinch TARGET (raw, unclamped — rubber-banded); the rendered
        // width springs toward it, which is the smooth YouTube settle
        var winTargetW by remember {
            mutableStateOf(
                with(density) { MiniPlayer.widthDp.dp.toPx() }.coerceIn(winMinPx, winMaxPx)
                    .takeUnless { it.isNaN() } ?: winBasePx
            )
        }
        val springSpec: androidx.compose.animation.core.FiniteAnimationSpec<Float> =
            androidx.compose.animation.core.spring(
                dampingRatio = androidx.compose.animation.core.Spring.DampingRatioMediumBouncy,
                stiffness = androidx.compose.animation.core.Spring.StiffnessLow,
                visibilityThreshold = 0.1f,
            )
        val winW by androidx.compose.animation.core.animateFloatAsState(
            targetValue = winTargetW,
            animationSpec = springSpec,
            label = "pipWidth",
        )
        val winWidthPx = winW
        val winHeightPx = winWidthPx * 9f / 16f

        // default dock: bottom-end above the floating nav
        val defX = maxWidthPx - winWidthPx - with(density) { 14.dp.toPx() }
        val defY = maxHeightPx - winHeightPx - with(density) { 150.dp.toPx() }

        var posX by remember { mutableStateOf(MiniPlayer.posX.takeUnless { it.isNaN() } ?: defX) }
        var posY by remember { mutableStateOf(MiniPlayer.posY.takeUnless { it.isNaN() } ?: defY) }
        // dragging state — shows the cross-mark drop zone and lights it up
        var dragActive by remember { mutableStateOf(false) }
        var overCross by remember { mutableStateOf(false) }

        val engineState by engine.state.collectAsState()

        fun closeCompletely() {
            // dropping on the cross / X closes the playing tab completely
            com.arcane.ui.watch.WatchEnginePool.releaseAndClear()
            MiniPlayer.dismiss()
            toast.show("Miniplayer closed")
        }

        // cross-mark drop zone — centered near the bottom, only while dragging
        if (dragActive) {
            val crossSize = with(density) { 56.dp.toPx() }
            val crossCx = maxWidthPx / 2f
            val crossCy = maxHeightPx - with(density) { 90.dp.toPx() }
            val winCx = posX + winW / 2f
            val winCy = posY + winHeightPx / 2f
            val hit = kotlin.math.hypot((winCx - crossCx).toDouble(), (winCy - crossCy).toDouble()) <
                (crossSize / 2f + winW / 4f)
            if (hit != overCross) overCross = hit
            Box(
                Modifier
                    .offset { IntOffset((crossCx - crossSize / 2f).roundToInt(), (crossCy - crossSize / 2f).roundToInt()) }
                    .size(56.dp)
                    .clip(androidx.compose.foundation.shape.CircleShape)
                    .background(if (overCross) Color(0xFFFFFFFF) else Color(0x99000000))
                    .border(1.dp, if (overCross) Color.Transparent else Color(0x66FFFFFF), androidx.compose.foundation.shape.CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "✕",
                    color = if (overCross) Color.Black else Color.White,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        Box(
            Modifier
                .offset { IntOffset(posX.roundToInt(), posY.roundToInt()) }
                .width(with(density) { winW.toDp() })
                .height(with(density) { winHeightPx.toDp() })
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
                .background(Color.Black)
                .border(0.5.dp, arcane.line, androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        dragActive = true
                        var last = down.position
                        var prev: androidx.compose.ui.geometry.Offset? = null
                        var lastEventTime = down.uptimeMillis
                        var moved = false
                        var pinchDist = 0f
                        var pinchStartW = winTargetW
                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) break
                            val now = event.changes.first().uptimeMillis
                            if (pressed.size >= 2) {
                                // PINCH — two-finger distance drives the box size
                                val a = pressed[0].position
                                val b = pressed[1].position
                                val d = kotlin.math.hypot((a.x - b.x).toDouble(), (a.y - b.y).toDouble()).toFloat()
                                if (pinchDist == 0f) {
                                    pinchDist = d
                                    pinchStartW = winTargetW
                                } else if (d > 0f && pinchDist > 0f) {
                                    val raw = pinchStartW * (d / pinchDist)
                                    // rubber band beyond the limits (YouTube settle)
                                    winTargetW = when {
                                        raw > winMaxPx -> winMaxPx + (raw - winMaxPx) * 0.12f
                                        raw < winMinPx -> winMinPx - (winMinPx - raw) * 0.12f
                                        else -> raw
                                    }
                                }
                                // centroid pan
                                val cx = (a.x + b.x) / 2f
                                val cy = (a.y + b.y) / 2f
                                if (prev == null) prev = androidx.compose.ui.geometry.Offset(cx, cy)
                                val panX = cx - prev.x
                                val panY = cy - prev.y
                                prev = androidx.compose.ui.geometry.Offset(cx, cy)
                                MiniPlayer.posX = (posX + panX).coerceIn(0f, (maxWidthPx - winW).coerceAtLeast(0f))
                                MiniPlayer.posY = (posY + panY).coerceIn(0f, (maxHeightPx - winHeightPx).coerceAtLeast(0f))
                                posX = MiniPlayer.posX
                                posY = MiniPlayer.posY
                                moved = true
                            } else {
                                // single-pointer DRAG (and tap detection)
                                val p = pressed[0].position
                                val panX = p.x - last.x
                                val panY = p.y - last.y
                                if (kotlin.math.abs(p.x - down.position.x) > 8 || kotlin.math.abs(p.y - down.position.y) > 8) {
                                    moved = true
                                    MiniPlayer.posX = (posX + panX).coerceIn(0f, (maxWidthPx - winW).coerceAtLeast(0f))
                                    MiniPlayer.posY = (posY + panY).coerceIn(0f, (maxHeightPx - winHeightPx).coerceAtLeast(0f))
                                    posX = MiniPlayer.posX
                                    posY = MiniPlayer.posY
                                }
                                last = p
                            }
                            lastEventTime = now
                            event.changes.forEach { it.consume() }
                        }
                        dragActive = false
                        if (moved) {
                            // settle: snap the rubber-banded target into the real range
                            winTargetW = winTargetW.coerceIn(winMinPx, winMaxPx)
                            MiniPlayer.widthDp = with(density) { winTargetW.toDp().value }
                            if (overCross) {
                                // dropped on the cross mark — the playing tab
                                // closes COMPLETELY (never expands)
                                overCross = false
                                closeCompletely()
                            } else {
                                overCross = false
                            }
                        } else {
                            overCross = false
                            // tap on the video body → reopen the watch page
                            onReopen(MiniPlayer.mediaId, MiniPlayer.episode)
                        }
                    }
                },
        ) {
            // the video body: taps are handled by the gesture loop above
            Box(Modifier.fillMaxSize()) {
                PlayerSurface(engine, Modifier.fillMaxSize())
            }
            // controls row overlaid at the top (YouTube floating window)
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(30.dp).clip(androidx.compose.foundation.shape.CircleShape)
                        .background(Color(0x99000000))
                        .clickable { engine.togglePlayPause() },
                    contentAlignment = Alignment.Center,
                ) {
                    WebIcon(if (engineState.playing) "pause" else "play", size = 15.dp, color = Color.White, filled = true)
                }
                Spacer(Modifier.width(6.dp))
                Box(
                    Modifier.size(30.dp).clip(androidx.compose.foundation.shape.CircleShape)
                        .background(Color(0x99000000))
                        .clickable { closeCompletely() },
                    contentAlignment = Alignment.Center,
                ) {
                    WebIcon("x", size = 15.dp, color = Color.White)
                }
            }
            // progress line
            val frac = if (engineState.durationMs > 0) {
                (engineState.positionMs.toFloat() / engineState.durationMs).coerceIn(0f, 1f)
            } else 0f
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(2.dp)
                    .background(Color(0x40FFFFFF)),
            ) {
                Box(
                    Modifier.fillMaxHeight().fillMaxWidth(frac)
                        .background(arcane.brand),
                )
            }
        }
    }
}

/** Download mini card — REMOVED: the user asked to not float a download
 *  progress pill over the tabs while something downloads. Live progress
 *  lives in the Downloads tab only. No-op stub keeps old references safe. */
@Suppress("UNUSED_PARAMETER")
@Composable
fun DownloadMiniCard(modifier: Modifier = Modifier) {
    // intentionally empty — the floating download pill is gone
}

/* ------------------------------------------------------------------ */
/* Quick Setup — first-launch defaults (ytkace parity).                 */
/* ------------------------------------------------------------------ */

@Composable
private fun QuickSetupOverlay() {
    val arcane = LocalArcaneColors.current
    val settings = Settings.current
    var visible by remember { mutableStateOf(!settings.quickSetupDone) }
    if (!visible) return

    var themeChoice by remember { mutableStateOf(settings.themeMode) }
    var autoplay by remember { mutableStateOf(settings.autoplayNext) }
    var speedChoice by remember { mutableStateOf(1f) }
    var captions by remember { mutableStateOf(settings.captionsDefaultOn) }
    var sponsor by remember { mutableStateOf(settings.sponsorBlock) }

    androidx.compose.ui.window.Dialog(onDismissRequest = { visible = false }) {
        androidx.compose.material3.Surface(
            color = arcane.surface,
            contentColor = arcane.text,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
            modifier = Modifier.fillMaxWidth().padding(20.dp),
        ) {
            Column(Modifier.padding(20.dp)) {
                Text("Quick Setup", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = arcane.text)
                Text(
                    "Pick your defaults — you can change everything later in Settings.",
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = arcane.text2,
                    modifier = Modifier.padding(top = 4.dp),
                )

                Spacer(Modifier.height(16.dp))
                Text("Theme", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = arcane.text2)
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("dark" to "Dark", "oled" to "OLED black", "light" to "Light").forEach { (v, label) ->
                        Text(
                            label,
                            color = if (themeChoice == v) arcane.bg else arcane.text,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clip(RoundedCornerShape(100.dp))
                                .background(if (themeChoice == v) arcane.text else arcane.surface2)
                                .clickable { themeChoice = v }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                Text("Playback speed", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = arcane.text2)
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1f to "Normal", 1.25f to "1.25x", 1.5f to "1.5x").forEach { (v, label) ->
                        Text(
                            label,
                            color = if (speedChoice == v) arcane.bg else arcane.text,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clip(RoundedCornerShape(100.dp))
                                .background(if (speedChoice == v) arcane.text else arcane.surface2)
                                .clickable { speedChoice = v }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                QuickSetupToggle("Autoplay the next episode", autoplay) { autoplay = !autoplay }
                QuickSetupToggle("Captions on when available", captions) { captions = !captions }
                QuickSetupToggle("SponsorBlock segment skipping", sponsor) { sponsor = !sponsor }

                Spacer(Modifier.height(18.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(100.dp))
                        .background(arcane.brand)
                        .clickable {
                            Settings.update {
                                it.copy(
                                    themeMode = themeChoice,
                                    autoplayNext = autoplay,
                                    defaultSpeed = speedChoice,
                                    captionsDefaultOn = captions,
                                    sponsorBlock = sponsor,
                                    quickSetupDone = true,
                                )
                            }
                            visible = false
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "Start watching",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickSetupToggle(label: String, on: Boolean, onToggle: () -> Unit) {
    val arcane = LocalArcaneColors.current
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = arcane.text, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Box(
            Modifier
                .width(38.dp)
                .height(22.dp)
                .clip(RoundedCornerShape(100.dp))
                .background(if (on) arcane.brand else arcane.text.copy(alpha = 0.25f))
                .padding(2.dp),
            contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            Box(Modifier.size(18.dp).clip(CircleShape).background(Color.White))
        }
    }
}
