package com.arcane.ui.mylist

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.clip
import com.arcane.core.store.Lists
import com.arcane.core.theme.LocalArcaneColors
import com.arcane.core.theme.YTRed
import com.arcane.ui.components.PosterCard

/**
 * My List — watching / planning / completed / paused / dropped with progress,
 * backed by local persistence (AniList sync when logged in).
 */

private val STATUS_TABS = listOf("Watching", "Planning", "Completed", "Paused", "Dropped")

@Composable
fun MyListScreen(
    onOpenAnime: (Int) -> Unit,
    onOpenManga: (String) -> Unit = {},
) {
    val arcane = LocalArcaneColors.current
    var tab by remember { mutableStateOf("Watching") }
    var entries by remember { mutableStateOf(Lists.all()) }

    LaunchedEffect(Unit) { entries = Lists.all() }

    val filtered = entries.filter { e ->
        when (tab) {
            "Watching" -> e.status == "watching" || e.status == "rewatching"
            else -> e.status == tab.lowercase()
        }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Text(
            "My List",
            color = MaterialTheme.colorScheme.onBackground,
            fontSize = 20.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        )
        Row(
            Modifier.padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            STATUS_TABS.forEach { t ->
                Box(
                    Modifier.clip(RoundedCornerShape(8.dp))
                        .background(if (tab == t) YTRed else arcane.chipBg)
                        .clickable { tab = t }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text(
                        t,
                        color = if (tab == t) Color.White else MaterialTheme.colorScheme.onBackground,
                        fontSize = 12.5.sp, fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))

        if (filtered.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "Your $tab list is empty.\nAdd titles from any watch page.",
                    color = arcane.secondaryText, fontSize = 14.sp, lineHeight = 20.sp,
                )
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(filtered.size) { i ->
                    val e = filtered[i]
                    Row(
                        Modifier.fillMaxWidth().clickable { onOpenAnime(e.mediaId) }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.width(64.dp).height(88.dp).clip(RoundedCornerShape(8.dp))) {
                            AsyncImage(
                                model = e.cover,
                                contentDescription = e.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize().background(arcane.chipBg),
                            )
                        }
                        Column(Modifier.padding(start = 12.dp).weight(1f)) {
                            Text(
                                e.title,
                                color = MaterialTheme.colorScheme.onBackground,
                                fontSize = 14.sp, fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            )
                            Text(
                                if (e.progress > 0) "Episode ${e.progress}" else "Not started",
                                color = arcane.secondaryText, fontSize = 12.sp,
                            )
                        }
                        Text(
                            "▶",
                            color = YTRed, fontSize = 18.sp,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}
