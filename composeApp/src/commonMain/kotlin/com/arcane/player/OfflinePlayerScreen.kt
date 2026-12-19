package com.arcane.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.arcane.core.store.DownloadItem

/**
 * Offline player — plays a downloaded episode straight from device storage
 * (the ARCANE v2 engine bundle: local .m3u8 playlist for HLS downloads or a
 * single .mp4 file for progressive ones). Same YouTube-identical gestures,
 * controls and settings as the online player — ONE shared YouTubePlayer.
 */
@Composable
fun OfflinePlayerScreen(
    item: DownloadItem,
    onBack: () -> Unit,
) {
    val engine = remember { createPlayerEngine() }

    DisposableEffect(Unit) {
        onDispose { engine.release() }
    }

    LaunchedEffect(item.id) {
        val path = item.filePath
        if (path.isNotEmpty()) {
            val url = if (path.startsWith("file://")) path else "file://$path"
            val type = when (item.kind) {
                "hls" -> "hls"
                "file" -> "mp4"
                "audio" -> "hls"          // local audio playlist bundle
                else -> item.type.ifEmpty { "hls" }
            }
            engine.setSource(
                PlayerSource(
                    url = url,
                    type = type,
                    autoplay = true,
                    startPositionMs = 0,
                    title = item.title,
                    episodeLabel = item.episodeTitle.ifEmpty { "Episode ${item.episode}" },
                ),
            )
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        YouTubePlayer(
            engine = engine,
            host = offlineHostFor(item, engine, onBack),
            modifier = Modifier.fillMaxSize(),
        )
    }
}

private fun offlineHostFor(
    item: DownloadItem,
    engine: PlayerEngine,
    onBack: () -> Unit,
): PlayerHost = object : PlayerHost {
    override fun onBack() = onBack()
    override fun onNextEpisode() {}
    override fun onPrevEpisode() {}
    override fun hasNext(): Boolean = false
    override fun hasPrev(): Boolean = false
    override fun introWindow(): Pair<Long, Long>? = null
    override fun outroWindow(): Pair<Long, Long> = Pair(0, 0)
    override fun onProgressSave(positionMs: Long, durationMs: Long) {}
    override fun onEpisodeEnded() {}
    override fun serverLabel(): String = "Offline"
    override fun onServersClicked() {}
    override fun episodeLabel(): String = item.episodeTitle.ifEmpty { "Episode ${item.episode}" }
    override fun title(): String = item.title
    override fun onQualityPicked(q: String) {}
    override fun onPipEntered() {}
    // local file: no like/share/comments targets — the engagement rail and
    // the "More videos" tray stay off (YouTube's downloads player hides them too)
    override fun railActions(): Boolean = false
    override fun nextEpisodeThumb(): String = ""
}
