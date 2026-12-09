package com.arcane.ui.manga

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import androidx.compose.ui.draw.clip
import com.arcane.core.theme.LocalArcaneColors
import com.arcane.core.theme.YTRed
import com.arcane.core.store.MangaProgress
import com.arcane.core.store.DataStore
import com.arcane.data.mangadex.MdManga
import com.arcane.data.mangadex.byTag
import com.arcane.data.mangadex.chapters
import com.arcane.data.mangadex.latestUpdates
import com.arcane.data.mangadex.manga as mdManga
import com.arcane.data.mangadex.popularManga
import com.arcane.data.mangadex.tags
import com.arcane.data.mangadex.topRatedManga
import com.arcane.data.mangadex.MdChapter
import com.arcane.ui.components.ChipsRow
import com.arcane.ui.components.PosterCard
import com.arcane.ui.components.Rail

/**
 * Manga — MangaDex direct (fixes the 502 source errors): Explore, History,
 * Favorites, Suggestions tabs; popular/latest/top-rated rails; chapter list
 * opens the reader.
 */

private val TABS = listOf("Explore", "History", "Favorites", "Suggestions")
private val FILTERS = listOf("Popular", "Latest updates", "Top rated")

@Composable
fun MangaScreen(
    onOpenSearch: () -> Unit,
    onOpenReader: (String, String) -> Unit,
) {
    val arcane = LocalArcaneColors.current
    var tab by remember { mutableStateOf("Explore") }
    var filter by remember { mutableStateOf("Popular") }
    var popular by remember { mutableStateOf<List<MdManga>>(emptyList()) }
    var latest by remember { mutableStateOf<List<MdManga>>(emptyList()) }
    var top by remember { mutableStateOf<List<MdManga>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var detail by remember { mutableStateOf<MdManga?>(null) }
    var detailChapters by remember { mutableStateOf<List<MdChapter>>(emptyList()) }
    var mdTags by remember { mutableStateOf(listOf<com.arcane.data.mangadex.MdTag>()) }

    LaunchedEffect(Unit) {
        runCatching {
            popular = popularManga(24)
            latest = latestUpdates(24)
            top = topRatedManga(24)
            mdTags = tags().take(10)
        }
        loading = false
    }

    LaunchedEffect(filter) {
        when (filter) {
            "Latest updates" -> latest = runCatching { latestUpdates(24) }.getOrDefault(latest)
            "Top rated" -> top = runCatching { topRatedManga(24) }.getOrDefault(top)
            else -> popular = runCatching { popularManga(24) }.getOrDefault(popular)
        }
    }

    if (detail != null) {
        MangaDetail(
            manga = detail!!,
            chapters = detailChapters,
            onBack = { detail = null },
            onRead = { chapterId -> onOpenReader(detail!!.id, chapterId) },
        )
        return
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).windowInsetsPadding(WindowInsets.statusBars)) {
        // header
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Manga", color = MaterialTheme.colorScheme.onBackground, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text("🔍", fontSize = 18.sp, modifier = Modifier.clickable { onOpenSearch() }.padding(8.dp))
        }
        // tabs
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            TABS.forEach { t ->
                Column {
                    Text(
                        t,
                        color = if (tab == t) MaterialTheme.colorScheme.onBackground else arcane.secondaryText,
                        fontSize = 14.sp,
                        fontWeight = if (tab == t) FontWeight.Bold else FontWeight.Normal,
                        modifier = Modifier.clickable { tab = t },
                    )
                    Box(
                        Modifier.padding(top = 4.dp).width(if (tab == t) 34.dp else 0.dp).height(2.dp).background(YTRed),
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))

        if (loading && popular.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = YTRed)
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                when (tab) {
                    "Explore" -> {
                        item {
                            ChipsRow(FILTERS, filter) { filter = it }
                        }
                        val list = when (filter) {
                            "Latest updates" -> latest
                            "Top rated" -> top
                            else -> popular
                        }
                        item { MangaGrid(list, onClick = { m -> detail = m }) }
                        item { Spacer(Modifier.height(20.dp)) }
                    }
                    "History" -> {
                        val hist = MangaReaderStore.all()
                        if (hist.isEmpty()) {
                            item { EmptyNote("Nothing read yet — open any manga to start.") }
                        }
                    }
                    "Favorites" -> {
                        val favs = ListsManga.favorites()
                        if (favs.isEmpty()) {
                            item { EmptyNote("No favorites yet — open a manga and tap the heart.") }
                        } else {
                            item { MangaGrid(favs, onClick = { m -> detail = m }) }
                        }
                    }
                    "Suggestions" -> {
                        item {
                            Rail(header = "Popular right now") {
                                popular.take(12).forEach { m ->
                                    PosterCard(title = m.title, cover = m.coverUrl, onClick = { detail = m })
                                }
                            }
                        }
                        item {
                            Rail(header = "Top rated") {
                                top.take(12).forEach { m ->
                                    PosterCard(title = m.title, cover = m.coverUrl, onClick = { detail = m })
                                }
                            }
                        }
                        item {
                            Rail(header = "Latest") {
                                latest.take(12).forEach { m ->
                                    PosterCard(title = m.title, cover = m.coverUrl, onClick = { detail = m })
                                }
                            }
                        }
                        item { Spacer(Modifier.height(20.dp)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun MangaGrid(list: List<MdManga>, onClick: (MdManga) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp)) {
        list.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { m ->
                    PosterCard(
                        title = m.title,
                        cover = m.coverUrl,
                        subtitle = m.status?.replaceFirstChar { it.uppercase() } ?: "",
                        score = m.rating?.let { rating -> (rating * 10).toInt().let { v -> "${v / 10}.${v % 10}" } } ?: "",
                        width = 104.dp,
                        onClick = { onClick(m) },
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun EmptyNote(text: String) {
    val arcane = LocalArcaneColors.current
    Box(Modifier.fillMaxWidth().padding(vertical = 60.dp), contentAlignment = Alignment.Center) {
        Text(text, color = arcane.secondaryText, fontSize = 13.5.sp)
    }
}

/* ---------------- detail + chapter list ---------------- */

@Composable
fun MangaDetail(
    manga: MdManga,
    chapters: List<MdChapter>,
    onBack: () -> Unit,
    onRead: (String) -> Unit,
) {
    val arcane = LocalArcaneColors.current
    var loading by remember { mutableStateOf(chapters.isEmpty()) }
    var localChapters by remember { mutableStateOf(chapters) }
    var favorite by remember { mutableStateOf(ListsManga.isFavorite(manga.id)) }
    var progress by remember { mutableStateOf(MangaReaderStore.progressFor(manga.id)) }

    LaunchedEffect(manga.id) {
        if (localChapters.isEmpty()) {
            localChapters = runCatching { chapters(manga.id) }.getOrDefault(emptyList())
            loading = false
        }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Box(Modifier.fillMaxWidth().height(210.dp)) {
            AsyncImage(
                model = manga.bannerUrl ?: manga.coverUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(Modifier.fillMaxSize().background(Color(0x66000000)))
            Row(
                Modifier.align(Alignment.BottomStart).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.width(96.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(10.dp))) {
                    AsyncImage(
                        model = manga.coverUrl,
                        contentDescription = manga.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Column(Modifier.padding(start = 12.dp)) {
                    Text(
                        manga.title,
                        color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                    Text(
                        listOfNotNull(
                            manga.status?.replaceFirstChar { it.uppercase() },
                            manga.year?.toString(),
                            "${localChapters.size} chapters",
                        ).joinToString(" • "),
                        color = Color(0xDDFFFFFF), fontSize = 12.sp,
                    )
                    if (favorite) {
                        Text(
                            "★ Favorite", color = YTRed, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                Text(
                    if (favorite) "♥" else "♡",
                    color = if (favorite) YTRed else Color.White, fontSize = 24.sp,
                    modifier = Modifier.clickable {
                        favorite = !favorite
                        ListsManga.toggleFavorite(manga)
                    }.padding(10.dp),
                )
            }
            Text(
                "←",
                color = Color.White, fontSize = 22.sp,
                modifier = Modifier.padding(top = 34.dp, start = 10.dp).clickable { onBack() }.padding(8.dp),
            )
        }

        if (loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = YTRed) }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                item {
                    Text(
                        manga.description.ifEmpty { "No description." },
                        color = arcane.secondaryText, fontSize = 13.sp, lineHeight = 18.sp,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
                item {
                    Text(
                        "Chapters",
                        color = MaterialTheme.colorScheme.onBackground, fontSize = 16.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
                items(localChapters.size) { i ->
                    val ch = localChapters[i]
                    val isRead = progress?.chapterId == ch.id
                    Row(
                        Modifier.fillMaxWidth()
                            .background(if (isRead) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent)
                            .clickable { onRead(ch.id) }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (ch.title.isNullOrBlank()) "Chapter ${ch.chapter ?: "?"}" else "Ch ${ch.chapter ?: "?"} — ${ch.title}",
                                color = MaterialTheme.colorScheme.onBackground,
                                fontSize = 14.sp, fontWeight = FontWeight.Medium,
                                maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            )
                            Text(
                                listOfNotNull(ch.scanlationGroup, ch.publishAt?.take(10)).joinToString(" • "),
                                color = arcane.secondaryText, fontSize = 12.sp,
                            )
                        }
                        Text("${ch.pages}p", color = arcane.secondaryText, fontSize = 12.sp)
                    }
                }
                if (localChapters.isEmpty()) {
                    item {
                        Box(Modifier.fillMaxWidth().padding(vertical = 40.dp), contentAlignment = Alignment.Center) {
                            Text("No chapters available", color = arcane.secondaryText, fontSize = 14.sp)
                        }
                    }
                }
                item { Spacer(Modifier.height(30.dp)) }
            }
        }
    }
}

/* ---------------- manga persistence helpers ---------------- */

@kotlinx.serialization.Serializable
data class MangaHistoryEntry(
    val mangaId: String,
    val chapterId: String,
    val chapterNum: String = "",
    val pageIndex: Int = 0,
    val updatedAt: Long = 0,
    val title: String = "",
    val cover: String = "",
)

object MangaReaderStore {
    private const val FILE = "arcane_manga_history.json"

    fun all(): List<MangaHistoryEntry> {
        val el = DataStore.readJsonElement(FILE) ?: return emptyList()
        return runCatching {
            DataStore.json.decodeFromString(
                kotlinx.serialization.builtins.ListSerializer(MangaHistoryEntry.serializer()),
                el.toString(),
            )
        }.getOrDefault(emptyList())
    }

    fun save(entry: MangaHistoryEntry) {
        val rest = all().filter { it.mangaId != entry.mangaId }
        val ser = kotlinx.serialization.builtins.ListSerializer(MangaHistoryEntry.serializer())
        DataStore.writeTextSync(FILE, DataStore.json.encodeToString(ser, listOf(entry) + rest))
    }

    fun progressFor(mangaId: String): MangaHistoryEntry? = all().firstOrNull { it.mangaId == mangaId }
}

object ListsManga {
    private const val FILE = "arcane_manga_favorites.json"

    fun favorites(): List<MdManga> {
        val el = DataStore.readJsonElement(FILE) ?: return emptyList()
        return runCatching {
            DataStore.json.decodeFromString(
                kotlinx.serialization.builtins.ListSerializer(MdManga.serializer()),
                el.toString(),
            )
        }.getOrDefault(emptyList())
    }

    fun isFavorite(id: String): Boolean = favorites().any { it.id == id }

    fun toggleFavorite(m: MdManga) {
        val cur = favorites()
        val next = if (cur.any { it.id == m.id }) cur.filterNot { it.id == m.id } else listOf(m) + cur
        val ser = kotlinx.serialization.builtins.ListSerializer(MdManga.serializer())
        DataStore.writeTextSync(FILE, DataStore.json.encodeToString(ser, next))
    }
}

private fun readMangaHistory(): List<MangaHistoryEntry> = MangaReaderStore.all()
