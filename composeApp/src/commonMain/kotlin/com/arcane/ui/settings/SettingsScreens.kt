package com.arcane.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.arcane.core.i18n.I18n
import kotlin.math.roundToInt
import com.arcane.core.net.Http
import com.arcane.core.store.AppSettings
import com.arcane.core.store.DataStore
import com.arcane.core.store.Kv
import com.arcane.core.store.Lists
import com.arcane.core.store.LocalListEntry
import com.arcane.core.store.Progress
import com.arcane.core.store.SearchHistory
import com.arcane.core.store.Settings
import com.arcane.core.store.dataDirPath
import com.arcane.core.store.nowMs
import com.arcane.core.store.openExternalUrl
import com.arcane.core.store.platformName
import com.arcane.core.store.platformStorageBytesFree
import com.arcane.core.store.platformStorageBytesTotal
import com.arcane.core.theme.LocalArcaneColors
import com.arcane.core.store.DownloadItem
import com.arcane.downloads.DownloadManager
import com.arcane.data.anilist.fetchMediaListCollection
import com.arcane.data.anilist.fetchViewer
import com.arcane.data.anilist.graphql
import com.arcane.ui.components.dec
import com.arcane.ui.components.EmojiAvatar
import com.arcane.ui.components.LocalToast
import com.arcane.ui.components.PageHeader
import com.arcane.ui.components.PillButton
import com.arcane.ui.components.SectionLabel
import com.arcane.ui.components.statusTitleTop
import com.arcane.ui.components.SelectRow
import com.arcane.ui.components.SettingsGroup
import com.arcane.ui.components.SettingsRow
import com.arcane.ui.components.WebConfirmDialog
import com.arcane.ui.components.WebIcon
import com.arcane.ui.components.WebToggle
import com.arcane.ui.components.UpdateInfo
import com.arcane.ui.components.checkForAppUpdate
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.minus
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Settings tree — 1:1 port of the web version's You hub (app/settings/page.tsx)
 * and all 15 settings sub-pages (player, manga-reader, subtitles, content,
 * notifications, downloads, manga, language, network, navigation,
 * experimental, import-export, backup, connections, about).
 *
 * Every page is a full-screen route: Column { PageHeader(title, onBack) ;
 * scrollable content }. The hub ("You") has no header — it replicates the web
 * You page: big title under the shared 56dp top bar (58dp top padding),
 * profile card, settings search, history shelf and grouped sections.
 */

/* ================= entry point ================= */

@Composable
fun SettingsPageScreen(
    page: String,
    onBack: () -> Unit,
    onOpenPage: (String) -> Unit,
    onOpenHistory: () -> Unit,
    onOpenProfile: () -> Unit,
) {
    when (page) {
        "player" -> PlayerPage(onBack)
        "sponsorblock" -> SponsorBlockPage(onBack)
        "manga-reader" -> MangaReaderPage(onBack)
        "subtitles" -> SubtitlesPage(onBack)
        "content" -> ContentPage(onBack)
        "notifications" -> NotificationsPage(onBack)
        "downloads" -> DownloadsSettingsPage(onBack)
        "manga" -> MangaSettingsPage(onBack)
        "language" -> LanguagePage(onBack)
        "network" -> NetworkPage(onBack)
        "navigation" -> NavigationPage(onBack)
        "experimental" -> ExperimentalPage(onBack)
        "import-export" -> ImportExportPage(onBack)
        "backup" -> BackupPage(onBack)
        "connections" -> ConnectionsPage(onBack)
        "about" -> AboutPage(onBack)
        "diagnostics" -> DiagnosticsPage(onBack)
        else -> HubPage(onOpenPage, onOpenHistory, onOpenProfile)
    }
}

/* ================= shared helpers ================= */

private val MONTHS = arrayOf("", "Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

private fun pad2(n: Int): String = if (n < 10) "0$n" else n.toString()

private fun parseHexColor(hex: String): Color {
    val h = hex.removePrefix("#").trim()
    return runCatching {
        when (h.length) {
            6 -> Color(0xFF000000L or h.toLong(16))
            8 -> Color(h.toLong(16))
            3 -> {
                val r = h[0].toString().repeat(2).toLong(16)
                val g = h[1].toString().repeat(2).toLong(16)
                val b = h[2].toString().repeat(2).toLong(16)
                Color(0xFF000000L or (r shl 16) or (g shl 8) or b)
            }
            else -> Color(0xFF000000)
        }
    }.getOrDefault(Color(0xFF000000))
}

/** Web lib/device human() — GB 2dp / MB 1dp / KB 0dp. */
private fun humanBytes(bytes: Long): String {
    if (bytes <= 0) return "0 MB"
    if (bytes >= 1073741824L) return dec(bytes / 1073741824.0, 2) + " GB"
    if (bytes >= 1048576L) return dec(bytes / 1048576.0, 1) + " MB"
    return "${(bytes / 1024).toInt()} KB"
}

/** Web lib/format dateAgoLabel — Today / Yesterday / "Jan 5, 2025". */
private fun dateAgoLabel(ts: Long): String {
    return runCatching {
        val zone = TimeZone.currentSystemDefault()
        val d = Instant.fromEpochMilliseconds(ts).toLocalDateTime(zone).date
        val today = Instant.fromEpochMilliseconds(nowMs()).toLocalDateTime(zone).date
        if (d == today) "Today"
        else if (d == today.minus(DatePeriod(days = 1))) "Yesterday"
        else "${MONTHS[d.monthNumber]} ${d.dayOfMonth}, ${d.year}"
    }.getOrDefault("")
}

/** "Jan 5, 2025, 09:14" for the last-backup stamp. */
private fun fmtDateTime(ts: Long): String {
    if (ts <= 0) return "Never"
    return runCatching {
        val dt = Instant.fromEpochMilliseconds(ts).toLocalDateTime(TimeZone.currentSystemDefault())
        "${MONTHS[dt.monthNumber]} ${dt.dayOfMonth}, ${dt.year}, ${pad2(dt.hour)}:${pad2(dt.minute)}"
    }.getOrDefault("Never")
}

/** AniList MediaListStatus → web list-status alias. */
private fun aniListStatusToAlias(v: String): String = when (v) {
    "CURRENT" -> "watching"
    "PLANNING" -> "plan"
    "COMPLETED" -> "completed"
    "PAUSED" -> "on_hold"
    "DROPPED" -> "dropped"
    "REPEATING" -> "rewatching"
    else -> "plan"
}

/** MyAnimeList / Jikan status → web list-status alias. */
private fun malStatusToAlias(v: String): String = when (v) {
    "watching" -> "watching"
    "completed" -> "completed"
    "on_hold" -> "on_hold"
    "dropped" -> "dropped"
    "plan_to_watch" -> "plan"
    else -> "plan"
}

private data class MalRow(val malId: Int, val status: String, val progress: Int, val score: Int)

/** "2.0" → "2", "1.5" → "1.5" for the hold-speed label. */
private fun trimRate(r: Float): String {
    return if (r == r.toInt().toFloat()) r.toInt().toString() else r.toString()
}

/** MAL-compatible animetitle XML (port of lib/malxml exportMalXml). */
private fun buildMalXml(userName: String): String {
    val esc: (String) -> String = { s ->
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    }
    val statusOut = mapOf(
        "watching" to "Watching",
        "completed" to "Completed",
        "plan" to "Plan to Watch",
        "on_hold" to "On-Hold",
        "dropped" to "Dropped",
        "rewatching" to "Watching",
    )
    val entries = Lists.all().sortedBy { it.mediaId }
    val sb = StringBuilder()
    sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n")
    sb.append("<myanimelist>\n")
    sb.append("  <myinfo>\n")
    sb.append("    <user_id></user_id>\n")
    sb.append("    <user_name>${esc(userName)}</user_name>\n")
    sb.append("    <user_export_type>1</user_export_type>\n")
    sb.append("    <user_total_anime>${entries.size}</user_total_anime>\n")
    sb.append("    <user_total_watching>${entries.count { it.status == "watching" }}</user_total_watching>\n")
    sb.append("    <user_total_completed>${entries.count { it.status == "completed" }}</user_total_completed>\n")
    sb.append("    <user_total_onhold>${entries.count { it.status == "on_hold" }}</user_total_onhold>\n")
    sb.append("    <user_total_dropped>${entries.count { it.status == "dropped" }}</user_total_dropped>\n")
    sb.append("    <user_total_plantowatch>${entries.count { it.status == "plan" }}</user_total_plantowatch>\n")
    sb.append("  </myinfo>\n")
    entries.forEach { e ->
        sb.append("  <anime>\n")
        sb.append("    <series_animedb_id>${e.mediaId}</series_animedb_id>\n")
        sb.append("    <series_title>${esc(e.title)}</series_title>\n")
        sb.append("    <series_type></series_type>\n")
        sb.append("    <series_episodes>${e.episodes}</series_episodes>\n")
        sb.append("    <my_id>0</my_id>\n")
        sb.append("    <my_watched_episodes>${e.progress}</my_watched_episodes>\n")
        sb.append("    <my_start_date>0000-00-00</my_start_date>\n")
        sb.append("    <my_finish_date>0000-00-00</my_finish_date>\n")
        sb.append("    <my_score>${e.score}</my_score>\n")
        sb.append("    <my_status>${statusOut[e.status] ?: "Watching"}</my_status>\n")
        sb.append("    <my_rewatching>0</my_rewatching>\n")
        sb.append("    <my_comments>Exported from ARCANE</my_comments>\n")
        sb.append("    <my_times_watched>0</my_times_watched>\n")
        sb.append("    <my_storage></my_storage>\n")
        sb.append("    <my_storage_amount></my_storage_amount>\n")
        sb.append("    <my_priority>LOW</my_priority>\n")
        sb.append("    <animes>\n    </animes>\n")
        sb.append("  </anime>\n")
    }
    sb.append("</myanimelist>")
    return sb.toString()
}

/** Full local backup: list + history + settings (web lib/db exportBackup). */
private fun buildBackupJson(): String {
    val obj = buildJsonObject {
        put("version", 1)
        put("exportedAt", nowMs())
        put("list", buildJsonArray {
            Lists.all().forEach { e ->
                add(buildJsonObject {
                    put("mediaId", e.mediaId)
                    put("status", e.status)
                    put("progress", e.progress)
                    put("updatedAt", e.updatedAt)
                    put("title", e.title)
                    put("cover", e.cover)
                    put("type", e.type)
                    put("score", e.score)
                    put("episodes", e.episodes)
                })
            }
        })
        put("history", buildJsonArray {
            Progress.all().forEach { p ->
                add(buildJsonObject {
                    put("anilistId", p.anilistId)
                    put("episode", p.episode)
                    put("positionSec", p.positionSec)
                    put("durationSec", p.durationSec)
                    put("updatedAt", p.updatedAt)
                    put("title", p.title)
                    put("cover", p.cover)
                    put("episodeTitle", p.episodeTitle)
                })
            }
        })
        put(
            "settings",
            DataStore.json.parseToJsonElement(
                DataStore.json.encodeToString(AppSettings.serializer(), Settings.current)
            ),
        )
        put("downloads", buildJsonArray {
            DownloadManager.items.value.forEach { d ->
                add(buildJsonObject {
                    put("anilistId", d.anilistId)
                    put("episode", d.episode)
                    put("title", d.title)
                    put("cover", d.cover)
                    put("audio", d.audio)
                    put("quality", d.quality)
                    put("sourceUrl", d.sourceUrl)
                    put("type", d.type)
                    put("episodeTitle", d.episodeTitle)
                    put("createdAt", d.createdAt)
                })
            }
        })
        put("queue", buildJsonArray {
            com.arcane.features.PlayQueue.items.value.forEach { q ->
                add(buildJsonObject {
                    put("mediaId", q.mediaId)
                    put("episode", q.episode)
                    put("title", q.title)
                    put("epLabel", q.epLabel)
                    put("cover", q.cover)
                })
            }
        })
    }
    return obj.toString()
}

/* ================= small shared widgets ================= */

/** Section caption — web `text-[13px] font-medium text-txt2 mb-2 mt-6 px-1`. */
@Composable
private fun Caption(text: String) {
    val arcane = LocalArcaneColors.current
    Text(
        text,
        color = arcane.text2,
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 8.dp),
    )
}

/** Rounded pill chip — web `bg-txt text-bg` active / `bg-surface2` inactive. */
@Composable
private fun ChipPill(label: String, active: Boolean, onClick: () -> Unit) {
    val arcane = LocalArcaneColors.current
    Text(
        label,
        color = if (active) arcane.bg else arcane.text,
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(100.dp))
            .background(if (active) arcane.text else arcane.surface2)
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 7.dp),
    )
}

/** Plain text field (web inputs) — transparent container, caller draws the pill. */
@Composable
private fun TextFieldPill(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    fontSize: Int = 14,
) {
    val arcane = LocalArcaneColors.current
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        singleLine = true,
        textStyle = TextStyle(color = arcane.text, fontSize = fontSize.sp),
        cursorBrush = SolidColor(arcane.text),
        decorationBox = { inner ->
            Box(Modifier.fillMaxWidth()) {
                if (value.isEmpty()) {
                    Text(placeholder, color = arcane.text2, fontSize = fontSize.sp, maxLines = 1)
                }
                inner
            }
        },
    )
}

/** SettingsRow + WebToggle shorthand. */
@Composable
private fun ToggleSetting(title: String, summary: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    SettingsRow(
        title = title,
        summary = summary,
        right = { WebToggle(checked = checked, onCheckedChange = onChange) },
    )
}

/** About-page two-column info line (15px title / 12px txt2 right). */
@Composable
private fun InfoLine(title: String, value: String) {
    val arcane = LocalArcaneColors.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(title, color = arcane.text, fontSize = 15.sp, modifier = Modifier.weight(1f))
        Text(
            value,
            color = arcane.text2,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            textAlign = TextAlign.End,
            modifier = Modifier.width(180.dp),
        )
    }
}

/** "Active" pill on the selected engine / page-turn card. */
@Composable
private fun ActivePill() {
    val arcane = LocalArcaneColors.current
    Text(
        "Active",
        color = arcane.bg,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .clip(RoundedCornerShape(100.dp))
            .background(arcane.brand)
            .padding(horizontal = 10.dp, vertical = 3.dp),
    )
}

/** Player-engine / page-turn radio card. */
@Composable
private fun RadioCard(
    icon: String?,
    title: String,
    desc: String,
    active: Boolean,
    bigDesc: Boolean = false,
    onClick: () -> Unit,
) {
    val arcane = LocalArcaneColors.current
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .background(if (active) arcane.surface2 else arcane.surface)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            WebIcon(icon, size = 22.dp, color = if (active) arcane.brand else arcane.text2)
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                title,
                color = arcane.text,
                fontSize = 15.sp,
                fontWeight = if (bigDesc) FontWeight.Medium else FontWeight.Normal,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                desc,
                color = arcane.text2,
                fontSize = if (bigDesc) 12.sp else 11.sp,
                lineHeight = if (bigDesc) 17.sp else 15.sp,
            )
        }
        if (active) {
            Spacer(Modifier.width(8.dp))
            ActivePill()
        }
    }
}

