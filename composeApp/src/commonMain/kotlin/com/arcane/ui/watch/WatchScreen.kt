package com.arcane.ui.watch

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.arcane.core.store.DownloadItem
import com.arcane.core.store.Lists
import com.arcane.core.store.Progress
import com.arcane.core.store.Settings
import com.arcane.core.theme.LocalArcaneColors
import com.arcane.core.theme.YTRed
import com.arcane.data.anilist.Media
import com.arcane.data.anilist.fetchMedia
import com.arcane.data.providers.ResolvedServer
import com.arcane.data.providers.StreamsResult
import com.arcane.data.providers.StreamResolver
import com.arcane.data.providers.nextFallbackServer
import com.arcane.data.providers.pickPreferredServer
import com.arcane.downloads.DownloadManager
import com.arcane.player.ArcanePlayer
import com.arcane.player.PlayerEngine
import com.arcane.player.PlayerHost
import com.arcane.player.PlayerSource
import com.arcane.player.SubtitleInfo
import com.arcane.player.formatTime

/**
 * Watch page — player on top, YouTube-style description (collapsed 3 lines +
 * "...more" → expand in place with "Show less"), action row (save/download/
 * servers), episode list below. Auto-falls-back to the next server on errors.
 */

@Composable
fun WatchScreen(
    mediaId: Int,
    episode: Int,
    startAtMs: Long,
    onBack: () -> Unit,
    onOpenMedia: (Int) -> Unit,
) {
    val arcane = LocalArcaneColors.current
    var media by remember { mutableStateOf<Media?>(null) }
    var servers by remember { mutableStateOf<List<ResolvedServer>>(emptyList()) }
    var resolving by remember { mutableStateOf(true) }
    var currentServer by remember { mutableStateOf<ResolvedServer?>(null) }
    var failedIds by remember { mutableStateOf(setOf<String>()) }
    var showServers by remember { mutableStateOf(false) }
    var descExpanded by remember { mutableStateOf(false) }
    var currentEpisode by remember { mutableIntStateOf(episode) }
    var restartTick by remember { mutableIntStateOf(0) }
    // meetube DownloadPicker — "ask" quality preset opens the picker dialog
    var downloadPickerFor by remember { mutableStateOf<ResolvedServer?>(null) }

    fun queueDownload(s: ResolvedServer, quality: String) {
        DownloadManager.queue(
            DownloadItem(
                id = "dl-${mediaId}-${currentEpisode}-${com.arcane.core.store.nowMs()}",
                anilistId = mediaId,
                episode = currentEpisode,
                title = media?.title?.display() ?: "Anime $mediaId",
                cover = media?.coverImage?.best() ?: "",
                audio = s.audio ?: "sub",
                quality = quality,
                state = "queued",
                filePath = "",
                sourceUrl = s.url,
                type = s.type,
                headers = s.headers,
                createdAt = com.arcane.core.store.nowMs(),
                episodeTitle = "Episode $currentEpisode",
            ),
        )
    }
    val engine = remember { com.arcane.player.createPlayerEngine() }
    val settings = Settings.current

    // resolve media
    LaunchedEffect(mediaId) {
        media = runCatching { fetchMedia(mediaId) }.getOrNull()
    }

    // resolve streams for the episode
    LaunchedEffect(mediaId, currentEpisode, restartTick) {
        resolving = true
        val result = runCatching { StreamResolver.resolveAll(mediaId, currentEpisode) }.getOrNull()
        val list = result?.servers ?: emptyList()
        servers = StreamResolver.mergeFull(list)
        currentServer = pickPreferredServer(servers, settings.audioLang, settings.defaultServer)
        failedIds = emptySet()
        resolving = false
    }

    // feed the engine when the server changes
    LaunchedEffect(currentServer) {
        val s = currentServer ?: return@LaunchedEffect
        val saved = Progress.forEpisode(mediaId, currentEpisode)
        engine.setSource(
            PlayerSource(
                url = s.url,
                type = s.type,
                headers = s.headers,
                subtitles = s.subtitles.map { SubtitleInfo(it.label, it.url) },
                autoplay = true,
                startPositionMs = saved?.positionSec?.toLong()?.times(1000) ?: startAtMs,
                title = media?.title?.display() ?: "ARCANE",
                episodeLabel = "Episode $currentEpisode",
            ),
        )
    }

    // engine errors → auto fallback to the next server (debounced: one
    // fallback per error string to avoid churn loops)
    var lastErrorHandled by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(engine.state.value.error) {
        val err = engine.state.value.error ?: return@LaunchedEffect
        if (err == lastErrorHandled) return@LaunchedEffect
        lastErrorHandled = err
        val failed = currentServer?.id ?: return@LaunchedEffect
        failedIds = failedIds + failed
        val next = nextFallbackServer(servers, failedIds, failed, settings.audioLang)
        if (next != null && next.id != failed) {
            currentServer = next
        }
    }

    DisposableEffect(Unit) { onDispose { engine.release() } }

    val host = remember(engine, media, currentServer, servers, failedIds) {
        object : PlayerHost {
            override fun onBack() = onBack()
            override fun onNextEpisode() { currentEpisode += 1 }
            override fun onPrevEpisode() { if (currentEpisode > 1) currentEpisode -= 1 }
            override fun hasNext(): Boolean {
                val total = media?.episodes ?: return currentEpisode < 400
                return currentEpisode < total
            }
            override fun hasPrev(): Boolean = currentEpisode > 1
            override fun introWindow(): Pair<Long, Long>? =
                currentServer?.intro?.takeIf { it.end > it.start }?.let { (it.start * 1000L) to (it.end * 1000L) }
            override fun outroWindow(): Pair<Long, Long> =
                currentServer?.outro?.let { (it.start * 1000) to (it.end * 1000) } ?: (0L to 0L)
            override fun onProgressSave(positionMs: Long, durationMs: Long) {
                if (positionMs < 3000) return
                Progress.save(
                    com.arcane.core.store.WatchProgress(
                        anilistId = mediaId,
                        episode = currentEpisode,
                        positionSec = positionMs / 1000.0,
                        durationSec = durationMs / 1000.0,
                        updatedAt = com.arcane.core.store.nowMs(),
                        title = media?.title?.display() ?: "",
                        cover = media?.coverImage?.best() ?: "",
                        episodeTitle = "",
                        serverLabel = currentServer?.label ?: "",
                    ),
                )
                // mirror progress to the list entry
                Lists.get(mediaId)?.let { entry ->
                    Lists.upsert(entry.copy(progress = currentEpisode, updatedAt = com.arcane.core.store.nowMs()))
                }
            }
            override fun onEpisodeEnded() {
                if (Settings.current.autoplayNext && hasNext()) onNextEpisode()
            }
            override fun serverLabel(): String = currentServer?.label ?: "finding servers…"
            override fun onServersClicked() { showServers = true }
            override fun episodeLabel(): String = "Episode $currentEpisode"
            override fun title(): String = media?.title?.display() ?: "ARCANE"
            override fun onQualityPicked(q: String) = engine.setQuality(q)
            override fun onPipEntered() {}
        }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // player
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black)) {
            ArcanePlayer(engine = engine, host = host, modifier = Modifier.fillMaxSize())
            if (resolving) {
                Box(Modifier.fillMaxSize().background(Color(0x99000000)), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = YTRed)
                        Text(
                            "Finding servers…",
                            color = Color.White, fontSize = 13.sp,
                            modifier = Modifier.padding(top = 10.dp),
                        )
                    }
                }
            }
        }

        LazyColumn(Modifier.fillMaxSize()) {
            // description block (YouTube-style)
            item {
                DescriptionBlock(
                    media = media,
                    episode = currentEpisode,
                    expanded = descExpanded,
                    onToggle = { descExpanded = !descExpanded },
                    serverCount = servers.size,
                    onServers = { showServers = true },
                    onRefreshServers = { restartTick += 1 },
                    onDownload = {
                        currentServer?.let { s ->
                            val preset = com.arcane.core.store.Settings.current.downloadQuality
                            if (preset == "ask") {
                                downloadPickerFor = s
                            } else {
                                queueDownload(s, preset)
                            }
                        }
                    },
                    audioLang = settings.audioLang,
                    onAudioLang = { lang ->
                        Settings.update { it.copy(audioLang = lang) }
                        currentServer = pickPreferredServer(servers, lang, settings.defaultServer)
                    },
                )
            }

            // episodes
            item {
                val total = media?.episodes ?: 0
                if (total > 0) {
                    Text(
                        "Episodes",
                        color = MaterialTheme.colorScheme.onBackground,
                        fontSize = 16.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                }
            }
            item {
                val total = media?.episodes ?: 0
                if (total > 0) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                    ) {
                        items(total) { i ->
                            val ep = i + 1
                            val isCurrent = ep == currentEpisode
                            val watched = Progress.forEpisode(mediaId, ep)?.let { it.durationSec > 0 && it.positionSec / it.durationSec > 0.85 } ?: false
                            Box(
                                Modifier.size(if (isCurrent) 44.dp else 38.dp)
                                    .clip(androidx.compose.foundation.shape.CircleShape)
                                    .background(
                                        when {
                                            isCurrent -> YTRed
                                            watched -> MaterialTheme.colorScheme.surfaceVariant
                                            else -> arcane.chipBg
                                        },
                                    )
                                    .clickable { currentEpisode = ep },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "$ep",
                                    color = if (isCurrent) Color.White else MaterialTheme.colorScheme.onBackground,
                                    fontSize = 13.sp,
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                )
                            }
                        }
                    }
                }
            }

            // recommendations (relations)
            item {
                val recs = media?.recommendations?.edges?.mapNotNull { it.mediaRecommendation }.orEmpty()
                if (recs.isNotEmpty()) {
                    Text(
                        "Recommended for you",
                        color = MaterialTheme.colorScheme.onBackground,
                        fontSize = 16.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                    ) {
                        items(recs.size) { i ->
                            val r = recs[i]
                            com.arcane.ui.components.PosterCard(
                                title = r.title.display(),
                                cover = r.coverImage.best(),
                                score = r.averageScore?.toString() ?: "",
                                onClick = { onOpenMedia(r.id) },
                            )
                        }
                    }
                }
                Spacer(Modifier.height(30.dp))
            }
        }
    }

    // servers sheet
    if (showServers) {
        ServerSheet(
            servers = servers,
            currentId = currentServer?.id,
            onPick = { s -> failedIds = failedIds; currentServer = s; showServers = false },
            onClose = { showServers = false },
            audioLang = settings.audioLang,
        )
    }

    // meetube DownloadPicker — quality rows ("Ask each time" preset)
    if (downloadPickerFor != null) {
        val s = downloadPickerFor!!
        androidx.compose.ui.window.Dialog(onDismissRequest = { downloadPickerFor = null }) {
            Surface(
                color = Color(0xF2212121),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth().padding(16.dp),
            ) {
                Column(Modifier.padding(vertical = 8.dp)) {
                    Text(
                        "Download • Episode $currentEpisode",
                        color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    )
                    listOf(
                        "best" to "Best available",
                        "1080p" to "1080p",
                        "720p" to "720p",
                        "480p" to "480p",
                        "360p" to "360p",
                    ).forEach { (id, label) ->
                        Text(
                            label,
                            color = Color.White, fontSize = 14.sp,
                            modifier = Modifier.fillMaxWidth()
                                .clickable {
                                    downloadPickerFor = null
                                    queueDownload(s, id)
                                }
                                .padding(horizontal = 20.dp, vertical = 12.dp),
                        )
                    }
                }
            }
        }
    }
}

