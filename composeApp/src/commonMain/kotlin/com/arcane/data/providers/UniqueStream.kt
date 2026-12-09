package com.arcane.data.providers

import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

/**
 * AnimeStream lane (anime.uniquestream.net) — native port of
 * lib/server/uniquestream.ts — public API v1. The media id is cached under
 * `usq:media:<content_id>` exactly like the TS lane (the server-side proxy
 * consumed it for HLS key unwrapping; the lane itself never touches crypto —
 * preserving the cache contract keeps downstream consumers compatible).
 */
object UniqueStream {

    private const val USQ_BASE = "https://anime.uniquestream.net"

    /** Locale → readable label (same table as the TS lane). */
    private val USQ_LOCALE_LABELS: Map<String, String> = mapOf(
        "en-US" to "English",
        "es-419" to "Spanish (Latin America)",
        "es-ES" to "Spanish (Spain)",
        "pt-BR" to "Portuguese (Brazil)",
        "fr" to "French",
        "fr-FR" to "French",
        "de-DE" to "German",
        "it-IT" to "Italian",
        "ar-SA" to "Arabic",
        "ru-RU" to "Russian",
        "zh-CN" to "Chinese (Simplified)",
        "zh-HK" to "Chinese (Traditional)",
        "th-TH" to "Thai",
        "id-ID" to "Indonesian",
        "ms-MY" to "Malay",
        "vi-VN" to "Vietnamese",
        "pl-PL" to "Polish",
        "hi-IN" to "Hindi",
        "ta-TA" to "Tamil",
        "ta-IN" to "Tamil",
        "te-IN" to "Telugu",
    )

