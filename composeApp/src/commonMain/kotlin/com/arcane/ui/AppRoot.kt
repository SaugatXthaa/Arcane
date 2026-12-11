package com.arcane.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
<<<<<<< HEAD
=======
import androidx.compose.foundation.gestures.detectTransformGestures
>>>>>>> main
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
<<<<<<< HEAD
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arcane.core.CrashBox
=======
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
>>>>>>> main
import com.arcane.core.store.DownloadItem
import com.arcane.core.store.Settings
import com.arcane.core.theme.ArcaneTheme
import com.arcane.core.theme.LocalArcaneColors
<<<<<<< HEAD
=======
import com.arcane.player.MiniPlayer
import com.arcane.player.PlayerSurface
>>>>>>> main
import com.arcane.ui.components.*
import com.arcane.ui.home.HomeScreen
import com.arcane.ui.manga.MangaScreen
import com.arcane.ui.schedule.ScheduleScreen
<<<<<<< HEAD
import com.arcane.ui.mylist.MyListScreen
import com.arcane.ui.downloads.DownloadsScreen
import com.arcane.ui.settings.SettingsPageScreen
import com.arcane.ui.watch.WatchScreen
import com.arcane.ui.reader.ReaderScreen
=======
import com.arcane.ui.downloads.DownloadsScreen
import com.arcane.ui.library.LibraryScreen
import com.arcane.ui.library.ComicDetailScreen
import com.arcane.ui.settings.SettingsPageScreen
import com.arcane.ui.watch.WatchScreen
import com.arcane.ui.reader.ReaderScreen
import com.arcane.ui.shorts.ShortsScreen
import com.arcane.ui.shorts.ShortsItem
>>>>>>> main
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
    data class ResultsRoute(val query: String = "", val genre: String = "") : Route()
<<<<<<< HEAD
    data class SettingsRoute(val page: String) : Route()
=======
    data class ShortsRoute(val items: List<ShortsItem>, val startIndex: Int, val section: String) : Route()
    data class SettingsRoute(val page: String) : Route()
    data class ComicRoute(val hid: String) : Route()
