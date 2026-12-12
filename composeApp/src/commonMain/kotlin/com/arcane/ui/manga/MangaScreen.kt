package com.arcane.ui.manga

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material3.Text
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import com.arcane.core.i18n.I18n
import com.arcane.core.net.Http
import com.arcane.core.store.AppSettings
import com.arcane.core.store.DataStore
import com.arcane.core.store.Settings
import com.arcane.core.store.nowMs
import com.arcane.core.theme.LocalArcaneColors
import com.arcane.data.mangadex.MANGADEX_UA
import com.arcane.data.mangadex.MdChapter
import com.arcane.data.mangadex.MdManga
import com.arcane.data.mangadex.chapterPages
import com.arcane.data.mangadex.chapters as mdChapters
import com.arcane.data.mangadex.coverRelayUrl
import com.arcane.data.mangadex.latestUpdatesOrNull
import com.arcane.data.mangadex.manga as mdManga
import com.arcane.data.mangadex.popularMangaOrNull
import com.arcane.data.mangadex.search as mdSearch
import com.arcane.data.mangadex.searchOrNull
import com.arcane.data.mangadex.topRatedMangaOrNull
import com.arcane.ui.components.LocalToast
import com.arcane.ui.components.WebIcon
import com.arcane.ui.components.rememberScrollHide
import com.arcane.ui.components.statusTitleTop
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Manga hub — 1:1 port of the web MANGA system (app/manga/page.tsx).
 *
 * Five tabs (Explore / History / Favorites / Suggestions / Updates), the
 * Explore search form ("Search every source at once"), the source switcher
 * with the full picker panel, order chips driving MangaDex
 * followedCount|latestUploadedChapter|rating, the browse grid with rating
 * badges and Load more, the honest "has nothing to show" empty source state,
 * and the manga detail as a local sub-state (library heart, multi-select
 * download panel, live downloading panel, chapter list with offline badges).
 *
 * MangaDex (com.arcane.data.mangadex) is the only source that actually
 * resolves chapters/browsing — every other catalog row surfaces the web's
 * empty-source copy with a "Back to MangaDex" escape hatch.
 */

/* ==================== persistence models ==================== */

const val MANGA_DEFAULT_SOURCE = "mangadex:all"

/** arcane_mangalib.json — the manga library (web mangaLib store). */
@Serializable
data class MangaLibEntry(
    val id: String,
    val title: String,
    val cover: String = "",
    val addedAt: Long = 0,
    val sourceId: String = MANGA_DEFAULT_SOURCE,
)

/** arcane_mangahistory.json — resume points per manga (web mangaHistory store). */
@Serializable
data class MangaHistoryEntry(
    val id: String,
    val title: String = "",
    val cover: String = "",
    val chapterId: String = "",
    val chapterNumber: String = "",
    val page: Int = 0,
    val total: Int = 0,
    val updatedAt: Long = 0,
    val sourceId: String = MANGA_DEFAULT_SOURCE,
)

/** arcane_mangadl.json — offline download tasks (web mangaDownloadedChapters). */
@Serializable
data class MangaDlEntry(
    val key: String,
    val sourceId: String = MANGA_DEFAULT_SOURCE,
    val mangaId: String,
    val mangaTitle: String = "",
    val cover: String = "",
    val chapterId: String,
    val chapter: String = "",
    val progress: Int = 0,
    val pagesDone: Int = 0,
    val pagesTotal: Int = 0,
    val status: String = "queued", // queued|downloading|done|failed
    val sizeBytes: Long = 0,
)

/* ==================== stores ==================== */

/** Resume/progress store — name kept for MyListScreen compat. */
object MangaReaderStore {
    private const val FILE = "arcane_mangahistory.json"

    fun all(): List<MangaHistoryEntry> {
        val el = DataStore.readJsonElement(FILE) ?: return emptyList()
        return runCatching {
            DataStore.json.decodeFromString(ListSerializer(MangaHistoryEntry.serializer()), el.toString())
        }.getOrDefault(emptyList()).sortedByDescending { it.updatedAt }
    }

    /** Wipes manga/manhwa reading history (Settings → Clear data). */
    fun clear() {
        DataStore.writeTextSync(FILE, "[]")
    }

    fun save(entry: MangaHistoryEntry) {
        val rest = all().filter { it.id != entry.id }
        val ser = ListSerializer(MangaHistoryEntry.serializer())
        DataStore.writeTextSync(FILE, DataStore.json.encodeToString(ser, listOf(entry) + rest))
    }

    fun progressFor(mangaId: String): MangaHistoryEntry? = all().firstOrNull { it.id == mangaId }
}

/** Manga library store — "arcane_mangalib.json". */
object MangaLib {
    private const val FILE = "arcane_mangalib.json"

    fun all(): List<MangaLibEntry> {
        val el = DataStore.readJsonElement(FILE) ?: return emptyList()
        return runCatching {
            DataStore.json.decodeFromString(ListSerializer(MangaLibEntry.serializer()), el.toString())
        }.getOrDefault(emptyList())
    }

    /** Wipes the manga library/favorites (Settings → Clear data). */
    fun clear() {
        DataStore.writeTextSync(FILE, "[]")
    }

    fun has(id: String): Boolean = all().any { it.id == id }

    fun add(entry: MangaLibEntry) {
        val rest = all().filter { it.id != entry.id }
        write(listOf(entry) + rest)
    }

    fun remove(id: String) {
        write(all().filter { it.id != id })
    }

    private fun write(list: List<MangaLibEntry>) {
        DataStore.writeTextSync(FILE, DataStore.json.encodeToString(ListSerializer(MangaLibEntry.serializer()), list))
    }
}

/** Download task store — observable list persisted into "arcane_mangadl.json". */
object MangaDl {
    private const val FILE = "arcane_mangadl.json"
    private var hydrated = false

    val tasks = mutableStateListOf<MangaDlEntry>()

    /** Load persisted tasks and re-queue whatever was in flight (hydrateMangaQueue). */
    fun hydrate() {
        if (hydrated) return
        hydrated = true
        val saved = runCatching {
            val el = DataStore.readJsonElement(FILE) ?: return
            DataStore.json.decodeFromString(ListSerializer(MangaDlEntry.serializer()), el.toString())
        }.getOrDefault(emptyList())
        tasks.clear()
        tasks.addAll(saved)
        saved.filter { it.status == "queued" || it.status == "downloading" }.forEach {
            MangaDlEngine.start(it.copy(status = "queued", progress = 0, pagesDone = 0))
        }
    }

    fun persist() {
        runCatching {
            DataStore.writeTextSync(FILE, DataStore.json.encodeToString(ListSerializer(MangaDlEntry.serializer()), tasks.toList()))
        }
    }

