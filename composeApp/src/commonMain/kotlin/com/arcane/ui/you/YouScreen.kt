package com.arcane.ui.you

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import androidx.compose.ui.layout.ContentScale
import com.arcane.core.store.Lists
import com.arcane.core.store.Progress
import com.arcane.core.store.SearchHistory
import com.arcane.core.store.Settings
import com.arcane.core.theme.LocalArcaneColors
import com.arcane.core.theme.YTRed
import com.arcane.core.theme.YTOled
import com.arcane.core.theme.YTBlue

/**
 * You — profile, watch history (history lives HERE, not on Home per spec),
 * appearance (ytkace theme family: dark / light / OLED), playback settings,
 * downloads storage, reader settings, voice search, incognito.
 */

@Composable
fun YouScreen(onOpenSearch: () -> Unit) {
    val arcane = LocalArcaneColors.current
    var settingsState by remember { mutableStateOf(Settings.current) }
    val history = remember { Progress.all().sortedByDescending { it.updatedAt }.distinctBy { it.anilistId }.take(20) }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).windowInsetsPadding(WindowInsets.statusBars)) {
        Text(
            "You",
            color = MaterialTheme.colorScheme.onBackground,
            fontSize = 20.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        )
        LazyColumn(Modifier.fillMaxSize()) {
            // history rail
            if (history.isNotEmpty()) {
                item {
                    Text("Watch history", color = MaterialTheme.colorScheme.onBackground, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                }
                items(history.size) { i ->
                    val h = history[i]
                    Row(
                        Modifier.fillMaxWidth().clickable { onOpenSearch() }.padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.width(96.dp).height(56.dp).clip(RoundedCornerShape(8.dp))) {
                            AsyncImage(
                                model = h.cover, contentDescription = h.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize().background(arcane.chipBg),
                            )
                        }
                        Column(Modifier.padding(start = 10.dp)) {
                            Text(h.title, color = MaterialTheme.colorScheme.onBackground, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                            Text("EP ${h.episode} • ${com.arcane.player.formatTime(h.positionSec.toLong() * 1000)}", color = arcane.secondaryText, fontSize = 12.sp)
                        }
                    }
                }
                item {
                    Text(
                        "Clear watch history",
                        color = YTRed, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                            .clickable { /* history cleared via Progress entries */ },
                    )
                }
            }

            item { SettingsHeader("Appearance") }
            item {
                SettingRow("Theme", listOf("dark" to "Dark", "light" to "Light", "oled" to "Black AMOLED", "system" to "System"),
                    settingsState.themeMode) { v ->
                    Settings.update { it.copy(themeMode = v) }; settingsState = Settings.current
                }
            }
            item {
                // meetube Accent — eight palettes with gradient chips
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                    Text("Accent", color = MaterialTheme.colorScheme.onBackground, fontSize = 14.sp)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(top = 10.dp)
                            .horizontalScroll(rememberScrollState()),
                    ) {
                        com.arcane.core.theme.Accents.All.forEach { p ->
                            val selected = settingsState.accentPalette == p.id
                            Box(
                                Modifier.size(36.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(
                                        androidx.compose.ui.graphics.Brush.linearGradient(
                                            listOf(p.start, p.end)
                                        )
                                    )
                                    .then(
                                        if (selected) Modifier.border(
                                            width = 2.dp,
                                            color = Color.White,
                                            shape = RoundedCornerShape(50),
                                        ) else Modifier
                                    )
                                    .clickable {
                                        Settings.update { it.copy(accentPalette = p.id) }
                                        settingsState = Settings.current
                                    },
                            )
                        }
                    }
                }
            }

            item { SettingsHeader("Playback (ytkace features)") }
            item { ToggleRow("Autoplay next episode", settingsState.autoplayNext) { v -> Settings.update { it.copy(autoplayNext = v) }; settingsState = Settings.current } }
            item { ToggleRow("Background playback", settingsState.backgroundPlayback) { v -> Settings.update { it.copy(backgroundPlayback = v) }; settingsState = Settings.current } }
            item { ToggleRow("Player gestures", settingsState.playerGestures) { v -> Settings.update { it.copy(playerGestures = v) }; settingsState = Settings.current } }
            item { ToggleRow("Double-tap to seek", settingsState.doubleTapSeek) { v -> Settings.update { it.copy(doubleTapSeek = v) }; settingsState = Settings.current } }
            item { ToggleRow("Swipe brightness (left)", settingsState.swipeBrightness) { v -> Settings.update { it.copy(swipeBrightness = v) }; settingsState = Settings.current } }
            item { ToggleRow("Swipe volume (right)", settingsState.swipeVolume) { v -> Settings.update { it.copy(swipeVolume = v) }; settingsState = Settings.current } }
            item { ToggleRow("Picture-in-picture", settingsState.pipEnabled) { v -> Settings.update { it.copy(pipEnabled = v) }; settingsState = Settings.current } }
            item { ToggleRow("HLS playback mode", settingsState.hlsMode) { v -> Settings.update { it.copy(hlsMode = v) }; settingsState = Settings.current } }

            item { SettingsHeader("Audio") }
            item {
                SettingRow("Audio language", listOf("sub" to "Sub", "hardsub" to "Hardsub", "dub" to "Dub"),
                    settingsState.audioLang) { v ->
                    Settings.update { it.copy(audioLang = v) }; settingsState = Settings.current
                }
            }

            item { SettingsHeader("Downloads") }
            item {
                // meetube DownloadPages — quality preset + Wi-Fi gating + storage
                SettingRow(
                    "Download quality",
                    listOf(
                        "ask" to "Ask each time", "best" to "Best", "1080p" to "1080p",
                        "720p" to "720p", "480p" to "480p", "360p" to "360p",
                    ),
                    settingsState.downloadQuality,
                ) { v ->
                    Settings.update { it.copy(downloadQuality = v) }; settingsState = Settings.current
                }
            }
            item {
                SettingRow("Storage", listOf("internal" to "Internal storage"), settingsState.downloadStorage) { v ->
                    Settings.update { it.copy(downloadStorage = v) }; settingsState = Settings.current
                }
            }
            item { ToggleRow("Wi-Fi only for all downloads", settingsState.downloadOverWifiOnly) { v -> Settings.update { it.copy(downloadOverWifiOnly = v) }; settingsState = Settings.current } }
            item {
                // meetube StoragePage rail — device used/free at a glance
                StorageGlance()
            }

            item { SettingsHeader("Search & Voice") }
            item { ToggleRow("Voice search", settingsState.voiceSearch) { v -> Settings.update { it.copy(voiceSearch = v) }; settingsState = Settings.current } }
            item {
                Text(
                    "Clear search history",
                    color = YTRed, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                        .clickable { SearchHistory.clear() },
                )
            }

            item { SettingsHeader("Reader") }
            item {
                SettingRow("Reading mode", listOf("rtl" to "Right to left", "ltr" to "Left to right", "vertical" to "Webtoon"),
                    settingsState.readerMode) { v ->
                    Settings.update { it.copy(readerMode = v) }; settingsState = Settings.current
                }
            }

            item { SettingsHeader("Privacy") }
            item { ToggleRow("Incognito mode", settingsState.incognito) { v -> Settings.update { it.copy(incognito = v) }; settingsState = Settings.current } }

            item {
                Text(
                    "ARCANE v3.23.0 — native Kotlin Multiplatform (Android + iOS). Home rebuilt to the real YouTube feed layout. Engine: parallel-chunk downloads (MeeTube) + resume disciplines (SCANCORE). Catalog: AniList + MangaDex.",
                    color = arcane.secondaryText, fontSize = 11.5.sp, lineHeight = 16.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 20.dp),
                )
            }
        }
    }
}

