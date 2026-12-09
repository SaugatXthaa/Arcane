package com.arcane.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.async as async2
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.arcane.core.store.SearchHistory
import com.arcane.core.theme.LocalArcaneColors
import com.arcane.core.theme.YTRed
import com.arcane.data.anilist.Media
import com.arcane.data.anilist.searchAnime
import com.arcane.data.mangadex.MdManga
import com.arcane.data.mangadex.search as mdSearch
import com.arcane.ui.components.PosterCard

/**
 * Search — text + native voice input (mic button), history, and combined
 * anime (AniList) + manga (MangaDex) results.
 */

@Composable
fun SearchScreen(
    onBack: () -> Unit,
    onOpenAnime: (Int, Int) -> Unit,
    onOpenManga: (String) -> Unit,
    initialVoice: Boolean = false,
    onVoiceConsumed: () -> Unit = {},
) {
    val arcane = LocalArcaneColors.current
    var query by remember { mutableStateOf("") }
    var animeResults by remember { mutableStateOf<List<Media>>(emptyList()) }
    var mangaResults by remember { mutableStateOf<List<MdManga>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var voiceText by remember { mutableStateOf<String?>(null) }
    var listening by remember { mutableStateOf(false) }
    var voiceError by remember { mutableStateOf<String?>(null) }
    val voice = remember { com.arcane.voice.createVoiceSearch() }
    val focus = remember { FocusRequester() }
    val history = remember { mutableStateOf(SearchHistory.all()) }

    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    fun runSearch(q: String) {
        if (q.isBlank()) return
        query = q
        SearchHistory.add(q)
        history.value = SearchHistory.all()
        loading = true
    }

    LaunchedEffect(query) {
        val q = query.trim()
        if (q.isEmpty()) {
            animeResults = emptyList(); mangaResults = emptyList(); loading = false
            return@LaunchedEffect
        }
        kotlinx.coroutines.delay(350)
        loading = true
        kotlinx.coroutines.coroutineScope {
            val a = async { runCatching { searchAnime(q, 1) }.getOrNull() }
            val m = async { runCatching { mdSearch(q, 20) }.getOrDefault(emptyList()) }
            animeResults = a.await()?.first ?: emptyList()
            mangaResults = m.await()
        }
        loading = false
    }

    // voice recognition
    LaunchedEffect(initialVoice) {
        if (initialVoice && voice.isAvailable) {
            listening = true
            voice.start { result ->
                when {
                    result.error != null -> { voiceError = result.error; listening = false }
                    result.partial -> voiceText = result.text
                    else -> {
                        voiceText = result.text
                        listening = false
                        if (result.text.isNotBlank()) runSearch(result.text)
                    }
                }
            }
        }
        onVoiceConsumed()
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).windowInsetsPadding(WindowInsets.statusBars)) {
        // search bar (YouTube-style: back, rounded field, mic)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "←",
                color = MaterialTheme.colorScheme.onBackground, fontSize = 21.sp,
                modifier = Modifier.clickable { onBack() }.padding(10.dp),
            )
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search anime & manga", color = arcane.secondaryText, fontSize = 14.sp) },
                singleLine = true,
                shape = RoundedCornerShape(22.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { runSearch(query) }),
                modifier = Modifier.weight(1f).focusRequester(focus).height(52.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Color.Transparent,
                    unfocusedBorderColor = Color.Transparent,
                    focusedContainerColor = arcane.chipBg,
                    unfocusedContainerColor = arcane.chipBg,
                    cursorColor = YTRed,
                    focusedTextColor = MaterialTheme.colorScheme.onBackground,
                    unfocusedTextColor = MaterialTheme.colorScheme.onBackground,
                ),
            )
            Box(
                Modifier.size(40.dp).padding(start = 6.dp)
                    .clip(CircleShape)
                    .background(if (listening) YTRed else arcane.chipBg)
                    .clickable {
                        if (listening) {
                            voice.stop(); listening = false
                        } else if (voice.isAvailable) {
                            listening = true; voiceError = null
                            voice.start { result ->
                                when {
                                    result.error != null -> { voiceError = result.error; listening = false }
                                    result.partial -> voiceText = result.text
                                    else -> {
                                        voiceText = result.text
                                        listening = false
                                        if (result.text.isNotBlank()) runSearch(result.text)
                                    }
                                }
                            }
                        } else {
                            voiceError = "Voice search unavailable on this device"
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(if (listening) "◉" else "🎙", fontSize = 16.sp, color = if (listening) Color.White else MaterialTheme.colorScheme.onBackground)
            }
        }

        if (listening) {
            Text(
                "Listening… \"${voiceText ?: ""}\"",
                color = YTRed, fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
        }
        voiceError?.let {
            Text(
                it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
            )
        }

        if (query.isBlank()) {
            // history
            if (history.value.isNotEmpty()) {
                Text(
                    "Recent searches",
                    color = arcane.secondaryText, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
                history.value.take(12).forEach { h ->
                    Row(
                        Modifier.fillMaxWidth().clickable { runSearch(h.q) }
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("🕘", fontSize = 14.sp, color = arcane.secondaryText)
                        Text(
                            h.q,
                            color = MaterialTheme.colorScheme.onBackground,
                            fontSize = 14.sp,
                            modifier = Modifier.padding(start = 12.dp),
                        )
                    }
                }
            }
        } else if (loading && animeResults.isEmpty() && mangaResults.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = YTRed)
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                if (animeResults.isNotEmpty()) {
                    item {
                        Text(
                            "Anime",
                            color = MaterialTheme.colorScheme.onBackground,
                            fontSize = 15.sp, fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        )
                    }
                }
                items(animeResults.size) { i ->
                    val m = animeResults[i]
                    Row(
                        Modifier.fillMaxWidth().clickable { onOpenAnime(m.id, 1) }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        Box(
                            Modifier.width(120.dp).aspectRatio(16f / 9f)
                                .clip(RoundedCornerShape(8.dp)),
                        ) {
                            AsyncImage(
                                model = m.coverImage.best(),
                                contentDescription = m.title.display(),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize().background(arcane.chipBg),
                            )
                        }
                        Column(Modifier.padding(start = 12.dp)) {
                            Text(
                                m.title.display(),
                                color = MaterialTheme.colorScheme.onBackground,
                                fontSize = 14.sp, fontWeight = FontWeight.Medium,
                                maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                listOfNotNull(
                                    m.format?.lowercase()?.replaceFirstChar { it.uppercase() },
                                    m.episodes?.let { "$it ep" },
                                    m.averageScore?.let { "$it%" },
                                ).joinToString(" • "),
                                color = arcane.secondaryText, fontSize = 12.sp,
                            )
                        }
                    }
                }
                if (mangaResults.isNotEmpty()) {
                    item {
                        Text(
                            "Manga",
                            color = MaterialTheme.colorScheme.onBackground,
                            fontSize = 15.sp, fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        )
                    }
                }
                item {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    ) {
                        androidx.compose.foundation.lazy.LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(mangaResults.size) { i ->
                                val md = mangaResults[i]
                                PosterCard(
                                    title = md.title,
                                    cover = md.coverUrl,
                                    subtitle = md.year?.toString() ?: "",
                                    onClick = { onOpenManga(md.id) },
                                )
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(20.dp)) }
            }
        }
    }
}
