package com.arcane.features

import com.arcane.core.net.Http
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Return YouTube Dislike + DeArrow clients and clean-link helpers.
 *
 * RYD serves dislike counts for YouTube-keyed videos (with optional vote
 * submission); DeArrow serves community titles/thumbnails from the
 * sponsor.ajay.app branding API. Both activate when the content carries a
 * YouTube video key — otherwise the watch page simply hides the extras.
 */
object RydApi {
    private val JSON = Json { ignoreUnknownKeys = true; isLenient = true }

    @Serializable
    private data class Votes(
        val likes: Long = 0,
        val dislikes: Long = 0,
        val viewCount: Long = 0,
    )

    data class Counts(val likes: Long, val dislikes: Long)

    /** Dislike/like counts for a video (empty counts on any failure). */
    suspend fun votes(videoId: String): Counts {
        if (videoId.isBlank()) return Counts(0, 0)
        return runCatching {
            val body = Http.text("https://returnyoutubedislikeapi.com/votes?videoId=$videoId", timeoutMs = 10_000)
            val v = JSON.decodeFromString(Votes.serializer(), body)
            Counts(v.likes, v.dislikes)
        }.getOrDefault(Counts(0, 0))
    }

    /** Submit this device's vote (fire-and-forget, disabled unless opted in). */
    suspend fun submitVote(videoId: String, liked: Boolean) {
        if (videoId.isBlank()) return
        runCatching {
            Http.post(
                "https://returnyoutubedislikeapi.com/votes?videoId=$videoId&userID=${SponsorBlockApi.deviceId()}",
                body = """{"likeCount":${if (liked) 1 else 0},"dislikeCount":${if (liked) 0 else 1}}""",
                timeoutMs = 8_000,
            )
        }
    }
}

object DeArrowApi {
    private val JSON = Json { ignoreUnknownKeys = true; isLenient = true }

    @Serializable
    private data class BrandingEntry(
        val title: String? = null,
        val originalTitle: String? = null,
        val videoID: String? = null,
        val thumbnail: String? = null,
        val originalThumbnail: String? = null,
        val locked: Int = 0,
    )

    @Serializable
    private data class BrandingStatus(val randomTime: Double? = null)

    data class Branding(val title: String?, val thumbnail: String?)

    /** Community title/thumbnail for a video (nulls when none / opt-out). */
    suspend fun branding(videoId: String): Branding {
        if (videoId.isBlank()) return Branding(null, null)
        return runCatching {
            val body = Http.text("https://sponsor.ajay.app/api/branding?videoID=$videoId", timeoutMs = 10_000)
            val arr = JSON.decodeFromString(
                kotlinx.serialization.builtins.ListSerializer(BrandingEntry.serializer()),
                body,
            )
            val entry = arr.firstOrNull()
            Branding(
                title = entry?.title?.takeIf { it.isNotBlank() },
                thumbnail = entry?.thumbnail?.takeIf { it.isNotBlank() },
            )
        }.getOrDefault(Branding(null, null))
    }
}

/**
 * Clean-link + timestamped-share helpers (the ytkace "share at the current
 * time" + "clean copied links" feature). Share URLs use app deep links that
 * open the watch page directly.
 */
object VideoLinks {

    /** Tracking params stripped from copied links (yt/shortener/generic). */
    private val TRACKING_PARAMS = listOf(
        "si", "feature", "utm_source", "utm_medium", "utm_campaign", "utm_term",
        "utm_content", "fbclid", "gclid", "igshid", "mibextid", "source", "referrer",
    )

    /** Remove tracking parameters from a URL; returns the cleaned link. */
    fun clean(url: String): String {
        val trimmed = url.trim()
        if (!trimmed.contains('?')) return trimmed
        val (base, query) = trimmed.split('?', limit = 2)
        val kept = query.split('&')
            .filter { it.isNotBlank() }
            .filter { pair -> TRACKING_PARAMS.none { pair.lowercase().startsWith("$it=") } }
        return if (kept.isEmpty()) base else "$base?${kept.joinToString("&")}"
    }

    /** Watch-page deep link for an episode, optionally at a timestamp.
     *  arcane:// opens the app directly on both platforms (ytkace "open links
     *  directly"); the legacy https form is still accepted by the router. */
    fun watchLink(mediaId: Int, episode: Int, atSec: Double? = null): String {
        val t = atSec?.takeIf { it > 0.5 }
        val base = "arcane://watch?v=$mediaId&ep=$episode"
        return if (t != null) "$base&t=${t.toInt()}" else base
    }

    /** Share text — "Title · EP label" + the timestamped link. */
    fun shareText(title: String, epLabel: String, mediaId: Int, episode: Int, atSec: Double? = null): String {
        val head = if (epLabel.isNotBlank()) "$title · $epLabel" else title
        return "$head\n${watchLink(mediaId, episode, atSec)}"
    }
}
