package com.arcane.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arcane.core.CrashBox
import com.arcane.core.store.DownloadItem
import com.arcane.core.store.Settings
import com.arcane.core.theme.ArcaneTheme
import com.arcane.core.theme.LocalArcaneColors
import com.arcane.ui.components.*
import com.arcane.ui.home.HomeScreen
import com.arcane.ui.manga.MangaScreen
import com.arcane.ui.schedule.ScheduleScreen
import com.arcane.ui.mylist.MyListScreen
import com.arcane.ui.downloads.DownloadsScreen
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
    data class ResultsRoute(val query: String = "", val genre: String = "") : Route()
    data class ShortsRoute(val items: List<ShortsItem>, val startIndex: Int, val section: String) : Route()
    data class SettingsRoute(val page: String) : Route()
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
                                )
                                "schedule" -> ScheduleScreen(
                                    onOpenAnime = { id -> openWatch(id, 1) },
                                    onScrollHide = { scrollHidden = it },
                                )
                                "mylist" -> MyListScreen(
                                    onOpenAnime = { id -> openWatch(id, 1) },
                                    onOpenManga = { id -> openReader(id, "") },
                                    onOpenDetail = { id -> push(Route.DetailRoute(id)) },
                                    onOpenImportExport = { push(Route.SettingsRoute("import-export")) },
                                    onOpenHistory = { push(Route.HistoryRoute) },
                                    onOpenDownloads = { tab.value = "downloads"; scrollHidden = false },
                                    onOpenSchedule = { tab.value = "schedule"; scrollHidden = false },
                                    onOpenHome = { tab.value = "home"; scrollHidden = false },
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
                                    onOpenShorts = { items, startIndex, section ->
                                        push(Route.ShortsRoute(items, startIndex, section))
                                    },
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
