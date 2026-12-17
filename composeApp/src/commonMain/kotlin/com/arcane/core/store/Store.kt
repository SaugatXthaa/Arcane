package com.arcane.core.store

import okio.Path.Companion.toPath
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.JsonElement
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Platform filesystem bridge (Android: app files dir / iOS: documents). */
expect fun dataDirPath(): String
expect fun platformStorageBytesFree(path: String): Long
expect fun platformStorageBytesTotal(path: String): Long
expect fun platformModel(): String
expect fun platformName(): String
/** True when the active network is metered (meeteube Wi-Fi-only gating). */
expect fun isMeteredNetwork(): Boolean
/** Opens a URL outside the app (system browser) — update banner APK/IPA links. */
expect fun openExternalUrl(url: String)

private val JSON = Json { ignoreUnknownKeys = true; isLenient = true; encodeDefaults = true; prettyPrint = false }

private val KV_SER = kotlinx.serialization.builtins.MapSerializer(String.serializer(), String.serializer())

/** JSON document store persisted under the app data dir. */
object DataStore {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun file(name: String): String {
        val dir = dataDirPath()
        val clean = name.replace(Regex("[^a-zA-Z0-9_.-]"), "_")
        return "$dir/$clean"
    }

    fun readJson(name: String): JsonObject? = runCatching {
        val text = readText(name) ?: return null
        JSON.parseToJsonElement(text) as? JsonObject
    }.getOrNull()

    fun readText(name: String): String? = runCatching {
        val f = file(name).toPath()
        val fs = okio.FileSystem.SYSTEM
        if (!fs.exists(f)) null else fs.read(f) { readUtf8() }
    }.getOrNull()

    fun writeText(name: String, text: String) {
        scope.launch {
            runCatching {
                val f = file(name).toPath()
                val fs = okio.FileSystem.SYSTEM
                fs.createDirectories(f.parent ?: ".".toPath())
                fs.write(f) { writeUtf8(text) }
            }
        }
    }

    /** Synchronous write for critical data (progress saves before exit). */
    fun writeTextSync(name: String, text: String) {
        runCatching {
            val f = file(name).toPath()
            val fs = okio.FileSystem.SYSTEM
            fs.createDirectories(f.parent ?: ".".toPath())
            fs.write(f) { writeUtf8(text) }
        }
    }

    fun readJsonElement(name: String): JsonElement? = runCatching {
        readText(name)?.let { JSON.parseToJsonElement(it) }
    }.getOrNull()

    val json: Json get() = JSON
}

/** Persisted app state documents. */
@Serializable
data class WatchProgress(
    val anilistId: Int,
    val episode: Int,
    val positionSec: Double,
    val durationSec: Double,
    val updatedAt: Long,
    val title: String = "",
    val cover: String = "",
    val episodeTitle: String = "",
    val serverLabel: String = "",
)

@Serializable
data class DownloadItem(
    val id: String,
    val anilistId: Int,
    val episode: Int,
    val title: String,
    val cover: String = "",
    val audio: String = "sub",
    val quality: String = "auto",
    val state: String = "queued",           // queued|downloading|paused|done|failed
    val progressPct: Float = 0f,
    val bytesTotal: Long = 0,
    val bytesDownloaded: Long = 0,
    val filePath: String = "",
    val sourceUrl: String = "",
    val type: String = "hls",
    val headers: Map<String, String> = emptyMap(),
    val errorMsg: String = "",
    val createdAt: Long = 0,
    val episodeTitle: String = "",
    // engine v2 (meeteube + scancore fields)
    val priority: Int = 0,                  // scancore "download next" bump
    val speedBps: Long = 0,                 // meetube speed EMA (byte kind)
    val etaSec: Long = -1,
    val kind: String = "",                  // hls | file (set by the engine)
    val outputPaths: List<String> = emptyList(),
    val progressAt: Long = 0,
    val segmentsDone: Int = 0,
    val segmentsTotal: Int = 0,
)