    fun upsert(entry: MangaDlEntry) {
        val i = tasks.indexOfFirst { it.key == entry.key }
        if (i >= 0) tasks[i] = entry else tasks.add(0, entry)
        persist()
    }

    fun update(key: String, transform: (MangaDlEntry) -> MangaDlEntry) {
        val i = tasks.indexOfFirst { it.key == key }
        if (i >= 0) {
            tasks[i] = transform(tasks[i])
            persist()
        }
    }

    fun enqueueAll(entries: List<MangaDlEntry>) {
        entries.forEach { e ->
            val busy = tasks.any { it.key == e.key && (it.status == "done" || it.status == "queued" || it.status == "downloading") }
            if (!busy) {
                upsert(e)
                MangaDlEngine.start(e)
            }
        }
    }

    fun allDone(): List<MangaDlEntry> = tasks.filter { it.status == "done" }

    fun downloadedFor(mangaId: String): Set<String> =
        tasks.filter { it.mangaId == mangaId && it.status == "done" }.map { it.chapterId }.toSet()

    fun queuedFor(mangaId: String): Set<String> =
        tasks.filter { it.mangaId == mangaId && (it.status == "queued" || it.status == "downloading") }.map { it.chapterId }.toSet()

    fun activeFor(mangaId: String): List<MangaDlEntry> =
        tasks.filter { it.mangaId == mangaId && (it.status == "queued" || it.status == "downloading") }

    /** Offline badge logic keys off the dl store (web getMangaDownloadedChapter). */
    fun isOffline(mangaId: String, chapterId: String): Boolean =
        tasks.any { it.mangaId == mangaId && it.chapterId == chapterId && it.status == "done" }
}

/**
 * Download execution: chapter pages are fetched and STORED to the app's
 * downloads dir — v3.33 measured the byte size but discarded the bytes, so
 * "downloaded" chapters still needed the network. Now a downloaded chapter
 * is truly offline: the reader loads the stored images from disk.
 * Sources: MangaDex chapters (chapterId = MangaDex UUID) and Comick chapters
 * (mangaId starts with "comick:" — chapterId is the Comick hid; pages resolve
 * through Comick's md_images / MangaDex mirror). Concurrency follows
 * settings.mangaDownloadParallel.
 */
internal object MangaDlEngine {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val gate = Mutex()
    private var activeCount = 0

    private fun safe(s: String): String = s.replace(Regex("[^a-zA-Z0-9_-]"), "_")

    fun chapterDir(mangaId: String, chapterId: String): okio.Path =
        (com.arcane.core.store.dataDirPath() + "/downloads/manga/" + safe(mangaId) + "/" + safe(chapterId))
            .let { okio.Path.Companion.run { it.toPath() } }

    /** "file://" URLs for a stored chapter, in page order (reader offline path). */
    fun localPagePaths(mangaId: String, chapterId: String): List<String> {
        val dir = chapterDir(mangaId, chapterId)
        val fs = okio.FileSystem.SYSTEM
        return runCatching {
            fs.list(dir)
                .filter { it.name.endsWith(".jpg") }
                .sortedBy { it.name }
                .map { "file://$it" }
        }.getOrDefault(emptyList())
    }

    fun start(entry: MangaDlEntry) {
        scope.launch {
            val parallel = Settings.current.mangaDownloadParallel.coerceAtLeast(1)
            while (true) {
                var got = false
                gate.withLock {
                    if (activeCount < parallel) {
                        activeCount++
                        got = true
                    }
                }
                if (got) break
                delay(150)
            }
            try {
                runTask(entry)
            } catch (_: Exception) {
                runCatching { MangaDl.update(entry.key) { it.copy(status = "failed") } }
            } finally {
                gate.withLock { activeCount-- }
            }
        }
    }

    private suspend fun runTask(entry: MangaDlEntry) {
        MangaDl.update(entry.key) { it.copy(status = "downloading") }
        val list: List<String> = if (entry.mangaId.startsWith("comick:")) {
            runCatching {
                com.arcane.data.comick.chapterPages(
                    com.arcane.data.comick.ComickChapter(
                        hid = entry.chapterId,
                        chapter = entry.chapter.takeIf { it.isNotBlank() },
                    ),
                    fallbackTitle = entry.mangaTitle,
                    fallbackLang = "en",
                )
            }.getOrNull()?.map { it.url } ?: emptyList()
        } else {
            runCatching { chapterPages(entry.chapterId) }.getOrNull()?.second?.map { it.url } ?: emptyList()
        }
        if (list.isEmpty()) {
            MangaDl.update(entry.key) { it.copy(status = "failed") }
            return
        }
        val total = list.size
        MangaDl.update(entry.key) { it.copy(pagesTotal = total) }

        // store every page image on disk (REAL offline)
        val dir = chapterDir(entry.mangaId, entry.chapterId)
        val fs = okio.FileSystem.SYSTEM
        runCatching { fs.createDirectories(dir) }
        var done = 0
        var size = 0L
        for ((idx, pageUrl) in list.withIndex()) {
            val bytes = runCatching {
                Http.bytes(pageUrl, mapOf("User-Agent" to MANGADEX_UA), timeoutMs = 30_000)
            }.getOrDefault(ByteArray(0))
            if (bytes.isNotEmpty()) {
                runCatching {
                    fs.write(dir / (idx.toString().padStart(4, '0') + ".jpg")) { write(bytes) }
                    size += bytes.size
                }
            }
            done++
            val d = done
            val s = size
            MangaDl.update(entry.key) { it.copy(pagesDone = d, progress = d * 100 / total, sizeBytes = s) }
        }
        MangaDl.update(entry.key) { it.copy(status = "done", progress = 100, pagesDone = total) }
    }
}

/* ==================== source catalog ==================== */

private data class MangaSourceRow(val id: String, val name: String, val lang: String)

/** Small built-in list of popular source names (only MangaDex resolves). */
private val POPULAR_SOURCE_NAMES = listOf(
    "MangaFire", "WeebCentral", "Manganato", "MangaKatana", "MangaPill",
    "Mangakakalot", "MangaTown", "MangaHub", "Bato",
)

/** MangaDex + installed/pinned sources from settings + the built-in popular list. */
private fun sourceCatalog(settings: AppSettings): List<MangaSourceRow> {
    val out = mutableListOf(MangaSourceRow(MANGA_DEFAULT_SOURCE, "MangaDex", "all"))
    POPULAR_SOURCE_NAMES.forEach { name ->
        out.add(MangaSourceRow("${name.lowercase()}:en", name, "en"))
    }
    val extra = (settings.mangaSourcesInstalled + settings.mangaSourcesPinned)
        .distinct()
        .filter { it !in settings.mangaSourcesDisabled }
    extra.forEach { id ->
        if (out.none { it.id == id }) {
            val parts = id.split(":")
            val name = if (parts.size >= 3) parts.drop(1).dropLast(1).joinToString(":") else parts.first()
            out.add(MangaSourceRow(id, name.replaceFirstChar { it.uppercase() }, parts.last()))
        }
    }
    return out
}

