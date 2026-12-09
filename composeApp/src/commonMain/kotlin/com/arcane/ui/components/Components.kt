package com.arcane.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import com.arcane.core.theme.LocalArcaneColors

/**
 * Shared catalog components — YouTube-style cards, rails and chips
 * (16:9 thumbnails, two-line titles, grey metadata).
 */

@Composable
fun AnimeCard(
    id: Int,
    title: String,
    cover: String,
    subtitle: String = "",
    badge: String = "",
    progressEp: Int? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: androidx.compose.ui.unit.Dp = 156.dp,
) {
    val arcane = LocalArcaneColors.current
    Column(
        modifier
            .width(width)
            .clickable { onClick() },
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)),
        ) {
            AsyncImage(
                model = cover,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().background(arcane.chipBg),
            )
            if (badge.isNotEmpty()) {
                Text(
                    badge,
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .background(Color(0xCC000000), RoundedCornerShape(4.dp))
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                )
            }
            progressEp?.let {
                Text(
                    "EP $it",
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.BottomStart)
                        .padding(6.dp)
                        .background(Color(0xCC000000), RoundedCornerShape(4.dp))
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                )
            }
        }
        Text(
            title,
            color = MaterialTheme.colorScheme.onBackground,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            lineHeight = 16.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp),
        )
        if (subtitle.isNotEmpty()) {
            Text(
                subtitle,
                color = arcane.secondaryText,
                fontSize = 12.sp,
                lineHeight = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

/** Poster card (anime list / manga grid). */
@Composable
fun PosterCard(
    title: String,
    cover: String,
    subtitle: String = "",
    score: String = "",
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: androidx.compose.ui.unit.Dp = 116.dp,
) {
    val arcane = LocalArcaneColors.current
    Column(
        modifier.width(width).clickable { onClick() },
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(10.dp)),
        ) {
            AsyncImage(
                model = cover,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().background(arcane.chipBg),
            )
            if (score.isNotEmpty()) {
                Text(
                    "★ $score",
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.TopEnd)
                        .padding(6.dp)
                        .background(Color(0xCC000000), RoundedCornerShape(4.dp))
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                )
            }
        }
        Text(
            title,
            color = MaterialTheme.colorScheme.onBackground,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            lineHeight = 15.5.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 7.dp),
        )
        if (subtitle.isNotEmpty()) {
            Text(
                subtitle,
                color = arcane.secondaryText,
                fontSize = 11.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Horizontal rail with an optional header row (YouTube shelf). */
@Composable
fun Rail(
    header: String? = null,
    onHeaderAction: (() -> Unit)? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val arcane = LocalArcaneColors.current
    Column {
        if (header != null) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    header,
                    color = MaterialTheme.colorScheme.onBackground,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.weight(1f))
                onHeaderAction?.let {
                    Text(
                        "See all",
                        color = arcane.secondaryText,
                        fontSize = 13.sp,
                        modifier = Modifier.clickable { it() }.padding(4.dp),
                    )
                }
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        ) {
            content()
        }
        Spacer(Modifier.height(8.dp))
    }
}

/** Filter chip (YouTube chips row). */
@Composable
fun FilterChip2(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val arcane = LocalArcaneColors.current
    Box(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) arcane.chipSelectedBg else arcane.chipBg)
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        Text(
            label,
            color = if (selected) {
                if (arcane.isDark) Color.Black else Color.White
            } else MaterialTheme.colorScheme.onBackground,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

/** Chips row — horizontally scrollable. */
@Composable
fun ChipsRow(
    chips: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
) {
    androidx.compose.foundation.lazy.LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        items(chips.size) { i ->
            FilterChip2(chips[i], chips[i] == selected) { onSelect(chips[i]) }
        }
    }
}

/** Progress row (Continue watching) — wide thumbnail + progress bar. */
@Composable
fun ContinueRow(
    title: String,
    cover: String,
    episode: Int,
    pct: Float,
    timeLeft: String,
    onClick: () -> Unit,
) {
    val arcane = LocalArcaneColors.current
    Row(
        Modifier.fillMaxWidth().clickable { onClick() }.padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.width(150.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)),
        ) {
            AsyncImage(
                model = cover,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().background(arcane.chipBg),
            )
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp)
                    .background(Color(0x66FFFFFF)),
            ) {
                Box(
                    Modifier.fillMaxHeight().fillMaxWidth(pct.coerceIn(0f, 1f))
                        .background(com.arcane.core.theme.YTRed),
                )
            }
        }
        Column(Modifier.padding(start = 12.dp)) {
            Text(
                title,
                color = MaterialTheme.colorScheme.onBackground,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "Episode $episode • $timeLeft left",
                color = arcane.secondaryText,
                fontSize = 12.5.sp,
            )
        }
    }
}

/** Section divider. */
@Composable
fun Divider2() {
    Box(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
            .height(1.dp).background(MaterialTheme.colorScheme.outlineVariant),
    )
}
