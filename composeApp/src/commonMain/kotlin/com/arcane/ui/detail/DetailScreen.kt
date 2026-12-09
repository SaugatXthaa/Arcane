@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.arcane.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.arcane.core.store.ListStatus
import com.arcane.core.store.Lists
import com.arcane.core.store.LocalListEntry
import com.arcane.core.store.nowMs
import com.arcane.core.theme.LocalArcaneColors
import com.arcane.data.anilist.Media
import com.arcane.data.anilist.fetchMedia
import com.arcane.ui.components.CoverAvatar
import com.arcane.ui.components.LocalToast
import com.arcane.ui.components.PageHeader
import com.arcane.ui.components.WebBottomSheet
import com.arcane.ui.components.WebIcon

/**
 * ANIME DETAIL — 1:1 port of app/anime/[id]/AnimeClient.tsx.
 * Full-screen route: Column { PageHeader(anime title, onBack); scrollable body }.
 * Banner (220dp, bottom bg-gradient) → hero cover pulled up over the banner
 * (-mt-20) → meta → Play/Save/Share pills → 4-card stats grid → Synopsis +
 * genre chips → Characters grid → "Where to watch (official)" → "More like
 * this" recommendations. Save pill = web SaveToList (6 statuses + remove).
 */

/** web getMediaDetail externalLinks allowlist — official streaming sites only. */
private val OFFICIAL_SITES = setOf(
    "Crunchyroll", "Hulu", "Netflix", "Amazon Prime Video", "HIDIVE",
    "Disney Plus", "Bilibili TV", "YouTube",
)

/* ---------------- helpers (web lib/format.ts + AnimeClient ports) ---------------- */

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

/** web stripHtml (lib/anilist.ts) */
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

/** web episodeCount(d) */
private fun episodeTotal(m: Media): Int = when {
    m.format == "MOVIE" -> 1
    m.episodes != null -> m.episodes
    m.streamingEpisodes.isNotEmpty() -> m.streamingEpisodes.size
    m.nextAiringEpisode != null -> maxOf(1, m.nextAiringEpisode.episode - 1)
    else -> 12
}

/* ---------------- screen ---------------- */