>>>>>>> main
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
        fun openReader(mangaId: String, chapterId: String, page: Int = 0) = push(Route.ReaderRoute(ReaderArgs(mangaId, chapterId, page)))
        fun openSearch(query: String = "", voice: Boolean = false) = push(Route.ResultsRoute(query))

        CompositionLocalProvider(LocalToast provides toast) {
            Box(Modifier.fillMaxSize().background(com.arcane.core.theme.LocalArcaneColors.current.bg)) {
                val top = backStack.lastOrNull()
                when {
                    top is Route.OfflineRoute -> {
                        OfflinePlayerScreen(item = top.item, onBack = { pop() })
                    }
                    top is Route.ReaderRoute -> {
                        ReaderScreen(args = top.args, onBack = { pop() })
                    }
                    top is Route.WatchRoute -> {
                        WatchScreen(
                            mediaId = top.args.mediaId,
                            episode = top.args.episode,
                            startAtMs = top.args.startAtMs,
                            onBack = { pop() },
                            onOpenMedia = { id -> openWatch(id, 1) },
                            onOpenDetail = { id -> openWatch(id, 1) },
                            onOpenSearch = { q -> openSearch(q) },
<<<<<<< HEAD
=======
                            onOpenSettings = { page -> push(Route.SettingsRoute(page)) },
                        )
                    }
                    top is Route.ShortsRoute -> {
                        ShortsScreen(
                            items = top.items,
                            startIndex = top.startIndex,
                            section = top.section,
                            onBack = { pop() },
                            onWatch = { id, ep -> openWatch(id, ep) },
                            onDetail = { id -> push(Route.DetailRoute(id)) },
>>>>>>> main
                        )
                    }
                    top is Route.DetailRoute -> {
                        DetailScreen(
                            mediaId = top.mediaId,
                            onBack = { pop() },
                            onOpenWatch = { id, ep -> openWatch(id, ep) },
                        )
                    }
                    top is Route.HistoryRoute -> {
                        HistoryScreen(
                            onBack = { pop() },
                            onOpenWatch = { id, ep -> openWatch(id, ep) },
                            onOpenProfile = { push(Route.ProfileRoute) },
                        )
                    }
                    top is Route.ProfileRoute -> {
                        ProfileScreen(
                            onBack = { pop() },
                            onOpenSettings = { page -> push(Route.SettingsRoute(page)) },
                        )
                    }
                    top is Route.ResultsRoute -> {
                        ResultsScreen(
                            initialQuery = top.query,
                            initialGenre = top.genre,
                            onBack = { pop() },
                            onOpenWatch = { id, ep -> openWatch(id, ep) },
                            onOpenDetail = { id -> push(Route.DetailRoute(id)) },
                            onOpenManga = { id -> openReader(id, "") },
                        )
                    }
<<<<<<< HEAD
=======
                    top is Route.ComicRoute -> {
                        ComicDetailScreen(
                            hid = top.hid,
                            onBack = { pop() },
                            onOpenReader = { seriesId, chapterId -> openReader(seriesId, chapterId) },
                        )
                    }
>>>>>>> main
                    top is Route.SettingsRoute -> {
                        SettingsPageScreen(
                            page = top.page,
                            onBack = { pop() },
                            onOpenPage = { p -> push(Route.SettingsRoute(p)) },
                            onOpenHistory = { push(Route.HistoryRoute) },
                            onOpenProfile = { push(Route.ProfileRoute) },
                        )
                    }
                    else -> {
                        // ---- tab scaffold (root) ----
                        var scrollHidden by remember { mutableStateOf(false) }
                        Box(Modifier.fillMaxSize()) {
                            when (tab.value) {
                                "manga" -> MangaScreen(
                                    onOpenSearch = { openSearch() },
                                    onOpenReader = { mangaId, chapterId -> openReader(mangaId, chapterId) },
                                    onOpenManga = { id -> openReader(id, "") },
                                    onOpenSettings = { push(Route.SettingsRoute("manga")) },
                                    onScrollHide = { scrollHidden = it },
<<<<<<< HEAD
=======
                                    onOpenComic = { hid -> push(Route.ComicRoute(hid)) },
>>>>>>> main
                                )
                                "schedule" -> ScheduleScreen(
                                    onOpenAnime = { id -> openWatch(id, 1) },
                                    onScrollHide = { scrollHidden = it },
                                )
<<<<<<< HEAD
                                "mylist" -> MyListScreen(
                                    onOpenAnime = { id -> openWatch(id, 1) },
                                    onOpenManga = { id -> openReader(id, "") },
                                    onOpenDetail = { id -> push(Route.DetailRoute(id)) },
                                    onOpenImportExport = { push(Route.SettingsRoute("import-export")) },
=======
                                "library" -> LibraryScreen(
                                    onOpenAnime = { id -> openWatch(id, 1) },
                                    onOpenComic = { hid -> push(Route.ComicRoute(hid)) },
                                    onOpenReaderComic = { seriesId, chapterId -> openReader(seriesId, chapterId) },
>>>>>>> main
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
                                    onOpenSearch = { openSearch() },
                                    onOpenVoice = { openSearch(voice = true) },
                                    onOpenDetail = { id -> push(Route.DetailRoute(id)) },
<<<<<<< HEAD
=======
                                    onOpenShorts = { items, startIndex, section ->
                                        push(Route.ShortsRoute(items, startIndex, section))
                                    },
>>>>>>> main
                                    onScrollHide = { scrollHidden = it },
                                )
                            }

                            // ---- web chrome over the tab content ----
                            val arcane = LocalArcaneColors.current
                            // HOME ONLY: the logo/search/bell chrome renders on the
                            // home tab; every other tab draws its own page header
                            if (tab.value == "home") {
                                WebTopBar(
                                    visible = !scrollHidden,
                                    onOpenSearch = { openSearch() },
                                    onOpenVoice = { openSearch(voice = true) },
                                )
                            }
                            if (tab.value == "you") {
                                // You page draws its own large title under the bar
                            }
                            DownloadMiniCard(
                                modifier = Modifier.align(Alignment.BottomCenter)
                                    .navigationBarsPadding() // keep above the system nav bar (B-03)
                                    .padding(bottom = 86.dp),
                            )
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
                }

                ToastHost(toast)
            }

<<<<<<< HEAD
=======
            // ---- floating miniplayer (YouTube PiP parity) — floats above
            //      everything except when the watch page itself is open ----
            FloatingMiniPlayerOverlay(
                hidden = backStack.lastOrNull() is Route.WatchRoute,
                onReopen = { id, ep -> openWatch(id, ep) },
            )

>>>>>>> main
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

<<<<<<< HEAD
=======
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

>>>>>>> main
/** Download mini card — live progress of the active download (web DownloadMini). */
@Composable
fun DownloadMiniCard(modifier: Modifier = Modifier) {
    val arcane = LocalArcaneColors.current
    val items by com.arcane.downloads.DownloadManager.items.collectAsState()
    val active = items.firstOrNull { it.state == "downloading" || it.state == "queued" } ?: return
    val toast = LocalToast.current
    val stage = when (active.state) {
        "queued" -> "Queued"
        "downloading" -> "Downloading"
        else -> "Preparing download"
    }
    val mb = active.bytesDownloaded / (1024.0 * 1024.0)
    val total = active.bytesTotal / (1024.0 * 1024.0)
    val sizeLine = if (total > 0) " • ${dec(mb, 1)} / ${dec(total, 1)} MB" else ""
    Row(
        modifier
            .fillMaxWidth(0.94f)
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(22.dp))
            .background(if (arcane.isDark) Color(0xC71C1C1C) else Color(0xC7FAFAFA))
            .border(0.5.dp, arcane.line, androidx.compose.foundation.shape.RoundedCornerShape(22.dp))
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        com.arcane.ui.components.CoverAvatar(active.cover, size = 44.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row {
                Text(
                    "${active.title} • EP${active.episode}",
                    color = arcane.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text("${active.progressPct.toInt()}%", color = arcane.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            Text("$stage$sizeLine", color = arcane.text.copy(alpha = 0.7f), fontSize = 11.sp, maxLines = 1)
            Spacer(Modifier.height(4.dp))
            Box(
                Modifier.fillMaxWidth().height(3.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(2.dp))
                    .background(arcane.text.copy(alpha = 0.25f))
            ) {
                Box(
                    Modifier.fillMaxWidth(maxOf(0.02f, active.progressPct / 100f)).fillMaxHeight()
                        .clip(androidx.compose.foundation.shape.RoundedCornerShape(2.dp)).background(arcane.text)
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier.size(28.dp).clip(androidx.compose.foundation.shape.CircleShape)
                .clickable {
                    com.arcane.downloads.DownloadManager.remove(active)
                    toast.show("Download canceled")
                },
            contentAlignment = Alignment.Center,
        ) {
            WebIcon("x", size = 16.dp, color = arcane.text2)
        }
    }
}
