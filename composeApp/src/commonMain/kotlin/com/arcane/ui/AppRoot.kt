package com.arcane

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arcane.core.CrashBox
import com.arcane.core.theme.ArcaneTheme
import com.arcane.core.theme.LocalArcaneColors
import com.arcane.core.theme.YTRed
import com.arcane.ui.home.HomeScreen
import com.arcane.ui.manga.MangaScreen
import com.arcane.ui.schedule.ScheduleScreen
import com.arcane.ui.mylist.MyListScreen
import com.arcane.ui.downloads.DownloadsScreen
import com.arcane.ui.you.YouScreen
import com.arcane.ui.search.SearchScreen
import com.arcane.ui.watch.WatchScreen
import com.arcane.ui.reader.ReaderScreen

/** Root navigation tab. */
sealed class Tab(val id: String, val label: String) {
    data object Home : Tab("home", "Home")
    data object Manga : Tab("manga", "Manga")
    data object Schedule : Tab("schedule", "Schedule")
    data object MyList : Tab("mylist", "My List")
    data object Downloads : Tab("downloads", "Downloads")
    data object You : Tab("you", "You")
}

/** Watch-page navigation argument. */
data class WatchArgs(val mediaId: Int, val episode: Int = 1, val startAtMs: Long = 0)

/** Reader navigation argument. */
data class ReaderArgs(val mangaId: String, val chapterId: String, val startPage: Int = 0)

/**
 * App root — YouTube-style bottom navigation with six tabs, watch/reader
 * overlays and voice-search entry. One shared codebase (KMP/CMP).
 */
@Composable
fun App() {
    val settings = com.arcane.core.store.Settings.current
    // Crash black box (Scriptura pattern): the previous run's verdict shows
    // once at startup so a device-only kill is never silent again.
    var crashReport by remember { mutableStateOf(CrashBox.collect()) }
    LaunchedEffect(Unit) { CrashBox.markStage("compose") }
    ArcaneTheme(mode = settings.themeMode) {
        val arcane = LocalArcaneColors.current
        var tab by remember { mutableStateOf<Tab>(Tab.Home) }
        var watch by remember { mutableStateOf<WatchArgs?>(null) }
        var reader by remember { mutableStateOf<ReaderArgs?>(null) }
        var searching by remember { mutableStateOf(false) }
        var voiceRequested by remember { mutableStateOf(false) }
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        var snackbar by remember { mutableStateOf<String?>(null) }

        // preload home feed once
        LaunchedEffect(Unit) {
            CrashBox.markStage("ui-ready")
        }

        fun openWatch(mediaId: Int, ep: Int = 1, startAtMs: Long = 0) {
            if (!com.arcane.core.store.Settings.current.incognito) {
                // progress row will be created by the player host
            }
            watch = WatchArgs(mediaId, ep, startAtMs)
        }

        when {
            reader != null -> {
                val args = reader!!
                ReaderScreen(
                    args = args,
                    onBack = { reader = null },
                )
            }
            watch != null -> {
                val args = watch!!
                WatchScreen(
                    mediaId = args.mediaId,
                    episode = args.episode,
                    startAtMs = args.startAtMs,
                    onBack = { watch = null },
                    onOpenMedia = { id -> watch = WatchArgs(id, 1) },
                )
            }
            searching -> {
                SearchScreen(
                    onBack = { searching = false },
                    onOpenAnime = { id, ep -> searching = false; openWatch(id, ep) },
                    onOpenManga = { id -> searching = false; reader = ReaderArgs(mangaId = id, chapterId = "") },
                    initialVoice = voiceRequested,
                    onVoiceConsumed = { voiceRequested = false },
                )
            }
            else -> {
                Scaffold(
                    containerColor = MaterialTheme.colorScheme.background,
                    bottomBar = {
                        NavigationBar(containerColor = arcane.navBg, tonalElevation = 0.dp) {
                            val tabs = listOf(Tab.Home, Tab.Manga, Tab.Schedule, Tab.MyList, Tab.Downloads, Tab.You)
                            tabs.forEach { t ->
                                NavigationBarItem(
                                    selected = tab == t,
                                    onClick = { tab = t },
                                    icon = {
                                        Text(
                                            text = iconFor(t),
                                            color = if (tab == t) Color.Unspecified else arcane.secondaryText,
                                            fontSize = 19.sp,
                                        )
                                    },
                                    label = {
                                        Text(
                                            t.label,
                                            fontSize = 10.sp,
                                            fontWeight = if (tab == t) FontWeight.Medium else FontWeight.Normal,
                                            color = if (tab == t) MaterialTheme.colorScheme.onBackground else arcane.secondaryText,
                                        )
                                    },
                                    colors = NavigationBarItemDefaults.colors(
                                        indicatorColor = Color.Transparent,
                                    ),
                                )
                            }
                        }
                    },
                ) { padding ->
                    Box(Modifier.padding(padding)) {
                        when (tab) {
                            Tab.Home -> HomeScreen(
                                onOpenSearch = { searching = true; voiceRequested = false },
                                onOpenAnime = { id, ep -> openWatch(id, ep) },
                                onOpenSettings = { tab = Tab.You },
                            )
                            Tab.Manga -> MangaScreen(
                                onOpenSearch = { searching = true },
                                onOpenReader = { mangaId, chapterId -> reader = ReaderArgs(mangaId, chapterId) },
                            )
                            Tab.Schedule -> ScheduleScreen(
                                onOpenAnime = { id -> openWatch(id, 1) },
                            )
                            Tab.MyList -> MyListScreen(
                                onOpenAnime = { id -> openWatch(id, 1) },
                                onOpenManga = { id -> reader = ReaderArgs(mangaId = id, chapterId = "") },
                            )
                            Tab.Downloads -> DownloadsScreen()
                            Tab.You -> YouScreen(
                                onOpenSearch = { searching = true },
                            )
                        }
                    }
                }
            }
        }

        // Crash report from the previous run — shown once, dismissed clears it.
        crashReport?.let { report ->
            androidx.compose.ui.window.Dialog(onDismissRequest = { CrashBox.clear(); crashReport = null }) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            "Previous launch crashed",
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            report,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState()),
                        )
                        Spacer(Modifier.height(12.dp))
                        TextButton(
                            onClick = { CrashBox.clear(); crashReport = null },
                            modifier = Modifier.align(Alignment.End),
                        ) { Text("Dismiss") }
                    }
                }
            }
        }
    }
}

private fun iconFor(tab: Tab): String = when (tab) {
    Tab.Home -> "⌂"
    Tab.Manga -> "▤"
    Tab.Schedule -> "▦"
    Tab.MyList -> "☰"
    Tab.Downloads -> "⤓"
    Tab.You -> "◉"
}