/* ==================== browse cards ==================== */

internal data class MangaCard(
    val id: String,
    val title: String,
    val cover: String,
    val rating: Double? = null,
    val year: Int? = null,
    val latestChapter: String? = null,
)

private fun MdManga.toCard(): MangaCard = MangaCard(
    id = id,
    title = title,
    cover = coverUrl,
    rating = rating,
    year = year,
    latestChapter = lastChapter,
)

/** MangaDex browse — Popular / Latest updates / Top rated (order chips).
 *  NULL = network failure (both direct and relay) — the UI shows retry. */
private suspend fun browseMangaDex(order: String): List<MangaCard>? = withContext(Dispatchers.Default) {
    val list = when (order) {
        "latest" -> latestUpdatesOrNull(60)
        "rating" -> topRatedMangaOrNull(60)
        else -> popularMangaOrNull(60)
    }
    list?.map { it.toCard() }
}

private fun ratingLabel(rating: Double?): String? {
    if (rating == null || rating <= 0.0) return null
    val v = (rating * 10).roundToInt() / 10.0
    return "★ $v"
}

private fun progressFraction(page: Int, total: Int): Float =
    (page.toFloat() / maxOf(1, total)).coerceIn(0f, 1f)

private fun sizeMbLabel(sizeBytes: Long): String {
    val mb = (sizeBytes / 1048576.0 * 10).roundToInt() / 10.0
    return "$mb MB"
}

/* ==================== tab defs ==================== */

private data class MangaTabDef(val id: String, val label: String, val icon: String)

private val MANGA_TABS = listOf(
    MangaTabDef("explore", "Explore", "book-open"),
    MangaTabDef("history", "History", "history"),
    MangaTabDef("library", "Favorites", "library"),
    MangaTabDef("suggestions", "Suggestions", "sparkles"),
    MangaTabDef("updates", "Updates", "bell"),
)

/* ==================== screen ==================== */