/** Small round icon button (navigation arrows / eye toggles). */
@Composable
private fun MiniIconButton(icon: String, enabled: Boolean, tint: Color, onClick: () -> Unit) {
    val arcane = LocalArcaneColors.current
    Box(
        Modifier
            .size(30.dp)
            .clip(CircleShape)
            .background(if (enabled) arcane.surface2 else Color.Transparent)
            .clickable(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        WebIcon(icon, size = 16.dp, color = tint.copy(alpha = if (enabled) 1f else 0.3f))
    }
}

/* ================= HUB — the "You" page ================= */

private data class SearchEntry(val label: String, val page: String, val keywords: List<String>)

/** YTKACE parity search index — every destination + keywords (web SETTINGS_INDEX). */
private val SETTINGS_INDEX = listOf(
    SearchEntry("Import/Export list", "import-export", listOf("list", "anilist", "mal", "export", "import", "json")),
    SearchEntry("Backup & Restore", "backup", listOf("backup", "restore", "data", "copy")),
    SearchEntry("Connected apps", "connections", listOf("login", "google", "apple", "facebook", "anilist", "mal", "account", "token")),
    SearchEntry("Language", "language", listOf("language", "english", "espanol", "portugues", "deutsch", "langue", "lingua", "i18n")),
    SearchEntry("Network & DNS", "network", listOf("dns", "doh", "network", "anti-block", "1.1.1.1", "proxy")),
    SearchEntry("Navigation", "navigation", listOf("tabs", "bottom bar", "hide", "reorder", "navigation", "destinations")),
    SearchEntry("About", "about", listOf("about", "version", "app", "info", "credits")),
    SearchEntry("Connection check", "diagnostics", listOf("connection", "diagnostics", "servers", "network", "lanes", "debug", "ping")),
    SearchEntry("Experimental settings", "experimental", listOf("experimental", "labs", "beta")),
    SearchEntry("Appearance", "hub", listOf("theme", "dark", "light", "oled", "appearance", "system")),
    SearchEntry("Check for Updates", "hub", listOf("update", "ota", "version", "upgrade")),
    SearchEntry("Content settings", "content", listOf("adult", "ecchi", "18+", "spoilers", "content")),
    SearchEntry("SponsorBlock", "sponsorblock", listOf("sponsor", "sponsorblock", "ad", "ads", "segments", "skip", "dislike", "return youtube dislike", "dearrow", "vote")),
    SearchEntry("Playback settings", "player", listOf("player", "engine", "mpv", "desuka", "default player", "speed", "quality", "audio", "server", "autoplay", "sleep timer", "auto fullscreen", "volume boost", "end time", "keep controls", "dimming", "lock screen", "captions", "transcript")),
    SearchEntry("Manga reader", "manga-reader", listOf("manga reader", "page curl", "page turn", "flip", "reading direction", "rtl", "tap zones", "volume paging", "e-ink", "auto turn")),
    SearchEntry("Notification settings", "notifications", listOf("notification", "new episodes", "announcements", "alerts")),
    SearchEntry("Subtitle settings", "subtitles", listOf("subtitle", "cc", "captions", "font", "size", "outline")),
    SearchEntry("Download settings", "downloads", listOf("download", "parallel", "wifi", "storage", "quality")),
    SearchEntry("Manga settings", "manga", listOf("manga", "manhwa", "sources", "extensions", "reader", "curl", "incognito", "webtoon")),
    SearchEntry("Haptics", "hub", listOf("haptics", "vibration", "feedback")),
    SearchEntry("Clear data", "hub", listOf("clear", "reset", "wipe", "delete data")),
)

@Composable
private fun HubPage(
    onOpenPage: (String) -> Unit,
    onOpenHistory: () -> Unit,
    onOpenProfile: () -> Unit,
) {
    val arcane = LocalArcaneColors.current
    val toast = LocalToast.current
    var s by remember { mutableStateOf(Settings.current) }
    fun up(t: (AppSettings) -> AppSettings) {
        Settings.update(t)
        s = Settings.current
    }

    var search by remember { mutableStateOf("") }
    var clearOpen by remember { mutableStateOf(false) }
    val history = remember { Progress.all().sortedByDescending { it.updatedAt }.take(12) }

    // OTA update notice — headless check (the home banner was removed); when a
    // NEWER release exists this shows "ARCANE x.y.z available" right here.
    val scopeUpd = rememberCoroutineScope()
    var updateInfo by remember { mutableStateOf<UpdateInfo?>(null) }
    var updateChecking by remember { mutableStateOf(false) }
    // flips true after the first completed check — then the row summary can
    // honestly say "You're on the latest version" instead of staying silent
    var updateChecked by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        updateInfo = checkForAppUpdate()
        updateChecked = true
    }
    fun runUpdateCheck() {
        if (updateChecking) return
        updateChecking = true
        scopeUpd.launch {
            val u = checkForAppUpdate()
            updateInfo = u
            updateChecked = true
            updateChecking = false
            toast.show(
                if (u != null) "ARCANE ${u.version} available"
                else "You're on the latest version (v${com.arcane.core.AppInfo.VERSION})"
            )
        }
    }

    Column(Modifier.fillMaxSize().background(arcane.bg)) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 40.dp),
        ) {
            // big title UNDER THE STATUS BAR (statusTitleTop = status + 14dp,
            // the same top line every tab uses) + UNMISSABLE version marker —
            // three "nothing changed" reports made this mandatory: the user
            // must be able to verify the installed build at a glance.
            // The old fixed 58dp assumed a 56dp top bar that is NOT drawn on
            // the You tab — the title drew up inside the status bar.
            Column(Modifier.padding(top = statusTitleTop(), start = 16.dp, bottom = 14.dp)) {
                Text("You", color = arcane.text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Text(
                    "ARCANE v${com.arcane.core.AppInfo.VERSION} (build ${com.arcane.core.AppInfo.VERSION_CODE})",
                    color = arcane.text2,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }

            // ---- profile card (glass-card rounded-2xl p-4) ----
            val providerLabel = when {
                s.anilistUserName.isNotEmpty() -> "AniList"
                s.malUserName.isNotEmpty() -> "MyAnimeList"
                else -> ""
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(arcane.surface)
                    .clickable { onOpenProfile() }
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EmojiAvatar(s.profileAvatar, size = 56.dp)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        s.profileName.ifEmpty { "Guest" },
                        color = arcane.text,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        if (providerLabel.isNotEmpty()) "Signed in with $providerLabel" else "Edit profile",
                        color = arcane.text2,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                WebIcon("chevron-right", size = 20.dp, color = arcane.text2)
            }

            // ---- settings search ----
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 12.dp)) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(100.dp))
                        .background(arcane.chipBg.copy(alpha = 0.24f))
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    WebIcon("search", size = 20.dp, color = arcane.text2)
                    Spacer(Modifier.width(8.dp))
                    Box(Modifier.weight(1f)) {
                        if (search.isEmpty()) {
                            Text("Search settings", color = arcane.text2, fontSize = 15.sp, maxLines = 1)
                        }
                        BasicTextField(
                            value = search,
                            onValueChange = { search = it },
                            singleLine = true,
                            textStyle = TextStyle(color = arcane.text, fontSize = 15.sp),
                            cursorBrush = SolidColor(arcane.text),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (search.isNotEmpty()) {
                        Spacer(Modifier.width(8.dp))
                        Box(
                            Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .clickable { search = "" },
                            contentAlignment = Alignment.Center,
                        ) {
                            WebIcon("x", size = 16.dp, color = arcane.text)
                        }
                    }
                }

                val q = search.trim().lowercase()
                if (q.isNotEmpty()) {
                    val results = SETTINGS_INDEX.filter { e ->
                        e.label.lowercase().contains(q) || e.keywords.any { it.contains(q) }
                    }
                    Column(Modifier.padding(top = 8.dp)) {
                        if (results.isEmpty()) {
                            Text(
                                "No settings match \u201C${search.trim()}\u201D.",
                                color = arcane.text2,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            )
                        } else {
                            SettingsGroup {
                                results.forEach { e ->
                                    SettingsRow(
                                        title = e.label,
                                        onClick = {
                                            search = ""
                                            onOpenPage(e.page)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // ---- history shelf (hidden when empty) ----
            if (history.isNotEmpty()) {
                Column(Modifier.fillMaxWidth().padding(top = 20.dp)) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("History", color = arcane.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Row(
                            Modifier.clickable { onOpenHistory() },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("See all", color = arcane.text2, fontSize = 13.sp)
                            WebIcon("chevron-right", size = 20.dp, color = arcane.text2)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        history.forEach { h ->
                            Column(Modifier.width(150.dp)) {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(16f / 9f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(arcane.surface2),
                                ) {
                                    if (h.cover.isNotEmpty()) {
                                        AsyncImage(
                                            model = h.cover,
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                    Text(
                                        "EP ${h.episode}",
                                        color = Color.White,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(bottom = 6.dp, end = 6.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(Color(0xCC000000))
                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                    )
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .height(3.dp)
                                            .align(Alignment.BottomStart)
                                            .background(Color(0x40FFFFFF)),
                                    ) {
                                        val frac = if (h.durationSec > 0) {
                                            ((h.positionSec / h.durationSec).toFloat()).coerceIn(0f, 1f)
                                        } else 0f
                                        Box(
                                            Modifier
                                                .fillMaxHeight()
                                                .fillMaxWidth(frac)
                                                .background(arcane.redProgress),
                                        )
                                    }
                                }
                                Text(
                                    h.title,
                                    color = arcane.text,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    lineHeight = 17.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 6.dp),
                                )
                                Text(
                                    dateAgoLabel(h.updatedAt),
                                    color = arcane.text2,
                                    fontSize = 11.sp,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                        }
                    }
                }
            }

            // ---- App section ----
            SectionLabel("App")
            SettingsGroup {
                SettingsRow(title = "Import/Export list", onClick = { onOpenPage("import-export") })
                SettingsRow(title = "Backup & Restore", onClick = { onOpenPage("backup") })
                SettingsRow(title = "Connected apps", onClick = { onOpenPage("connections") })
                SettingsRow(title = I18n.t(s.language, "settings_language"), onClick = { onOpenPage("language") })
                SettingsRow(title = I18n.t(s.language, "settings_network"), onClick = { onOpenPage("network") })
                SettingsRow(title = "Navigation", onClick = { onOpenPage("navigation") })
                SettingsRow(
                    title = "Connection check",
                    // description line removed (user request — the row is the
                    // plain entry now; diagnostics page explains the probes)
                    onClick = { onOpenPage("diagnostics") },
                )
                SettingsRow(title = "About", onClick = { onOpenPage("about") })
                SettingsRow(title = "Experimental settings", onClick = { onOpenPage("experimental") })
                val appearanceLabel = when (s.themeMode) {
                    "light" -> "Light"
                    "system" -> "System"
                    else -> "Dark"
                }
                SettingsRow(
                    title = "Appearance",
                    right = {
                        Text(
                            appearanceLabel,
                            color = arcane.text,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clip(RoundedCornerShape(100.dp))
                                .background(arcane.chipBg.copy(alpha = 0.24f))
                                .clickable {
                                    val order = listOf("system", "dark", "light")
                                    val cur = if (s.themeMode in order) s.themeMode else "dark"
                                    val next = order[(order.indexOf(cur) + 1) % 3]
                                    up { it.copy(themeMode = next) }
                                    toast.show(
                                        "Appearance: " + when (next) {
                                            "light" -> "Light"
                                            "system" -> "System"
                                            else -> "Dark"
                                        }
                                    )
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    },
                )
                SettingsRow(
                    title = if (updateChecking) "Checking for Updates…"
                            else "Check for Updates",
                    // TRUTHFUL update info: AppInfo now reads the REAL installed
                    // version from the platform (BuildConfig / Info.plist), and
                    // the separate "ARCANE x.y.z available" download row is
                    // GONE (user request) — the check row itself opens the
                    // installer when a newer release exists, and otherwise
                    // confirms "You're on the latest version".
                    summary = updateInfo?.let {
                        "ARCANE ${it.version} available — you are on v${com.arcane.core.AppInfo.VERSION}"
                    } ?: if (updateChecked)
                        "You're on the latest version (v${com.arcane.core.AppInfo.VERSION})"
                    else null,
                    onClick = {
                        val upd = updateInfo
                        if (upd != null) {
                            val url = upd.assetUrlFor(platformName().startsWith("Android"))
                            if (url.isNotEmpty()) openExternalUrl(url) else toast.show("Open the release page to update")
                        } else {
                            runUpdateCheck()
                        }
                    },
                )
            }

            // ---- Preferences section ----
            SectionLabel("Preferences")
            SettingsGroup {
                SettingsRow(title = "Content settings", onClick = { onOpenPage("content") })
                SettingsRow(title = "Playback settings", onClick = { onOpenPage("player") })
                SettingsRow(title = "SponsorBlock & dislikes", onClick = { onOpenPage("sponsorblock") })
                SettingsRow(title = "Manga reader", onClick = { onOpenPage("manga-reader") })
                SettingsRow(title = "Notification settings", onClick = { onOpenPage("notifications") })
                SettingsRow(title = "Subtitle settings", onClick = { onOpenPage("subtitles") })
                SettingsRow(title = "Download settings", onClick = { onOpenPage("downloads") })
                SettingsRow(
                    title = "Haptics",
                    right = { WebToggle(checked = s.haptics, onCheckedChange = { v -> up { it.copy(haptics = v) } }) },
                )
                SettingsRow(title = "Clear data", danger = true, onClick = { clearOpen = true })
            }

            Text(
                "ARCANE works fully without an account. Your lists, progress, and settings stay on this device unless you connect an external service like AniList or MyAnimeList.",
                color = arcane.text2,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 24.dp),
            )
        }
    }

    WebConfirmDialog(
        visible = clearOpen,
        title = "Clear data",
        body = "You'll lose your anime & manga lists, watch/reading history, search history, likes and comments. " +
            "Downloaded episodes and chapters are KEPT. Are you sure you want to start fresh?",
        confirmLabel = "Clear",
        cancelLabel = "Cancel",
        onConfirm = {
            // lists — every entry (anime AND manga/manhwa list rows)
            Lists.all().forEach { Lists.remove(it.mediaId, it.type) }
            // anime watch history / resume positions
            DataStore.writeTextSync("arcane_progress.json", "[]")
            // manga + manhwa: reading history, library/favorites
            com.arcane.ui.manga.MangaReaderStore.clear()
            com.arcane.ui.manga.MangaLib.clear()
            // search history + engagement kv
            SearchHistory.clear()
            Kv.clearPrefixes(listOf("comments:", "likes:", "notifSeen"))
            // DOWNLOADED CONTENTS ARE KEPT — DownloadManager / MangaDl untouched
            clearOpen = false
            s = Settings.current
            toast.show("Whoosh! All data cleared — downloads kept.")
        },
        onDismiss = { clearOpen = false },
    )
}

/* ================= full-screen scaffold ================= */

@Composable
private fun SettingsScaffold(
    title: String,
    onBack: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val arcane = LocalArcaneColors.current
    Column(
        Modifier
            .fillMaxSize()
            .background(arcane.bg)
            .windowInsetsPadding(WindowInsets.statusBars),
    ) {
        PageHeader(title, onBack)
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 40.dp),
            content = content,
        )
    }
}

/* ================= player ================= */

private data class Anime4kMode(val v: Int, val label: String, val desc: String)

private val ANIME4K_MODES = listOf(
    Anime4kMode(0, "Off", "No shaders (fastest)"),
    Anime4kMode(1, "Mode A (HQ)", "Restore_CNN_VL + Upscale_CNN_x2_VL + AutoDownscalePre + Upscale_CNN_x2_M"),
    Anime4kMode(2, "Mode B (HQ)", "Restore_CNN_Soft_VL + Upscale_CNN_x2_VL + AutoDownscalePre + Upscale_CNN_x2_M"),
    Anime4kMode(3, "Mode C (HQ)", "Upscale_Denoise_CNN_x2_VL + AutoDownscalePre + Upscale_CNN_x2_M"),
    Anime4kMode(4, "Mode A+A (HQ)", "Mode A + extra Restore_CNN_M polish pass"),
    Anime4kMode(5, "Mode B+B (HQ)", "Mode B + extra Restore_CNN_Soft_M polish pass"),
    Anime4kMode(6, "Mode C+A (HQ)", "Mode C + extra Restore_CNN_M polish pass"),
)

@Composable
private fun PlayerPage(onBack: () -> Unit) {
    val arcane = LocalArcaneColors.current
    var s by remember { mutableStateOf(Settings.current) }
    fun up(t: (AppSettings) -> AppSettings) {
        Settings.update(t)
        s = Settings.current
    }
    val desuka = s.playerEngine == "desuka"

    SettingsScaffold("Player settings", onBack) {
        Caption("Player Engine")
        Column(Modifier.padding(horizontal = 16.dp).clip(RoundedCornerShape(16.dp))) {
            RadioCard(
                icon = "monitor-play",
                title = "ARCANE Default",
                desc = "Native player with gestures, double-tap skip, ambient glow and up-next autoplay.",
                active = !desuka,
                bigDesc = true,
                onClick = { up { it.copy(playerEngine = "default") } },
            )
            RadioCard(
                icon = "clapperboard",
                title = "Desuka MPV",
                desc = "mpv-style player from the mpv-desuka pack: ModernX UI, Anime4K real-time shaders, OSD, keyboard shortcuts, pan & scan, frame stepping and screenshots.",
                active = desuka,
                bigDesc = true,
                onClick = { up { it.copy(playerEngine = "desuka") } },
            )
        }

        if (desuka) {
            Caption("Desuka MPV — Anime4K Shaders")
            Column(Modifier.padding(horizontal = 16.dp).clip(RoundedCornerShape(16.dp))) {
                ANIME4K_MODES.forEach { m ->
                    val active = s.dsShaderMode == m.v
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { up { it.copy(dsShaderMode = m.v) } }
                            .background(if (active) arcane.surface2 else arcane.surface)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .border(0.5.dp, arcane.line, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(m.v.toString(), color = arcane.text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(m.label, color = arcane.text, fontSize = 15.sp)
                            Spacer(Modifier.height(2.dp))
                            Text(m.desc, color = arcane.text2, fontSize = 11.sp, lineHeight = 15.sp)
                        }
                        if (active) {
                            Spacer(Modifier.width(8.dp))
                            Text("\u2713", color = arcane.brand, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
            Text(
                "Real-time GPU upscale shaders from the Anime4K / mpv-desuka pack (keys 1-6 and 0 inside the player). Higher modes need a stronger GPU — start at Off on older devices.",
                color = arcane.text2,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
            )

            SettingsGroup {
                ToggleSetting(
                    "Deband + noise",
                    "De-Ring/Deband pass with static noise hooks (player keybind: b)",
                    s.dsDeband,
                ) { v -> up { it.copy(dsDeband = v) } }
                ToggleSetting(
                    "Seek thumbnails",
                    "Thumbfast-style video preview while scrubbing the seek bar",
                    s.dsThumbnail,
                ) { v -> up { it.copy(dsThumbnail = v) } }
                ToggleSetting(
                    "Watch later (resume)",
                    "Reopen an episode exactly where you left it (mpv resume-playback)",
                    s.dsWatchLater,
                ) { v -> up { it.copy(dsWatchLater = v) } }
                ToggleSetting(
                    "Auto-hide cursor",
                    "Hide the pointer after 1.5s while controls are idle (cursor-autohide)",
                    s.dsCursorAutohide,
                ) { v -> up { it.copy(dsCursorAutohide = v) } }
                ToggleSetting(
                    "Toast notifications",
                    "ModernX-style on-screen toasts for shader modes, speed and volume",
                    s.dsToast,
                ) { v -> up { it.copy(dsToast = v) } }
            }

            Caption("Desuka MPV — Interface")
            SettingsGroup {
                SelectRow(
                    label = "OSD duration",
                    summary = "How long on-screen messages stay visible (mpv osd-duration)",
                    options = listOf("800 ms", "1500 ms", "2500 ms", "4000 ms"),
                    selected = "${s.dsOsdDuration} ms",
                    onSelect = { label -> up { it.copy(dsOsdDuration = label.substringBefore(" ").toIntOrNull() ?: 1500) } },
                )
                SelectRow(
                    label = "Volume bar orientation",
                    summary = "modernx volume_bar_orientation",
                    options = listOf("Vertical", "Horizontal"),
                    selected = s.dsVolumeBar,
                    onSelect = { label -> up { it.copy(dsVolumeBar = label) } },
                )
                SelectRow(
                    label = "Interface language",
                    summary = "modernx language (player labels)",
                    options = listOf("English", "Español"),
                    selected = s.dsUiLanguage,
                    onSelect = { label -> up { it.copy(dsUiLanguage = label) } },
                )
                ToggleSetting(
                    "Compact mode",
                    "compact_mode — slimmer control bar",
                    s.dsCompactMode,
                ) { v -> up { it.copy(dsCompactMode = v) } }
                ToggleSetting(
                    "Shader button",
                    "show_shader_button — quick Anime4K mode cycling in the control bar",
                    s.dsShowShaderButton,
                ) { v -> up { it.copy(dsShowShaderButton = v) } }
                ToggleSetting(
                    "Subtitle edit button",
                    "show_subedit_button — quick subtitle delay, size and position editor",
                    s.dsShowSubEditButton,
                ) { v -> up { it.copy(dsShowSubEditButton = v) } }
                ToggleSetting(
                    "Info button",
                    "info_button — video stats panel (resolution, decoder, drops)",
                    s.dsShowInfoButton,
                ) { v -> up { it.copy(dsShowInfoButton = v) } }
                ToggleSetting(
                    "Screenshot button",
                    "screenshot_button — save the current frame as an image",
                    s.dsShowScreenshotButton,
                ) { v -> up { it.copy(dsShowScreenshotButton = v) } }
            }

            Caption("Desuka MPV — Playback")
            SettingsGroup {
                SelectRow(
                    label = "Initial volume",
                    summary = "mpv volume (0-100)",
                    options = listOf("0%", "25%", "50%", "75%", "100%"),
                    selected = "${s.dsVolumeInit}%",
                    onSelect = { label -> up { it.copy(dsVolumeInit = label.removeSuffix("%").toIntOrNull() ?: 100) } },
                )
                val delayLabel = when {
                    s.dsAudioDelay.startsWith("-") -> "${s.dsAudioDelay}s"
                    s.dsAudioDelay == "0.0" || s.dsAudioDelay == "0" -> "0.0s"
                    else -> "+${s.dsAudioDelay}s"
                }
                SelectRow(
                    label = "Audio delay",
                    summary = "audio-delay — shift audio relative to video",
                    options = listOf("-0.5s", "-0.2s", "0.0s", "+0.2s", "+0.5s"),
                    selected = delayLabel,
                    onSelect = { label ->
                        val v = label.removeSuffix("s").removePrefix("+")
                        up { it.copy(dsAudioDelay = v) }
                    },
                )
                SelectRow(
                    label = "Subtitle scale",
                    summary = "sub-scale percent",
                    options = listOf("50%", "75%", "100%", "125%", "150%", "200%"),
                    selected = "${s.dsSubScale}%",
                    onSelect = { label -> up { it.copy(dsSubScale = label.removeSuffix("%").toIntOrNull() ?: 100) } },
                )
                SelectRow(
                    label = "Subtitle position",
                    summary = "sub-pos percent from top",
                    options = listOf("10%", "30%", "50%", "70%", "90%", "100%"),
                    selected = "${s.dsSubPos}%",
                    onSelect = { label -> up { it.copy(dsSubPos = label.removeSuffix("%").toIntOrNull() ?: 90) } },
                )
            }
            Text(
                "Inside the player: Space play/pause · ←/→ seek 5s · ↑/↓ seek 60s · Ctrl+←/→ 5min · f fullscreen · m mute · s screenshot · j subtitles · a audio · z/Z subtitle delay · 1-6 Anime4K modes · 0 shaders off · b deband · , . frame step · +/- zoom.",
                color = arcane.text2,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
            )
        }

        Caption("Language & Server")
        SettingsGroup {
            val audioLabel = when (s.audioLang) {
                "hardsub" -> "Hardsub (Japanese)"
                "dub" -> "Dub (English)"
                else -> "Sub (Japanese)"
            }
            SelectRow(
                label = "Default audio language",
                options = listOf("Sub (Japanese)", "Hardsub (Japanese)", "Dub (English)"),
                selected = audioLabel,
                onSelect = { label ->
                    val v = when (label) {
                        "Hardsub (Japanese)" -> "hardsub"
                        "Dub (English)" -> "dub"
                        else -> "sub"
                    }
                    up { it.copy(audioLang = v) }
                },
            )
            SelectRow(
                label = "Default subtitle language",
                options = listOf("English", "Japanese", "None"),
                selected = s.subLangDefault,
                onSelect = { label -> up { it.copy(subLangDefault = label) } },
            )
        }

        Caption("Gesture Controls")
        SettingsGroup {
            ToggleSetting(
                "Volume/Brightness gestures",
                "Swipe up or down on player edges to adjust volume and screen brightness",
                s.volBrightGestures,
            ) { v -> up { it.copy(volBrightGestures = v) } }
            ToggleSetting(
                "Fullscreen swipe gestures",
                "Swipe up on the player to enter fullscreen and swipe down to exit fullscreen",
                s.fullscreenSwipe,
            ) { v -> up { it.copy(fullscreenSwipe = v) } }
            ToggleSetting(
                "Hold gesture",
                "Press and hold the player screen to perform the selected action",
                s.holdGesture,
            ) { v -> up { it.copy(holdGesture = v) } }
            val holdActionLabel = when (s.holdAction) {
                "pause" -> "Pause"
                "seek" -> "Hold to seek"
                else -> "Hold speed"
            }
            SelectRow(
                label = "Hold action",
                summary = "Choose what happens while holding the video — hold speed (ytkace), seek, or pause",
                options = listOf("Hold speed", "Pause", "Hold to seek"),
                selected = holdActionLabel,
                onSelect = { label ->
                    val v = when (label) {
                        "Pause" -> "pause"
                        "Hold to seek" -> "seek"
                        else -> "fast_forward"
                    }
                    up { it.copy(holdAction = v) }
                },
            )
            if (s.holdAction == "fast_forward") {
                SelectRow(
                    label = "Hold speed",
                    summary = "Playback rate applied while holding",
                    options = listOf("1.5x", "2x", "2.5x", "3x", "4x"),
                    selected = "${trimRate(s.holdSpeedRate)}x",
                    onSelect = { label ->
                        val v = label.removeSuffix("x").toFloatOrNull() ?: 2f
                        up { it.copy(holdSpeedRate = v) }
                    },
                )
            }
            if (s.holdAction == "seek") {
                SelectRow(
                    label = "Hold seek step",
                    summary = "Seconds skipped per tick while holding — left side rewinds, right side advances",
                    options = listOf("5s", "10s", "15s", "30s", "60s"),
                    selected = "${s.holdSeekSeconds}s",
                    onSelect = { label -> up { it.copy(holdSeekSeconds = label.removeSuffix("s").toIntOrNull() ?: 10) } },
                )
            }
            ToggleSetting(
                "Double tap to skip",
                "Double-tap the left or right side of the video to seek backward or forward",
                s.doubleTapSkip,
            ) { v -> up { it.copy(doubleTapSkip = v) } }
            if (s.doubleTapSkip) {
                SelectRow(
                    label = "Double-tap seek amount",
                    summary = "Seconds skipped per double-tap (ytkace default 10s)",
                    options = listOf("5s", "10s", "15s", "30s", "45s", "60s"),
                    selected = "${s.doubleTapSeconds}s",
                    onSelect = { label -> up { it.copy(doubleTapSeconds = label.removeSuffix("s").toIntOrNull() ?: 10) } },
                )
            }
            ToggleSetting(
                "Swipe to seek",
                "Drag horizontally across the video to scrub (ytkace 90s default range)",
                s.swipeSeek,
            ) { v -> up { it.copy(swipeSeek = v) } }
            if (s.swipeSeek) {
                val rangeLabel = if (s.seekRange == 0) "Whole video" else "${s.seekRange}s"
                SelectRow(
                    label = "Swipe seek range",
                    summary = "How many seconds a full-width swipe covers",
                    options = listOf("30s", "60s", "90s", "180s", "300s", "Whole video"),
                    selected = rangeLabel,
                    onSelect = { label ->
                        val v = if (label == "Whole video") 0 else label.removeSuffix("s").toIntOrNull() ?: 90
                        up { it.copy(seekRange = v) }
                    },
                )
            }
            ToggleSetting(
                "Two-finger tap",
                "Tap with two fingers to play or pause (ytkace parity)",
                s.twoFingerTap,
            ) { v -> up { it.copy(twoFingerTap = v) } }
            SelectRow(
                label = "Edge gesture width",
                summary = "How much of each screen edge the volume/brightness strips take",
                options = listOf("10%", "20%", "30%", "40%", "50%"),
                selected = "${s.edgeZone}%",
                onSelect = { label -> up { it.copy(edgeZone = label.removeSuffix("%").toIntOrNull() ?: 30) } },
            )
            ToggleSetting(
                "Show skip button",
                "Show an on-screen button to skip intro sequences when available",
                s.showSkipButton,
            ) { v -> up { it.copy(showSkipButton = v) } }
            ToggleSetting(
                "Auto Picture-in-Picture",
                "Leave ARCANE while a video plays and it keeps going in a floating window (PIP)",
                s.autoPip,
            ) { v -> up { it.copy(autoPip = v) } }
        }

        Caption("Playback")
        SettingsGroup {
            ToggleSetting(
                "Auto Skip",
                "Automatically skip intro sequences when detected",
                s.autoSkipIntro,
            ) { v -> up { it.copy(autoSkipIntro = v) } }
            ToggleSetting(
                "Auto Next",
                "Automatically play the next episode when one ends",
                s.autoplayNext,
            ) { v -> up { it.copy(autoplayNext = v) } }
            ToggleSetting(
                "Pause watch history",
                "Don't record watched episodes in Watch History",
                s.pauseHistory,
            ) { v -> up { it.copy(pauseHistory = v) } }
            ToggleSetting(
                "Auto fullscreen",
                "Enter fullscreen automatically when playback starts",
                s.autoFullscreen,
            ) { v -> up { it.copy(autoFullscreen = v) } }
            ToggleSetting(
                "Keep controls visible",
                "Player controls never fade while the video plays",
                s.keepControlsVisible,
            ) { v -> up { it.copy(keepControlsVisible = v) } }
            ToggleSetting(
                "Remove dimming",
                "No dark gradient over the top and bottom of the video",
                s.removeDimming,
            ) { v -> up { it.copy(removeDimming = v) } }
            ToggleSetting(
                "Remove autoplay prompt",
                "Hide the up-next countdown card between episodes",
                s.hideUpNextPrompt,
            ) { v -> up { it.copy(hideUpNextPrompt = v) } }
            ToggleSetting(
                "Keep Playing",
                "Audio keeps going when the page is minimized or enters PiP",
                s.keepPlayingMinimized,
            ) { v -> up { it.copy(keepPlayingMinimized = v) } }
            ToggleSetting(
                "Lock screen skip",
                "Skip controls on the lock screen and media notifications (±10s)",
                s.lockScreenSkip,
            ) { v -> up { it.copy(lockScreenSkip = v) } }
            ToggleSetting(
                "Default captions",
                "Captions turn on automatically when a track exists",
                s.captionsDefaultOn,
            ) { v -> up { it.copy(captionsDefaultOn = v) } }
            ToggleSetting(
                "Transcript button",
                "Copy or share the caption text from the captions sheet",
                s.transcriptEnabled,
            ) { v -> up { it.copy(transcriptEnabled = v) } }
            SelectRow(
                label = "Sleep timer preset",
                summary = "The preset the player's sleep-timer sheet highlights",
                options = listOf("Off", "5 min", "10 min", "15 min", "30 min", "45 min", "60 min"),
                selected = if (s.sleepTimerMin == 0) "Off" else "${s.sleepTimerMin} min",
                onSelect = { label ->
                    up { it.copy(sleepTimerMin = label.removeSuffix(" min").toIntOrNull() ?: 0) }
                },
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Volume boost", color = arcane.text, fontSize = 15.sp)
                    Text(
                        "Loudness above 100% (software gain; up to 200% on Android, hardware limit on iOS)",
                        color = arcane.text2,
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                    )
                }
                Text(
                    "${(s.volumeBoost * 100).roundToInt()}%",
                    color = arcane.brand,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            LabeledSlider("Boost", "%", (s.volumeBoost * 100).roundToInt(), 100, 200, 10) { v ->
                up { it.copy(volumeBoost = v / 100f) }
            }
        }

        Caption("Player buttons")
        SettingsGroup {
            ToggleSetting(
                "Speed button",
                "Show the playback-speed pill and row in the player",
                s.speedPill,
            ) { v -> up { it.copy(speedPill = v) } }
            ToggleSetting(
                "Quality button",
                "Show the quality pill and the episodes row in the player",
                s.qualityPill,
            ) { v -> up { it.copy(qualityPill = v) } }
            ToggleSetting(
                "Loop button",
                "Show the loop-episode row in the player settings",
                s.loopRow,
            ) { v -> up { it.copy(loopRow = v) } }
            ToggleSetting(
                "PiP button",
                "Show the pop-up player row in the player settings",
                s.pipRow,
            ) { v -> up { it.copy(pipRow = v) } }
            ToggleSetting(
                "Sleep timer button",
                "Show the sleep-timer row in the player settings",
                s.sleepRow,
            ) { v -> up { it.copy(sleepRow = v) } }
        }
    }
}

/* ================= sponsorblock + dislikes ================= */

@Composable
private fun SponsorBlockPage(onBack: () -> Unit) {
    val arcane = LocalArcaneColors.current
    var s by remember { mutableStateOf(Settings.current) }
    fun up(t: (AppSettings) -> AppSettings) {
        Settings.update(t)
        s = Settings.current
    }

    SettingsScaffold("SponsorBlock & dislikes", onBack) {
        Caption("SponsorBlock")
        SettingsGroup {
            ToggleSetting(
                "Skip segments",
                "Crowd-sourced sponsor/self-promo segments are skipped in the player",
                s.sponsorBlock,
            ) { v -> up { it.copy(sponsorBlock = v) } }
            ToggleSetting(
                "Skip automatically",
                "On: segments skip themselves. Off: a Skip pill appears for the segment",
                s.sbAutoSkip,
            ) { v -> up { it.copy(sbAutoSkip = v) } }
            ToggleSetting(
                "Skip notices",
                "Show \"Skipped sponsor\" toasts when a segment is skipped",
                s.sbSkipNotice,
            ) { v -> up { it.copy(sbSkipNotice = v) } }
            ToggleSetting(
                "Skip sound",
                "Play a short confirmation blip on every skip",
                s.sbSkipSound,
            ) { v -> up { it.copy(sbSkipSound = v) } }
            ToggleSetting(
                "Progress markers",
                "Draw colored segment markers on the progress bar",
                s.sbMarkers,
            ) { v -> up { it.copy(sbMarkers = v) } }
        }

        Caption("Skipped categories")
        SettingsGroup {
            com.arcane.features.SponsorBlockApi.CATEGORIES.forEach { c ->
                val on = c.key in s.sbCategories
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable {
                            val cur = s.sbCategories
                            up { it.copy(sbCategories = if (on) cur - c.key else cur + c.key) }
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(Color(c.color)),
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        com.arcane.features.SponsorBlockApi.categoryLabel(c.key),
                        color = arcane.text,
                        fontSize = 15.sp,
                        modifier = Modifier.weight(1f),
                    )
                    if (on) {
                        WebIcon("check", size = 18.dp, color = arcane.brand)
                    }
                }
            }
        }

        Caption("Return YouTube Dislike")
        SettingsGroup {
            ToggleSetting(
                "Dislike counts",
                "Show like/dislike counts under the action row for YouTube-keyed videos",
                s.rydCounts,
            ) { v -> up { it.copy(rydCounts = v) } }
            ToggleSetting(
                "Submit my vote",
                "Send this device's like/dislike back to Return YouTube Dislike (anonymous)",
                s.rydVote,
            ) { v -> up { it.copy(rydVote = v) } }
        }

        Caption("DeArrow")
        SettingsGroup {
            ToggleSetting(
                "Community titles & thumbnails",
                "Replace clickbait titles and thumbnails with community submissions when available",
                s.deArrow,
            ) { v -> up { it.copy(deArrow = v) } }
        }

        Text(
            "Segments resolve through the public sponsor.ajay.app API. Videos without a YouTube key (most provider streams) fall back to the provider's own intro/outro windows, which skip under the same rules.",
            color = arcane.text2,
            fontSize = 12.sp,
            lineHeight = 17.sp,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
        )
    }
}

/* ================= manga reader ================= */

@Composable
private fun MangaReaderPage(onBack: () -> Unit) {
    val arcane = LocalArcaneColors.current
    var s by remember { mutableStateOf(Settings.current) }
    fun up(t: (AppSettings) -> AppSettings) {
        Settings.update(t)
        s = Settings.current
    }

    SettingsScaffold("Manga reader", onBack) {
        Caption("Page Turn Style")
        Column(Modifier.padding(horizontal = 16.dp).clip(RoundedCornerShape(16.dp))) {
            RadioCard(
                icon = null,
                title = "Page curl (book)",
                desc = "3D page flip with real fold physics — the ARCANE default. Pages follow your thumb, release snaps or cancels.",
                active = s.mangaPageTurn == "curl",
                bigDesc = true,
                onClick = { up { it.copy(mangaPageTurn = "curl") } },
            )
            RadioCard(
                icon = null,
                title = "Paged (LTR/RTL)",
                desc = "Classic pager with slide transitions",
                active = s.mangaPageTurn == "paged",
                onClick = { up { it.copy(mangaPageTurn = "paged") } },
            )
            RadioCard(
                icon = null,
                title = "Vertical scroll",
                desc = "Continuous webtoon-style list",
                active = s.mangaPageTurn == "scroll",
                onClick = { up { it.copy(mangaPageTurn = "scroll") } },
            )
            RadioCard(
                icon = null,
                title = "Webtoon strip",
                desc = "No gaps, no page turns — one long canvas",
                active = s.mangaPageTurn == "webtoon",
                onClick = { up { it.copy(mangaPageTurn = "webtoon") } },
            )
        }

        Caption("Reading Direction")
        Column(
            Modifier
                .padding(horizontal = 16.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(arcane.surface)
                .padding(16.dp),
        ) {
            Text("Direction", color = arcane.text, fontSize = 15.sp)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ChipPill("Right to left (Japanese)", s.mangaReadingDirection == "rtl") {
                    up { it.copy(mangaReadingDirection = "rtl") }
                }
                ChipPill("Left to right (Western)", s.mangaReadingDirection == "ltr") {
                    up { it.copy(mangaReadingDirection = "ltr") }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Right-to-left: swipe toward the left edge to advance — Japanese manga order.",
                color = arcane.text2,
                fontSize = 12.sp,
                lineHeight = 17.sp,
            )
        }

        Caption("Page Turning")
        SettingsGroup {
            val autoLabel = when (s.mangaAutoTurnSec) {
                3 -> "3 seconds"
                5 -> "5 seconds"
                8 -> "8 seconds"
                12 -> "12 seconds"
                else -> "Off"
            }
            SelectRow(
                label = "Auto page turn",
                summary = "Hands-free page turning with the same curl animation — pauses when you touch the page, zoom in or reach the chapter end",
                options = listOf("Off", "3 seconds", "5 seconds", "8 seconds", "12 seconds"),
                selected = autoLabel,
                onSelect = { label ->
                    val v = when (label) {
                        "3 seconds" -> 3
                        "5 seconds" -> 5
                        "8 seconds" -> 8
                        "12 seconds" -> 12
                        else -> 0
                    }
                    up { it.copy(mangaAutoTurnSec = v) }
                },
            )
            ToggleSetting(
                "Volume buttons turn pages",
                "Hardware volume up = previous page, volume down = next page — silently, without the system volume bar",
                s.mangaVolumeTurn,
            ) { v -> up { it.copy(mangaVolumeTurn = v) } }
            ToggleSetting(
                "Tap zones",
                "Tap the left / right 30% of the screen to turn pages and the center to show the reader controls",
                s.mangaTapZones,
            ) { v -> up { it.copy(mangaTapZones = v) } }
            ToggleSetting(
                "E-ink mode",
                "Grayscale pages, no gradients or animations — easier on the eyes and e-readers",
                s.mangaEInk,
            ) { v -> up { it.copy(mangaEInk = v) } }
        }

        Text(
            "Inside the reader: pinch to zoom (1x–4x, double-tap 2.5x) · brightness slider · page scrubber · RTL/LTR toggle · auto-turn speed selector · landscape shows a two-page spread with center spine · pages beside the current one are preloaded so curling never flashes.",
            color = arcane.text2,
            fontSize = 12.sp,
            lineHeight = 17.sp,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
        )
    }
}

/* ================= subtitles ================= */

private val SUB_FONTS = listOf("Default", "Trebuchet", "Inter", "Open Sans", "Verdana", "Georgia", "Courier New")

private data class TranslateOption(val value: String, val label: String)

private val TRANSLATE_OPTIONS = listOf(
    TranslateOption("off", "Off"),
    TranslateOption("en", "English"),
    TranslateOption("ja", "日本語"),
    TranslateOption("es", "Español"),
    TranslateOption("pt", "Português"),
    TranslateOption("fr", "Français"),
    TranslateOption("de", "Deutsch"),
    TranslateOption("it", "Italiano"),
    TranslateOption("ru", "Русский"),
    TranslateOption("ar", "العربية"),
    TranslateOption("hi", "हिन्दी"),
    TranslateOption("id", "Indonesia"),
    TranslateOption("th", "ไทย"),
    TranslateOption("vi", "Tiếng Việt"),
    TranslateOption("ko", "한국어"),
    TranslateOption("zh-CN", "中文（简体）"),
)

private data class DelayOption(val value: Float, val label: String)

private val DELAY_OPTIONS = listOf(
    DelayOption(0f, "Default"),
    DelayOption(0.5f, "+0.50s later"),
    DelayOption(1f, "+1.00s later"),
    DelayOption(2f, "+2.00s later"),
    DelayOption(-0.5f, "0.50s earlier"),
    DelayOption(-1f, "1.00s earlier"),
    DelayOption(-2f, "2.00s earlier"),
)

@Composable
private fun LabeledSlider(label: String, unit: String, value: Int, min: Int, max: Int, step: Int, onChange: (Int) -> Unit) {
    val arcane = LocalArcaneColors.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Text(
            "$label — $value$unit",
            color = arcane.text2,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        Slider(
            value = value.toFloat(),
            onValueChange = { onChange(it.toInt()) },
            valueRange = min.toFloat()..max.toFloat(),
            steps = ((max - min) / step) - 1,
            colors = SliderDefaults.colors(
                thumbColor = arcane.text,
                activeTrackColor = arcane.text,
                inactiveTrackColor = arcane.surface2,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Color preset swatches (white / black / red / yellow / cyan). */
@Composable
private fun ColorSwatchRow(current: String, onPick: (String) -> Unit) {
    val arcane = LocalArcaneColors.current
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("#ffffff", "#000000", "#ef4444", "#facc15", "#22d3ee").forEach { hex ->
            val active = current.equals(hex, ignoreCase = true)
            Box(
                Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(parseHexColor(hex))
                    .border(
                        width = if (active) 2.dp else 0.5.dp,
                        color = if (active) arcane.text else arcane.line,
                        shape = CircleShape,
                    )
                    .clickable { onPick(hex) },
            )
        }
    }
}

@Composable
private fun SubtitlesPage(onBack: () -> Unit) {
    val arcane = LocalArcaneColors.current
    var s by remember { mutableStateOf(Settings.current) }
    fun up(t: (AppSettings) -> AppSettings) {
        Settings.update(t)
        s = Settings.current
    }
    val density = LocalDensity.current

    Column(
        Modifier
            .fillMaxSize()
            .background(arcane.bg)
            .windowInsetsPadding(WindowInsets.statusBars),
    ) {
        PageHeader("Subtitle settings", onBack)

        // live preview — pinned under the header while the options scroll beneath
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(top = 12.dp, bottom = 6.dp)) {
            BoxWithConstraints(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(arcane.surface2),
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.linearGradient(
                                listOf(Color(0xFF404040), Color(0xFF737373), Color(0xFF262626))
                            )
                        ),
                )
                Box(
                    Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 24.dp, top = 24.dp)
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(Color(0x66A3A3A3)),
                )
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 32.dp, bottom = 40.dp)
                        .size(width = 160.dp, height = 96.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0x66666666)),
                )
                val textColor = parseHexColor(s.subTextColor)
                val outlineColor = parseHexColor(s.subOutlineColor)
                val shadowBlur = with(density) { (s.subOutline * 0.9f).dp.toPx() }
                val previewFamily = when (s.subFontFamily) {
                    "Georgia" -> FontFamily.Serif
                    "Courier New" -> FontFamily.Monospace
                    else -> FontFamily.SansSerif
                }
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = maxHeight * ((100 - s.subVertical) / 100f)),
                ) {
                    Text(
                        "This is how your subtitles will look.",
                        color = textColor,
                        fontSize = (15 * (s.subFontSize / 100f)).sp,
                        lineHeight = 20.sp,
                        fontFamily = previewFamily,
                        fontWeight = if (s.subFontWeight == "bold") FontWeight.Bold else FontWeight.Normal,
                        textAlign = TextAlign.Center,
                        style = TextStyle(
                            shadow = Shadow(
                                color = outlineColor,
                                offset = androidx.compose.ui.geometry.Offset.Zero,
                                blurRadius = shadowBlur,
                            ),
                        ),
                        modifier = Modifier
                            .fillMaxWidth(0.85f)
                            .then(
                                if (s.subBgOpacity > 0) {
                                    Modifier
                                        .background(Color.Black.copy(alpha = s.subBgOpacity / 100f))
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                } else Modifier
                            ),
                    )
                }
            }
        }

        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 40.dp),
        ) {
            Text(
                "Font family",
                color = arcane.text2,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 6.dp),
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SUB_FONTS.forEach { f ->
                    ChipPill(f, s.subFontFamily == f) { up { it.copy(subFontFamily = f) } }
                }
            }

            Text(
                "Font weight",
                color = arcane.text2,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 6.dp),
            )
            Row(
                Modifier
                    .padding(start = 16.dp)
                    .clip(RoundedCornerShape(100.dp))
                    .background(arcane.surface)
                    .padding(4.dp),
            ) {
                listOf("normal", "bold").forEach { w ->
                    val active = s.subFontWeight == w
                    Text(
                        w.replaceFirstChar { it.uppercase() },
                        color = if (active) arcane.bg else arcane.text2,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(100.dp))
                            .background(if (active) arcane.text else Color.Transparent)
                            .clickable { up { it.copy(subFontWeight = w) } }
                            .padding(horizontal = 24.dp, vertical = 8.dp),
                    )
                }
            }

            Column(Modifier.padding(top = 22.dp)) {
                LabeledSlider("Font size", "%", s.subFontSize, 50, 200, 5) { v -> up { it.copy(subFontSize = v) } }
                Spacer(Modifier.height(20.dp))
                LabeledSlider("Vertical position", "%", s.subVertical, 0, 100, 1) { v -> up { it.copy(subVertical = v) } }
                Spacer(Modifier.height(20.dp))
                LabeledSlider("Outline thickness", " dp", s.subOutline, 0, 4, 1) { v -> up { it.copy(subOutline = v) } }
                Spacer(Modifier.height(20.dp))
                LabeledSlider("Background opacity", "%", s.subBgOpacity, 0, 100, 5) { v -> up { it.copy(subBgOpacity = v) } }
            }

            SettingsGroup {
                val translateLabel = TRANSLATE_OPTIONS.firstOrNull { it.value == s.subTranslateTo }?.label ?: "Off"
                SelectRow(
                    label = "Translate subtitles",
                    summary = "Real translated subtitles for every track — timing stays perfectly synced, text translated to the chosen language",
                    options = TRANSLATE_OPTIONS.map { it.label },
                    selected = translateLabel,
                    onSelect = { label ->
                        val v = TRANSLATE_OPTIONS.firstOrNull { it.label == label }?.value ?: "off"
                        up { it.copy(subTranslateTo = v) }
                    },
                )
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Text color", color = arcane.text, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    ColorSwatchRow(current = s.subTextColor, onPick = { hex -> up { it.copy(subTextColor = hex) } })
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Outline color", color = arcane.text, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    ColorSwatchRow(current = s.subOutlineColor, onPick = { hex -> up { it.copy(subOutlineColor = hex) } })
                }
                val delayLabel = DELAY_OPTIONS.firstOrNull { it.value == s.subDelaySec }?.label ?: "Default"
                SelectRow(
                    label = "Subtitle delay",
                    options = DELAY_OPTIONS.map { it.label },
                    selected = delayLabel,
                    onSelect = { label ->
                        val v = DELAY_OPTIONS.firstOrNull { it.label == label }?.value ?: 0f
                        up { it.copy(subDelaySec = v) }
                    },
                )
            }

            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 24.dp), contentAlignment = Alignment.Center) {
                Text(
                    "Reset subtitle settings",
                    color = arcane.text,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(100.dp))
                        .background(arcane.surface)
                        .clickable {
                            up {
                                it.copy(
                                    subFontFamily = "Default",
                                    subFontWeight = "normal",
                                    subFontSize = 100,
                                    subVertical = 90,
                                    subOutline = 2,
                                    subBgOpacity = 25,
                                    subTextColor = "#ffffff",
                                    subOutlineColor = "#000000",
                                    subDelaySec = 0f,
                                )
                            }
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
        }
    }
}

/* ================= content ================= */

@Composable
private fun ContentPage(onBack: () -> Unit) {
    var s by remember { mutableStateOf(Settings.current) }
    fun up(t: (AppSettings) -> AppSettings) {
        Settings.update(t)
        s = Settings.current
    }
    SettingsScaffold("Content settings", onBack) {
        Spacer(Modifier.height(20.dp))
        SettingsGroup {
            ToggleSetting(
                "Hide spoilers",
                "Hide episode titles and thumbnails until you've watched 80% of an episode.",
                s.hideSpoilers,
            ) { v -> up { it.copy(hideSpoilers = v) } }
            ToggleSetting(
                "Adult (Ecchi)",
                "Show ecchi content, Hentai content.",
                s.adultEcchi,
            ) { v -> up { it.copy(adultEcchi = v) } }
        }
    }
}

/* ================= notifications ================= */

@Composable
private fun NotificationsPage(onBack: () -> Unit) {
    var s by remember { mutableStateOf(Settings.current) }
    fun up(t: (AppSettings) -> AppSettings) {
        Settings.update(t)
        s = Settings.current
    }
    SettingsScaffold("Notification settings", onBack) {
        Spacer(Modifier.height(20.dp))
        SettingsGroup {
            ToggleSetting(
                "Announcements",
                "Important updates and messages about the app",
                s.notifAnnouncements,
            ) { v -> up { it.copy(notifAnnouncements = v) } }
            ToggleSetting(
                "New episodes",
                "Alerts when anime in your list release a new episode",
                s.notifNewEpisodes,
            ) { v -> up { it.copy(notifNewEpisodes = v) } }
            ToggleSetting(
                "App updates",
                "Alerts when a new version of ARCANE is released",
                s.notifAppUpdates,
            ) { v -> up { it.copy(notifAppUpdates = v) } }
        }
    }
}

/* ================= downloads ================= */

@Composable
private fun DownloadsSettingsPage(onBack: () -> Unit) {
    val arcane = LocalArcaneColors.current
    var s by remember { mutableStateOf(Settings.current) }
    fun up(t: (AppSettings) -> AppSettings) {
        Settings.update(t)
        s = Settings.current
    }
    val free = remember { platformStorageBytesFree(dataDirPath()) }
    val total = remember { platformStorageBytesTotal(dataDirPath()) }
    val used = (total - free).coerceAtLeast(0)

    SettingsScaffold("Download settings", onBack) {
        Spacer(Modifier.height(20.dp))
        Column(Modifier.padding(horizontal = 16.dp)) {
            Text("Default download quality", color = arcane.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("1080p", "720p", "480p").forEach { q ->
                    ChipPill(q, s.dlDefaultQuality == q) { up { it.copy(dlDefaultQuality = q) } }
                }
            }
            Text(
                "Used as the initial pick in the download sheet. Missing qualities fall back to the highest available per episode.",
                color = arcane.text2,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 8.dp),
            )
        }

        Spacer(Modifier.height(12.dp))
        SettingsGroup {
            ToggleSetting(
                "Download over Wi-Fi only",
                "Wait for Wi-Fi before downloading episodes on metered connections",
                s.downloadOverWifiOnly,
            ) { v -> up { it.copy(downloadOverWifiOnly = v) } }
        }

        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(top = 24.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(arcane.surface)
                .padding(16.dp),
        ) {
            Text("Device storage", color = arcane.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(
                "${humanBytes(free)} of ${humanBytes(total)} free on this device",
                color = arcane.text2,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
            Spacer(Modifier.height(12.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(100.dp))
                    .background(arcane.surface2),
            ) {
                val frac = if (total > 0) (used.toFloat() / total).coerceIn(0f, 1f) else 0f
                Box(
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(frac)
                        .clip(RoundedCornerShape(100.dp))
                        .background(arcane.text),
                )
            }
            Text(
                "${humanBytes(used)} used by ARCANE • ${humanBytes(free)} free of ${humanBytes(total)}",
                color = arcane.text2,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 8.dp),
            )
        }

        Text(
            "Downloads are saved into the app's private storage. MP4 sources save directly; HLS streams are remuxed locally by the download engine.",
            color = arcane.text2,
            fontSize = 12.sp,
            lineHeight = 17.sp,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
        )
    }
}

/* ================= manga settings ================= */

private data class SourceDef(val id: String, val name: String, val engine: String, val lang: String, val language: String, val nsfw: Boolean = false)

/** Built-in catalog — well-known MangaDex + keiyoushi engine sources. */
private val SOURCE_CATALOG = listOf(
    SourceDef("mangadex:all", "MangaDex", "mangadex", "all", "Manga, Multi-language"),
    SourceDef("mangakakalot:en", "Mangakakalot", "mangakakalot", "en", "Manga, English"),
    SourceDef("manganato:en", "Manganato", "manganato", "en", "Manga, English"),
    SourceDef("mangapill:en", "MangaPill", "mangapill", "en", "Manga, English"),
    SourceDef("mangatown:en", "MangaTown", "mangatown", "en", "Manga, English"),
    SourceDef("weebcentral:en", "WeebCentral", "weebcentral", "en", "Manga, English"),
    SourceDef("madara:mangaread.org:en", "MangaRead.org", "madara", "en", "Manga, English"),
    SourceDef("mangahub:mangahere.onl:en", "MangaHere.onl", "mangahub", "en", "Manga, English"),
    SourceDef("mangahub:mangareader.site:en", "MangaReader.site", "mangahub", "en", "Manga, English"),
    SourceDef("mangahub:mangakakalot.fun:en", "Mangakakalot.fun", "mangahub", "en", "Manga, English"),
    SourceDef("foolslide:death-toll-scans:en", "Death Toll Scans", "foolslide", "en", "Manga, English"),
    SourceDef("iken:magus-manga:en", "Magus Manga", "iken", "en", "Manga, English"),
    SourceDef("iken:orion-scans:en", "Orion Scans", "iken", "en", "Manga, English"),
    SourceDef("keyoapp:meitoon:en", "MeiToon", "keyoapp", "en", "Manga, English"),
    SourceDef("madara:gakamangas:en", "GakaMangas", "madara", "en", "Manga, English"),
    SourceDef("madara:galaxydegenscans:en", "GalaxyDegenScans", "madara", "en", "Manga, English"),
    SourceDef("madara:manga-district:en", "Manga District", "madara", "en", "Manga, English"),
    SourceDef("madara:manga-eclipse:en", "Manga Eclipse", "madara", "en", "Manga, English"),
    SourceDef("madara:anikiga:en", "Anikiga", "madara", "tr", "Manga, Turkish"),
    SourceDef("madara:animeshinigami:en", "AnimeShinigami", "madara", "it", "Manga, Italian"),
    SourceDef("madara:barmanga:en", "BarManga", "madara", "es", "Manga, Spanish"),
    SourceDef("madara:house-of-otakus:en", "House Of Otakus", "madara", "es", "Manga, Spanish"),
    SourceDef("madara:boruto-explorer:en", "Boruto Explorer", "madara", "pt-br", "Manga, Portuguese (BR)"),
    SourceDef("foolslide:menudo-fansub:es", "Menudo-Fansub", "foolslide", "es", "Manga, Spanish"),
    SourceDef("foolslide:nifteam:it", "NIFTeam", "foolslide", "it", "Manga, Italian"),
    SourceDef("foolslide:juin-jutsu-team-reader:it", "Juin Jutsu Team Reader", "foolslide", "it", "Manga, Italian"),
    SourceDef("iken:azora:ar", "Azora", "iken", "ar", "Manga, Arabic"),
    SourceDef("zeistmanga:orca-manga:ar", "Orca Manga", "zeistmanga", "ar", "Manga, Arabic"),
    SourceDef("zeistmanga:comic-verse:ar", "Comic Verse", "zeistmanga", "ar", "Manga, Arabic"),
    SourceDef("zeistmanga:tooncubus:id", "Tooncubus", "zeistmanga", "id", "Manga, Indonesian", nsfw = true),
)

@Composable
private fun SourceRow(
    src: SourceDef,
    pinned: Boolean,
    disabled: Boolean,
    added: Boolean,
    onPin: () -> Unit,
    onToggleDisabled: () -> Unit,
    onToggleInstalled: () -> Unit,
) {
    val arcane = LocalArcaneColors.current
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(arcane.surface2),
            contentAlignment = Alignment.Center,
        ) {
            Text(src.name.take(1), color = arcane.text2, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    src.name,
                    color = arcane.text,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (src.nsfw) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "18+",
                        color = Color(0xFFFCA5A5),
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(3.dp))
                            .background(Color(0xFF450A0A))
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                    )
                }
            }
            Text("${src.language} · ${src.engine}", color = arcane.text2, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        // pin (star)
        Text(
            if (pinned) "★" else "☆",
            color = if (pinned) arcane.brand else arcane.text2,
            fontSize = 15.sp,
            modifier = Modifier
                .clip(CircleShape)
                .clickable { onPin() }
                .padding(6.dp),
        )
        // enable / disable
        Box(
            Modifier
                .clip(CircleShape)
                .clickable { onToggleDisabled() }
                .padding(6.dp),
        ) {
            WebIcon(
                if (disabled) "x" else "check",
                size = 15.dp,
                color = if (disabled) Color(0xFFFCA5A5) else arcane.text2,
            )
        }
        // add / added
        Text(
            if (added) "Added" else "Add",
            color = if (added) arcane.text else arcane.bg,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .clip(RoundedCornerShape(100.dp))
                .background(if (added) arcane.surface2 else arcane.brand)
                .clickable { onToggleInstalled() }
                .padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun MangaSettingsPage(onBack: () -> Unit) {
    val arcane = LocalArcaneColors.current
    var s by remember { mutableStateOf(Settings.current) }
    fun up(t: (AppSettings) -> AppSettings) {
        Settings.update(t)
        s = Settings.current
    }

    var query by remember { mutableStateOf("") }
    var lang by remember {
        mutableStateOf(
            if (s.mangaLangFilter.isEmpty() || s.mangaLangFilter == "all") "All languages" else s.mangaLangFilter
        )
    }

    val langChips = listOf(
        "All languages", "English", "日本語", "한국어", "中文", "Español",
        "Français", "Português", "Português (BR)", "Русский", "العربية", "Italiano",
    )
    val langCode = when (lang) {
        "English" -> "en"
        "日本語" -> "ja"
        "한국어" -> "ko"
        "中文" -> "zh"
        "Español" -> "es"
        "Français" -> "fr"
        "Português" -> "pt"
        "Português (BR)" -> "pt-br"
        "Русский" -> "ru"
        "العربية" -> "ar"
        "Italiano" -> "it"
        else -> "all"
    }

    val needle = query.trim().lowercase()
    val filtered = SOURCE_CATALOG.filter { src ->
        if (!s.adultEcchi && src.nsfw) false
        else if (langCode != "all" && !(src.lang == langCode || (langCode == "en" && src.lang.startsWith("en")))) false
        else if (needle.isNotEmpty() && !(src.name.lowercase().contains(needle) || src.language.lowercase().contains(needle))) false
        else true
    }

    fun stateAdded(src: SourceDef): Boolean {
        val installed = s.mangaSourcesInstalled
        return installed.isEmpty() || installed.contains(src.id)
    }

    SettingsScaffold("Manga settings", onBack) {
        SectionLabel("Extensions (${filtered.size} sources)")
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(arcane.surface)
                .padding(12.dp),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(36.dp)
                    .clip(RoundedCornerShape(100.dp))
                    .border(0.5.dp, arcane.line, RoundedCornerShape(100.dp))
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WebIcon("search", size = 20.dp, color = arcane.text2)
                Spacer(Modifier.width(8.dp))
                TextFieldPill(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = "Search sources by name, site or language",
                    modifier = Modifier.weight(1f),
                    fontSize = 13,
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                langChips.forEach { label ->
                    val active = lang == label
                    Text(
                        label,
                        color = if (active) arcane.bg else arcane.text,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(RoundedCornerShape(100.dp))
                            .background(if (active) arcane.text else arcane.surface2)
                            .clickable {
                                lang = label
                                up { it.copy(mangaLangFilter = label) }
                            }
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Pin a source to float it on the manga tab. Disable hides it everywhere. Health dots test the source live (Cloudflare-protected sources show a challenge you solve once).",
                color = arcane.text2,
                fontSize = 11.sp,
                lineHeight = 15.sp,
            )
            Spacer(Modifier.height(8.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .clip(RoundedCornerShape(12.dp)),
            ) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    if (filtered.isEmpty()) {
                        Text(
                            "No sources match.",
                            color = arcane.text2,
                            fontSize = 13.sp,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 24.dp),
                            textAlign = TextAlign.Center,
                        )
                    } else {
                        filtered.forEach { src ->
                            SourceRow(
                                src = src,
                                pinned = s.mangaSourcesPinned.contains(src.id),
                                disabled = s.mangaSourcesDisabled.contains(src.id),
                                added = stateAdded(src),
                                onPin = {
                                    val next = s.mangaSourcesPinned.toMutableSet()
                                    if (!next.add(src.id)) next.remove(src.id)
                                    up { it.copy(mangaSourcesPinned = next.toList()) }
                                },
                                onToggleDisabled = {
                                    val next = s.mangaSourcesDisabled.toMutableSet()
                                    if (!next.add(src.id)) next.remove(src.id)
                                    up { it.copy(mangaSourcesDisabled = next.toList()) }
                                },
                                onToggleInstalled = {
                                    val next = s.mangaSourcesInstalled.toMutableSet()
                                    if (!next.add(src.id)) next.remove(src.id)
                                    up { it.copy(mangaSourcesInstalled = next.toList()) }
                                },
                            )
                        }
                    }
                }
            }
        }

        SectionLabel("Manga downloads")
        Column(
            Modifier
                .padding(horizontal = 16.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(arcane.surface)
                .padding(16.dp),
        ) {
            Text("Parallel chapter downloads", color = arcane.text, fontSize = 15.sp)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(1, 2, 3, 4, 6).forEach { n ->
                    val active = s.mangaDownloadParallel == n
                    Box(
                        Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(if (active) arcane.text else arcane.surface2)
                            .clickable { up { it.copy(mangaDownloadParallel = n) } },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            n.toString(),
                            color = if (active) arcane.bg else arcane.text,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
        SettingsGroup {
            SettingsRow(
                title = "Offline page storage",
                right = {
                    Text(
                        if (s.mangaDownloadQuality == "original") "Original" else "Compressed",
                        color = arcane.text,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(100.dp))
                            .background(arcane.surface2)
                            .clickable {
                                up {
                                    it.copy(
                                        mangaDownloadQuality =
                                        if (it.mangaDownloadQuality == "original") "compressed" else "original"
                                    )
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                },
            )
        }

        SectionLabel("Privacy")
        SettingsGroup {
            ToggleSetting(
                "Incognito mode (read without history)",
                null,
                s.mangaIncognito,
            ) { v -> up { it.copy(mangaIncognito = v) } }
        }

        Text(
            "Sources come from the ARCANE extensions catalog (keiyoushi/Yomou-compatible). Multi-source search runs one query across every enabled source; missing titles fall back to the Alternatives pass.",
            color = arcane.text2,
            fontSize = 12.sp,
            lineHeight = 17.sp,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 24.dp),
        )
    }
}

/* ================= language ================= */

private val UI_LANGUAGES = listOf(
    Triple("en", "English", "English"),
    Triple("es", "Español", "Spanish"),
    Triple("ja", "日本語", "Japanese"),
    Triple("pt", "Português", "Portuguese"),
    Triple("fr", "Français", "French"),
    Triple("it", "Italiano", "Italian"),
    Triple("de", "Deutsch", "German"),
)

@Composable
private fun LanguagePage(onBack: () -> Unit) {
    val arcane = LocalArcaneColors.current
    var s by remember { mutableStateOf(Settings.current) }
    fun up(t: (AppSettings) -> AppSettings) {
        Settings.update(t)
        s = Settings.current
    }
    val langLabel = I18n.t(s.language, "settings_language")

    SettingsScaffold(langLabel, onBack) {
        Text(
            I18n.t(s.language, "settings_language_desc"),
            color = arcane.text2,
            fontSize = 13.sp,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
        )
        SettingsGroup {
            UI_LANGUAGES.forEach { (code, native, english) ->
                val active = s.language == code
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { up { it.copy(language = code) } }
                        .background(if (active) arcane.surface2 else Color.Transparent)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        Text(native, color = arcane.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.width(8.dp))
                        Text(english, color = arcane.text2, fontSize = 12.sp)
                    }
                    if (active) Text("\u2713", color = arcane.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

/* ================= network ================= */

private data class DnsTestRow(val host: String, val ok: Boolean, val ms: Int)

@Composable
private fun NetworkPage(onBack: () -> Unit) {
    val arcane = LocalArcaneColors.current
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    var s by remember { mutableStateOf(Settings.current) }
    fun up(t: (AppSettings) -> AppSettings) {
        Settings.update(t)
        s = Settings.current
    }

    var testing by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<DnsTestRow>>(emptyList()) }

    fun runTest() {
        if (testing) return
        testing = true
        results = emptyList()
        scope.launch {
            val targets = listOf(
                "1.1.1.1" to "https://1.1.1.1",
                "graphql.anilist.co" to "https://graphql.anilist.co",
                "google.com" to "https://www.google.com",
            )
            val out = mutableListOf<DnsTestRow>()
            targets.forEach { (host, url) ->
                val t0 = nowMs()
                val st = runCatching { Http.status(url) }.getOrDefault(-1)
                val ms = (nowMs() - t0).toInt()
                out.add(DnsTestRow(host, st in 200..399, ms))
            }
            results = out
            testing = false
            toast.show(
                if (out.any { it.ok }) I18n.t(Settings.current.language, "settings_dns_ok")
                else I18n.t(Settings.current.language, "settings_dns_fail")
            )
        }
    }

    SettingsScaffold(I18n.t(s.language, "settings_network"), onBack) {
        Spacer(Modifier.height(20.dp))
        SettingsGroup {
            ToggleSetting(
                I18n.t(s.language, "settings_anti_block"),
                I18n.t(s.language, "settings_anti_block_desc"),
                s.antiBlockDns,
            ) { v -> up { it.copy(antiBlockDns = v) } }
        }

        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 16.dp), contentAlignment = Alignment.Center) {
            Text(
                if (testing) I18n.t(s.language, "settings_dns_testing") else I18n.t(s.language, "settings_dns_test"),
                color = arcane.text,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(100.dp))
                    .background(arcane.surface)
                    .clickable(enabled = !testing) { runTest() }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }

        if (results.isNotEmpty()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(top = 12.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(arcane.surface)
                    .padding(16.dp),
            ) {
                results.forEach { r ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Text(r.host, color = arcane.text, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        Text(
                            if (r.ok) "\u2713 ${r.host} (${r.ms} ms)" else "\u2717 ${r.host}",
                            color = if (r.ok) Color(0xFF2E9E4F) else Color(0xFFE5484D),
                            fontSize = 13.sp,
                        )
                    }
                }
                Text(
                    I18n.t(s.language, "settings_anti_block_desc"),
                    color = arcane.text2,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}

/* ================= navigation ================= */

private val NAV_TABS = listOf(
    "Home" to "/",
    "Manga" to "/manga",
    "Schedule" to "/schedule",
    "Library" to "/library",
    "Downloads" to "/downloads",
    "You" to "/settings",
)

@Composable
private fun NavigationPage(onBack: () -> Unit) {
    val arcane = LocalArcaneColors.current
    val toast = LocalToast.current
    var s by remember { mutableStateOf(Settings.current) }
    fun up(t: (AppSettings) -> AppSettings) {
        Settings.update(t)
        s = Settings.current
    }

    val current: List<String> = s.navTabs.ifEmpty { NAV_TABS.map { it.second } }

    fun persist(next: List<String>) {
        // "You" can be moved but never removed — settings stay reachable
        val safe = if (next.contains("/settings")) next else next + "/settings"
        up { it.copy(navTabs = safe) }
    }

    fun toggle(href: String) {
        if (href == "/settings") {
            toast.show("You tab always stays on")
            return
        }
        if (current.contains(href)) persist(current.filter { it != href })
        else persist(current + href)
    }

    fun move(href: String, dir: Int) {
        val idx = current.indexOf(href)
        val to = idx + dir
        if (idx < 0 || to < 0 || to >= current.size) return
        val next = current.toMutableList()
        val tmp = next[idx]
        next[idx] = next[to]
        next[to] = tmp
        persist(next)
    }

    SettingsScaffold("Navigation", onBack) {
        Text(
            "Choose which destinations appear in the bottom bar and in which order — same as the YTKACE tab manager.",
            color = arcane.text2,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
        )
        SettingsGroup {
            NAV_TABS.forEach { (label, href) ->
                val on = current.contains(href)
                val idx = current.indexOf(href)
                SettingsRow(
                    title = label,
                    right = {
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            MiniIconButton(
                                icon = "arrow-up",
                                enabled = on && idx > 0,
                                tint = arcane.text2,
                                onClick = { move(href, -1) },
                            )
                            MiniIconButton(
                                icon = "arrow-down",
                                enabled = on && idx >= 0 && idx < current.size - 1,
                                tint = arcane.text2,
                                onClick = { move(href, 1) },
                            )
                            MiniIconButton(
                                icon = if (on) "eye" else "eye-off",
                                enabled = true,
                                tint = if (on) arcane.brand else arcane.text2,
                                onClick = { toggle(href) },
                            )
                        }
                    },
                )
            }
        }
    }
}

/* ================= experimental ================= */

@Composable
private fun ExperimentalPage(onBack: () -> Unit) {
    var s by remember { mutableStateOf(Settings.current) }
    fun up(t: (AppSettings) -> AppSettings) {
        Settings.update(t)
        s = Settings.current
    }
    SettingsScaffold("Experimental settings", onBack) {
        Spacer(Modifier.height(20.dp))
        SettingsGroup {
            ToggleSetting(
                "Ambient mode",
                "Adds a frosted effect and dynamic glow around media surfaces. May use more battery.",
                s.ambientMode,
            ) { v -> up { it.copy(ambientMode = v) } }
            ToggleSetting(
                "Volume boost",
                "Swipe past maximum volume to boost playback up to 200%. Requires Volume/Brightness gestures. Loud audio may distort.",
                s.expVolumeBoost,
            ) { v -> up { it.copy(expVolumeBoost = v) } }
            ToggleSetting(
                "Discord Rich Presence",
                "Shows that you are using ARCANE on your Discord profile. Unavailable until this build is configured with the official Discord Social SDK.",
                s.discordRpc,
            ) { v -> up { it.copy(discordRpc = v) } }
            ToggleSetting(
                "Share watching details",
                "Also shares the anime, episode, artwork, playback state and timing with connected services.",
                s.shareWatching,
            ) { v -> up { it.copy(shareWatching = v) } }
        }
    }
}

/* ================= import / export ================= */

private val IMPORT_STATUSES = listOf(
    "watching" to "Watching",
    "plan" to "Plan to watch",
    "completed" to "Completed",
    "on_hold" to "On hold",
    "dropped" to "Dropped",
    "rewatching" to "Rewatching",
)

@Composable
private fun ImportExportPage(onBack: () -> Unit) {
    val arcane = LocalArcaneColors.current
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    var s by remember { mutableStateOf(Settings.current) }
    fun up(t: (AppSettings) -> AppSettings) {
        Settings.update(t)
        s = Settings.current
    }

    var mode by remember { mutableStateOf("import") }
    var provider by remember { mutableStateOf("AL") }
    var username by remember { mutableStateOf("") }
    var clean by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var filters by remember {
        mutableStateOf(
            mapOf(
                "watching" to true, "plan" to true, "completed" to true,
                "on_hold" to true, "dropped" to true, "rewatching" to true,
            )
        )
    }

    fun doImport() {
        if (busy) return
        val uname = username.trim()
        if (uname.isEmpty()) {
            toast.show("Enter a username first")
            return
        }
        busy = true
        scope.launch {
            try {
                var pulled = 0
                var added = 0
                var updated = 0
                if (clean) Lists.all().forEach { Lists.remove(it.mediaId, it.type) }
                if (provider == "AL") {
                    val userQuery = "query (${'$'}name: String) { User(name: ${'$'}name) { id name avatar { large } } }"
                    val dq = graphql(userQuery, JsonObject(mapOf("name" to JsonPrimitive(uname))))
                        ?: throw IllegalStateException("AniList user not found")
                    val uid = dq["User"]?.jsonObject?.get("id")?.jsonPrimitive?.content?.toIntOrNull()
                        ?: throw IllegalStateException("AniList user not found")
                    val coll = fetchMediaListCollection(uid)
                    for (group in coll.lists) {
                        for (le in group.entries) {
                            val media = le.media ?: continue
                            val alias = aniListStatusToAlias(le.status ?: "")
                            if (filters[alias] != true) continue
                            val cur = Lists.get(media.id)
                            Lists.upsert(
                                LocalListEntry(
                                    mediaId = media.id,
                                    status = if (alias == "rewatching") "watching" else alias,
                                    progress = le.progress ?: cur?.progress ?: 0,
                                    updatedAt = nowMs(),
                                    title = media.title.display(),
                                    cover = media.coverImage.best(),
                                    type = "ANIME",
                                    score = ((le.score ?: 0.0) / 10.0).toInt().coerceIn(0, 10),
                                    episodes = media.episodes ?: cur?.episodes ?: 0,
                                )
                            )
                            pulled++
                            if (cur == null) added++ else updated++
                        }
                    }
                } else {
                    // MyAnimeList — public list via Jikan, MAL ids mapped to AniList
                    val text = Http.text(
                        "https://api.jikan.moe/v4/users/$uname/animelist?limit=200",
                        timeoutMs = 25_000,
                    )
                    val obj = DataStore.json.parseToJsonElement(text).jsonObject
                    val rows = obj["data"]?.jsonArray ?: JsonArray(emptyList())
                    val malRows = mutableListOf<MalRow>()
                    rows.forEach { el ->
                        val o = el.jsonObject
                        val node = o["node"]?.jsonObject ?: return@forEach
                        val malId = node["mal_id"]?.jsonPrimitive?.content?.toIntOrNull() ?: return@forEach
                        val st = o["list_status"]?.jsonObject
                        malRows.add(
                            MalRow(
                                malId = malId,
                                status = st?.get("status")?.jsonPrimitive?.content ?: "plan_to_watch",
                                progress = st?.get("num_episodes_watched")?.jsonPrimitive?.content?.toIntOrNull() ?: 0,
                                score = st?.get("score")?.jsonPrimitive?.content?.toIntOrNull() ?: 0,
                            )
                        )
                    }
                    val mapQuery =
                        "query (${'$'}ids: [Int]) { Page(perPage: 500) { media(idMal_in: ${'$'}ids, type: ANIME) { id idMal title { romaji english } coverImage { large } episodes } } }"
                    val malToAniList = mutableMapOf<Int, com.arcane.data.anilist.Media>()
                    malRows.map { it.malId }.chunked(500).forEach { chunk ->
                        val d = graphql(
                            mapQuery,
                            JsonObject(mapOf("ids" to JsonArray(chunk.map { JsonPrimitive(it) }))),
                        ) ?: return@forEach
                        val mediaArr = d["Page"]?.jsonObject?.get("media")?.jsonArray ?: return@forEach
                        mediaArr.forEach { me ->
                            val m = runCatching {
                                DataStore.json.decodeFromJsonElement(com.arcane.data.anilist.Media.serializer(), me.jsonObject)
                            }.getOrNull()
                            if (m != null && m.idMal != null) malToAniList[m.idMal!!.toInt()] = m
                        }
                    }
                    malRows.forEach { r ->
                        val mapped = malToAniList[r.malId] ?: return@forEach
                        val alias = malStatusToAlias(r.status)
                        if (filters[alias] != true) return@forEach
                        val cur = Lists.get(mapped.id)
                        Lists.upsert(
                            LocalListEntry(
                                mediaId = mapped.id,
                                status = alias,
                                progress = r.progress,
                                updatedAt = nowMs(),
                                title = mapped.title.display(),
                                cover = mapped.coverImage.best(),
                                type = "ANIME",
                                score = r.score.coerceIn(0, 10),
                                episodes = mapped.episodes ?: cur?.episodes ?: 0,
                            )
                        )
                        pulled++
                        if (cur == null) added++ else updated++
                    }
                }
                toast.show("Imported $pulled entries ($added new, $updated updated)")
                if (uname.isNotEmpty()) Settings.update { it.copy(profileName = uname) }
                s = Settings.current
            } catch (e: Exception) {
                toast.show(e.message?.take(80) ?: "Import failed — connect the service first")
            } finally {
                busy = false
            }
        }
    }

    SettingsScaffold("Import/Export list", onBack) {
        // segmented import / export
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .clip(RoundedCornerShape(100.dp))
                .background(arcane.surface)
                .padding(4.dp),
        ) {
            listOf("import", "export").forEach { m ->
                val active = mode == m
                Text(
                    m.replaceFirstChar { it.uppercase() },
                    color = if (active) arcane.bg else arcane.text2,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(100.dp))
                        .background(if (active) arcane.text else Color.Transparent)
                        .clickable { mode = m }
                        .padding(vertical = 8.dp),
                )
            }
        }

        if (mode == "import") {
            Caption("Username")
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    Modifier.clip(RoundedCornerShape(100.dp)).background(arcane.surface).padding(4.dp),
                ) {
                    listOf("AL", "MAL").forEach { p ->
                        val active = provider == p
                        Text(
                            p,
                            color = if (active) arcane.bg else arcane.text2,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clip(RoundedCornerShape(100.dp))
                                .background(if (active) arcane.text else Color.Transparent)
                                .clickable { provider = p }
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                        )
                    }
                }
                Box(
                    Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(arcane.surface)
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    TextFieldPill(
                        value = username,
                        onValueChange = { username = it },
                        placeholder = if (provider == "AL") "AniList username" else "MyAnimeList username",
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            Caption("Options")
            SettingsGroup {
                ToggleSetting(
                    "Clean import",
                    "Delete your existing anime list before import; otherwise items will merge seamlessly.",
                    clean,
                ) { v -> clean = v }
            }

            Caption("Status filter")
            SettingsGroup {
                IMPORT_STATUSES.forEach { (id, label) ->
                    ToggleSetting(label, null, filters[id] == true) { v -> filters = filters + (id to v) }
                }
            }

            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 20.dp), contentAlignment = Alignment.Center) {
                Text(
                    if (busy) "Importing…" else "Import List",
                    color = arcane.bg,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .alpha(if (busy) 0.5f else 1f)
                        .clip(RoundedCornerShape(100.dp))
                        .background(arcane.text)
                        .clickable(enabled = !busy) { doImport() }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
            Text(
                "Unmapped anime fields will be skipped automatically. This process safely syncs in the background but may take a moment.",
                color = arcane.text2,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
            )
        } else {
            Caption("Export format")
            SettingsGroup {
                SettingsRow(
                    title = "MAL-compatible XML",
                    summary = "animetitle XML that MyAnimeList can import directly.",
                    onClick = {
                        val name = s.profileName.ifEmpty { "animelist" }
                        DataStore.writeText("export_$name.xml", buildMalXml(s.profileName.ifEmpty { "ARCANE User" }))
                        toast.show("Exported to app files")
                    },
                )
                SettingsRow(
                    title = "JSON backup",
                    summary = "Full local backup: list, history, progress and settings.",
                    onClick = {
                        val name = s.profileName.ifEmpty { "anime" }
                        DataStore.writeText("export_$name.json", buildBackupJson())
                        toast.show("Exported to app files")
                    },
                )
            }
            Text(
                "Exports are written to the app's files directory. Re-import them any time from Backup & Restore.",
                color = arcane.text2,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
            )
        }
    }
}

/* ================= backup & restore ================= */

@Composable
private fun BackupPage(onBack: () -> Unit) {
    val arcane = LocalArcaneColors.current
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    var s by remember { mutableStateOf(Settings.current) }
    fun up(t: (AppSettings) -> AppSettings) {
        Settings.update(t)
        s = Settings.current
    }
    var busy by remember { mutableStateOf(false) }

    fun doBackup() {
        if (busy) return
        busy = true
        scope.launch {
            try {
                DataStore.writeTextSync("arcane_backup.json", buildBackupJson())
                Settings.update { it.copy(lastBackupAt = nowMs()) }
                s = Settings.current
                toast.show("Backup saved to device storage")
            } catch (e: Exception) {
                toast.show("Backup failed")
            } finally {
                busy = false
            }
        }
    }

    fun doRestore() {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val text = DataStore.readText("arcane_backup.json")
                    ?: throw IllegalStateException("no backup file")
                val obj = DataStore.json.parseToJsonElement(text).jsonObject
                var n = 0
                val arr = obj["list"] as? JsonArray
                arr?.forEach { el ->
                    val o = el as? JsonObject ?: return@forEach
                    fun str(key: String): String = (o[key] as? JsonPrimitive)?.content ?: ""
                    fun num(key: String): Int = (o[key] as? JsonPrimitive)?.content?.toIntOrNull() ?: 0
                    val id = num("mediaId")
                    if (id <= 0) return@forEach
                    Lists.upsert(
                        LocalListEntry(
                            mediaId = id,
                            status = str("status").ifEmpty { "plan" },
                            progress = num("progress"),
                            updatedAt = (o["updatedAt"] as? JsonPrimitive)?.content?.toLongOrNull() ?: 0,
                            title = str("title"),
                            cover = str("cover"),
                            type = str("type").ifEmpty { "ANIME" },
                            score = num("score"),
                            episodes = num("episodes"),
                        )
                    )
                    n++
                }
                toast.show("Restored $n list entries")
                // downloads metadata — restored as re-downloadable entries
                // (media files stay on the device that made the backup)
                val dls = obj["downloads"] as? JsonArray
                var dn = 0
                dls?.forEach { el ->
                    val o = el as? JsonObject ?: return@forEach
                    fun str(key: String): String = (o[key] as? JsonPrimitive)?.content ?: ""
                    fun num(key: String): Int = (o[key] as? JsonPrimitive)?.content?.toIntOrNull() ?: 0
                    val url = str("sourceUrl")
                    if (url.isEmpty() || num("anilistId") <= 0) return@forEach
                    val id = "dl-${num("anilistId")}-${num("episode")}-restore-${nowMs()}"
                    DownloadManager.queue(
                        DownloadItem(
                            id = id,
                            anilistId = num("anilistId"),
                            episode = num("episode").coerceAtLeast(1),
                            title = str("title"),
                            cover = str("cover"),
                            audio = str("audio").ifEmpty { "sub" },
                            quality = str("quality").ifEmpty { "auto" },
                            state = "failed",
                            sourceUrl = url,
                            type = str("type").ifEmpty { "hls" },
                            createdAt = nowMs(),
                            episodeTitle = str("episodeTitle"),
                            errorMsg = "Restored from backup — tap Retry to download",
                        ),
                    )
                    dn++
                }
                // play queue — restored in order (ytkace queue backup/restore)
                val q = obj["queue"] as? JsonArray
                var qn = 0
                q?.forEach { el ->
                    val o = el as? JsonObject ?: return@forEach
                    fun str(key: String): String = (o[key] as? JsonPrimitive)?.content ?: ""
                    fun num(key: String): Int = (o[key] as? JsonPrimitive)?.content?.toIntOrNull() ?: 0
                    val mediaId = num("mediaId")
                    if (mediaId <= 0) return@forEach
                    val episode = num("episode").coerceAtLeast(1)
                    com.arcane.features.PlayQueue.playLast(
                        mediaId, episode,
                        str("title").ifEmpty { "ARCANE" },
                        str("epLabel"), str("cover"),
                    )
                    qn++
                }
                if (dn > 0 || qn > 0) toast.show("Restored $n list entries + $dn download entries + $qn queue items")
            } catch (e: Exception) {
                toast.show("Restore failed — invalid backup file")
            } finally {
                busy = false
            }
        }
    }

    SettingsScaffold("Backup & Restore", onBack) {
        Caption("Backup")
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(arcane.surface)
                .padding(16.dp),
        ) {
            Text(
                "Last backup: ${fmtDateTime(s.lastBackupAt)}",
                color = arcane.text,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
            )
            Text(
                "Backs up your anime list, watch progress, history, and app preferences to device storage.",
                color = arcane.text2,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
            Spacer(Modifier.height(12.dp))
            PillButton(
                label = if (busy) "Working…" else "Back up now",
                primary = true,
                enabled = !busy,
                onClick = { doBackup() },
            )
            Spacer(Modifier.height(8.dp))
            PillButton(
                label = "Export backup file",
                primary = false,
                onClick = {
                    scope.launch {
                        runCatching {
                            val payload = buildBackupJson()
                            val path = com.arcane.player.exportTextFile("arcane_backup.json", payload)
                            if (path != null && com.arcane.player.shareFile("ARCANE backup", path, "application/json")) {
                                toast.show("Backup file exported")
                            } else {
                                com.arcane.player.copyToClipboard("ARCANE backup", payload)
                                toast.show("Backup copied to clipboard")
                            }
                        }.onFailure { toast.show("Export failed") }
                    }
                },
            )
        }

        Caption("Backup settings")
        SettingsGroup {
            SelectRow(
                label = "Frequency",
                summary = "Runs in the background around 9:00 AM",
                options = listOf("Never", "Daily", "Weekly", "Monthly"),
                selected = s.backupFrequency,
                onSelect = { label -> up { it.copy(backupFrequency = label) } },
            )
            ToggleSetting(
                "Include Anime List",
                "Backs up your saved anime list (My List)",
                s.backupIncludeList,
            ) { v -> up { it.copy(backupIncludeList = v) } }
        }

        Caption("Restore")
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(arcane.surface)
                .padding(16.dp),
        ) {
            Text("Restore from backup", color = arcane.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(
                "Restore your anime list, progress, and settings from a backup file. Your current data will be merged with the file contents.",
                color = arcane.text2,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
            Spacer(Modifier.height(12.dp))
            PillButton(
                label = if (busy) "Working…" else "Restore from backup",
                primary = false,
                enabled = !busy,
                onClick = { doRestore() },
            )
        }
    }
}

/* ================= connections ================= */

/** Social sign-in ID field — commits on focus loss ("Save on focus loss"). */
@Composable
private fun CommitOnBlurField(initial: String, placeholder: String, onCommit: (String) -> Unit) {
    val arcane = LocalArcaneColors.current
    var text by remember(initial) { mutableStateOf(initial) }
    BasicTextField(
        value = text,
        onValueChange = { text = it },
        singleLine = true,
        textStyle = TextStyle(color = arcane.text, fontSize = 14.sp),
        cursorBrush = SolidColor(arcane.text),
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { state ->
                if (!state.isFocused && text != initial) onCommit(text)
            },
        decorationBox = { inner ->
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .border(0.5.dp, arcane.line, RoundedCornerShape(8.dp))
                    .background(arcane.bg)
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (text.isEmpty()) {
                    Text(placeholder, color = arcane.text2, fontSize = 14.sp, maxLines = 1)
                }
                inner
            }
        },
    )
}

@Composable
private fun ConnectionsPage(onBack: () -> Unit) {
    val arcane = LocalArcaneColors.current
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    var s by remember { mutableStateOf(Settings.current) }
    fun up(t: (AppSettings) -> AppSettings) {
        Settings.update(t)
        s = Settings.current
    }

    var aniFlow by remember { mutableStateOf(false) }
    var malFlow by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    fun refresh() {
        if (busy) return
        busy = true
        scope.launch {
            try {
                if (com.arcane.data.anilist.anilistToken != null) {
                    val v = fetchViewer()
                    if (v != null) {
                        Settings.update { it.copy(anilistUserName = v.name) }
                        s = Settings.current
                        toast.show("Connections refreshed")
                    } else {
                        toast.show("Refresh failed — token may have expired")
                    }
                } else {
                    toast.show("Refresh failed — token may have expired")
                }
            } catch (e: Exception) {
                toast.show("Refresh failed — token may have expired")
            } finally {
                busy = false
            }
        }
    }

    SettingsScaffold("Connected apps", onBack) {
        Spacer(Modifier.height(20.dp))

        // ---- AniList card ----
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(arcane.surface)
                .padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(arcane.text),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("A", color = arcane.bg, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("AniList", color = arcane.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Sync your watch status and completed episodes with AniList.",
                        color = arcane.text2,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val aniConnected = s.anilistUserName.isNotEmpty()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    WebIcon(
                        if (aniConnected) "check" else "x",
                        size = 16.dp,
                        color = if (aniConnected) Color(0xFF10B981) else arcane.text2,
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(if (aniConnected) "Connected" else "Not connected", color = arcane.text2, fontSize = 13.sp)
                }
                if (aniConnected) {
                    PillButton(label = "Disconnect", primary = false, onClick = { up { it.copy(anilistUserName = "") } })
                } else {
                    PillButton(
                        label = "Connect",
                        primary = true,
                        onClick = {
                            if (s.anilistClientId.isEmpty()) toast.show("Set your AniList Client ID first")
                            aniFlow = true
                        },
                    )
                }
                if (s.anilistUserName.isNotEmpty()) {
                    Text("as ${s.anilistUserName}", color = arcane.text2, fontSize = 13.sp)
                }
            }
            if (aniFlow) {
                Spacer(Modifier.height(12.dp))
                Column {
                    Text("AniList Client ID", color = arcane.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(6.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(40.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .border(0.5.dp, arcane.line, RoundedCornerShape(8.dp))
                            .background(arcane.bg)
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        TextFieldPill(
                            value = s.anilistClientId,
                            onValueChange = { v -> up { it.copy(anilistClientId = v) } },
                            placeholder = "e.g. 12345",
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }

        // ---- MyAnimeList card ----
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(top = 16.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(arcane.surface)
                .padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(arcane.text),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("M", color = arcane.bg, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("MyAnimeList", color = arcane.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Sync your watch status and completed episodes with MyAnimeList.",
                        color = arcane.text2,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val malConnected = s.malUserName.isNotEmpty()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    WebIcon(
                        if (malConnected) "check" else "x",
                        size = 16.dp,
                        color = if (malConnected) Color(0xFF10B981) else arcane.text2,
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(if (malConnected) "Connected" else "Not connected", color = arcane.text2, fontSize = 13.sp)
                }
                if (malConnected) {
                    PillButton(label = "Disconnect", primary = false, onClick = { up { it.copy(malUserName = "") } })
                } else {
                    PillButton(
                        label = "Connect",
                        primary = true,
                        onClick = {
                            if (s.malClientId.isEmpty()) toast.show("Set your MyAnimeList Client ID first")
                            malFlow = true
                        },
                    )
                }
                if (s.malUserName.isNotEmpty()) {
                    Text("as ${s.malUserName}", color = arcane.text2, fontSize = 13.sp)
                }
            }
            if (malFlow) {
                Spacer(Modifier.height(12.dp))
                Column {
                    Text("MyAnimeList Client ID", color = arcane.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(6.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(40.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .border(0.5.dp, arcane.line, RoundedCornerShape(8.dp))
                            .background(arcane.bg)
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        TextFieldPill(
                            value = s.malClientId,
                            onValueChange = { v -> up { it.copy(malClientId = v) } },
                            placeholder = "e.g. abc123def456",
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }

        // ---- AniList client id ----
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(top = 16.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(arcane.surface)
                .padding(16.dp),
        ) {
            Text("AniList Client ID", color = arcane.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(8.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .border(0.5.dp, arcane.line, RoundedCornerShape(8.dp))
                    .background(arcane.bg)
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                TextFieldPill(
                    value = s.anilistClientId,
                    onValueChange = { v -> up { it.copy(anilistClientId = v) } },
                    placeholder = "e.g. 12345",
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Text(
                "Create a client at anilist.co/settings/developer",
                color = arcane.text2,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                modifier = Modifier.padding(top = 8.dp),
            )
        }

        // ---- MAL client id ----
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(top = 16.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(arcane.surface)
                .padding(16.dp),
        ) {
            Text("MyAnimeList Client ID", color = arcane.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(8.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .border(0.5.dp, arcane.line, RoundedCornerShape(8.dp))
                    .background(arcane.bg)
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                TextFieldPill(
                    value = s.malClientId,
                    onValueChange = { v -> up { it.copy(malClientId = v) } },
                    placeholder = "e.g. abc123def456",
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Text(
                "Register an app at myanimelist.net/apiconfig",
                color = arcane.text2,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                modifier = Modifier.padding(top = 8.dp),
            )
        }

        // ---- refresh ----
        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 20.dp)) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(100.dp))
                    .background(arcane.surface)
                    .clickable(enabled = !busy) { refresh() }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                WebIcon("refresh", size = 18.dp, color = arcane.text)
                Spacer(Modifier.width(8.dp))
                Text("Refresh connections", color = arcane.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
        }

        // ---- social sign-in ----
        Text(
            "Social sign-in",
            color = arcane.text2,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 4.dp),
        )
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(arcane.surface)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "Used by the Login button in Settings. Register your own app with each provider and paste its ID here.",
                color = arcane.text2,
                fontSize = 12.sp,
                lineHeight = 16.sp,
            )
            Column {
                Text("Google Client ID", color = arcane.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(6.dp))
                CommitOnBlurField(
                    initial = s.googleClientId,
                    placeholder = "xxxx.apps.googleusercontent.com",
                    onCommit = { v -> up { it.copy(googleClientId = v) } },
                )
            }
            Column {
                Text("Apple Services ID", color = arcane.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(6.dp))
                CommitOnBlurField(
                    initial = s.appleClientId,
                    placeholder = "com.example.service",
                    onCommit = { v -> up { it.copy(appleClientId = v) } },
                )
            }
            Column {
                Text("Facebook App ID", color = arcane.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(6.dp))
                CommitOnBlurField(
                    initial = s.facebookAppId,
                    placeholder = "1234567890",
                    onCommit = { v -> up { it.copy(facebookAppId = v) } },
                )
            }
        }

        Text(
            "Your connections are encrypted and stored on this device. Connecting is optional — ARCANE works fully without any account, and your local lists and progress stay local unless you connect.",
            color = arcane.text2,
            fontSize = 12.sp,
            lineHeight = 17.sp,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
        )
    }
}

/* ================= about ================= */

@Composable
private fun AboutPage(onBack: () -> Unit) {
    val arcane = LocalArcaneColors.current
    val toast = LocalToast.current
    val scopeAbout = androidx.compose.runtime.rememberCoroutineScope()

    SettingsScaffold("About", onBack) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // logo mark and wordmark share ONE vertical center line
            // (user fix: the brand block stacked logo above text)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(arcane.text),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("A", color = arcane.bg, fontSize = 22.sp, fontWeight = FontWeight.Black)
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(
                        "ARCANE",
                        color = arcane.text,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "Your anime, your way.",
                        color = arcane.text2,
                        fontSize = 13.sp,
                        lineHeight = 17.sp,
                    )
                }
            }
        }

        Caption("App updates")
        SettingsGroup {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Update status", color = arcane.text, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    Text(
                        "Up to date — ARCANE v${com.arcane.core.AppInfo.VERSION} (build ${com.arcane.core.AppInfo.VERSION_CODE})",
                        color = arcane.text2,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        textAlign = TextAlign.End,
                        modifier = Modifier.width(180.dp),
                    )
                }
                Spacer(Modifier.height(12.dp))
                PillButton(
                    label = "Check for updates",
                    primary = false,
                    onClick = {
                        scopeAbout.launch {
                            val u = com.arcane.ui.components.checkForAppUpdate()
                            toast.show(
                                if (u != null) "ARCANE ${u.version} available"
                                else "You're up to date! (ARCANE ${com.arcane.core.AppInfo.VERSION})",
                            )
                        }
                    },
                )
            }
        }

        Caption("App info")
        SettingsGroup {
            InfoLine("App version", "${com.arcane.core.AppInfo.VERSION} (${com.arcane.core.AppInfo.VERSION_CODE})")
            InfoLine("Privacy policy", "Your data stays on this device.")
            InfoLine("Terms of use", "Use responsibly and respect content owners.")
        }

        Caption("Data sources")
        SettingsGroup {
            InfoLine("AniList", "Catalog & metadata via the public AniList GraphQL API")
            InfoLine("MyAnimeList", "Catalog & metadata via MAL / Jikan public endpoints")
        }

        Caption("Streaming")
        SettingsGroup {
            InfoLine("strm.cx", "Built-in anime source — sub/dub tracks resolved per episode via the official strm.cx API")
            InfoLine("PhoeniX addon", "Add your self-hosted ignatiusphoenix (PhoeniX) instance in Player settings for direct streams")
            InfoLine("Player", "All direct streams play in ARCANE's own player — no external players, no ads")
        }

        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(top = 24.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(arcane.surface)
                .padding(16.dp),
        ) {
            Text("Legal Disclaimer", color = arcane.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(
                "ARCANE works fully without an account. Your lists, progress, and settings stay on your device unless you connect an external service like AniList or MyAnimeList.",
                color = arcane.text2,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}


/* ================= connection check (diagnostics) ================= */

private data class LaneProbe(val label: String, val hint: String, val state: String, val ms: Long)

/**
 * Connection check — live probes of every lane the app needs for playback,
 * manga and catalog data. Answers the "Searching for server / stuck on
 * loading" support question on-device: the user (and any tester) can see
 * exactly which lane is dead. Site streams probe is the REAL endpoint the
 * player uses — a green row there means playback must resolve.
 */
@Composable
private fun DiagnosticsPage(onBack: () -> Unit) {
    val arcane = LocalArcaneColors.current
    val scope = rememberCoroutineScope()
    var probes by remember { mutableStateOf(listOf<LaneProbe>()) }
    var running by remember { mutableStateOf(true) }

    fun run() {
        running = true
        probes = listOf(
            LaneProbe("Site streams (playback servers)", "The lane the player resolves first", "running", 0),
            LaneProbe("Catalog relay (AniList)", "Titles, seasons, airing data", "running", 0),
            LaneProbe("MangaDex direct", "Manga browse + chapters", "running", 0),
            LaneProbe("MangaDex relay", "Manga fallback when direct is blocked", "running", 0),
        )
        scope.launch {
            fun update(i: Int, state: String, ms: Long) {
                probes = probes.toMutableList().also { it[i] = it[i].copy(state = state, ms = ms) }
            }
            val t0 = com.arcane.core.store.nowMs()
            val jobs = listOf(
                launch {
                    val a = com.arcane.core.store.nowMs()
                    val ok = runCatching {
                        val txt = Http.text(
                            "${com.arcane.core.net.SITE_ORIGIN}/api/streams?anilist_id=16498&episode=1",
                            mapOf("Accept" to "application/json"),
                            timeoutMs = 12_000,
                        )
                        txt.contains("\"servers\"") && !txt.contains("\"error\"")
                    }.getOrDefault(false)
                    update(0, if (ok) "ok" else "fail", com.arcane.core.store.nowMs() - a)
                },
                launch {
                    val a = com.arcane.core.store.nowMs()
                    val ok = runCatching {
                        val body = "{\"query\":\"{ Media(id: 1) { id } }\"}"
                        val txt = Http.post(
                            "https://graphql.anilist.co",
                            body,
                            mapOf("Content-Type" to "application/json", "Accept" to "application/json"),
                            timeoutMs = 12_000,
                        )
                        txt.contains("\"data\"")
                    }.getOrDefault(false)
                    update(1, if (ok) "ok" else "fail", com.arcane.core.store.nowMs() - a)
                },
                launch {
                    val a = com.arcane.core.store.nowMs()
                    val ok = runCatching {
                        val txt = Http.text(
                            "https://api.mangadex.org/manga?limit=1&order%5BfollowedCount%5D=desc",
                            mapOf("Accept" to "application/json"),
                            timeoutMs = 12_000,
                        )
                        txt.contains("\"data\"")
                    }.getOrDefault(false)
                    update(2, if (ok) "ok" else "fail", com.arcane.core.store.nowMs() - a)
                },
                launch {
                    val a = com.arcane.core.store.nowMs()
                    val ok = runCatching {
                        val txt = Http.text(
                            "${com.arcane.core.net.SITE_ORIGIN}/api/mangadex/manga?limit=1&order%5BfollowedCount%5D=desc",
                            mapOf("Accept" to "application/json"),
                            timeoutMs = 12_000,
                        )
                        txt.contains("\"data\"")
                    }.getOrDefault(false)
                    update(3, if (ok) "ok" else "fail", com.arcane.core.store.nowMs() - a)
                },
            )
            jobs.joinAll()
            running = false
        }
    }

    LaunchedEffect(Unit) { run() }

    Column(
        Modifier.fillMaxSize().background(arcane.bg)
            .windowInsetsPadding(WindowInsets.statusBars),
    ) {
        PageHeader(title = "Connection check", onBack = onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        ) {
            SettingsGroup {
                probes.forEachIndexed { i, pr ->
                    SettingsRow(
                        title = pr.label,
                        summary = pr.hint,
                        right = {
                            when (pr.state) {
                                "running" -> Box(
                                    Modifier.size(16.dp).clip(CircleShape)
                                        .border(2.dp, arcane.text2.copy(alpha = 0.5f), CircleShape),
                                )
                                "ok" -> Box(
                                    Modifier.size(22.dp).clip(CircleShape)
                                        .background(Color(0xFF22C55E)),
                                    contentAlignment = Alignment.Center,
                                ) { WebIcon("check", size = 13.dp, color = Color.White) }
                                else -> Box(
                                    Modifier.size(22.dp).clip(CircleShape)
                                        .background(Color(0xFFEF4444)),
                                    contentAlignment = Alignment.Center,
                                ) { WebIcon("x", size = 13.dp, color = Color.White) }
                            }
                        },
                    )
                }
            }
            val okCount = probes.count { it.state == "ok" }
            val allOk = okCount == probes.size && probes.isNotEmpty()
            Text(
                when {
                    running -> "Probing lanes…"
                    allOk -> "All lanes healthy ($okCount/${probes.size}). Playback servers, manga and catalog data should all load. If a screen still stalls, switch servers/audio in the player or tap Retry."
                    else -> "$okCount/${probes.size} lanes healthy. Red lanes are unreachable from this network — playback falls back to the site lane; manga falls back to the relay. A VPN or different network usually clears red rows."
                },
                color = arcane.text2,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
            )
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(100.dp)).background(arcane.surface)
                    .clickable { run() }.padding(vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("Run again", color = arcane.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
            Text(
                "ARCANE v${com.arcane.core.AppInfo.VERSION} (build ${com.arcane.core.AppInfo.VERSION_CODE})",
                color = arcane.text2,
                fontSize = 11.sp,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}