@Serializable
data class MangaProgress(
    val mangaId: String,
    val chapterId: String,
    val chapterNum: String = "",
    val pageIndex: Int = 0,
    val updatedAt: Long = 0,
    val title: String = "",
    val cover: String = "",
)

@Serializable
data class LocalListEntry(
    val mediaId: Int,
    val status: String,                      // watching|completed|plan|on_hold|dropped|rewatching (web values)
    val progress: Int = 0,
    val updatedAt: Long = 0,
    val title: String = "",
    val cover: String = "",
    val type: String = "ANIME",
    val score: Int = 0,                      // 0-10 (web score buttons)
    val episodes: Int = 0,
)

/** Web SaveToList status vocabulary — exact labels & pill color families. */
object ListStatus {
    val ALL = listOf("watching", "completed", "plan", "on_hold", "dropped", "rewatching")
    fun label(status: String): String = when (status) {
        "watching" -> "Watching"
        "completed" -> "Completed"
        "plan" -> "Plan to watch"
        "on_hold" -> "On hold"
        "dropped" -> "Dropped"
        "rewatching" -> "Rewatching"
        else -> status
    }
    /** Normalizes legacy native values to the web vocabulary. */
    fun normalize(s: String): String = when (s) {
        "planning", "plan_to_watch" -> "plan"
        "paused" -> "on_hold"
        else -> s
    }
}

@Serializable
data class SearchHistoryEntry(val q: String, val at: Long)

/* ---------------- lists access ---------------- */

object Lists {
    private const val FILE = "arcane_lists.json"

    fun all(): List<LocalListEntry> {
        val el = DataStore.readJsonElement(FILE) ?: return emptyList()
        return runCatching {
            DataStore.json.decodeFromString(
                kotlinx.serialization.builtins.ListSerializer(LocalListEntry.serializer()),
                el.toString(),
            )
        }.getOrDefault(emptyList())
    }

    fun upsert(entry: LocalListEntry) {
        val rest = all().filter { !(it.mediaId == entry.mediaId && it.type == entry.type) }
        val out = listOf(entry) + rest
        val ser = kotlinx.serialization.builtins.ListSerializer(LocalListEntry.serializer())
        DataStore.writeTextSync(FILE, DataStore.json.encodeToString(ser, out))
    }

    fun remove(mediaId: Int, type: String = "ANIME") {
        val rest = all().filter { !(it.mediaId == mediaId && it.type == type) }
        val ser = kotlinx.serialization.builtins.ListSerializer(LocalListEntry.serializer())
        DataStore.writeTextSync(FILE, DataStore.json.encodeToString(ser, rest))
    }

    fun get(mediaId: Int, type: String = "ANIME"): LocalListEntry? =
        all().firstOrNull { it.mediaId == mediaId && it.type == type }
}

/* ---------------- watch progress ---------------- */

object Progress {
    private const val FILE = "arcane_progress.json"

    fun all(): List<WatchProgress> {
        val el = DataStore.readJsonElement(FILE) ?: return emptyList()
        return runCatching {
            DataStore.json.decodeFromString(
                kotlinx.serialization.builtins.ListSerializer(WatchProgress.serializer()),
                el.toString(),
            )
        }.getOrDefault(emptyList())
    }

    fun save(p: WatchProgress) {
        val rest = all().filter { !(it.anilistId == p.anilistId && it.episode == p.episode) }
        val out = listOf(p) + rest
        val ser = kotlinx.serialization.builtins.ListSerializer(WatchProgress.serializer())
        DataStore.writeTextSync(FILE, DataStore.json.encodeToString(ser, out.take(200)))
    }

    fun forEpisode(anilistId: Int, episode: Int): WatchProgress? =
        all().firstOrNull { it.anilistId == anilistId && it.episode == episode }

    fun latestForSeries(anilistId: Int): WatchProgress? =
        all().filter { it.anilistId == anilistId }.maxByOrNull { it.updatedAt }