@Composable
fun MangaScreen(
    onOpenSearch: () -> Unit,
    onOpenReader: (String, String) -> Unit,
    onOpenManga: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onScrollHide: (Boolean) -> Unit,
    onOpenComic: (String) -> Unit = {},
) {
    val arcane = LocalArcaneColors.current
    val settings = Settings.current
    val lang = settings.language
    val toast = LocalToast.current

    var tab by remember { mutableStateOf("explore") }
    var detailId by remember { mutableStateOf<String?>(null) }
    var shelfTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) { MangaDl.hydrate() }

    // Manga detail lives INSIDE MangaScreen as a local sub-state (web /manga?id=…).
    if (detailId != null) {
        MangaDetail(
            mangaId = detailId!!,
            onBack = {
                detailId = null
                shelfTick++
            },
            onOpenReader = onOpenReader,
        )
        return
    }

    // ---- explore state ----
    var sourceId by remember { mutableStateOf(MANGA_DEFAULT_SOURCE) }
    var order by remember { mutableStateOf("popular") }
    var pickerOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<MangaCard>?>(null) }
    var searching by remember { mutableStateOf(false) }
    var browse by remember { mutableStateOf<List<MangaCard>>(emptyList()) }
    var browseLoading by remember { mutableStateOf(true) }
    var browseError by remember { mutableStateOf(false) }
    var browseTick by remember { mutableIntStateOf(0) }
    var shown by remember { mutableIntStateOf(24) }
    var loadingMore by remember { mutableStateOf(false) }

    // ---- local shelves ----
    var lib by remember { mutableStateOf(MangaLib.all()) }
    var history by remember { mutableStateOf(MangaReaderStore.all()) }

    val scope = rememberCoroutineScope()
    val catalog = remember { sourceCatalog(settings) }
    val activeSourceName = catalog.firstOrNull { it.id == sourceId }?.name ?: "MangaDex"

    // ---- Comick catalogue shelves (scancore's Comics page rails) ----
    var comickShelves by remember { mutableStateOf<List<Pair<String, List<MangaCard>>>?>(null) }
    LaunchedEffect(browseTick) {
        comickShelves = null
        val defs = listOf(
            "trending" to "Trending this week",
            "ongoing" to "Popular ongoing",
            "manhwa" to "Top manhwa",
            "manga" to "Top manga",
            "manhua" to "Top manhua",
            "newest" to "Recently added",
            "finished" to "Completed series",
        )
        val results = defs.map { (key, title) ->
            async(Dispatchers.Default) {
                val entries = runCatching { com.arcane.data.comick.shelfPage(key, 1, 16) }.getOrNull().orEmpty()
                title to entries.map {
                    MangaCard(
                        id = "comick:${it.hid}",
                        title = it.title,
                        cover = it.cover,
                        year = it.year.takeIf { y -> y > 0 },
                        latestChapter = it.lastChapter.ifBlank { null },
                    )
                }
            }
        }.awaitAll().filter { it.second.isNotEmpty() }
        comickShelves = results
    }

    LaunchedEffect(sourceId, order, browseTick) {
        searchResults = null
        shown = 24
        browseLoading = true
        browseError = false
        // Only MangaDex resolves natively — every other source falls back to
        // MangaDex with the web's toast ("{source} unavailable — showing MangaDex").
        val effectiveSource = if (sourceId == MANGA_DEFAULT_SOURCE) null else sourceId
        if (effectiveSource != null) {
            val name = catalog.firstOrNull { it.id == effectiveSource }?.name ?: effectiveSource
            toast.show("$name unavailable — showing MangaDex")
            sourceId = MANGA_DEFAULT_SOURCE
        }
        val rows = runCatching { browseMangaDex(order) }.getOrNull()
        if (rows == null) {
            browse = emptyList()
            browseError = true
        } else {
            browse = rows
        }
        browseLoading = false
    }

    LaunchedEffect(tab, shelfTick) {
        lib = MangaLib.all()
        history = MangaReaderStore.all()
    }

    fun doSearch() {
        val q = query.trim()
        if (q.isEmpty()) return
        scope.launch {
            searching = true
            // Comick first (the scancore catalogue), MangaDex second — merged
            val res = runCatching {
                coroutineScope {
                    val comickRes = async(Dispatchers.Default) {
                        runCatching { com.arcane.data.comick.search(q, 1, 30) }.getOrNull()
                    }
                    val dexRes = async(Dispatchers.Default) { searchOrNull(q, 40) }
                    comickRes.await() to dexRes.await()
                }
            }.getOrNull()
            val comickCards = res?.first?.map {
                MangaCard(
                    id = "comick:${it.hid}",
                    title = it.title,
                    cover = it.cover,
                    year = it.year.takeIf { y -> y > 0 },
                    latestChapter = it.lastChapter.ifBlank { null },
                )
            }
            val dexCards = res?.second?.map { it.toCard() }
            if (res == null || (res.first == null && res.second == null)) {
                searchResults = emptyList()
                toast.show("Search failed — check your connection")
            } else {
                searchResults = comickCards.orEmpty() + dexCards.orEmpty()
            }
            searching = false
        }
    }

    fun loadMore() {
        if (loadingMore || searchResults != null) return
        scope.launch {
            loadingMore = true
            delay(350)
            shown = (shown + 24).coerceAtMost(browse.size)
            loadingMore = false
        }
    }

    fun openDetail(id: String) {
        // Comick catalogue series open the scancore-style detail (comic/manga/manhwa)
        if (id.startsWith("comick:")) {
            onOpenComic(id.removePrefix("comick:"))
        } else {
            detailId = id
        }
    }

    Box(Modifier.fillMaxSize().background(arcane.bg)) {
        val listState = rememberLazyListState()
        val scrollHide = rememberScrollHide(listState)
        LaunchedEffect(scrollHide.hidden) { onScrollHide(scrollHide.hidden) }

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            // title level = status + 14dp (MangaHeader's own vertical padding puts
            // the 30sp title on the SAME line as Library/Home) — the user asked
            // for every tab to open its content at the same top level
            contentPadding = PaddingValues(top = statusTitleTop(), bottom = 96.dp),
        ) {
            item(key = "header") {
                MangaHeader(incognito = settings.mangaIncognito, lang = lang, onOpenSettings = onOpenSettings)
            }
            item(key = "tabs") {
                MangaTabs(tab = tab, onPick = { tab = it })
            }

            /* ------------------------------ EXPLORE ------------------------------ */
            if (tab == "explore") {
                item(key = "search") {
                    SearchField(
                        query = query,
                        onQuery = { query = it },
                        onClear = {
                            query = ""
                            searchResults = null
                        },
                        onSubmit = { doSearch() },
                    )
                }
                item(key = "switcher") {
                    Column {
                        SourceSwitcherRow(
                            activeName = activeSourceName,
                            pickerOpen = pickerOpen,
                            order = order,
                            onTogglePicker = { pickerOpen = !pickerOpen },
                            onOrder = { order = it },
                        )
                        if (pickerOpen) {
                            SourcePickerPanel(
                                catalog = catalog,
                                activeId = sourceId,
                                onPick = { id ->
                                    sourceId = id
                                    pickerOpen = false
                                },
                            )
                        }
                    }
                }
                if (searchResults != null || searching) {
                    item(key = "search-results") {
                        val results = searchResults
                        when {
                            searching -> LoadingGrid()
                            results == null || results.isEmpty() ->
                                EmptyNote(I18n.t(lang, "manga_no_results"))
                            else -> CoverGrid(results) { openDetail(it.id) }
                        }
                    }
                } else if (browseLoading) {
                    item(key = "browse-loading") { LoadingGrid() }
                } else if (browseError) {
                    item(key = "browse-error") {
                        ErrorRetryState(
                            title = "Couldn't load MangaDex",
                            hint = "Check your connection and try again.",
                            onRetry = { browseTick++ },
                        )
                    }
                } else if (browse.isEmpty()) {
                    item(key = "browse-empty") {
                        EmptySourceState(
                            name = activeSourceName,
                            showBack = sourceId != MANGA_DEFAULT_SOURCE,
                            onBack = { sourceId = MANGA_DEFAULT_SOURCE },
                        )
                    }
                } else {
                    // ---- Comick catalogue shelves (scancore Comics page) ----
                    val shelves = comickShelves
                    if (shelves == null) {
                        item(key = "comick-loading") { LoadingGrid() }
                    } else if (shelves.isEmpty()) {
                        item(key = "comick-error") {
                            ErrorRetryState(
                                title = "Couldn't load Comick",
                                hint = "The comics catalogue is unreachable right now.",
                                onRetry = { browseTick++ },
                            )
                        }
                    } else {
                        shelves.forEach { (title, cards) ->
                            item(key = "comick-$title") {
                                ShelfRail(title = title, cards = cards) { openDetail(it.id) }
                            }
                        }
                    }
                    // ---- MangaDex browse (kept as a second source below) ----
                    item(key = "dex-title") {
                        SectionTitle("More from MangaDex")
                    }
                    items(browse.take(shown).chunked(3)) { rowOf ->
                        GridRow(rowOf) { openDetail(it.id) }
                    }
                    if (shown < browse.size) {
                        item(key = "load-more") {
                            LoadMoreButton(loadingMore = loadingMore) { loadMore() }
                        }
                    }
                }
            }

            /* ------------------------------ HISTORY ------------------------------ */
            if (tab == "history") {
                item(key = "history-head") { SectionTitle("Continue Reading") }
                if (history.isEmpty()) {
                    item(key = "history-empty") {
                        EmptyNote("Nothing read yet — chapters you open appear here with the exact page you stopped on.")
                    }
                } else {
                    items(history) { h ->
                        HistoryRow(entry = h) { onOpenReader(h.id, h.chapterId) }
                    }
                }
            }

            /* ------------------------------ LIBRARY ------------------------------ */
            if (tab == "library") {
                item(key = "lib-favorites") {
                    Column {
                        SectionTitle("Favorites")
                        if (lib.isEmpty()) {
                            EmptyNote("Tap the heart on any manga to keep it here.")
                        } else {
                            CoverGrid(lib.map { MangaCard(it.id, it.title, it.cover) }) { openDetail(it.id) }
                        }
                    }
                }
                item(key = "lib-downloads") {
                    Column {
                        Row(
                            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            WebIcon("download", size = 18.dp, color = arcane.text)
                            Text(
                                "Downloaded chapters",
                                color = arcane.text,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        val done = MangaDl.allDone()
                        if (done.isEmpty()) {
                            EmptyNote("Downloaded chapters read offline — multi-select them on any manga page.")
                        } else {
                            Column(
                                Modifier.padding(horizontal = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                done.take(30).forEach { c ->
                                    DownloadedRow(entry = c) { onOpenReader(c.mangaId, c.chapterId) }
                                }
                            }
                        }
                    }
                }
            }

            /* ---------------------------- SUGGESTIONS ---------------------------- */
            if (tab == "suggestions") {
                item(key = "sugg-head") { SectionTitle("Because you read…") }
                item(key = "sugg-body") {
                    val seed = history.firstOrNull()?.title ?: lib.firstOrNull()?.title
                    if (seed.isNullOrEmpty()) {
                        EmptyNote("Read a few chapters and ARCANE will suggest more from your favorite sources.")
                    } else {
                        SuggestionsTab(seedTitle = seed) { openDetail(it.id) }
                    }
                }
            }

            /* ------------------------------ UPDATES ------------------------------ */
            if (tab == "updates") {
                item(key = "upd-head") { SectionTitle("New chapters") }
                item(key = "upd-body") {
                    if (lib.isEmpty()) {
                        EmptyNote("Favorites show their newest chapters here with unread badges.")
                    } else {
                        UpdatesTab(lib = lib) { openDetail(it.id) }
                    }
                }
            }
        }
    }
}

/* ==================== header + tabs ==================== */

@Composable
private fun MangaHeader(incognito: Boolean, lang: String, onOpenSettings: () -> Unit) {
    val arcane = LocalArcaneColors.current
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 0.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            I18n.t(lang, "manga_title"),
            color = arcane.text,
            fontSize = 30.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
        )
        if (incognito) {
            Text(
                "Incognito",
                color = arcane.text2,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(RoundedCornerShape(100.dp))
                    .background(arcane.surface)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
        // web manga header: Settings gear (20px, p-2.5) → manga settings page
        Box(
            Modifier.size(40.dp)
                .clip(CircleShape)
                .clickable(onClick = onOpenSettings),
            contentAlignment = Alignment.Center,
        ) {
            WebIcon("settings", size = 20.dp, color = arcane.text)
        }
    }
}

@Composable
private fun MangaTabs(tab: String, onPick: (String) -> Unit) {
    val arcane = LocalArcaneColors.current
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        MANGA_TABS.forEach { tb ->
            val active = tab == tb.id
            Row(
                Modifier
                    .clip(RoundedCornerShape(100.dp))
                    .background(if (active) arcane.text else arcane.surface)
                    .clickable { onPick(tb.id) }
                    .padding(horizontal = 18.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                WebIcon(tb.icon, size = 18.dp, color = if (active) arcane.bg else arcane.text)
                Text(
                    tb.label,
                    color = if (active) arcane.bg else arcane.text,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

/* ==================== explore widgets ==================== */

@Composable
private fun SearchField(
    query: String,
    onQuery: (String) -> Unit,
    onClear: () -> Unit,
    onSubmit: () -> Unit,
) {
    val arcane = LocalArcaneColors.current
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 8.dp)
            .height(40.dp)
            .clip(RoundedCornerShape(100.dp))
            .border(0.5.dp, arcane.line, RoundedCornerShape(100.dp))
            .background(arcane.surface),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.width(16.dp))
        WebIcon("search", size = 20.dp, color = arcane.text2)
        Spacer(Modifier.width(8.dp))
        BasicTextField(
            value = query,
            onValueChange = onQuery,
            singleLine = true,
            textStyle = TextStyle(color = arcane.text, fontSize = 14.sp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
            modifier = Modifier.weight(1f),
            decorationBox = { inner ->
                Box {
                    if (query.isEmpty()) {
                        Text(
                            "Search every source at once",
                            color = arcane.text2,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    inner()
                }
            },
        )
        if (query.isNotEmpty()) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(100.dp))
                    .clickable { onClear() }
                    .padding(6.dp),
            ) {
                WebIcon("x", size = 20.dp, color = arcane.text)
            }
            Spacer(Modifier.width(8.dp))
        }
        Box(Modifier.fillMaxHeight().width(0.5.dp).background(arcane.line))
        Text(
            "Search",
            color = arcane.text,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier
                .clickable { onSubmit() }
                .padding(horizontal = 20.dp, vertical = 10.dp),
        )
    }
}

@Composable
private fun SourceSwitcherRow(
    activeName: String,
    pickerOpen: Boolean,
    order: String,
    onTogglePicker: () -> Unit,
    onOrder: (String) -> Unit,
) {
    val arcane = LocalArcaneColors.current
    val lang = Settings.current.language
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier
                .clip(RoundedCornerShape(100.dp))
                .background(arcane.text)
                .clickable { onTogglePicker() }
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "$activeName ▾",
                color = arcane.bg,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        val chips = listOf(
            "popular" to I18n.t(lang, "manga_popular"),
            "latest" to I18n.t(lang, "manga_latest"),
            "rating" to I18n.t(lang, "manga_rating"),
        )
        chips.forEach { (id, label) ->
            val active = order == id
            Text(
                label,
                color = arcane.text,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(RoundedCornerShape(100.dp))
                    .background(if (active) arcane.surface2 else arcane.surface)
                    .clickable { onOrder(id) }
                    .padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun SourcePickerPanel(
    catalog: List<MangaSourceRow>,
    activeId: String,
    onPick: (String) -> Unit,
) {
    val arcane = LocalArcaneColors.current
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 8.dp)
            .heightIn(max = 320.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(arcane.surface)
            .padding(12.dp),
    ) {
        Text(
            "All sources (${catalog.size}) — manage in Manga settings",
            color = arcane.text2,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        Column(Modifier.verticalScroll(rememberScrollState())) {
            catalog.take(80).chunked(2).forEach { rowOf ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    rowOf.forEach { s ->
                        Row(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (s.id == activeId) arcane.surface2 else Color.Transparent)
                                .clickable { onPick(s.id) }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            WebIcon("book-open", size = 16.dp, color = arcane.text2)
                            Text(
                                s.name,
                                color = arcane.text,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(s.lang.uppercase(), color = arcane.text2, fontSize = 10.sp)
                        }
                    }
                    if (rowOf.size == 1) Spacer(Modifier.weight(1f))
                }
                Spacer(Modifier.height(6.dp))
            }
        }
        if (catalog.size > 80) {
            Text(
                "+ ${catalog.size - 80} more in Manga settings → Extensions",
                color = arcane.text2,
                fontSize = 11.sp,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

@Composable
/** Network-failure state with a retry button — never leave a dead skeleton. */
private fun ErrorRetryState(title: String, hint: String, onRetry: () -> Unit) {
    val arcane = LocalArcaneColors.current
    Column(
        Modifier.fillMaxWidth().padding(vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        WebIcon("wifi-off", size = 28.dp, color = arcane.text2)
        Text(
            title,
            color = arcane.text,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 10.dp, start = 24.dp, end = 24.dp),
        )
        Text(
            hint,
            color = arcane.text2,
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp, start = 24.dp, end = 24.dp),
        )
        Spacer(Modifier.height(14.dp))
        Text(
            "Retry",
            color = arcane.chipText,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier
                .clip(RoundedCornerShape(100.dp))
                .background(arcane.chipSelectedBg)
                .clickable { onRetry() }
                .padding(horizontal = 24.dp, vertical = 10.dp),
        )
    }
}

@Composable
private fun EmptySourceState(name: String, showBack: Boolean, onBack: () -> Unit) {
    val arcane = LocalArcaneColors.current
    Column(
        Modifier.fillMaxWidth().padding(vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "$name has nothing to show right now.",
            color = arcane.text2,
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 24.dp),
        )
        Text(
            "The source may be offline or blocked — MangaDex stays available.",
            color = arcane.text2,
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp, start = 24.dp, end = 24.dp),
        )
        if (showBack) {
            Spacer(Modifier.height(8.dp))
            Text(
                "Back to MangaDex",
                color = arcane.text,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(RoundedCornerShape(100.dp))
                    .background(arcane.surface)
                    .clickable { onBack() }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun LoadMoreButton(loadingMore: Boolean, onClick: () -> Unit) {
    val arcane = LocalArcaneColors.current
    Box(Modifier.fillMaxWidth().padding(top = 24.dp), contentAlignment = Alignment.Center) {
        Text(
            if (loadingMore) "Loading…" else "Load more",
            color = arcane.text,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier
                .clip(RoundedCornerShape(100.dp))
                .background(arcane.surface)
                .clickable(enabled = !loadingMore) { onClick() }
                .padding(horizontal = 24.dp, vertical = 10.dp),
        )
    }
}

@Composable
private fun LoadingGrid() {
    val arcane = LocalArcaneColors.current
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        repeat(6) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                repeat(3) {
                    Column(Modifier.weight(1f)) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .aspectRatio(2f / 3f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(arcane.surface2),
                        )
                        Box(
                            Modifier
                                .padding(top = 8.dp)
                                .fillMaxWidth(0.8f)
                                .height(14.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(arcane.surface2),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GridRow(rowOf: List<MangaCard>, onOpen: (MangaCard) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        rowOf.forEach { card ->
            MangaCoverCard(card, Modifier.weight(1f)) { onOpen(card) }
        }
        repeat(3 - rowOf.size) { Spacer(Modifier.weight(1f)) }
    }
}

@Composable
private fun CoverGrid(cards: List<MangaCard>, onOpen: (MangaCard) -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        cards.chunked(3).forEach { rowOf ->
            GridRow(rowOf, onOpen)
        }
    }
}

/** scancore Shelf.qml — titled horizontal rail of 2:3 cover cards. */
@Composable
private fun ShelfRail(title: String, cards: List<MangaCard>, onOpen: (MangaCard) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(
            title,
            color = LocalArcaneColors.current.text,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        )
        androidx.compose.foundation.lazy.LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(cards) { card ->
                Box(Modifier.width(112.dp)) {
                    MangaCoverCard(card, Modifier.fillMaxWidth()) { onOpen(card) }
                }
            }
        }
    }
}

/** Manga cover with the web's relay fallback when uploads.mangadex.org is blocked. */
@Composable
private fun MdCoverImage(url: String, contentDescription: String?, modifier: Modifier = Modifier) {
    var relay by remember(url) { mutableStateOf(false) }
    AsyncImage(
        model = if (relay) coverRelayUrl(url) else url,
        contentDescription = contentDescription,
        contentScale = ContentScale.Crop,
        modifier = modifier,
        onState = { state ->
            if (state is AsyncImagePainter.State.Error && !relay) relay = true
        },
    )
}

@Composable
private fun MangaCoverCard(card: MangaCard, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val arcane = LocalArcaneColors.current
    Column(modifier.clickable { onClick() }) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(12.dp))
                .background(arcane.surface2),
        ) {
            if (card.cover.isNotEmpty()) {
                MdCoverImage(
                    url = card.cover,
                    contentDescription = card.title,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    WebIcon("book-open", size = 22.dp, color = arcane.text2)
                }
            }
            val rating = ratingLabel(card.rating)
            if (rating != null) {
                Text(
                    rating,
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(0xB3000000))
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                )
            }
        }
        Text(
            card.title,
            color = arcane.text,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            lineHeight = 16.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp),
        )
        if (card.latestChapter != null) {
            Text(
                "Ch. ${card.latestChapter}",
                color = arcane.text2,
                fontSize = 11.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
        } else if (card.year != null) {
            Text(
                "${card.year}",
                color = arcane.text2,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    val arcane = LocalArcaneColors.current
    Text(
        text,
        color = arcane.text,
        fontSize = 15.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun EmptyNote(text: String) {
    val arcane = LocalArcaneColors.current
    Text(
        text,
        color = arcane.text2,
        fontSize = 13.sp,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 40.dp),
    )
}

/* ==================== history / library rows ==================== */

@Composable
private fun HistoryRow(entry: MangaHistoryEntry, onResume: () -> Unit) {
    val arcane = LocalArcaneColors.current
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(arcane.surface)
            .clickable { onResume() }
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier
                .width(48.dp)
                .height(64.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(arcane.surface2),
        ) {
            if (entry.cover.isNotEmpty()) {
                MdCoverImage(
                    url = entry.cover,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                entry.title,
                color = arcane.text,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "Chapter ${entry.chapterNumber} · page ${min(entry.page + 1, entry.total)}/${entry.total}",
                color = arcane.text2,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
            Spacer(Modifier.height(6.dp))
            Box(
                Modifier
                    .width(220.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(arcane.text.copy(alpha = 0.15f)),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(progressFraction(entry.page, entry.total))
                        .fillMaxHeight()
                        .background(arcane.brand),
                )
            }
        }
        Text(
            "Resume",
            color = arcane.text,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier
                .clip(RoundedCornerShape(100.dp))
                .background(arcane.surface2)
                .padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun DownloadedRow(entry: MangaDlEntry, onRead: () -> Unit) {
    val arcane = LocalArcaneColors.current
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(arcane.surface)
            .clickable { onRead() }
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier
                .width(40.dp)
                .height(56.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(arcane.surface2),
        ) {
            if (entry.cover.isNotEmpty()) {
                MdCoverImage(
                    url = entry.cover,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                entry.mangaTitle,
                color = arcane.text,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "Ch. ${entry.chapter} · ${sizeMbLabel(entry.sizeBytes)} · offline",
                color = arcane.text2,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Text(
            "Read",
            color = arcane.text,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier
                .clip(RoundedCornerShape(100.dp))
                .background(arcane.surface2)
                .padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

/* ==================== suggestions + updates panels ==================== */

@Composable
private fun SuggestionsTab(seedTitle: String, onOpen: (MangaCard) -> Unit) {
    var rows by remember(seedTitle) { mutableStateOf<List<MangaCard>?>(null) }
    LaunchedEffect(seedTitle) {
        val found = runCatching {
            mdSearch(seedTitle.substringBefore(":").take(30), 20)
        }.getOrDefault(emptyList())
        rows = found.drop(1).take(12).map { it.toCard() }
    }
    val list = rows
    when {
        list == null -> LoadingGrid()
        list.isEmpty() -> EmptyNote(I18n.t(Settings.current.language, "manga_no_results"))
        else -> CoverGrid(list, onOpen)
    }
}

@Composable
private fun UpdatesTab(lib: List<MangaLibEntry>, onOpen: (MangaCard) -> Unit) {
    var rows by remember(lib.size) { mutableStateOf<List<Pair<MangaLibEntry, String>>?>(null) }
    LaunchedEffect(lib.size, lib.firstOrNull()?.id) {
        val out = mutableListOf<Pair<MangaLibEntry, String>>()
        for (e in lib.take(12)) {
            val latest = runCatching { mdChapters(e.id).firstOrNull()?.chapter }.getOrNull()
            out.add(e to (latest ?: ""))
        }
        rows = out
    }
    val list = rows
    val arcane = LocalArcaneColors.current
    if (list == null) {
        LoadingGrid()
        return
    }
    Column(
        Modifier.padding(horizontal = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        list.forEach { (entry, latest) ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(arcane.surface)
                    .clickable { onOpen(MangaCard(entry.id, entry.title, entry.cover)) }
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    Modifier
                        .width(40.dp)
                        .height(56.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(arcane.surface2),
                ) {
                    if (entry.cover.isNotEmpty()) {
                        MdCoverImage(
                            url = entry.cover,
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        entry.title,
                        color = arcane.text,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "New chapter ${latest.ifEmpty { "?" }} available",
                        color = arcane.text2,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Box(
                    Modifier
                        .size(10.dp)
                        .clip(RoundedCornerShape(100.dp))
                        .background(arcane.brand),
                )
            }
        }
    }
}

/* ==================== detail ==================== */

@Composable
private fun MangaDetail(
    mangaId: String,
    onBack: () -> Unit,
    onOpenReader: (String, String) -> Unit,
) {
    val arcane = LocalArcaneColors.current
    val settings = Settings.current
    val lang = settings.language
    val toast = LocalToast.current

    var manga by remember(mangaId) { mutableStateOf<MdManga?>(null) }
    var chapters by remember(mangaId) { mutableStateOf<List<MdChapter>>(emptyList()) }
    var chaptersError by remember(mangaId) { mutableStateOf(false) }
    var loading by remember(mangaId) { mutableStateOf(true) }
    var detailTick by remember(mangaId) { mutableIntStateOf(0) }
    var inLib by remember(mangaId) { mutableStateOf(MangaLib.has(mangaId)) }
    var selOpen by remember(mangaId) { mutableStateOf(false) }
    var selected by remember(mangaId) { mutableStateOf(setOf<String>()) }

    LaunchedEffect(mangaId, detailTick) {
        loading = true
        val m = runCatching { mdManga(mangaId) }.getOrNull()
        manga = m
        if (m == null) {
            // Network failure — leave the skeleton, show the retry panel.
            loading = false
            return@LaunchedEffect
        }
        val ch = runCatching {
            com.arcane.data.mangadex.chaptersOrNull(mangaId, I18n.mangaLangsFor(settings.language).first())
        }.getOrNull()
        chapters = ch.orEmpty()
        chaptersError = ch == null
        loading = false
    }

    val doneIds = MangaDl.downloadedFor(mangaId)
    val queuedIds = MangaDl.queuedFor(mangaId)
    val activeTasks = MangaDl.activeFor(mangaId)

    Box(Modifier.fillMaxSize().background(arcane.bg)) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = statusTitleTop(), bottom = 96.dp),
        ) {
            item(key = "back") {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(100.dp))
                        .clickable { onBack() }
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("←", color = arcane.text, fontSize = 16.sp)
                    Text(I18n.t(lang, "manga_title"), color = arcane.text, fontSize = 13.sp)
                }
            }
            item(key = "head") {
                val m = manga
                if (loading) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Box(
                            Modifier
                                .width(144.dp)
                                .aspectRatio(2f / 3f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(arcane.surface2),
                        )
                        Column(Modifier.weight(1f).padding(top = 8.dp)) {
                            Box(
                                Modifier
                                    .fillMaxWidth(0.75f)
                                    .height(20.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(arcane.surface2),
                            )
                            Box(
                                Modifier
                                    .padding(top = 12.dp)
                                    .fillMaxWidth()
                                    .height(96.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(arcane.surface2),
                            )
                        }
                    }
                } else if (m == null) {
                    ErrorRetryState(
                        title = "Couldn't load this manga",
                        hint = "The source may be blocked — check your connection and retry.",
                        onRetry = { detailTick++ },
                    )
                } else {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Box(
                            Modifier
                                .width(144.dp)
                                .aspectRatio(2f / 3f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(arcane.surface2),
                        ) {
                            if (m.coverUrl.isNotEmpty()) {
                                MdCoverImage(
                                    url = m.coverUrl,
                                    contentDescription = m.title,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                m.title,
                                color = arcane.text,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.SemiBold,
                                lineHeight = 21.sp,
                            )
                            val meta = listOfNotNull(
                                m.year?.toString(),
                                m.status,
                                *m.tags.take(4).toTypedArray(),
                            ).filter { it.isNotBlank() }.joinToString(" • ")
                            if (meta.isNotEmpty()) {
                                Text(
                                    meta,
                                    color = arcane.text2,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                            Row(
                                Modifier.padding(top = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    Modifier
                                        .clip(RoundedCornerShape(100.dp))
                                        .background(if (inLib) arcane.text else arcane.surface)
                                        .clickable {
                                            if (inLib) {
                                                MangaLib.remove(mangaId)
                                                toast.show(I18n.t(lang, "watch_remove_from_list"))
                                            } else {
                                                MangaLib.add(
                                                    MangaLibEntry(
                                                        id = mangaId,
                                                        title = m.title,
                                                        cover = m.coverUrl,
                                                        addedAt = nowMs(),
                                                        sourceId = MANGA_DEFAULT_SOURCE,
                                                    ),
                                                )
                                                toast.show(I18n.t(lang, "manga_in_library"))
                                            }
                                            inLib = !inLib
                                        }
                                        .padding(horizontal = 16.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        "♥ ${I18n.t(lang, if (inLib) "manga_in_library" else "manga_add_library")}",
                                        color = if (inLib) arcane.bg else arcane.text,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                                Row(
                                    Modifier
                                        .clip(RoundedCornerShape(100.dp))
                                        .background(arcane.surface)
                                        .clickable { selOpen = !selOpen }
                                        .padding(horizontal = 16.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    WebIcon("download", size = 18.dp, color = arcane.text)
                                    Text(
                                        if (selOpen) "Cancel selection" else "Download",
                                        color = arcane.text,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            item(key = "desc") {
                val desc = manga?.description.orEmpty()
                if (desc.isNotEmpty()) {
                    Text(
                        desc.take(600),
                        color = arcane.text2,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
            }
            if (selOpen && chapters.isNotEmpty()) {
                item(key = "dl-panel") {
                    DownloadSelectPanel(
                        chapters = chapters,
                        selected = selected,
                        doneIds = doneIds,
                        queuedIds = queuedIds,
                        onToggle = { id ->
                            selected = if (id in selected) selected - id else selected + id
                        },
                        onSelectAll = { selected = chapters.map { it.id }.toSet() },
                        onSelectFirst5 = { selected = chapters.take(5).map { it.id }.toSet() },
                        onDownload = {
                            val rows = chapters.filter { it.id in selected && it.id !in doneIds }
                            if (rows.isNotEmpty()) {
                                MangaDl.enqueueAll(
                                    rows.map { c ->
                                        MangaDlEntry(
                                            key = "$MANGA_DEFAULT_SOURCE:$mangaId:${c.id}",
                                            sourceId = MANGA_DEFAULT_SOURCE,
                                            mangaId = mangaId,
                                            mangaTitle = manga?.title ?: mangaId,
                                            cover = manga?.coverUrl ?: "",
                                            chapterId = c.id,
                                            chapter = c.chapter ?: "",
                                        )
                                    },
                                )
                                toast.show(
                                    "${rows.size} ${if (rows.size == 1) "chapter" else "chapters"} downloading — runs in the background",
                                )
                            }
                            selOpen = false
                            selected = emptySet()
                        },
                    )
                }
            }
            if (activeTasks.isNotEmpty()) {
                item(key = "dl-progress") {
                    DownloadingPanel(tasks = activeTasks)
                }
            }
            item(key = "chapters-head") {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text(
                        I18n.t(lang, "manga_chapters") + if (loading) "" else " (${chapters.size})",
                        color = arcane.text,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            if (loading) {
                item(key = "chapters-loading") {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        repeat(6) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(arcane.surface2),
                            )
                        }
                    }
                }
            } else if (chaptersError) {
                item(key = "chapters-error") {
                    ErrorRetryState(
                        title = "Couldn't load chapters",
                        hint = "The source may be blocked — check your connection and retry.",
                        onRetry = { detailTick++ },
                    )
                }
            } else if (chapters.isEmpty()) {
                item(key = "chapters-empty") { EmptyNote(I18n.t(lang, "manga_no_results")) }
            } else {
                item(key = "chapters-rows") {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                        val visible = chapters.take(30)
                        visible.forEachIndexed { i, c ->
                            val done = c.id in doneIds
                            val task = activeTasks.firstOrNull { it.chapterId == c.id }
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenReader(mangaId, c.id) }
                                    .padding(vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    buildAnnotatedString {
                                        withStyle(
                                            androidx.compose.ui.text.SpanStyle(
                                                color = arcane.text,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Medium,
                                            ),
                                        ) {
                                            append("${I18n.t(lang, "manga_chapter")} ${c.chapter ?: "?"}")
                                        }
                                        if (done) {
                                            withStyle(
                                                androidx.compose.ui.text.SpanStyle(
                                                    color = arcane.text2,
                                                    fontSize = 11.sp,
                                                ),
                                            ) {
                                                append(" · offline")
                                            }
                                        }
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    task?.let { "${it.progress}%" }
                                        ?: c.translatedLanguage.uppercase() +
                                            (c.scanlationGroup?.let { " • $it" } ?: ""),
                                    color = arcane.text2,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(start = 8.dp),
                                )
                            }
                            if (i < visible.lastIndex) {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(0.5.dp)
                                        .background(arcane.line),
                                )
                            }
                        }
                    }
                }
                if (chapters.size > 30) {
                    item(key = "chapters-note") {
                        Text(
                            "Showing first 30 of ${chapters.size} chapters",
                            color = arcane.text2,
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadSelectPanel(
    chapters: List<MdChapter>,
    selected: Set<String>,
    doneIds: Set<String>,
    queuedIds: Set<String>,
    onToggle: (String) -> Unit,
    onSelectAll: () -> Unit,
    onSelectFirst5: () -> Unit,
    onDownload: () -> Unit,
) {
    val arcane = LocalArcaneColors.current
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(arcane.surface)
            .padding(12.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Select chapters to download",
                color = arcane.text,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            Text(
                "All (${chapters.size})",
                color = arcane.text,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(RoundedCornerShape(100.dp))
                    .background(arcane.surface2)
                    .clickable { onSelectAll() }
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                "First 5",
                color = arcane.text,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(RoundedCornerShape(100.dp))
                    .background(arcane.surface2)
                    .clickable { onSelectFirst5() }
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                if (selected.isEmpty()) "Download" else "Download ${selected.size}",
                color = arcane.brandText,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(100.dp))
                    .background(arcane.brand)
                    .clickable { onDownload() }
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 240.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(arcane.bg)
                .padding(4.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            chapters.forEach { c ->
                val done = c.id in doneIds
                val queued = c.id in queuedIds
                Row(
                    Modifier
                        .fillMaxWidth()
                        .alpha(if (done || queued) 0.5f else 1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (c.id in selected) arcane.surface2 else Color.Transparent)
                        .clickable(enabled = !(done || queued)) { onToggle(c.id) }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${I18n.t(Settings.current.language, "manga_chapter")} ${c.chapter ?: "?"}",
                        color = arcane.text,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        when {
                            done -> "downloaded ✓"
                            queued -> "queued"
                            else -> c.translatedLanguage.uppercase()
                        },
                        color = arcane.text2,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun DownloadingPanel(tasks: List<MangaDlEntry>) {
    val arcane = LocalArcaneColors.current
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(arcane.surface)
            .padding(12.dp),
    ) {
        Text(
            "Downloading ${tasks.size} chapters",
            color = arcane.text2,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(6.dp))
        tasks.take(4).forEach { x ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Ch. ${x.chapter}",
                    color = arcane.text,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text("${x.progress}%", color = arcane.text2, fontSize = 12.sp)
            }
            Box(
                Modifier
                    .padding(top = 2.dp)
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(arcane.text.copy(alpha = 0.15f)),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(maxOf(2, x.progress) / 100f)
                        .fillMaxHeight()
                        .background(arcane.brand),
                )
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}
