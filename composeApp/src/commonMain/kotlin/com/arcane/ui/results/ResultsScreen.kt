@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.arcane.ui.results

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.arcane.core.store.DataStore
import com.arcane.core.store.Kv
import com.arcane.core.theme.LocalArcaneColors
import com.arcane.data.anilist.Media
import com.arcane.data.anilist.searchAnime
import com.arcane.data.mangadex.MdManga
import com.arcane.data.mangadex.search as mdSearch
import com.arcane.ui.components.dec
import com.arcane.ui.components.PillButton
import com.arcane.ui.components.SelectRow
import com.arcane.ui.components.WebChip
import com.arcane.ui.components.WebIcon
import com.arcane.voice.createVoiceSearch
import kotlinx.datetime.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer

/**
 * SEARCH RESULTS — 1:1 port of app/results/page.tsx (+ the /explore page for
 * the genre mode). Full-screen route with its own header (no shared top bar):
 * rounded-full search input + mic + submit icon + "Filters" pill (overlay),
 * scope chips (All/Anime/Manga/Manhwa), inline filter panel (All/Anime),
 * YouTube-style anime rows / 3-col MangaDex poster grids, "Load more".
 * initialGenre set → renders the EXPLORE page (genre tiles + top rated +
 * popular movies) instead.
 */

private const val PLACEHOLDER = "Search YouTube"

private val SORT_OPTIONS = listOf(
    "Best match" to "SEARCH_MATCH",
    "Trending" to "TRENDING_DESC",
    "Most popular" to "POPULARITY_DESC",
    "Top rated" to "SCORE_DESC",
    "Newest" to "START_DATE_DESC",
)
private val FORMAT_OPTIONS = listOf(
    "Any type" to "",
    "TV Series" to "TV",
    "Movie" to "MOVIE",
    "OVA" to "OVA",
    "ONA" to "ONA",
    "Special" to "SPECIAL",
)
private val STATUS_OPTIONS = listOf(
    "Any status" to "",
    "Airing" to "RELEASING",
    "Finished" to "FINISHED",
    "Upcoming" to "NOT_YET_RELEASED",
)
private val MANGA_SORT_OPTIONS = listOf(
    "Best match" to "relevance",
    "Most followed" to "followedCount",
    "Top rated" to "rating",
    "Latest" to "latestUploadedChapter",
)
private val GENRES = listOf(
    "Action", "Adventure", "Comedy", "Drama", "Fantasy", "Horror", "Mahou Shoujo", "Mecha",
    "Music", "Mystery", "Psychological", "Romance", "Sci-Fi", "Slice of Life", "Sports",
    "Supernatural", "Thriller",
)

/** web explore GENRE_COLORS (app/explore/page.tsx). */
private val EXPLORE_GENRES = listOf(
    "Action" to 0xFFd94141,
    "Adventure" to 0xFFd99041,
    "Comedy" to 0xFFd9c341,
    "Drama" to 0xFF8d6bd9,
    "Ecchi" to 0xFFd96bb0,
    "Fantasy" to 0xFF6bd9b1,
    "Horror" to 0xFF6b2b2b,
    "Gourmet" to 0xFFd98b41,
    "Mystery" to 0xFF4166d9,
    "Romance" to 0xFFd9418a,
    "Sci-Fi" to 0xFF41b1d9,
    "Slice of Life" to 0xFF8bd96b,
    "Sports" to 0xFF41d96b,
    "Supernatural" to 0xFF9241d9,
    "Suspense" to 0xFFd9b041,
    "Thriller" to 0xFF2b6b6b,
    "Others" to 0xFF5f6b7a,
)

private val SCOPES = listOf("all" to "All", "anime" to "Anime", "manga" to "Manga", "manhwa" to "Manhwa")

/* ---------------- search history (Kv "searchHistory", web max 20) ---------------- */

private fun loadSearchHistory(): List<String> = runCatching {
    DataStore.json.decodeFromString(
        kotlinx.serialization.builtins.ListSerializer(String.serializer()),
        Kv.get("searchHistory") ?: "[]",
    )
}.getOrDefault(emptyList())

private fun saveSearchHistory(list: List<String>) {
    Kv.put(
        "searchHistory",
        DataStore.json.encodeToString(
            kotlinx.serialization.builtins.ListSerializer(String.serializer()),
            list,
        ),
    )
}