    fun latestOverall(): WatchProgress? = all().maxByOrNull { it.updatedAt }
}

/* ---------------- search history ---------------- */

object SearchHistory {
    private const val FILE = "arcane_searchhistory.json"

    fun all(): List<SearchHistoryEntry> {
        val el = DataStore.readJsonElement(FILE) ?: return emptyList()
        return runCatching {
            DataStore.json.decodeFromString(
                kotlinx.serialization.builtins.ListSerializer(SearchHistoryEntry.serializer()),
                el.toString(),
            )
        }.getOrDefault(emptyList())
    }

    fun add(q: String) {
        if (q.isBlank()) return
        val rest = all().filter { it.q != q }
        val out = listOf(SearchHistoryEntry(q, nowMs())) + rest
        val ser = kotlinx.serialization.builtins.ListSerializer(SearchHistoryEntry.serializer())
        DataStore.writeTextSync(FILE, DataStore.json.encodeToString(ser, out.take(30)))
    }

    fun clear() {
        DataStore.writeTextSync(FILE, "[]")
    }
}

/* ---------------- settings ---------------- */

@Serializable
data class AppSettings(
    // appearance — web: theme dark|light|system (+ native oled kept for compat)
    val themeMode: String = "dark",                 // dark|light|oled|system
    val dynamicColor: Boolean = false,
    val ambientMode: Boolean = false,               // web experimental: ambient glow
    val expVolumeBoost: Boolean = false,            // web experimental: volume boost
    val discordRpc: Boolean = false,                // web experimental
    val shareWatching: Boolean = false,             // web experimental
    // content — web /settings/content
    val hideSpoilers: Boolean = false,              // hide episode titles/thumbs until 80% watched
    val adultEcchi: Boolean = false,                // show ecchi content
    // playback — web /settings/player
    val playerEngine: String = "default",           // default|desuka
    val audioLang: String = "sub",                  // sub|hardsub|dub
    val defaultServer: String = "auto",
    val autoplayNext: Boolean = true,
    val autoSkipIntro: Boolean = false,
    val autoSkipOutro: Boolean = false,
    val pauseHistory: Boolean = false,              // web: Pause watch history
    val defaultSpeed: Float = 1f,
    val playerGestures: Boolean = true,
    val swipeBrightness: Boolean = true,
    val swipeVolume: Boolean = true,
    val doubleTapSeek: Boolean = true,
    val seekStepSec: Int = 10,
    val backgroundPlayback: Boolean = true,
    val pipEnabled: Boolean = true,
    val defaultQuality: String = "auto",
    val hlsMode: Boolean = true,
    val volumeBoost: Float = 1f,
    // web gesture controls (player settings page)
    val volBrightGestures: Boolean = true,
    val fullscreenSwipe: Boolean = true,
    val holdGesture: Boolean = true,
    val holdAction: String = "fast_forward",        // fast_forward|pause|seek
    val holdSpeedRate: Float = 2.0f,
    val holdSeekSeconds: Int = 10,
    val doubleTapSkip: Boolean = true,
    val doubleTapSeconds: Int = 10,
    val swipeSeek: Boolean = true,
    val seekRange: Int = 90,                        // 30|60|90|180|300|0=whole video
    val twoFingerTap: Boolean = true,
    val edgeZone: Int = 30,                         // percent 10..50
    val showSkipButton: Boolean = true,
    val autoPip: Boolean = true,
    // web: default subtitle language (player settings)
    val subLangDefault: String = "English",         // English|Japanese|None
    // Desuka MPV — web ds* fields
    val dsShaderMode: Int = 0,
    val dsDeband: Boolean = false,
    val dsThumbnail: Boolean = true,
    val dsWatchLater: Boolean = true,
    val dsCursorAutohide: Boolean = true,
    val dsToast: Boolean = true,
    val dsOsdDuration: Int = 1500,                  // 800|1500|2500|4000
    val dsVolumeBar: String = "Vertical",           // Vertical|Horizontal
    val dsUiLanguage: String = "English",           // English|Español
    val dsCompactMode: Boolean = false,
    val dsShowShaderButton: Boolean = false,
    val dsShowSubEditButton: Boolean = false,
    val dsShowInfoButton: Boolean = false,
    val dsShowScreenshotButton: Boolean = false,
    val dsVolumeInit: Int = 100,                    // 0|25|50|75|100
    val dsAudioDelay: String = "0.0",               // -0.5|-0.2|0.0|0.2|0.5
    val dsSubScale: Int = 100,                      // 50..200
    val dsSubPos: Int = 90,                         // 10..100
    // downloads — web /settings/downloads
    val downloadOverWifiOnly: Boolean = false,
    val downloadStorage: String = "internal",       // internal|sd
    val downloadQuality: String = "ask",            // ask|best|2160p|1440p|1080p|720p|480p|360p
    val downloadSubtitles: Boolean = true,
    val smartOffline: Boolean = false,
    val dlDefaultQuality: String = "1080p",         // web: 1080p|720p|480p
    val dlParallel: Int = 4,
    // notifications — web /settings/notifications
    val notifAnnouncements: Boolean = true,
    val notifNewEpisodes: Boolean = true,
    val notifAppUpdates: Boolean = true,
    // subtitles — web /settings/subtitles
    val subLanguage: String = "en",
    val subTranslate: Boolean = false,
    val subTranslateTo: String = "en",
    val subSize: Float = 1f,
    val subColor: String = "#FFFFFF",
    val subBg: Boolean = true,
    val subFontFamily: String = "Default",          // Default|Trebuchet|Inter|Open Sans|Verdana|Georgia|Courier New
    val subFontWeight: String = "normal",           // normal|bold
    val subFontSize: Int = 100,                     // 50..200 (%)
    val subVertical: Int = 90,                      // 0..100 (%)
    val subOutline: Int = 2,                        // 0..4 (dp)
    val subBgOpacity: Int = 25,                     // 0..100 (%)
    val subTextColor: String = "#ffffff",
    val subOutlineColor: String = "#000000",
    val subDelaySec: Float = 0f,                    // 0|+0.5|+1|+2|-0.5|-1|-2
    // network — web /settings/network
    val antiBlockDns: Boolean = false,
    // search
    val searchVisibility: Boolean = true,
    // manga — web /settings/manga + manga-reader
    val mangaPageTurn: String = "curl",             // curl|paged|scroll|webtoon
    val mangaReadingDirection: String = "rtl",      // rtl|ltr
    val mangaAutoTurnSec: Int = 0,                  // 0|3|5|8|12
    val mangaVolumeTurn: Boolean = true,
    val mangaTapZones: Boolean = true,
    val mangaEInk: Boolean = false,
    val mangaGap: Int = 8,
    val mangaCrop: Int = 0,                         // 0..30 (%)
    val mangaFit: String = "width",                 // width|screen|original
    val mangaDownloadParallel: Int = 3,             // 1|2|3|4|6
    val mangaDownloadQuality: String = "original",  // original|compressed
    val mangaIncognito: Boolean = false,
    val mangaLangFilter: String = "All languages",
    val mangaSourcesPinned: List<String> = emptyList(),
    val mangaSourcesDisabled: List<String> = emptyList(),
    val mangaSourcesInstalled: List<String> = emptyList(),
    val readerMode: String = "rtl",                 // legacy: rtl|ltr|vertical
    val readerFit: String = "fit",                  // legacy: fit|zoom|fill
    val readerPageAnim: String = "3d",              // legacy: 3d|slide|none
    val readerBrightness: Float = 1f,
    val readerUseVolumeKeys: Boolean = true,
    val readerSettingsInMenu: Boolean = true,
    // navigation — web /settings/navigation (ordered hrefs; empty = default)
    val navTabs: List<String> = emptyList(),
    // profile — web /profile
    val profileName: String = "Guest",
    val profileAvatar: String = "a01",
    // misc
    val haptics: Boolean = true,
    val incognito: Boolean = false,
    val language: String = "en",
    val voiceSearch: Boolean = true,
    // backup — web /settings/backup
    val backupFrequency: String = "Never",          // Never|Daily|Weekly|Monthly
    val backupIncludeList: Boolean = true,
    val lastBackupAt: Long = 0,
    // connections — web /settings/connections
    val anilistClientId: String = "",
    val malClientId: String = "",
    val googleClientId: String = "",
    val appleClientId: String = "",
    val facebookAppId: String = "",
    val anilistUserName: String = "",
    val malUserName: String = "",
    // providers
    val phoenixServers: String = "",
    // appearance (meetube accents + themes)
    val accentPalette: String = "ember",

    // ---------------- YTKACE-parity feature set (v3.41) ----------------
    // SponsorBlock — segment skipping for video content
    val sponsorBlock: Boolean = true,
    val sbCategories: List<String> =
        listOf("sponsor", "selfpromo", "interaction", "intro", "outro", "preview", "filler"),
    val sbAutoSkip: Boolean = true,                 // auto skip vs manual pill vs markers only
    val sbSkipNotice: Boolean = true,               // "Skipped sponsor" toast
    val sbSkipSound: Boolean = false,               // beep on skip
    val sbMarkers: Boolean = true,                  // category-colored progress markers
    // Return YouTube Dislike + DeArrow (active for YouTube-keyed content)
    val rydCounts: Boolean = true,                  // dislike counts on the watch page
    val rydVote: Boolean = false,                   // submit this device's vote to RYD
    val deArrow: Boolean = false,                   // DeArrow titles/thumbnails replacement
    // playback
    val sleepTimerMin: Int = 0,                     // last used sleep timer preset (0 = off)
    val sleepAtEpisodeEnd: Boolean = false,         // sleep at end of episode instead of minutes
    val autoFullscreen: Boolean = false,            // enter fullscreen when playback starts
    val keepControlsVisible: Boolean = false,       // never auto-hide player controls
    val removeDimming: Boolean = false,             // no scrim gradients over the video
    val hideUpNextPrompt: Boolean = false,          // hide the autoplay countdown card
    val stopAtSec: Double = -1.0,                   // playback end time (-1 = off)
    val keepPlayingMinimized: Boolean = true,       // Keep Playing — continue audio when minimized/PiP
    val lockScreenSkip: Boolean = true,             // lock-screen / media-notification skip controls
    val speedPill: Boolean = true,                  // player speed pill/row visible
    val qualityPill: Boolean = true,                // player quality pill/row visible
    val loopRow: Boolean = true,                    // loop row in player settings
    val pipRow: Boolean = true,                     // PiP row in player settings
    val sleepRow: Boolean = true,                   // sleep-timer row in player settings
    // captions
    val captionsDefaultOn: Boolean = false,         // captions on when a track exists
    val transcriptEnabled: Boolean = true,          // transcript row in the captions sheet
    // interface
    val enlargeAvatars: Boolean = false,            // larger avatars on the watch page
    val holdToCopy: Boolean = true,                 // hold-to-copy on description text
    // downloads
    val dlSortOrder: String = "recent",             // recent|title|size|progress
    val dlAudioOnlyDefault: Boolean = false,        // default downloads to audio-only
    val dlExportPref: String = "library",           // library|photos|share — export destination
    // player caption style + on-the-go (ytplayer spec prefs)
    val captionSize: String = "normal",             // small|normal|large
    val captionOpacity: Int = 75,                   // 25|50|75|100 (%) — caption backdrop
    val otgAuto: Boolean = true,                    // on-the-go after 60s of motion
    // first launch
    val quickSetupDone: Boolean = false,            // Quick Setup shown once
)

