package com.arcane

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arcane.core.CrashBox
import com.arcane.core.store.DownloadItem
import com.arcane.core.theme.ArcaneTheme
import com.arcane.core.theme.Glass
import com.arcane.core.theme.GlassSurface
import com.arcane.core.theme.LocalArcaneColors
import com.arcane.ui.home.HomeScreen
import com.arcane.ui.manga.MangaScreen
import com.arcane.ui.schedule.ScheduleScreen
import com.arcane.ui.mylist.MyListScreen
import com.arcane.ui.downloads.DownloadsScreen
import com.arcane.ui.you.YouScreen
import com.arcane.ui.search.SearchScreen
import com.arcane.ui.watch.WatchScreen
import com.arcane.ui.reader.ReaderScreen
import com.arcane.player.OfflinePlayerScreen

/** Root navigation tab. */
sealed class Tab(val id: String, val label: String) {
    data object Home : Tab("home", "Home")
    data object Manga : Tab("manga", "Manga")
    data object Schedule : Tab("schedule", "Schedule")
    data object Library : Tab("library", "Library")
    data object Downloads : Tab("downloads", "Downloads")
    data object You : Tab("you", "You")
}

/** Watch-page navigation argument. */
data class WatchArgs(val mediaId: Int, val episode: Int = 1, val startAtMs: Long = 0)

/** Reader navigation argument. */
data class ReaderArgs(val mangaId: String, val chapterId: String, val startPage: Int = 0)

/**
 * App root — YouTube-style layout with MeeTube's floating liquid-glass nav
 * capsule, six tabs, watch/reader/offline-player overlays and voice search.
 * One shared codebase (KMP/CMP), same look on Android and iOS.
 */
@Composable
fun App() {
    val settings = com.arcane.core.store.Settings.current
    // Crash black box (Scriptura pattern): the previous run's verdict shows
    // once at startup so a device-only kill is never silent again.
    var crashReport by remember { mutableStateOf(CrashBox.collect()) }
    LaunchedEffect(Unit) { CrashBox.markStage("compose") }
    ArcaneTheme(mode = settings.themeMode, accentId = settings.accentPalette) {
        var tab by remember { mutableStateOf<Tab>(Tab.Home) }
        var watch by remember { mutableStateOf<WatchArgs?>(null) }
        var reader by remember { mutableStateOf<ReaderArgs?>(null) }
        var offline by remember { mutableStateOf<DownloadItem?>(null) }
        var searching by remember { mutableStateOf(false) }
        var voiceRequested by remember { mutableStateOf(false) }

        LaunchedEffect(Unit) {
            CrashBox.markStage("ui-ready")
        }

        fun openWatch(mediaId: Int, ep: Int = 1, startAtMs: Long = 0) {
            watch = WatchArgs(mediaId, ep, startAtMs)
        }

        when {
            offline != null -> {
                val item = offline!!
                OfflinePlayerScreen(
                    item = item,
                    onBack = { offline = null },
                )
            }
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
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    when (tab) {
                        Tab.Home -> HomeScreen(
                            onOpenSearch = { searching = true; voiceRequested = false },
                            onOpenVoice = { searching = true; voiceRequested = true },
                            onOpenAnime = { id, ep -> openWatch(id, ep) },
                        )
                        Tab.Manga -> MangaScreen(
                            onOpenSearch = { searching = true },
                            onOpenReader = { mangaId, chapterId -> reader = ReaderArgs(mangaId, chapterId) },
                        )
                        Tab.Schedule -> ScheduleScreen(
                            onOpenAnime = { id -> openWatch(id, 1) },
                        )
                        Tab.Library -> MyListScreen(
                            onOpenAnime = { id -> openWatch(id, 1) },
                            onOpenManga = { id -> reader = ReaderArgs(mangaId = id, chapterId = "") },
                        )
                        Tab.Downloads -> DownloadsScreen(
                            onPlayOffline = { item -> offline = item },
                        )
                        Tab.You -> YouScreen(
                            onOpenSearch = { searching = true },
                        )
                    }

                    // ---- MeeTube floating liquid-glass nav capsule ----
                    GlassSurface(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = 16.dp)
                            .padding(bottom = 10.dp)
                            .fillMaxWidth()
                            .heightIn(min = 64.dp),
                        corner = 32.dp,
                        tint = Glass.NavTint,
                    ) {
                        val arcane = LocalArcaneColors.current
                        val tabs = listOf(
                            Tab.Home, Tab.Manga, Tab.Schedule, Tab.Library, Tab.Downloads, Tab.You,
                        )
                        Row(
                            Modifier.fillMaxSize().padding(horizontal = 4.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                        ) {
                            tabs.forEach { t ->
                                val selected = tab == t
                                Column(
                                    Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(24.dp))
                                        .background(if (selected) Glass.GlassSelected else Color.Transparent)
                                        .clickable { tab = t }
                                        .padding(vertical = 6.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center,
                                ) {
                                    Text(
                                        text = iconFor(t),
                                        color = if (selected) MaterialTheme.colorScheme.onBackground else arcane.secondaryText,
                                        fontSize = 18.sp,
                                    )
                                    Text(
                                        t.label,
                                        fontSize = 10.sp,
                                        fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                                        color = if (selected) MaterialTheme.colorScheme.onBackground else arcane.secondaryText,
                                    )
                                }
                            }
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
    Tab.Library -> "☰"
    Tab.Downloads -> "⤓"
    Tab.You -> "◉"
}