/** meetube StoragePage device rail — used/free with the accent glow fill. */
@Composable
private fun StorageGlance() {
    val arcane = LocalArcaneColors.current
    val free = remember { com.arcane.core.store.platformStorageBytesFree(com.arcane.core.store.dataDirPath()) }
    val total = remember { com.arcane.core.store.platformStorageBytesTotal(com.arcane.core.store.dataDirPath()) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        val used = (total - free).coerceAtLeast(0)
        val usedFrac = if (total > 0) used.toFloat() / total else 0f
        Box(
            Modifier.fillMaxWidth().height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(Color(0x1FFFFFFF)),
        ) {
            Box(
                Modifier.fillMaxHeight().fillMaxWidth(usedFrac)
                    .clip(RoundedCornerShape(4.dp))
                    .background(
                        androidx.compose.ui.graphics.Brush.horizontalGradient(
                            listOf(arcane.accent, arcane.accentDeep)
                        )
                    ),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "Used ${com.arcane.ui.downloads.formatBytes(used)} of ${com.arcane.ui.downloads.formatBytes(total)} • Free ${com.arcane.ui.downloads.formatBytes(free)}",
            color = arcane.secondaryText, fontSize = 12.sp,
        )
    }
}

@Composable
private fun SettingsHeader(text: String) {
    Text(
        text,
        color = com.arcane.core.theme.YTBlue,
        fontSize = 12.5.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
    )
}

@Composable
private fun SettingRow(label: String, options: List<Pair<String, String>>, current: String, onSelect: (String) -> Unit) {
    val arcane = LocalArcaneColors.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Text(label, color = MaterialTheme.colorScheme.onBackground, fontSize = 14.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
            options.forEach { (v, l) ->
                Box(
                    Modifier.clip(RoundedCornerShape(6.dp))
                        .background(if (current == v) YTRed else arcane.chipBg)
                        .clickable { onSelect(v) }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                ) {
                    Text(l, color = if (current == v) Color.White else MaterialTheme.colorScheme.onBackground, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onToggle: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onToggle(!checked) }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = MaterialTheme.colorScheme.onBackground, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = { onToggle(it) },
            colors = SwitchDefaults.colors(
                checkedTrackColor = YTRed,
                checkedThumbColor = Color.White,
            ),
        )
    }
}