/** Generic key-value store — comments, likes, notification seen-state, misc. */
object Kv {
    private const val FILE = "arcane_kv.json"
    private var cached: MutableMap<String, String>? = null

    private fun map(): MutableMap<String, String> {
        val c = cached
        if (c != null) return c
        val el = DataStore.readJsonElement(FILE)
        val m = el?.let {
            runCatching {
                DataStore.json.decodeFromString<Map<String, String>>(
                    KV_SER,
                    it.toString(),
                )
            }.getOrNull()
        }?.toMutableMap() ?: mutableMapOf()
        cached = m
        return m
    }

    fun get(key: String): String? = map()[key]

    fun put(key: String, value: String) {
        val m = map()
        m[key] = value
        DataStore.writeTextSync(FILE, DataStore.json.encodeToString(KV_SER, m.toMap()))
    }

    fun remove(key: String) {
        val m = map()
        m.remove(key)
        DataStore.writeTextSync(FILE, DataStore.json.encodeToString(KV_SER, m.toMap()))
    }

    /** Clear every key whose name starts with one of the given prefixes (resetAll). */
    fun clearPrefixes(prefixes: List<String>) {
        val m = map()
        val keys = m.keys.filter { k -> prefixes.any { k.startsWith(it) } }
        keys.forEach { m.remove(it) }
        DataStore.writeTextSync(FILE, DataStore.json.encodeToString(KV_SER, m.toMap()))
    }
}