/* ---------------- helpers (web lib/format.ts ports) ---------------- */

private fun compactNumber(n: Int?): String {
    if (n == null) return ""
    val v = n.toDouble()
    fun trim(x: Double): String {
        val one = (x * 10).let { (it + if (it >= 0) 0.5 else -0.5).toInt() } / 10.0
        return if (one == kotlin.math.floor(one)) one.toInt().toString() else one.toString()
    }
    return when {
        v >= 1e9 -> "${trim(v / 1e9)}B"
        v >= 1e6 -> "${trim(v / 1e6)}M"
        v >= 1e3 -> "${trim(v / 1e3)}K"
        else -> n.toString()
    }
}

private fun formatLabel(f: String?): String = when (f) {
    "TV" -> "TV Series"
    "TV_SHORT" -> "TV Short"
    "MOVIE" -> "Movie"
    "SPECIAL" -> "Special"
    "OVA" -> "OVA"
    "ONA" -> "ONA"
    "MUSIC" -> "Music"
    null, "" -> ""
    else -> f
}

private fun statusLabel(s: String?): String = when (s) {
    "RELEASING" -> "Airing"
    "FINISHED" -> "Finished"
    "NOT_YET_RELEASED" -> "Upcoming"
    "CANCELLED" -> "Cancelled"
    "HIATUS" -> "On hiatus"
    null, "" -> ""
    else -> s
}

private fun stripHtml(html: String?): String {
    if (html.isNullOrBlank()) return ""
    return html
        .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("</?(?!br)[^>]*>", RegexOption.IGNORE_CASE), "")
        .replace("&quot;", "\"")
        .replace("&#039;", "'")
        .replace("&apos;", "'")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&mdash;", "—")
        .replace("&hellip;", "…")
        .replace("&nbsp;", " ")
        .trim()
}

private fun idOf(options: List<Pair<String, String>>, label: String): String =
    options.firstOrNull { it.first == label }?.second ?: ""

private fun labelOf(options: List<Pair<String, String>>, id: String): String =
    options.firstOrNull { it.second == id }?.first ?: options.first().first

/* ---------------- screen ---------------- */

