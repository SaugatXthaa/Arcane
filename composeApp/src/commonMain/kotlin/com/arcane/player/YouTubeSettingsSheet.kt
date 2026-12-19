package com.arcane.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arcane.core.store.Settings
import com.arcane.features.SleepTimer
import com.arcane.player.ui.YouTubeRed
import com.arcane.player.ui.YouTubeRoboto
import com.arcane.player.ui.YouTubeSheetBg
import com.arcane.player.ui.YtIcon

/**
 * YouTubeSettingsSheet — the rebuilt player's settings pages (rebuild spec:
 * `player/YouTubeSettingsSheet.kt`). 1:1 with the official YouTube app sheet
 * (reference screenshots IMG_6627/IMG_6628):
 *
 * MAIN: Quality · Playback speed · Captions · Audio track · Lock screen ·
 *       On-the-go (NO "Premium" label — removed per requirement) · More
 * MORE: Loop video · Ambient mode · Stable volume · Sleep timer ·
 *       Help & feedback · About
 * plus QUALITY / SPEED / CAPTIONS / AUDIO / SLEEP sub pages.
 *
 * The sheet renders inside the page-provided container (portrait bottom
 * sheet / landscape right dropdown) — colors are the official #212121.
 */

private val YT_ROW_VALUE = Color(0xFFAAAAAA)
private val YT_ROW_DISABLED = Color(0x66FFFFFF)