object Settings {
    private const val FILE = "arcane_settings.json"

    // BACKED BY COMPOSE SNAPSHOT STATE — this is what makes Appearance
    // (dark/light/system) switch the whole app LIVE. The old implementation
    // was a plain cached field: composables that read Settings.current never
    // re-subscribed, so a theme change only showed up after a full restart.
    // Every Settings.current read inside composition now observes this state;
    // Settings.update() publishes the new value and the UI re-themes at once.
    private val state = mutableStateOf<AppSettings?>(null)

    val current: AppSettings
        get() {
            state.value?.let { return it }
            val el = DataStore.readJsonElement(FILE)
            val s = el?.let {
                runCatching { DataStore.json.decodeFromString(AppSettings.serializer(), it.toString()) }.getOrNull()
            } ?: AppSettings()
            state.value = s
            return s
        }

    fun update(transform: (AppSettings) -> AppSettings) {
        val next = transform(current)
        state.value = next
        DataStore.writeTextSync(FILE, DataStore.json.encodeToString(AppSettings.serializer(), next))
    }
}

expect fun nowMs(): Long

/* ---------------- comic library (scancore Library design) ---------------- */

/**
 * One saved comic/manga/manhwa series — the row scancore's Library page
 * renders (src/app/Library.cpp kBriefSelect): identity, category list,
 * favourite flag, the "+N new chapters" badge and the reading progress bar.
 */