@Composable
fun ResultsScreen(
    initialQuery: String,
    initialGenre: String,
    startInVoice: Boolean = false,
    onBack: () -> Unit,
    onOpenWatch: (Int, Int) -> Unit,
    onOpenDetail: (Int) -> Unit,
    onOpenManga: (String) -> Unit,
) {
    val arcane = LocalArcaneColors.current
    val voice = remember { createVoiceSearch() }

    var scope by remember { mutableStateOf("all") }
    var query by remember { mutableStateOf(initialQuery) }
    var submitted by remember { mutableStateOf(initialQuery.trim()) }
    var genre by remember { mutableStateOf(initialGenre) }
    var format by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var year by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf(if (initialQuery.isNotBlank()) "SEARCH_MATCH" else "POPULARITY_DESC") }
    var mangaSort by remember { mutableStateOf("relevance") }
    var results by remember { mutableStateOf<List<Media>?>(null) }
    var mangaResults by remember { mutableStateOf<List<MdManga>?>(null) }
    var total by remember { mutableIntStateOf(0) }
    var page by remember { mutableIntStateOf(1) }
    var loading by remember { mutableStateOf(false) }
    var filtersOpen by remember { mutableStateOf(false) }
    var showExplore by remember { mutableStateOf(initialGenre.isNotBlank()) }
    var inputFocused by remember { mutableStateOf(false) }
    var history by remember { mutableStateOf(loadSearchHistory()) }
    // YouTube voice-search state machine: the full-screen "Speak now" overlay
    // owns recognition — partial text feeds the field, a final result submits
    var voiceOpen by remember { mutableStateOf(startInVoice) }
    var listening by remember { mutableStateOf(false) }
    var voiceError by remember { mutableStateOf<String?>(null) }
    var voicePartial by remember { mutableStateOf("") }
    // "Try saying" example (YouTube shows one suggestion under Speak now)
    val voiceSuggestion = remember {
        listOf(
            "One Piece", "Attack on Titan", "Demon Slayer", "Solo Leveling",
            "Death Note", "Jujutsu Kaisen", "Spy x Family",
        ).random()
    }
    var exploreTop by remember { mutableStateOf<List<Media>?>(null) }
    var exploreMovies by remember { mutableStateOf<List<Media>?>(null) }

    val currentYear = remember {
        Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).year
    }
    val yearOptions = remember(currentYear) {
        listOf("Any year" to "") + (39 downTo 0).map { i ->
            val y = currentYear + 1 - i
            y.toString() to y.toString()
        }
    }

    fun submit(q: String) {
        val t = q.trim()
        query = t
        submitted = t
        page = 1
        showExplore = false
        filtersOpen = false
        if (t.isNotBlank()) {
            val next = (listOf(t) + history.filter { !it.equals(t, ignoreCase = true) }).take(20)
            history = next
            saveSearchHistory(next)
        }
    }

    fun applyFilter(set: (String) -> Unit, v: String) {
        set(v)
        page = 1
        showExplore = false
    }

    fun switchScope(s: String) {
        scope = s
        page = 1
        filtersOpen = false
        if (s == "manga" || s == "manhwa") {
            mangaSort = if (submitted.isNotBlank()) "relevance" else "followedCount"
        } else {
            sort = if (submitted.isNotBlank()) "SEARCH_MATCH" else "POPULARITY_DESC"
        }
    }

    fun startVoice() {
        voiceError = null
        voicePartial = ""
        if (!voice.isAvailable) {
            voiceError = "Voice search is not available on this device"
            voiceOpen = true
            listening = false
            return
        }
        voiceOpen = true
        listening = true
        voice.start { result ->
            when {
                result.error != null -> {
                    listening = false
                    voiceError = result.error
                }
                result.partial -> {
                    voicePartial = result.text
                    query = result.text
                }
                else -> {
                    listening = false
                    voicePartial = result.text
                    if (result.text.isNotBlank()) {
                        voiceOpen = false
                        submit(result.text)
                    } else {
                        voiceError = "No speech detected — try again"
                    }
                }
            }
        }
    }

    fun stopVoice() {
        runCatching { voice.stop() }
        listening = false
    }

    // results loader — re-runs on any filter change (web useEffect(load))
    LaunchedEffect(submitted, scope, genre, format, status, year, sort, mangaSort, page, showExplore) {
        if (showExplore) return@LaunchedEffect
        loading = true
        try {
            if (scope == "manga" || scope == "manhwa") {
                val raw = mdSearch(submitted, limit = 36, order = mangaSort)
                val items = when (scope) {
                    "manhwa" -> raw.filter { it.originalLanguage == "ko" }
                    "manga" -> raw.filter { it.originalLanguage == "ja" }
                    else -> raw
                }
                mangaResults = items
                total = items.size
                results = null
            } else {
                val (media, info) = searchAnime(
                    submitted,
                    page = page,
                    genre = genre.takeIf { it.isNotBlank() },
                    year = year.toIntOrNull(),
                    format = format.takeIf { it.isNotBlank() },
                    sort = sort,
                    status = status.takeIf { it.isNotBlank() },
                )
                results = if (page == 1) {
                    media
                } else {
                    val existing = results ?: emptyList()
                    existing + media.filter { m -> existing.none { it.id == m.id } }
                }
                total = info.total
                mangaResults = null
            }
        } catch (e: Exception) {
            if (scope == "manga" || scope == "manhwa") mangaResults = emptyList() else results = emptyList()
        }
        loading = false
    }

    // explore data (web /explore page)
    LaunchedEffect(showExplore) {
        if (!showExplore) return@LaunchedEffect
        exploreTop = null
        exploreMovies = null
        exploreTop = runCatching { searchAnime("", 1, sort = "SCORE_DESC").first.take(12) }.getOrDefault(emptyList())
        exploreMovies = runCatching {
            searchAnime("", 1, format = "MOVIE", sort = "POPULARITY_DESC").first.take(8)
        }.getOrDefault(emptyList())
    }

    val isMangaScope = scope == "manga" || scope == "manhwa"

    // start-in-voice (top-bar mic) launches the overlay recognition on entry;
    // leaving the screen always stops the recognizer
    LaunchedEffect(Unit) { if (startInVoice) startVoice() }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { stopVoice() }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black) // YouTube search parity: FULL BLACK screen
            .windowInsetsPadding(WindowInsets.statusBars),
    ) {
        Column(Modifier.fillMaxSize()) {
            // ---- header: back arrow + rounded field + standalone mic —
            // YouTube search parity IMG_6633: chevron LEFT, the gray pill
            // ("Search YouTube" placeholder) center, the voice mic OUTSIDE
            // the pill as its own right-edge button. Nothing else on the row.
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(40.dp).clip(CircleShape).clickable { onBack() },
                    contentAlignment = Alignment.Center,
                ) {
                    WebIcon("chevron-left", size = 24.dp, color = Color.White)
                }
                Row(
                    Modifier
                        .weight(1f)
                        .height(42.dp)
                        .clip(RoundedCornerShape(100.dp))
                        .background(Color(0xFF272727))
                        .padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = TextStyle(color = Color.White, fontSize = 15.sp),
                        cursorBrush = SolidColor(Color.White),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { submit(query) }),
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp)
                            .onFocusChanged { inputFocused = it.isFocused },
                        decorationBox = { inner ->
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                                if (query.isEmpty()) {
                                    Text(PLACEHOLDER, color = Color(0x90FFFFFF), fontSize = 15.sp, maxLines = 1)
                                }
                                inner()
                            }
                        },
                    )
                    // trailing icon — YouTube parity: the clear X once there is
                    // text (the keyboard's search key submits, no extra button).
                    if (query.isNotEmpty()) {
                        Box(
                            Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .clickable {
                                    query = ""
                                    submitted = ""
                                    page = 1
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            WebIcon("x", size = 18.dp, color = Color(0xB3FFFFFF))
                        }
                    }
                }
                // voice mic — OUTSIDE the pill (IMG_6633): standalone outline
                // mic button on black, right edge, same 40dp touch target as
                // the back arrow.
                Box(
                    Modifier.size(40.dp).clip(CircleShape).clickable { startVoice() },
                    contentAlignment = Alignment.Center,
                ) {
                    WebIcon("mic", size = 24.dp, color = if (listening) arcane.red else Color.White, filled = false)
                }
            }
            // Filters — YouTube shows filter chips only AFTER a search; the
            // pill moved here off the top row so the header stays 1:1 clean
            if (submitted.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                ) {
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(100.dp))
                            .background(Color(0xFF272727))
                            .clickable { filtersOpen = !filtersOpen }
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        WebIcon("sliders-horizontal", size = 14.dp, color = Color(0xB3FFFFFF))
                        Spacer(Modifier.width(6.dp))
                        Text("Filters", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
            // (voice feedback lives in the full-screen overlay — YouTube parity)

            // ---- history suggestions (focused + empty input) ----
            if (inputFocused && query.isEmpty() && history.isNotEmpty()) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    history.take(10).forEach { h ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { submit(h) }
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            WebIcon("search", size = 20.dp, color = arcane.text2)
                            Spacer(Modifier.width(16.dp))
                            Text(
                                h,
                                color = arcane.text,
                                fontSize = 16.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            // ---- scope tabs (All / Anime / Manga / Manhwa) ----
            if (!showExplore) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SCOPES.forEach { (id, label) ->
                        WebChip(label, active = scope == id) { switchScope(id) }
                    }
                }
            }

            // ---- scrollable content ----
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 32.dp),
            ) {
                if (showExplore) {
                    ExploreContent(
                        top = exploreTop,
                        movies = exploreMovies,
                        onGenre = { g ->
                            showExplore = false
                            applyFilter({ genre = it }, if (g == "Others") "" else g)
                        },
                        onViewAllTop = {
                            showExplore = false
                            applyFilter({ genre = it }, "")
                            applyFilter({ format = it }, "")
                            sort = "SCORE_DESC"
                        },
                        onViewAllMovies = {
                            showExplore = false
                            applyFilter({ genre = it }, "")
                            sort = "POPULARITY_DESC"
                            applyFilter({ format = it }, "MOVIE")
                        },
                        onOpenWatch = onOpenWatch,
                    )
                } else if (isMangaScope) {
                    MangaResultsSection(
                        items = mangaResults,
                        loading = loading,
                        manhwa = scope == "manhwa",
                        q = submitted,
                        onOpenManga = onOpenManga,
                    )
                } else {
                    AnimeResultsSection(
                        results = results,
                        loading = loading,
                        total = total,
                        onOpenWatch = onOpenWatch,
                        onGenre = { g -> applyFilter({ genre = it }, g) },
                        onLoadMore = { page += 1 },
                    )
                }
            }
        }

        // ---- filter overlay (mobile "Filters" tap) ----
        if (filtersOpen) {
            Box(Modifier.fillMaxSize().background(arcane.bg)) {
                Column(Modifier.fillMaxSize()) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Filters",
                            color = arcane.text,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            "Done",
                            color = arcane.text,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clip(RoundedCornerShape(100.dp))
                                .background(arcane.surface)
                                .clickable { filtersOpen = false }
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                    Column(
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 24.dp)
                            .padding(bottom = 24.dp),
                    ) {
                        if (isMangaScope) {
                            SelectRow(
                                label = "Sort by",
                                options = MANGA_SORT_OPTIONS.map { it.first },
                                selected = labelOf(MANGA_SORT_OPTIONS, mangaSort),
                                onSelect = { label -> applyFilter({ mangaSort = it }, idOf(MANGA_SORT_OPTIONS, label)) },
                            )
                            Text(
                                (if (scope == "manhwa") "Manhwa — Korean webtoons" else "Manga — Japanese originals") +
                                    " from MangaDex, in your reading languages.",
                                color = arcane.text2,
                                fontSize = 12.sp,
                                lineHeight = 17.sp,
                                modifier = Modifier.padding(top = 6.dp, bottom = 8.dp),
                            )
                        } else {
                            SelectRow(
                                label = "Sort by",
                                options = SORT_OPTIONS.map { it.first },
                                selected = labelOf(SORT_OPTIONS, sort),
                                onSelect = { label -> applyFilter({ sort = it }, idOf(SORT_OPTIONS, label)) },
                            )
                            SelectRow(
                                label = "Type",
                                options = FORMAT_OPTIONS.map { it.first },
                                selected = labelOf(FORMAT_OPTIONS, format),
                                onSelect = { label -> applyFilter({ format = it }, idOf(FORMAT_OPTIONS, label)) },
                            )
                            SelectRow(
                                label = "Status",
                                options = STATUS_OPTIONS.map { it.first },
                                selected = labelOf(STATUS_OPTIONS, status),
                                onSelect = { label -> applyFilter({ status = it }, idOf(STATUS_OPTIONS, label)) },
                            )
                            SelectRow(
                                label = "Year",
                                options = yearOptions.map { it.first },
                                selected = labelOf(yearOptions, year),
                                onSelect = { label -> applyFilter({ year = it }, idOf(yearOptions, label)) },
                            )
                            Text(
                                "Genre",
                                color = arcane.text2,
                                fontSize = 14.sp,
                                modifier = Modifier.padding(top = 12.dp, bottom = 8.dp),
                            )
                            FlowRow(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                WebChip("Any", active = genre.isEmpty()) { applyFilter({ genre = it }, "") }
                                GENRES.forEach { g ->
                                    WebChip(g, active = genre == g) { applyFilter({ genre = it }, g) }
                                }
                            }
                        }
                    }
                }
            }
        }

        // ---- full-screen voice search overlay (YouTube "Speak now" parity) ----
        if (voiceOpen) {
            VoiceSearchOverlay(
                listening = listening,
                errorText = voiceError,
                partialText = voicePartial,
                suggestion = voiceSuggestion,
                onClose = {
                    stopVoice()
                    voiceOpen = false
                },
                onMicTap = {
                    if (listening) {
                        // tap while listening: stop (YouTube keeps you on the
                        // overlay until you speak or tap again) — keep partial
                        stopVoice()
                    } else {
                        startVoice()
                    }
                },
            )
        }
    }
}