@Composable
fun SettingsPages(
    page: PlayerSettingsPage,
    landscape: Boolean,
    engine: PlayerEngine,
    host: PlayerHost,
    state: PlayerState,
    onBack: () -> Unit,
    onClose: () -> Unit,
    onPage: (PlayerSettingsPage) -> Unit,
    onAction: (String) -> Unit,
    onToast: (String) -> Unit,
    sleepRemainingSec: Long,
) {
    when (page) {
        PlayerSettingsPage.MAIN -> {
            val laneLabel = when (
                host.servers().firstOrNull { it.id == host.serverId() }?.audio ?: host.audioLang()
            ) {
                "dub" -> "Dub"
                "hardsub" -> "Hardsub"
                else -> "Sub"
            }
            val resList = state.qualities.filter { it != "auto" }
                .sortedByDescending { it.filter { c -> c.isDigit() }.toIntOrNull() ?: 0 }
            val qualityMax = resList.firstOrNull()?.filter { c -> c.isDigit() }?.toIntOrNull()
            val qualityValue = if (state.quality == "auto") {
                if (qualityMax != null) "Auto (${qualityMax}p)" else "Auto"
            } else state.quality
            val subsAvailable = state.subtitleTracks.any { it != "off" }
            // the official sheet has NO close button on the main page — rows only
            SheetRow("quality-badge", "Quality", qualityValue) { onPage(PlayerSettingsPage.QUALITY) }
            SheetRow("clock", "Playback speed", speedLabel(state.speed)) { onPage(PlayerSettingsPage.SPEED) }
            SheetRow(
                "cc", "Captions",
                if (subsAvailable) (if (state.selectedSubtitle != "off") state.selectedSubtitle else "Off") else "Off",
            ) { onPage(PlayerSettingsPage.CAPTIONS) }
            SheetRow("headphones", "Audio track", laneLabel) { onPage(PlayerSettingsPage.AUDIO) }
            SwitchRow("lock", "Lock screen", on = false) { onAction("lock") }
            // NO "Premium" sub-label — removed per requirement (IMG_6627 parity)
            SheetRow("on-the-go", "On-the-go", null) { onPage(PlayerSettingsPage.ONTHEGO) }
            SheetRow("dots-menu", "More", null) { onPage(PlayerSettingsPage.MORE) }
        }

        PlayerSettingsPage.QUALITY -> {
            SubPageHeader("Quality", landscape, onBack, onClose)
            val resList = state.qualities.filter { it != "auto" }
                .sortedByDescending { it.filter { c -> c.isDigit() }.toIntOrNull() ?: 0 }
            val qualityMax = resList.firstOrNull()?.filter { c -> c.isDigit() }?.toIntOrNull()
            DotRow("Auto (${qualityMax ?: "720"}p)", state.quality == "auto") {
                engine.setQuality("auto")
                Settings.update { it.copy(defaultQuality = "auto") }
                onPage(PlayerSettingsPage.MAIN)
            }
            resList.forEach { q ->
                DotRow(q, state.quality == q) {
                    engine.setQuality(q)
                    onPage(PlayerSettingsPage.MAIN)
                }
            }
            SheetNote("Higher quality uses more data.")
        }

        PlayerSettingsPage.SPEED -> {
            SubPageHeader("Playback speed", landscape, onBack, onClose)
            listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f).forEach { s ->
                DotRow(speedLabel(s), kotlin.math.abs(state.speed - s) < 0.01f) {
                    engine.setSpeed(s)
                    Settings.update { it.copy(defaultSpeed = s) }
                    playerHaptic()
                }
            }
        }

        PlayerSettingsPage.CAPTIONS -> {
            SubPageHeader("Captions", landscape, onBack, onClose)
            val tracks = state.subtitleTracks.filter { it != "off" }
            DotRow("Off", state.selectedSubtitle == "off") { engine.selectSubtitle("off") }
            tracks.forEach { t ->
                DotRow(t, state.selectedSubtitle == t) { engine.selectSubtitle(t) }
            }
            if (tracks.isEmpty()) {
                SheetNote("No subtitle tracks on this stream.")
            }
            // caption size / opacity cyclers (YouTube caption style controls)
            val sizes = listOf("small", "normal", "large")
            val sizeLabels = mapOf("small" to "Small", "normal" to "Normal", "large" to "Large")
            SheetValueRow("Caption size", sizeLabels[Settings.current.captionSize] ?: "Normal") {
                val i = sizes.indexOf(Settings.current.captionSize).coerceAtLeast(0)
                Settings.update { it.copy(captionSize = sizes[(i + 1) % sizes.size]) }
            }
            val opacities = listOf(25, 50, 75, 100)
            SheetValueRow("Caption background opacity", "${Settings.current.captionOpacity}%") {
                val i = opacities.indexOf(Settings.current.captionOpacity).coerceAtLeast(0)
                Settings.update { it.copy(captionOpacity = opacities[(i + 1) % opacities.size]) }
            }
        }

        PlayerSettingsPage.AUDIO -> {
            SubPageHeader("Audio track", landscape, onBack, onClose)
            val anySub = host.servers().any { it.audio == "sub" }
            val anyHard = host.servers().any { it.audio == "hardsub" }
            val anyDub = host.servers().any { it.audio == "dub" }
            val current = host.servers().firstOrNull { it.id == host.serverId() }?.audio ?: host.audioLang()
            DotRow("Sub (Japanese)", current == "sub", enabled = anySub) {
                host.onAudioPick("sub"); onPage(PlayerSettingsPage.MAIN)
            }
            DotRow("Hardsub (Japanese)", current == "hardsub", enabled = anyHard) {
                host.onAudioPick("hardsub"); onPage(PlayerSettingsPage.MAIN)
            }
            DotRow("Dub (English)", current == "dub", enabled = anyDub) {
                host.onAudioPick("dub"); onPage(PlayerSettingsPage.MAIN)
            }
            if (!anyHard || !anyDub) {
                SheetNote("Audio not found for this episode switches to a server that carries it and keeps your position.")
            }
        }

        PlayerSettingsPage.SLEEP -> {
            SubPageHeader("Sleep timer", landscape, onBack, onClose)
            listOf(0, 5, 10, 15, 30, 60).forEach { m ->
                val armed = SleepTimer.active && !SleepTimer.waitingForEpisodeEnd &&
                    Settings.current.sleepTimerMin == m
                DotRow(if (m == 0) "Off" else "$m min", armed) {
                    Settings.update { it.copy(sleepTimerMin = m) }
                    if (m == 0) {
                        SleepTimer.cancel()
                        onToast("Sleep timer off")
                    } else {
                        SleepTimer.start(m, false) { onToast("Sleep timer: playback stopped") }
                        onToast("Sleep timer set — $m minutes")
                    }
                    onPage(PlayerSettingsPage.MORE)
                }
            }
            DotRow("End of episode", SleepTimer.waitingForEpisodeEnd) {
                Settings.update { it.copy(sleepTimerMin = 0) }
                SleepTimer.start(0, true) { onToast("Sleep timer: playback stopped") }
                onToast("Sleep timer set — end of episode")
                onPage(PlayerSettingsPage.MORE)
            }
            if (SleepTimer.active && sleepRemainingSec > 0) {
                SheetNote("Sleeping in ${sleepRemainingSec / 60 + 1} min")
            } else {
                SheetNote("Playback stops automatically when the timer ends.")
            }
        }

        PlayerSettingsPage.MORE -> {
            // official YouTube "More" page (IMG_6628): Loop video · Ambient
            // mode · Stable volume · Sleep timer · Help & feedback (+ About).
            SubPageHeader("More", landscape, onBack, onClose)
            SwitchRow("repeat", "Loop video", state.loop) { engine.setLoop(!state.loop) }
            SwitchRow(
                "sun", "Ambient mode",
                on = Settings.current.ambientMode,
                enabled = true,
            ) {
                val next = !Settings.current.ambientMode
                Settings.update { it.copy(ambientMode = next) }
                onToast(if (next) "Ambient mode on" else "Ambient mode off")
            }
            SwitchRow("volume-2", "Stable volume", on = Settings.current.stableVolume) {
                val next = !Settings.current.stableVolume
                Settings.update { it.copy(stableVolume = next) }
                // the limiter is live: ON caps gain at 100% (no boost), OFF
                // re-applies the user's volume boost
                if (next) engine.setVolume(1f) else engine.setVolume(
                    Settings.current.volumeBoost.coerceIn(1f, 2f),
                )
                onToast(if (next) "Stable volume on" else "Stable volume off")
            }
            SheetRow(
                "moon", "Sleep timer",
                when {
                    SleepTimer.active && sleepRemainingSec > 0 ->
                        "${sleepRemainingSec / 60 + 1} min left"
                    SleepTimer.waitingForEpisodeEnd -> "End of episode"
                    else -> "Off"
                },
            ) { onPage(PlayerSettingsPage.SLEEP) }
            SheetRow("help", "Help & feedback", null) {
                onAction("help")
            }
            SheetRow("info", "About", null) {
                onAction("about")
            }
        }

        PlayerSettingsPage.ONTHEGO -> {
            SubPageHeader("On-the-go", landscape, onBack, onClose)
            SheetNote(
                "On-the-go activates automatically after 60 seconds of movement " +
                    "while a video plays — audio stays focused for walking.",
            )
            SheetRow("headphones", "Open on-the-go screen", null) { onAction("otg") }
        }
    }
}