    private fun JsonObject.usqStr(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.usqArr(key: String): JsonArray? = this[key] as? JsonArray

    private fun JsonObject.usqObj(key: String): JsonObject? = this[key] as? JsonObject

    private data class UsqSeason(
        val contentId: String,
        val seasonNumber: Int?,
        val malId: Int?,
        val episodeCount: Int?,
    )

    private data class UsqEpisode(val contentId: String, val episodeNumber: Double, val isClip: Boolean)

    private data class UsqIds(val seriesId: String, val seasonId: String, val seasons: List<UsqSeason>)

    private fun usqParseSeasons(arr: JsonArray): List<UsqSeason> =
        arr.mapNotNull { it as? JsonObject }.map { s ->
            UsqSeason(
                contentId = s.usqStr("content_id") ?: "",
                seasonNumber = (s["season_number"] as? JsonPrimitive)?.intOrNull,
                malId = (s["mal_id"] as? JsonPrimitive)?.intOrNull,
                episodeCount = (s["episode_count"] as? JsonPrimitive)?.intOrNull,
            )
        }

    private fun JsonObject.usqToEpisode(): UsqEpisode? {
        val cid = usqStr("content_id")?.takeIf { it.isNotEmpty() } ?: return null
        val num = (this["episode_number"] as? JsonPrimitive)?.doubleOrNull ?: return null
        val clip = (this["is_clip"] as? JsonPrimitive)?.booleanOrNull ?: false
        return UsqEpisode(contentId = cid, episodeNumber = num, isClip = clip)
    }

    /** Public API v1 — throws when the lane is down (mirrors the TS api()). */
    private suspend fun usqApi(path: String): JsonElement {
        val raw = withTimeoutOrNull(12_000L) {
            cfJsonGet(
                "$USQ_BASE/api/v1/$path",
                headers = chromeHeaders(
                    extra = mapOf("Accept" to "application/json, text/plain, */*"),
                    referer = "$USQ_BASE/",
                ),
                timeoutMs = 12_000L,
            )
        }
        if (raw.isNullOrEmpty()) throw IllegalStateException("uniquestream unavailable")
        return runCatching { Json.parseToJsonElement(raw) }
            .getOrElse { throw IllegalStateException("uniquestream unavailable") }
    }

    private suspend fun usqMatchSeries(titles: List<String>, malId: Int?): UsqIds? {
        for (title in titles) {
            if (title.isEmpty()) continue
            runCatching {
                val result = usqApi("search?query=${urlEncode(title)}")
                val series = (result as? JsonObject)?.usqArr("series") ?: JsonArray(emptyList())
                var best: JsonObject? = null
                var bestScore = Double.NEGATIVE_INFINITY
                for (sEl in series) {
                    val s = sEl as? JsonObject ?: continue
                    val score = bestSimilarity(s.usqStr("title") ?: "", titles)
                    if (best == null || score > bestScore) {
                        best = s
                        bestScore = score
                    }
                }
                val bestSeries = best
                if (bestSeries == null || bestScore < 0.8) return@runCatching
                // the search payload lists series WITHOUT seasons — the season
                // list lives on the series-detail endpoint (that omission
                // silently emptied this lane once: season?.content_id was
                // always undefined)
                var seasons = usqParseSeasons(bestSeries.usqArr("seasons") ?: JsonArray(emptyList()))
                runCatching {
                    val detail = usqApi("series/${bestSeries.usqStr("content_id") ?: ""}")
                    val detailSeasons = (detail as? JsonObject)?.usqArr("seasons")
                    if (detailSeasons != null && detailSeasons.isNotEmpty()) {
                        seasons = usqParseSeasons(detailSeasons)
                    }
                }
                val ordered = seasons.sortedBy { it.seasonNumber ?: 0 }
                val season = (if (malId != null) ordered.firstOrNull { it.malId == malId } else null)
                    ?: ordered.firstOrNull()
                val seriesId = bestSeries.usqStr("content_id")?.takeIf { it.isNotEmpty() } ?: return@runCatching
                if (season != null && season.contentId.isNotEmpty()) {
                    return UsqIds(seriesId = seriesId, seasonId = season.contentId, seasons = ordered)
                }
            }
        }
        return null
    }

    suspend fun servers(titles: List<String>, ep: Int, dub: Boolean, idMal: Int?): List<ResolvedServer> {
        val cacheKey = "usq:${titles.joinToString("|").take(80)}:$ep:${if (dub) "d" else "s"}"
        (cacheGet(cacheKey) as? List<ResolvedServer>)?.let { return it }
        return runCatching {
            val ids = usqMatchSeries(titles, idMal) ?: return@runCatching emptyList<ResolvedServer>()
            val seasons = ids.seasons
            // episode numbering is GLOBAL across seasons (season titles read
            // "East Blue (1-61)", "Alabasta (62-135)") — start at the season
            // whose cumulative range contains the requested episode, then
            // walk forward
            var startIdx = 0
            var acc = 0
            for (i in seasons.indices) {
                val count = seasons[i].episodeCount ?: 0
                if (ep <= acc + count) {
                    startIdx = i
                    break
                }
                acc += count
                startIdx = i
            }
            val episodes = mutableListOf<UsqEpisode>()
            var found: UsqEpisode? = null
            outer@ for (si in startIdx until minOf(seasons.size, startIdx + 3)) {
                val seasonId = seasons.getOrNull(si)?.contentId?.takeIf { it.isNotEmpty() } ?: ids.seasonId
                for (page in 1..30) {
                    val batchArr = usqApi("season/$seasonId/episodes?page=$page&limit=20&order_by=asc") as? JsonArray
                        ?: throw IllegalStateException("uniquestream unavailable")
                    val parsed = batchArr.mapNotNull { (it as? JsonObject)?.usqToEpisode() }
                    for (e in parsed) if (!e.isClip) episodes.add(e)
                    val hit = parsed.firstOrNull { it.episodeNumber == ep.toDouble() }
                    if (hit != null) {
                        found = hit
                        break@outer
                    }
                    if (batchArr.size < 20) break
                }
            }
            val target = found ?: episodes.firstOrNull { it.episodeNumber == ep.toDouble() }
                ?: return@runCatching emptyList<ResolvedServer>()
            val lang = if (dub) "en-US" else "ja-JP"
            val mediaObj = usqApi("episode/${target.contentId}/media/dash/$lang") as? JsonObject
                ?: return@runCatching emptyList<ResolvedServer>()
            val hls = mediaObj.usqObj("hls")
            val locale = hls?.usqStr("locale")
            val playlist = hls?.usqStr("playlist")
            val mediaId = mediaObj.usqStr("media_id")
            if (locale != lang || playlist.isNullOrEmpty() || mediaId.isNullOrEmpty()) {
                return@runCatching emptyList<ResolvedServer>()
            }
            val subtitles = (hls?.usqArr("subtitles") ?: JsonArray(emptyList()))
                .mapNotNull { sEl ->
                    val s = sEl as? JsonObject ?: return@mapNotNull null
                    val url = s.usqStr("url")?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                    val language = s.usqStr("language")
                    val label = USQ_LOCALE_LABELS[language ?: ""]
                        ?: language?.takeIf { it.isNotEmpty() }
                        ?: "Subtitle"
                    SubTrack(label = label, url = url)
                }
            val servers = listOf(
                ResolvedServer(
                    id = "usq:${target.contentId}:$lang",
                    label = "AnimeStream ${if (dub) "Dub" else "Sub"}",
                    group = "AnimeStream",
                    quality = "auto",
                    url = playlist,
                    type = "hls",
                    validated = false,
                    headers = mapOf("User-Agent" to PROVIDER_UA, "Referer" to "$USQ_BASE/"),
                    subtitles = subtitles,
                    meta = mapOf("usq" to target.contentId),
                ),
            )
            // media id cached under usq:media:<content_id> (10 min) — same
            // key the TS lane exposes for the proxy's HLS key unwrapping
            cacheSet("usq:media:${target.contentId}", mediaId, 600 * 1000L)
            if (servers.isNotEmpty()) cacheSet(cacheKey, servers, 300 * 1000L)
            servers
        }.getOrDefault(emptyList())
    }
}