/**
 * Voice search overlay — 1:1 YouTube design (reference IMG_6466): FULL BLACK
 * screen, "×" top-left below the status bar, grey "Speak now" headline at the
 * TOP-LEFT under the ×, "Try saying" + one example query at the BOTTOM-LEFT,
 * and the big RED microphone button bottom-center with animated concentric
 * ripples while listening. Recognition runs through the native
 * SpeechRecognizer contract (Android SpeechRecognizer / iOS SFSpeechRecognizer).
 */
@Composable
private fun VoiceSearchOverlay(
    listening: Boolean,
    errorText: String?,
    partialText: String,
    suggestion: String,
    onClose: () -> Unit,
    onMicTap: () -> Unit,
) {
    val arcane = LocalArcaneColors.current
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xFF000000))
            .windowInsetsPadding(WindowInsets.statusBars),
    ) {
        // close (×) — top-left, 44dp touch target (reference: × sits at the top)
        Box(
            Modifier
                .padding(start = 6.dp, top = 6.dp)
                .size(44.dp)
                .clip(CircleShape)
                .clickable { onClose() },
            contentAlignment = Alignment.Center,
        ) {
            WebIcon("x", size = 22.dp, color = Color.White)
        }

        // headline: Speak now / partial transcript / error — TOP-LEFT under
        // the ×, exactly where the reference places "Speak now"
        val headline = when {
            !errorText.isNullOrBlank() -> errorText
            partialText.isNotBlank() -> partialText
            else -> "Speak now"
        }
        Text(
            headline,
            color = if (!errorText.isNullOrBlank()) arcane.red else Color(0x99FFFFFF),
            fontSize = 20.sp,
            fontWeight = FontWeight.Normal,
            textAlign = TextAlign.Start,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 18.dp, top = 62.dp, end = 40.dp),
        )

        // Try saying + example — BOTTOM-LEFT above the mic (reference parity),
        // hidden once speech is heard
        if (errorText.isNullOrBlank() && partialText.isBlank()) {
            Column(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 18.dp, bottom = 170.dp, end = 60.dp),
            ) {
                Text("Try saying", color = Color(0x99FFFFFF), fontSize = 13.sp)
                Text(
                    "\u201C$suggestion\u201D",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }

        // bottom-center: big red mic + concentric ripples while listening
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 56.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (listening) {
                val transition = rememberInfiniteTransition(label = "voice-ripple")
                repeat(3) { ring ->
                    val progress: Float by transition.animateFloat(
                        initialValue = 0f,
                        targetValue = 1f,
                        animationSpec = infiniteRepeatable(
                            animation = tween(2100, delayMillis = ring * 700),
                            repeatMode = RepeatMode.Restart,
                        ),
                        label = "voice-ripple-$ring",
                    )
                    Box(
                        Modifier
                            .size(104.dp)
                            .scale(1f + progress * 1.25f)
                            .clip(CircleShape)
                            .border(
                                width = (1.5 * (1f - progress)).dp.coerceAtLeast(0.4.dp),
                                color = Color.White.copy(alpha = 0.35f * (1f - progress)),
                                shape = CircleShape,
                            ),
                    )
                }
            }
            // red mic button (reference: red circle, white mic glyph)
            Box(
                Modifier
                    .size(96.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFE50914))
                    .clickable { onMicTap() },
                contentAlignment = Alignment.Center,
            ) {
                WebIcon("mic", size = 42.dp, color = Color.White, filled = true)
            }
        }
    }
}