/* ------------------------------ sheet rows ------------------------------ */

/** Root / sub-page row — icon + title + value + chevron (IMG_6627 rows). */
@Composable
fun SheetRow(
    icon: String?,
    title: String,
    value: String?,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Box(Modifier.width(24.dp), contentAlignment = Alignment.Center) {
                YtIcon(icon, size = 22.dp, color = Color.White)
            }
            Spacer(Modifier.width(18.dp))
        }
        Text(
            title,
            color = Color.White,
            fontSize = 15.sp,
            fontFamily = YouTubeRoboto,
            modifier = Modifier.weight(1f),
        )
        if (value != null) {
            Text(
                value,
                color = YT_ROW_VALUE,
                fontSize = 13.sp,
                fontFamily = YouTubeRoboto,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        YtIcon(
            "chevron-right",
            size = 20.dp,
            color = Color.White.copy(alpha = 0.6f),
            modifier = Modifier.padding(start = 6.dp),
        )
    }
}

/** Sub-page choice row with the red selected dot (YouTube sheet rows). */
@Composable
fun DotRow(
    title: String,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            color = if (enabled) Color.White else YT_ROW_DISABLED,
            fontSize = 15.sp,
            fontFamily = YouTubeRoboto,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            Box(Modifier.size(9.dp).clip(CircleShape).background(YouTubeRed))
        }
    }
}