@Serializable
data class ComicLibraryEntry(
    val seriesId: String,                 // comick:<hid>
    val media: String,                    // comic | manga | manhwa (library media switcher)
    val type: String = "",                // Manga | Manhwa | Manhua | "" (display kind)
    val title: String,
    val altTitles: List<String> = emptyList(),
    val cover: String = "",
    val category: String = "reading",     // reading | planned | paused | completed | dropped
    val favourite: Boolean = false,
    val addedAt: Long = 0,
    val newUnits: Int = 0,                // unread chapters found at the last check
    val lastCheckedAt: Long = 0,
    val knownLatest: String = "",         // newest chapter number at the last check
    val unitKey: String = "",             // chapter hid of the last read
    val unitTitle: String = "",           // "Chapter 204" / chapter title
    val unitNumber: Float = -1f,          // -1 = not started
    val percent: Float = -1f,             // reader page progress
    val completedUnit: Boolean = false,
    val progressAt: Long = 0,
)

/** scancore's built-in category list (Router.libraryCategories) — media-aware labels. */
object ComicCategories {
    val KEYS = listOf("reading", "planned", "paused", "completed", "dropped")

    fun label(key: String, anime: Boolean = false): String = when (key) {
        "reading" -> if (anime) "Watching" else "Reading"
        "planned" -> if (anime) "Plan to watch" else "Plan to read"
        "paused" -> "On hold"
        "completed" -> "Completed"
        "dropped" -> "Dropped"
        else -> key
    }
}

