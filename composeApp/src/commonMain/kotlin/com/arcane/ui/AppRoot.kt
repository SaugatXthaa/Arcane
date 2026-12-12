package com.arcane.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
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
            onSwitchSeries = { id -> openWatchReplace(id, 1) },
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
 * platforms). A draggable + PINCH-RESIZABLE glass card that keeps playing
 * the watch page's still-alive engine over any tab. Buttons: play/pause,
 * close; tap the video body to reopen the watch page at the same episode.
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

    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val maxWidthPx = constraints.maxWidth.toFloat()
        val maxHeightPx = constraints.maxHeight.toFloat()

        val winWidthDp = MiniPlayer.widthDp.dp.coerceIn(140.dp, 320.dp)
        val winWidthPx = with(density) { winWidthDp.toPx() }
        val winHeightPx = winWidthPx * 9f / 16f

        // default dock: bottom-end above the floating nav
        val defX = maxWidthPx - winWidthPx - with(density) { 14.dp.toPx() }
        val defY = maxHeightPx - winHeightPx - with(density) { 150.dp.toPx() }

        var posX by remember { mutableStateOf(MiniPlayer.posX.takeUnless { it.isNaN() } ?: defX) }
        var posY by remember { mutableStateOf(MiniPlayer.posY.takeUnless { it.isNaN() } ?: defY) }
        var winW by remember { mutableStateOf(winWidthPx) }

        // keep clamped when the window resizes via pinch
        val clampedX = posX.coerceIn(0f, (maxWidthPx - winW).coerceAtLeast(0f))
        val clampedY = posY.coerceIn(0f, (maxHeightPx - winHeightPx).coerceAtLeast(0f))

        val engineState by engine.state.collectAsState()

        Box(
            Modifier
                .offset { IntOffset(clampedX.roundToInt(), clampedY.roundToInt()) }
                .width(with(density) { winW.toDp() })
                .height(with(density) { winHeightPx.toDp() })
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
                .background(Color.Black)
                .border(0.5.dp, arcane.line, androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        if (zoom != 1f) {
                            val newW = (winW * zoom).coerceIn(
                                with(density) { 140.dp.toPx() },
                                with(density) { 320.dp.toPx() },
                            )
                            MiniPlayer.widthDp = with(density) { newW.toDp().value }
                            winW = newW
                        }
                        MiniPlayer.posX = (posX + pan.x).coerceIn(0f, (maxWidthPx - winW).coerceAtLeast(0f))
                        MiniPlayer.posY = (posY + pan.y).coerceIn(0f, (maxHeightPx - winHeightPx).coerceAtLeast(0f))
                        posX = MiniPlayer.posX
                        posY = MiniPlayer.posY
                    }
                },
        ) {
            // tap the video body → reopen the watch page (same engine resumes)
            Box(
                Modifier.fillMaxSize()
                    .clickable { onReopen(MiniPlayer.mediaId, MiniPlayer.episode) },
            ) {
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
                        .clickable {
                            com.arcane.ui.watch.WatchEnginePool.releaseAndClear()
                            MiniPlayer.dismiss()
                            toast.show("Miniplayer closed")
                        },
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