/** Toggle row with the YouTube switch (34x20, red when on — IMG_6628). */
@Composable
fun SwitchRow(
    icon: String?,
    title: String,
    on: Boolean,
    enabled: Boolean = true,
    onToggle: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .clickable(enabled = enabled, onClick = onToggle)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Box(Modifier.width(24.dp), contentAlignment = Alignment.Center) {
                YtIcon(icon, size = 22.dp, color = if (enabled) Color.White else YT_ROW_DISABLED)
            }
            Spacer(Modifier.width(18.dp))
        }
        Text(
            title,
            color = if (enabled) Color.White else YT_ROW_DISABLED,
            fontSize = 15.sp,
            fontFamily = YouTubeRoboto,
            modifier = Modifier.weight(1f),
        )
        Box(
            Modifier.width(34.dp).height(20.dp).clip(RoundedCornerShape(10.dp))
                .background(
                    when {
                        !enabled -> Color.White.copy(alpha = 0.16f)
                        on -> YouTubeRed
                        else -> Color.White.copy(alpha = 0.28f)
                    },
                )
                .padding(2.dp),
            contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            Box(Modifier.size(16.dp).clip(CircleShape).background(Color.White))
        }
    }
}

/** Cycler row (caption size / opacity) — value advances on tap. */
@Composable
fun SheetValueRow(title: String, value: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            color = Color.White,
            fontSize = 15.sp,
            fontFamily = YouTubeRoboto,
            modifier = Modifier.weight(1f),
        )
        Text(value, color = YT_ROW_VALUE, fontSize = 13.sp, fontFamily = YouTubeRoboto)
        YtIcon(
            "chevron-right",
            size = 20.dp,
            color = Color.White.copy(alpha = 0.6f),
            modifier = Modifier.padding(start = 6.dp),
        )
    }
}

/** Gray helper note at the bottom of a sub page. */
@Composable
fun SheetNote(text: String) {
    Text(
        text,
        color = YT_ROW_VALUE,
        fontSize = 12.sp,
        fontFamily = YouTubeRoboto,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
    )
}

/** Sub-page header — back chevron + title + close (sub pages only). */
@Composable
fun SubPageHeader(
    title: String?,
    landscape: Boolean,
    onBack: () -> Unit,
    onClose: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 10.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!landscape) {
            Box(Modifier.size(40.dp).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
                YtIcon("chevron-left", size = 22.dp, color = Color.White)
            }
        }
        if (title != null) {
            Text(
                title,
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = YouTubeRoboto,
                modifier = Modifier.weight(1f).padding(start = if (!landscape) 4.dp else 0.dp),
            )
        } else {
            Spacer(Modifier.weight(1f))
        }
        if (!landscape) {
            Box(Modifier.size(40.dp).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
                YtIcon("x", size = 18.dp, color = Color.White)
            }
        }
    }
}

/* --------------------------- on-the-go screen --------------------------- */

/**
 * The On-the-go full-screen controller (audio-focused playback view).
 * NO "Premium" label anywhere — removed per requirement.
 */