object ComicLibrary {
    private const val FILE = "arcane_comiclibrary.json"

    fun all(): List<ComicLibraryEntry> {
        val el = DataStore.readJsonElement(FILE) ?: return emptyList()
        return runCatching {
            DataStore.json.decodeFromString(
                kotlinx.serialization.builtins.ListSerializer(ComicLibraryEntry.serializer()),
                el.toString(),
            )
        }.getOrDefault(emptyList())
    }

    private fun persist(list: List<ComicLibraryEntry>) {
        val ser = kotlinx.serialization.builtins.ListSerializer(ComicLibraryEntry.serializer())
        DataStore.writeTextSync(FILE, DataStore.json.encodeToString(ser, list))
    }

    fun get(seriesId: String): ComicLibraryEntry? = all().firstOrNull { it.seriesId == seriesId }

    fun inLibrary(seriesId: String): Boolean = get(seriesId) != null

    /** scancore default sort: new chapters first, then latest progress / added. */
    fun entries(media: String? = null): List<ComicLibraryEntry> =
        all()
            .filter { media == null || it.media == media }
            .sortedWith(
                compareByDescending<ComicLibraryEntry> { it.newUnits > 0 }
                    .thenByDescending { maxOf(it.progressAt, it.addedAt) },
            )

    fun upsert(entry: ComicLibraryEntry) {
        val rest = all().filter { it.seriesId != entry.seriesId }
        persist(listOf(entry) + rest)
    }

    fun remove(seriesId: String) {
        persist(all().filter { it.seriesId != seriesId })
    }

    fun setCategory(seriesId: String, category: String) {
        persist(all().map { if (it.seriesId == seriesId) it.copy(category = category) else it })
    }

    fun toggleFavourite(seriesId: String): Boolean {
        var now = false
        persist(all().map {
            if (it.seriesId == seriesId) {
                now = !it.favourite
                it.copy(favourite = now)
            } else it
        })
        return now
    }

    /** Reader hook: remember the furthest chapter + page percent. */
    fun saveProgress(
        seriesId: String,
        unitKey: String,
        unitTitle: String,
        unitNumber: Float,
        percent: Float,
        completed: Boolean,
        media: String = "comic",
        title: String = "",
        cover: String = "",
        type: String = "",
    ) {
        val cur = get(seriesId)
        val better = cur == null || unitNumber >= (cur.unitNumber.takeIf { it >= 0 } ?: Float.MIN_VALUE)
        val next = (cur ?: ComicLibraryEntry(
            seriesId = seriesId, media = media, title = title, cover = cover, type = type,
            addedAt = nowMs(),
        )).copy(
            unitKey = if (better) unitKey else cur!!.unitKey,
            unitTitle = if (better) unitTitle else cur!!.unitTitle,
            unitNumber = if (better) unitNumber else cur!!.unitNumber,
            percent = percent,
            completedUnit = completed,
            progressAt = nowMs(),
            media = media.ifBlank { cur?.media ?: media },
            title = title.ifBlank { cur?.title ?: "" },
            cover = cover.ifBlank { cur?.cover ?: "" },
        )
        upsert(next)
    }

    /** "Check for updates" result: N chapters newer than the last read one. */
    fun applyUpdateCheck(seriesId: String, newCount: Int, latestChapter: String) {
        persist(all().map {
            if (it.seriesId == seriesId) {
                it.copy(newUnits = newCount, knownLatest = latestChapter, lastCheckedAt = nowMs())
            } else it
        })
    }

    /** Reader opened a chapter from this series — its badge goes away. */
    fun markRead(seriesId: String) {
        persist(all().map {
            if (it.seriesId == seriesId) it.copy(newUnits = 0) else it
        })
    }
}