@Composable
fun DetailScreen(mediaId: Int, onBack: () -> Unit, onOpenWatch: (Int, Int) -> Unit) {
    val arcane = LocalArcaneColors.current
    val toast = LocalToast.current
    var detail by remember { mutableStateOf<Media?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var nextEp by remember { mutableIntStateOf(1) }
    var entry by remember { mutableStateOf<LocalListEntry?>(null) }
    var listSheet by remember { mutableStateOf(false) }

    LaunchedEffect(mediaId) {
        detail = null
        error = null
        nextEp = 1
        val m = fetchMedia(mediaId)
        if (m == null) {
            error = "Failed to load"
            return@LaunchedEffect
        }
        detail = m
        // first unwatched episode from the local list progress (web AnimeClient)
        val e = Lists.get(m.id)
        if (e != null) {
            entry = e
            val cap = if (e.episodes > 0) e.episodes else e.progress + 1
            nextEp = minOf(cap, e.progress + 1).takeIf { it > 0 } ?: 1
        }
    }

    fun saveStatus(status: String) {
        val m = detail ?: return
        val now = nowMs()
        val next = entry?.copy(status = status, updatedAt = now)
            ?: LocalListEntry(
                mediaId = m.id,
                status = status,
                progress = 0,
                updatedAt = now,
                title = m.title.display(),
                cover = m.coverImage.best(),
                episodes = episodeTotal(m),
            )
        Lists.upsert(next)
        entry = next
        listSheet = false
        toast.show("Added to list")
    }

    fun removeFromList() {
        Lists.remove(mediaId)
        entry = null
        listSheet = false
        toast.show("Removed from list")
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(arcane.bg)
            .windowInsetsPadding(WindowInsets.statusBars),
    ) {
        PageHeader(detail?.title?.display() ?: "Details", onBack)

        val d = detail
        when {
            error != null -> {
                Box(
                    Modifier.fillMaxWidth().heightIn(min = 420.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        error ?: "Failed to load",
                        color = arcane.text,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            d == null -> DetailSkeleton()
            else -> DetailBody(
                media = d,
                nextEp = nextEp,
                entry = entry,
                onPlay = { onOpenWatch(mediaId, nextEp) },
                onSaveClick = { listSheet = true },
                onShare = { toast.show("Address copied to clipboard!") },
                onOpenWatch = onOpenWatch,
            )
        }
    }

    if (listSheet && detail != null) {
        ListStatusSheet(
            current = entry?.status,
            onSelect = { s -> saveStatus(s) },
            onRemove = { removeFromList() },
            onDismiss = { listSheet = false },
        )
    }
}

/* ---------------- body ---------------- */

@Composable
private fun DetailBody(
    media: Media,
    nextEp: Int,
    entry: LocalListEntry?,
    onPlay: () -> Unit,
    onSaveClick: () -> Unit,
    onShare: () -> Unit,
    onOpenWatch: (Int, Int) -> Unit,
) {
    val arcane = LocalArcaneColors.current
    val total = episodeTotal(media)
    val recs = (media.recommendations?.edges ?: emptyList())
        .mapNotNull { it.mediaRecommendation }
        .filter { it.isAdult != true }
        .take(8)
    val chars = (media.characters?.edges ?: emptyList())
        .mapNotNull { e ->
            val node = e.node ?: return@mapNotNull null
            val name = node.name?.full ?: return@mapNotNull null
            val sub = e.voiceActors.firstOrNull()?.node?.name?.full ?: e.role ?: ""
            Triple(name, node.image?.large ?: "", sub)
        }
        .take(12)
    val links = media.externalLinks
        .filter { it.site in OFFICIAL_SITES }
        .mapNotNull { l -> l.site?.let { it to (l.url ?: "") } }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        // banner (bannerImage || cover) + bottom gradient from bg
        Box(Modifier.fillMaxWidth().height(220.dp)) {
            AsyncImage(
                model = media.bannerImage ?: media.coverImage.best(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, arcane.bg))),
            )
        }

        // hero pulled up over the banner (web -mt-20)
        Column(
            Modifier
                .fillMaxWidth()
                .offset(y = (-80).dp)
                .padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier
                    .width(220.dp)
                    .aspectRatio(16f / 9f)
                    .shadow(elevation = 16.dp, shape = RoundedCornerShape(12.dp), ambientColor = Color.Black, spotColor = Color.Black)
                    .clip(RoundedCornerShape(12.dp))
                    .background(arcane.surface2),
            ) {
                AsyncImage(
                    model = media.coverImage.best(),
                    contentDescription = media.title.display(),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Text(
                media.title.display(),
                color = arcane.text,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 30.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 12.dp),
            )
            val meta = listOf(
                statusLabel(media.status).ifEmpty { "Unknown" },
                formatLabel(media.format),
                media.seasonYear?.toString() ?: "",
                "$total ${if (total > 1) "episodes" else "episode"}",
            ).filter { it.isNotEmpty() }.joinToString(" • ")
            Text(
                meta,
                color = arcane.text2,
                fontSize = 14.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 4.dp),
            )

            // action row — Play EP · Save to list · Share
            FlowRow(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    if (total > 1) "Play EP $nextEp" else "Play",
                    color = arcane.brandText,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(100.dp))
                        .background(arcane.brand)
                        .clickable { onPlay() }
                        .padding(horizontal = 24.dp, vertical = 10.dp),
                )
                Text(
                    entry?.let { ListStatus.label(it.status) } ?: "Add to list",
                    color = if (entry == null) arcane.bg else arcane.text,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(100.dp))
                        .background(if (entry == null) arcane.text else arcane.surface2)
                        .clickable { onSaveClick() }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                )
                Text(
                    "Share",
                    color = arcane.text,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(100.dp))
                        .background(arcane.surface)
                        .clickable { onShare() }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }
        }

        // stats grid (2×2 on phone)
        val stats = listOf(
            "Average score" to (media.averageScore?.let { "$it%" } ?: "—"),
            "Popularity" to (media.popularity?.let { compactNumber(it) } ?: "—"),
            "Favourites" to "—",
            "Studio" to (media.studios?.main()?.firstOrNull() ?: "—"),
        )
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(top = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            stats.chunked(2).forEach { rowStats ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    rowStats.forEach { (label, value) ->
                        Column(
                            Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(arcane.surface)
                                .padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(label, color = arcane.text2, fontSize = 14.sp)
                            Text(
                                value,
                                color = arcane.text,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                }
            }
        }

        // synopsis + genre chips
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 32.dp)) {
            Text("Synopsis", color = arcane.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(
                stripHtml(media.description).ifEmpty { "No synopsis available." },
                color = arcane.text2,
                fontSize = 14.sp,
                lineHeight = 23.sp,
                modifier = Modifier.padding(top = 12.dp),
            )
            if (media.genres.isNotEmpty()) {
                FlowRow(
                    Modifier.padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    media.genres.forEach { g ->
                        Text(
                            g,
                            color = arcane.text2,
                            fontSize = 11.sp,
                            modifier = Modifier
                                .clip(RoundedCornerShape(100.dp))
                                .background(arcane.surface2)
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }

        // characters (3-col grid, max 12)
        if (chars.isNotEmpty()) {
            Text(
                "Characters",
                color = arcane.text,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 16.dp).padding(top = 40.dp),
            )
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(top = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                chars.chunked(3).forEach { rowChars ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        rowChars.forEach { (name, image, sub) ->
                            Row(
                                Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(arcane.surface)
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CoverAvatar(image, size = 48.dp)
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        name,
                                        color = arcane.text,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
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

        // where to watch (official)
        if (links.isNotEmpty()) {
            Text(
                "Where to watch (official)",
                color = arcane.text,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 16.dp).padding(top = 40.dp),
            )
            FlowRow(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(top = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                links.forEach { (site, _) ->
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(100.dp))
                            .background(arcane.surface)
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("$site ↗", color = arcane.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.width(6.dp))
                        WebIcon("chevron-right", size = 14.dp, color = arcane.text2)
                    }
                }
            }
        }

        // more like this (2-col poster grid, max 8)
        if (recs.isNotEmpty()) {
            Text(
                "More like this",
                color = arcane.text,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 16.dp).padding(top = 40.dp),
            )
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(top = 16.dp)
                    .padding(bottom = 64.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                recs.chunked(2).forEach { rowRecs ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        rowRecs.forEach { r ->
                            Column(
                                Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onOpenWatch(r.id, 1) },
                            ) {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(2f / 3f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(arcane.surface2),
                                ) {
                                    AsyncImage(
                                        model = r.coverImage.best(),
                                        contentDescription = r.title.display(),
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                                Text(
                                    r.title.display(),
                                    color = arcane.text,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    lineHeight = 16.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 8.dp),
                                )
                                val sub = listOf(formatLabel(r.format), r.seasonYear?.toString() ?: "")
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
    }
}

/* ---------------- save-to-list sheet (web SaveToList dropdown) ---------------- */

@Composable
private fun ListStatusSheet(
    current: String?,
    onSelect: (String) -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    val arcane = LocalArcaneColors.current
    WebBottomSheet(visible = true, onDismiss = onDismiss, title = "Add to list") {
        ListStatus.ALL.forEach { s ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onSelect(s) }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(ListStatus.label(s), color = arcane.text, fontSize = 15.sp, modifier = Modifier.weight(1f))
                if (current == s) WebIcon("check", size = 16.dp, color = arcane.text)
            }
        }
        if (current != null) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .height(1.dp)
                    .background(arcane.line),
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onRemove() }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Text("Remove from list", color = arcane.text2, fontSize = 15.sp)
            }
        }
    }
}

/* ---------------- loading skeleton (web skeleton layout) ---------------- */

@Composable
private fun DetailSkeleton() {
    val arcane = LocalArcaneColors.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 16.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(224.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(arcane.chipBg),
        )
        Box(
            Modifier
                .align(Alignment.CenterHorizontally)
                .padding(top = 16.dp)
                .width(224.dp)
                .height(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(arcane.chipBg),
        )
        Box(
            Modifier
                .align(Alignment.CenterHorizontally)
                .padding(top = 12.dp)
                .width(256.dp)
                .height(16.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(arcane.chipBg),
        )
        Column(
            Modifier
                .fillMaxWidth()
                .padding(top = 40.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            repeat(3) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    repeat(2) {
                        Box(
                            Modifier
                                .weight(1f)
                                .aspectRatio(16f / 9f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(arcane.chipBg),
                        )
                    }
                }
            }
        }
    }
}