@Composable
fun OnTheGoDialog(
    title: String,
    epLabel: String,
    playing: Boolean,
    buffering: Boolean,
    posMs: Long,
    durMs: Long,
    chapters: List<PlayerChapter>,
    speed: Float,
    onTogglePlay: () -> Unit,
    onSeekBy: (Long) -> Unit,
    onSeek: (Long) -> Unit,
    onChapter: (Int) -> Unit,
    onSpeed: (Float) -> Unit,
    onExit: () -> Unit,
) {
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onExit,
        properties = androidx.compose.ui.window.DialogProperties(
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
        ),
    ) {
        val chapter = chapters.lastOrNull { it.startSec <= posMs / 1000.0 } ?: chapters.firstOrNull()
        Column(
            Modifier
                .fillMaxSize()
                .background(Color(0xFF0F0F0F))
                .androidClickable { }
                .padding(horizontal = 18.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            Spacer(Modifier.height(48.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        YtIcon("headphones", size = 15.dp, color = Color(0xFF888888))
                        Text(
                            "On the go",
                            color = Color(0xFF888888),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = YouTubeRoboto,
                        )
                    }
                    Text(
                        title,
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = YouTubeRoboto,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
                Box(
                    Modifier.size(42.dp).clip(CircleShape).background(Color(0xFF212121))
                        .androidClickable(onClick = onExit),
                    contentAlignment = Alignment.Center,
                ) {
                    YtIcon("full-screen-exit", size = 20.dp, color = Color.White)
                }
            }
            Row(
                Modifier.padding(top = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    Modifier.size(44.dp).clip(CircleShape).androidClickable { onChapter(-1) },
                    contentAlignment = Alignment.Center,
                ) { YtIcon("previous", size = 20.dp, color = Color.White) }
                Box(
                    Modifier.weight(1f).height(38.dp).clip(RoundedCornerShape(19.dp))
                        .background(Color(0xFF212121)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        chapter?.title ?: epLabel,
                        color = Color.White,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = YouTubeRoboto,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(
                    Modifier.size(44.dp).clip(CircleShape).androidClickable { onChapter(1) },
                    contentAlignment = Alignment.Center,
                ) { YtIcon("next", size = 20.dp, color = Color.White) }
            }
            if (chapters.size > 1) {
                Row(
                    Modifier.padding(top = 10.dp).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    chapters.forEach { c ->
                        val active = c.title == chapter?.title
                        Text(
                            "${formatTime((c.startSec * 1000).toLong())} · ${c.title}",
                            color = if (active) Color(0xFF0F0F0F) else Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = YouTubeRoboto,
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(if (active) Color.White else Color(0xFF212121))
                                .androidClickable { onSeek((c.startSec * 1000).toLong()) }
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                        )
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(vertical = 26.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(26.dp, Alignment.CenterHorizontally),
            ) {
                Box(
                    Modifier.size(92.dp).clip(CircleShape).androidClickable { onSeekBy(-10_000L) },
                    contentAlignment = Alignment.Center,
                ) { YtIcon("seek-back-10", size = 62.dp, color = Color.White) }
                Box(
                    Modifier.size(104.dp).clip(CircleShape).androidClickable(onClick = onTogglePlay),
                    contentAlignment = Alignment.Center,
                ) {
                    YtIcon(if (playing) "pause" else "play", size = 64.dp, color = Color.White)
                }
                Box(
                    Modifier.size(92.dp).clip(CircleShape).androidClickable { onSeekBy(10_000L) },
                    contentAlignment = Alignment.Center,
                ) { YtIcon("seek-forward-10", size = 62.dp, color = Color.White) }
            }
            Row(
                Modifier.fillMaxWidth().padding(bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                listOf(0.75f, 1f, 1.25f, 1.5f, 2f).forEach { s ->
                    Text(
                        speedLabel(s),
                        color = if (kotlin.math.abs(speed - s) < 0.01f) Color(0xFF0F0F0F) else Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = YouTubeRoboto,
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (kotlin.math.abs(speed - s) < 0.01f) Color.White else Color(0xFF212121))
                            .androidClickable { onSpeed(s) }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                    )
                }
            }
        }
    }
}

/* ------------------------------ cast panel ------------------------------ */

/** The cast panel — device rows with the YouTube cast affordance. */
@Composable
fun CastPanel(
    centered: Boolean,
    onToast: (String) -> Unit,
    onClose: () -> Unit,
) {
    Box(
        Modifier.fillMaxSize()
            .background(Color(0x88000000))
            .androidClickable { onClose() },
        contentAlignment = if (centered) Alignment.Center else Alignment.BottomCenter,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                .background(YouTubeSheetBg)
                .androidClickable { }
                .padding(vertical = 8.dp),
        ) {
            Text(
                "Cast to device",
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = YouTubeRoboto,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
            )
            CastRow("cast", "No devices found", "Connect to the same Wi-Fi network") {
                onToast("No cast devices on this network")
                onClose()
            }
            CastRow("x", "Close", null) { onClose() }
        }
    }
}

@Composable
private fun CastRow(icon: String, title: String, sub: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().androidClickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        YtIcon(icon, size = 22.dp, color = Color.White)
        Spacer(Modifier.width(16.dp))
        Column {
            Text(title, color = Color.White, fontSize = 14.sp, fontFamily = YouTubeRoboto)
            if (sub != null) {
                Text(sub, color = YT_ROW_VALUE, fontSize = 12.sp, fontFamily = YouTubeRoboto)
            }
        }
    }
}

/** Local clickable alias (keeps the import surface small). */
private fun Modifier.androidClickable(enabled: Boolean = true, onClick: () -> Unit): Modifier =
    this.clickable(enabled = enabled, onClick = onClick)

/** About dialog content — the More page "About" row. */
@Composable
fun PlayerAboutBody(version: String) {
    Text(
        version,
        color = YT_ROW_VALUE,
        fontSize = 12.sp,
        fontFamily = YouTubeRoboto,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
    )
}