/* ---------------- anime results (YouTube-style rows) ---------------- */

@Composable
private fun AnimeResultsSection(
    results: List<Media>?,
    loading: Boolean,
    total: Int,
    onOpenWatch: (Int, Int) -> Unit,
    onGenre: (String) -> Unit,
    onLoadMore: () -> Unit,
) {
    val arcane = LocalArcaneColors.current
    if (results != null) {
        Text(
            "About ${compactNumber(total)} results",
            color = arcane.text2,
            fontSize = 14.sp,
            modifier = Modifier.padding(bottom = 16.dp),
        )
    }
    if (loading && results == null) {
        RowsSkeleton()
        return
    }
    if (loading && results != null) {
        Text("Loading…", color = arcane.text2, fontSize = 14.sp)
    }
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        (results ?: emptyList()).forEach { m ->
            AnimeResultRow(m, onOpenWatch, onGenre)
        }
    }
    if (results != null && !loading && results.isEmpty()) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 64.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("No results found", color = arcane.text, fontSize = 15.sp)
            Text(
                "Try different keywords or remove some filters.",
                color = arcane.text2,
                fontSize = 14.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
    if (results != null && !loading && total > results.size) {
        Box(Modifier.fillMaxWidth().padding(top = 32.dp), contentAlignment = Alignment.Center) {
            PillButton(label = "Load more", modifier = Modifier) { onLoadMore() }
        }
    }
}