/* ---------------- description (YouTube-style, Show more) ---------------- */

@Composable
private fun DescriptionBlock(
    media: Media?,
    episode: Int,
    expanded: Boolean,
    onToggle: () -> Unit,
    serverCount: Int,
    onServers: () -> Unit,
    onRefreshServers: () -> Unit,
    onDownload: () -> Unit,
    audioLang: String,
    onAudioLang: (String) -> Unit,
) {
    val arcane = LocalArcaneColors.current
    val title = media?.title?.display() ?: "Loading…"
    val native = media?.title?.native
    val score = media?.averageScore?.let { "$it%" }
    val meta = listOfNotNull(
        score,
        media?.format?.lowercase()?.replaceFirstChar { it.uppercase() },
        media?.episodes?.let { "$it ep" },
        media?.studios?.main()?.firstOrNull(),
        media?.seasonYear?.toString(),
    ).joinToString(" • ")
    val htmlDesc = (media?.description ?: "")
        .replace(Regex("<br\\s*/?>"), "\n")
        .replace(Regex("</p>"), "\n\n")
        .replace(Regex("<[^>]+>"), "")
        .replace("&quot;", "\"")
        .replace("&#039;", "'")
        .replace("&amp;", "&")
        .trim()

    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text(
            title,
            color = MaterialTheme.colorScheme.onBackground,
            fontSize = 17.sp,
            fontWeight = FontWeight.Medium,
            lineHeight = 22.sp,
        )
        if (native != null && native != title) {
            Text(native, color = arcane.secondaryText, fontSize = 12.5.sp, modifier = Modifier.padding(top = 1.dp))
        }

        // collapsed meta + 3-line preview + "...more" (YouTube pattern)
        AnimatedVisibility(visible = !expanded, enter = fadeIn(), exit = fadeOut()) {
            Column(Modifier.clickable { onToggle() }.padding(top = 4.dp)) {
                Text(meta, color = arcane.secondaryText, fontSize = 12.5.sp)
                if (htmlDesc.isNotEmpty()) {
                    Text(
                        htmlDesc,
                        color = MaterialTheme.colorScheme.onBackground,
                        fontSize = 13.sp, lineHeight = 18.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
                Text(
                    "...more",
                    color = arcane.secondaryText,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
        }

        // expanded panel
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            Column(Modifier.padding(top = 6.dp)) {
                Text(meta, color = arcane.secondaryText, fontSize = 12.5.sp)
                if (htmlDesc.isNotEmpty()) {
                    Text(
                        htmlDesc,
                        color = MaterialTheme.colorScheme.onBackground,
                        fontSize = 13.sp, lineHeight = 18.sp,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                val genres = media?.genres.orEmpty()
                if (genres.isNotEmpty()) {
                    Text(
                        genres.joinToString("  "),
                        color = com.arcane.core.theme.YTBlue,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                Text(
                    "Show less",
                    color = arcane.secondaryText,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.clickable { onToggle() }.padding(top = 10.dp),
                )
            }
        }

        // action row
        Row(
            Modifier.fillMaxWidth().padding(top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val saved = Lists.get(media?.id ?: 0) != null
            ActionPill(
                label = if (saved) "✓ In My List" else "+ My List",
                filled = saved,
            ) {
                media?.let {
                    if (saved) Lists.remove(it.id) else Lists.upsert(
                        com.arcane.core.store.LocalListEntry(
                            mediaId = it.id,
                            status = "watching",
                            progress = episode,
                            updatedAt = com.arcane.core.store.nowMs(),
                            title = it.title.display(),
                            cover = it.coverImage.best(),
                        ),
                    )
                }
            }
            ActionPill("⤓ Download", filled = false) { onDownload() }
            ActionPill("⚡ Servers ($serverCount)", filled = false) { onServers() }
            ActionPill("↻ Refresh", filled = false) { onRefreshServers() }
        }

        // audio lane toggle
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("sub" to "SUB", "hardsub" to "HARDSUB", "dub" to "DUB").forEach { (lang, label) ->
                Box(
                    Modifier.clip(RoundedCornerShape(6.dp))
                        .background(if (audioLang == lang) YTRed else arcane.chipBg)
                        .clickable { onAudioLang(lang) }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                ) {
                    Text(
                        label,
                        color = if (audioLang == lang) Color.White else MaterialTheme.colorScheme.onBackground,
                        fontSize = 11.5.sp, fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

@Composable
private fun ActionPill(label: String, filled: Boolean, onClick: () -> Unit) {
    val arcane = LocalArcaneColors.current
    Text(
        label,
        color = if (filled) Color.White else MaterialTheme.colorScheme.onBackground,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(if (filled) YTRed else arcane.chipBg)
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 9.dp),
    )
}

/* ---------------- server picker ---------------- */

@Composable
private fun ServerSheet(
    servers: List<ResolvedServer>,
    currentId: String?,
    onPick: (ResolvedServer) -> Unit,
    onClose: () -> Unit,
    audioLang: String,
) {
    val arcane = LocalArcaneColors.current
    Box(Modifier.fillMaxSize().background(Color(0x99000000)).clickable { onClose() }) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
        ) {
            Column(Modifier.padding(vertical = 14.dp)) {
                Row(Modifier.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Servers", color = MaterialTheme.colorScheme.onBackground, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.weight(1f))
                    Text("✕", color = arcane.secondaryText, modifier = Modifier.clickable { onClose() }.padding(6.dp))
                }
                LazyColumn(Modifier.heightIn(max = 440.dp)) {
                    items(servers.size) { i ->
                        val s = servers[i]
                        val selected = s.id == currentId
                        Row(
                            Modifier.fillMaxWidth()
                                .background(if (selected) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent)
                                .clickable { onPick(s) }
                                .padding(horizontal = 18.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    s.label,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    fontSize = 14.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                )
                                Text(
                                    "${s.group} • ${s.type.uppercase()} • ${s.quality}",
                                    color = arcane.secondaryText, fontSize = 12.sp,
                                )
                            }
                            Text(
                                when (s.audio) {
                                    "dub" -> "DUB"
                                    "hardsub" -> "HARD"
                                    else -> "SUB"
                                },
                                color = if (s.audio == "dub") com.arcane.core.theme.YTBlue else arcane.secondaryText,
                                fontSize = 11.sp, fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        }
    }
}
