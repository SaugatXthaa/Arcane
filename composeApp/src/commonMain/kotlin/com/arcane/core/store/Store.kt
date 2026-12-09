package com.arcane.core.store

import okio.Path.Companion.toPath
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonElement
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

private val JSON = Json { ignoreUnknownKeys = true; isLenient = true; encodeDefaults = true; prettyPrint = false }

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
    val status: String,                      // watching|planning|completed|paused|dropped|rewatching
    val progress: Int = 0,
    val updatedAt: Long = 0,
    val title: String = "",
    val cover: String = "",
    val type: String = "ANIME",
)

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
    // appearance (ytkace theme family)
    val themeMode: String = "dark",                 // dark|light|oled|system
    val dynamicColor: Boolean = false,
    // playback
    val audioLang: String = "sub",                  // sub|hardsub|dub
    val defaultServer: String = "auto",
    val autoplayNext: Boolean = true,
    val autoSkipIntro: Boolean = false,
    val autoSkipOutro: Boolean = false,
    val defaultSpeed: Float = 1f,
    val playerGestures: Boolean = true,
    val swipeBrightness: Boolean = true,
    val swipeVolume: Boolean = true,
    val doubleTapSeek: Boolean = true,
    val seekStepSec: Int = 10,
    val backgroundPlayback: Boolean = true,
    val pipEnabled: Boolean = true,
    val defaultQuality: String = "auto",
    val hlsMode: Boolean = true,                    // ytkace HLS playback mode
    val volumeBoost: Float = 1f,
    // downloads (meeteube DownloadOptions)
    val downloadOverWifiOnly: Boolean = false,
    val downloadStorage: String = "internal",       // internal|sd
    val downloadQuality: String = "ask",            // ask|best|2160p|1440p|1080p|720p|480p|360p
    val downloadSubtitles: Boolean = true,
    val smartOffline: Boolean = false,               // meetube Smart Offline
    // subtitles
    val subLanguage: String = "en",
    val subTranslate: Boolean = false,
    val subTranslateTo: String = "en",
    val subSize: Float = 1f,
    val subColor: String = "#FFFFFF",
    val subBg: Boolean = true,
    // network
    val antiBlockDns: Boolean = false,
    // search
    val searchVisibility: Boolean = true,
    // appearance (meetube accents + themes)
    val accentPalette: String = "ember",           // ember|sakura|sunset|honey|jade|ocean|amethyst|pearl
    // manga reader
    val readerMode: String = "rtl",                 // rtl|ltr|vertical
    val readerFit: String = "fit",                  // fit|zoom|fill
    val readerPageAnim: String = "3d",              // 3d|slide|none
    val readerBrightness: Float = 1f,
    val readerUseVolumeKeys: Boolean = true,
    val readerSettingsInMenu: Boolean = true,
    // misc
    val incognito: Boolean = false,
    val language: String = "en",
    val voiceSearch: Boolean = true,
)

object Settings {
    private const val FILE = "arcane_settings.json"
    private var cached: AppSettings? = null

    val current: AppSettings
        get() {
            val c = cached
            if (c != null) return c
            val el = DataStore.readJsonElement(FILE)
            val s = el?.let {
                runCatching { DataStore.json.decodeFromString(AppSettings.serializer(), it.toString()) }.getOrNull()
            } ?: AppSettings()
            cached = s
            return s
        }

    fun update(transform: (AppSettings) -> AppSettings) {
        val next = transform(current)
        cached = next
        DataStore.writeTextSync(FILE, DataStore.json.encodeToString(AppSettings.serializer(), next))
    }
}

expect fun nowMs(): Long