@Composable
private fun AnimeResultRow(
    m: Media,
    onOpenWatch: (Int, Int) -> Unit,
    onGenre: (String) -> Unit,
) {
    val arcane = LocalArcaneColors.current
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable { onOpenWatch(m.id, 1) },
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            Modifier
                .width(130.dp)
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(12.dp))
                .background(arcane.surface2),
        ) {
            AsyncImage(
                model = m.coverImage.best(),
                contentDescription = m.title.display(),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Text(
                m.duration?.let { "${it}m" } ?: "Airing",
                color = Color.White,
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(4.dp)
                    .background(Color(0xCC000000), RoundedCornerShape(4.dp))
                    .padding(horizontal = 5.dp, vertical = 1.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                m.title.display(),
                color = arcane.text,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 22.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = buildList {
                add("${compactNumber(m.popularity ?: 0)} views")
                m.averageScore?.let { add("$it% rated") }
                statusLabel(m.status).takeIf { it.isNotEmpty() }?.let { add(it) }
                formatLabel(m.format).takeIf { it.isNotEmpty() }?.let { add(it) }
                m.seasonYear?.let { add(it.toString()) }
            }.joinToString(" • ")
            Text(
                meta,
                color = arcane.text2,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
            Text(
                m.studios?.main()?.firstOrNull() ?: "Unknown Studio",
                color = arcane.text2,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
            val desc = stripHtml(m.description)
            if (desc.isNotEmpty()) {
                Text(
                    desc,
                    color = arcane.text2,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            if (m.genres.isNotEmpty()) {
                FlowRow(
                    Modifier.padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    m.genres.take(4).forEach { g ->
                        Text(
                            g,
                            color = arcane.text2,
                            fontSize = 11.sp,
                            modifier = Modifier
                                .clip(RoundedCornerShape(100.dp))
                                .background(arcane.surface2)
                                .clickable { onGenre(g) }
                                .padding(horizontal = 10.dp, vertical = 3.dp),
                        )
                    }
                }
            }
        }
    }
}

/* ---------------- manga / manhwa results (3-col poster grid) ---------------- */

@Composable
private fun MangaResultsSection(
    items: List<MdManga>?,
    loading: Boolean,
    manhwa: Boolean,
    q: String,
    onOpenManga: (String) -> Unit,
) {
    val arcane = LocalArcaneColors.current
    if (items != null) {
        Text(
            "${items.size} ${if (manhwa) "manhwa" else "manga"} results" +
                if (q.isNotBlank()) " for \u201C$q\u201D" else "",
            color = arcane.text2,
            fontSize = 14.sp,
            modifier = Modifier.padding(bottom = 16.dp),
        )
    }
    if (loading && items == null) {
        PosterGridSkeleton()
        return
    }
    if (loading && items != null) {
        Text("Loading…", color = arcane.text2, fontSize = 14.sp)
    }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        (items ?: emptyList()).chunked(3).forEach { rowItems ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                rowItems.forEach { md ->
                    MangaGridCell(md, Modifier.weight(1f)) { onOpenManga(md.id) }
                }
            }
        }
    }
    if (items != null && !loading && items.isEmpty()) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 64.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("No results found", color = arcane.text, fontSize = 15.sp)
            Text(
                "Try different keywords.",
                color = arcane.text2,
                fontSize = 14.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun MangaGridCell(m: MdManga, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val arcane = LocalArcaneColors.current
    Column(modifier.clickable(onClick = onClick)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(12.dp))
                .background(arcane.surface2),
        ) {
            if (m.coverUrl.isNotEmpty()) {
                AsyncImage(
                    model = m.coverUrl,
                    contentDescription = m.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    WebIcon("book-open", size = 22.dp, color = arcane.text2)
                }
            }
            if (m.rating != null && m.rating > 0.0) {
                Text(
                    "★ " + dec(m.rating ?: 0.0, 1),
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .background(Color(0xB3000000), RoundedCornerShape(4.dp))
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                )
            }
        }
        Text(
            m.title,
            color = arcane.text,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            lineHeight = 16.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp),
        )
        val sub = listOfNotNull(
            m.year?.toString(),
            m.follows?.takeIf { it > 0 }?.let { "${compactNumber(it)} readers" },
        ).joinToString(" • ")
        if (sub.isNotEmpty()) {
            Text(
                sub,
                color = arcane.text2,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/* ---------------- explore (genre mode — web /explore page) ---------------- */

@Composable
private fun ExploreContent(
    top: List<Media>?,
    movies: List<Media>?,
    onGenre: (String) -> Unit,
    onViewAllTop: () -> Unit,
    onViewAllMovies: () -> Unit,
    onOpenWatch: (Int, Int) -> Unit,
) {
    val arcane = LocalArcaneColors.current
    Column(Modifier.fillMaxWidth()) {
        Text(
            "Explore",
            color = arcane.text,
            fontSize = 30.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 8.dp, bottom = 24.dp),
        )

        Text("Genres", color = arcane.text, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 16.dp))
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            EXPLORE_GENRES.chunked(2).forEach { rowGenres ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    rowGenres.forEach { (g, color) ->
                        Box(
                            Modifier
                                .weight(1f)
                                .height(80.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(color))
                                .clickable { onGenre(g) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                g,
                                color = Color.White,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }

        SectionHeader("Top rated anime", onViewAllTop)
        PosterMediaGrid(items = top, onOpen = { onOpenWatch(it, 1) })

        SectionHeader("Popular movies", onViewAllMovies)
        PosterMediaGrid(items = movies, onOpen = { onOpenWatch(it, 1) })
    }
}

@Composable
private fun SectionHeader(title: String, onViewAll: () -> Unit) {
    val arcane = LocalArcaneColors.current
    Row(
        Modifier.fillMaxWidth().padding(top = 40.dp, bottom = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, color = arcane.text, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        Text(
            "View all",
            color = arcane.text2,
            fontSize = 13.sp,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable { onViewAll() }
                .padding(4.dp),
        )
    }
}

@Composable
private fun PosterMediaGrid(items: List<Media>?, onOpen: (Int) -> Unit) {
    val arcane = LocalArcaneColors.current
    if (items == null) {
        PosterGridSkeleton()
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        items.chunked(3).forEach { rowItems ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                rowItems.forEach { m ->
                    Column(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onOpen(m.id) },
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .aspectRatio(2f / 3f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(arcane.surface2),
                        ) {
                            AsyncImage(
                                model = m.coverImage.best(),
                                contentDescription = m.title.display(),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        Text(
                            m.title.display(),
                            color = arcane.text,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            lineHeight = 16.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                        val sub = listOf(formatLabel(m.format), m.seasonYear?.toString() ?: "")
                            .filter { it.isNotEmpty() }
                            .joinToString(" ")
                        if (sub.isNotEmpty()) {
                            Text(
                                sub,
                                color = arcane.text2,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

/* ---------------- skeletons ---------------- */

@Composable
private fun RowsSkeleton() {
    val arcane = LocalArcaneColors.current
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        repeat(6) {
            Row(verticalAlignment = Alignment.Top) {
                Box(
                    Modifier
                        .width(130.dp)
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(arcane.chipBg),
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Box(Modifier.fillMaxWidth().height(16.dp).clip(RoundedCornerShape(4.dp)).background(arcane.chipBg))
                    Box(Modifier.padding(top = 8.dp).width(180.dp).height(12.dp).clip(RoundedCornerShape(4.dp)).background(arcane.chipBg))
                    Box(Modifier.padding(top = 8.dp).width(120.dp).height(12.dp).clip(RoundedCornerShape(4.dp)).background(arcane.chipBg))
                }
            }
        }
    }
}

@Composable
private fun PosterGridSkeleton() {
    val arcane = LocalArcaneColors.current
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        repeat(2) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                repeat(3) {
                    Box(
                        Modifier
                            .weight(1f)
                            .aspectRatio(2f / 3f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(arcane.chipBg),
                    )
                }
            }
        }
    }
}
