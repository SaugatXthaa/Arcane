package com.arcane.data.anilist

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.toLocalDateTime

/**
 * AniList GraphQL client — the ONLY catalog/metadata source (plus MAL IDs
 * surfaced through AniList itself). No TMDB, no IMDb.
 */

@Serializable
data class Title(val romaji: String? = null, val english: String? = null, val native: String? = null, val userPreferred: String? = null) {
    fun display(): String = english ?: romaji ?: userPreferred ?: native ?: "Untitled"
    fun preferred(): String = userPreferred ?: romaji ?: english ?: native ?: "Untitled"
}

@Serializable
data class CoverImage(val extraLarge: String? = null, val large: String? = null, val medium: String? = null, val color: String? = null) {
    fun best(): String = extraLarge ?: large ?: medium ?: ""
}

@Serializable
data class NextAiringEpisode(val airingAt: Long, val timeUntilAiring: Long, val episode: Int)

@Serializable
data class Media(
    val id: Int,
    val idMal: Long? = null,
    val title: Title = Title(),
    val coverImage: CoverImage = CoverImage(),
    val bannerImage: String? = null,
    val description: String? = null,
    val format: String? = null,
    val status: String? = null,
    val episodes: Int? = null,
    val duration: Int? = null,
    val chapters: Int? = null,
    val volumes: Int? = null,
    val genres: List<String> = emptyList(),
    val averageScore: Int? = null,
    val popularity: Int? = null,
    val season: String? = null,
    val seasonYear: Int? = null,
    val startDate: FuzzyDate? = null,
    val endDate: FuzzyDate? = null,
    val nextAiringEpisode: NextAiringEpisode? = null,
    val type: String? = null,
    val isAdult: Boolean? = null,
    val countryOfOrigin: String? = null,
    val studios: StudioConn? = null,
    val characters: CharacterConn? = null,
    val relations: RelationConn? = null,
    val recommendations: RecConn? = null,
    val streamingEpisodes: List<StreamingEpisode> = emptyList(),
    val externalLinks: List<ExternalLink> = emptyList(),
    val trailer: Trailer? = null,
    val tags: List<Tag> = emptyList(),
)

@Serializable
data class Tag(val name: String? = null, val rank: Int? = null, val isGeneralSpoiler: Boolean? = null)

@Serializable
data class Trailer(val id: String? = null, val site: String? = null, val thumbnail: String? = null)

@Serializable
data class ExternalLink(val url: String? = null, val site: String? = null, val type: String? = null, val language: String? = null, val color: String? = null, val icon: String? = null)

@Serializable
data class StreamingEpisode(val title: String? = null, val thumbnail: String? = null, val url: String? = null, val site: String? = null)

@Serializable
data class FuzzyDate(val year: Int? = null, val month: Int? = null, val day: Int? = null) {
    fun pretty(): String {
        if (year == null) return "TBA"
        val months = arrayOf("", "Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
        val m = if (month != null && month in 1..12) months[month] else null
        return listOfNotNull(day?.toString(), m, year.toString()).joinToString(" ")
    }
}

@Serializable
data class Studio(val name: String? = null)

@Serializable
data class StudioConn(val edges: List<StudioEdge> = emptyList()) {
    fun main(): List<String> = edges.filter { it.isMain == true }.mapNotNull { it.node?.name }.ifEmpty { edges.mapNotNull { it.node?.name } }
}

@Serializable
data class StudioEdge(val isMain: Boolean? = null, val node: Studio? = null)

@Serializable
data class CharacterName(val full: String? = null, val native: String? = null)

@Serializable
data class CharacterNode(val name: CharacterName? = null, val image: CoverImage? = null)

@Serializable
data class CharacterEdge(val node: CharacterNode? = null, val role: String? = null, val voiceActors: List<StaffNode> = emptyList())

@Serializable
data class StaffNode(val name: CharacterName? = null, val image: CoverImage? = null)

@Serializable
data class StaffEdge(val node: StaffNode? = null, val role: String? = null, val language: String? = null)

@Serializable
data class CharacterConn(val edges: List<CharacterEdge> = emptyList())

@Serializable
data class RelationEdge(val relationType: String? = null, val node: Media? = null)

@Serializable
data class RelationConn(val edges: List<RelationEdge> = emptyList())

@Serializable
data class RecConn(val edges: List<RecEdge> = emptyList())

@Serializable
data class RecEdge(val node: RecNode? = null)

@Serializable
data class RecNode(val rating: Int? = null, val mediaRecommendation: Media? = null)

@Serializable
data class PageMedia(val pageInfo: PageInfo? = null, val media: List<Media> = emptyList())

@Serializable
data class PageInfo(val total: Int = 0, val currentPage: Int = 1, val lastPage: Int = 1, val hasNextPage: Boolean = false)

@Serializable
data class AiringScheduleEdge(val airingAt: Long, val timeUntilAiring: Long, val episode: Int, val media: Media? = null)

@Serializable
data class SchedulePage(val pageInfo: PageInfo? = null, val airingSchedules: List<AiringScheduleEdge> = emptyList())

@Serializable
data class User(val id: Int, val name: String, val avatar: CoverImage? = null, val bannerImage: String? = null)

@Serializable
data class MediaListEntry(val id: Int, val status: String? = null, val progress: Int? = null, val score: Int? = null, val updatedAt: Long? = null)

@Serializable
data class MediaListCollection(val lists: List<ListGroup> = emptyList())

@Serializable
data class ListGroup(val name: String, val isCustomList: Boolean? = null, val entries: List<ListEntry> = emptyList())

@Serializable
data class ListEntry(val id: Int, val status: String? = null, val progress: Int? = null, val score: Double? = null, val updatedAt: Long? = null, val media: Media? = null)

/* ---------------------------------------------------------------- */

private val JSON = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

const val ANILIST_ENDPOINT = "https://graphql.anilist.co"
const val ANILIST_CLIENT_ID = "19915"

/** Bearer token (AniList OAuth) — set on login, persisted by the caller. */
var anilistToken: String? = null

private var requestCount = 0

/**
 * One POST-and-parse attempt. Returns the parsed JSON object or null when
 * the lane is unusable (network error, blocked/DNS-dead host, non-JSON
 * response such as a WAF challenge page).
 */
private suspend fun graphqlPost(url: String, body: String, headers: Map<String, String>, timeoutMs: Long): JsonObject? =
    runCatching {
        val text = com.arcane.core.net.Http.post(url, body, headers, timeoutMs = timeoutMs)
        JSON.parseToJsonElement(text).jsonObject
    }.getOrNull()

/**
 * AniList GraphQL — DIRECT first, then the deployed site's /api/anilist
 * relay (the exact lane the web app uses; its server-side fetch rides the
 * site's own DNS + network, immune to carrier blocks), then one more
 * direct attempt for transient failures. Returns the `data` object or
 * null only when every lane fails.
 */
suspend fun graphql(query: String, variables: JsonObject = JsonObject(emptyMap())): JsonObject? =
    withContext(Dispatchers.Default) {
        runCatching {
            val body = JSON.encodeToString(
                JsonObject.serializer(),
                JsonObject(mapOf("query" to JsonPrimitive(query), "variables" to variables)),
            )
            val headers = mutableMapOf(
                "Content-Type" to "application/json",
                "Accept" to "application/json",
            )
            anilistToken?.let { headers["Authorization"] = "Bearer $it" }

            val lanes: List<Pair<String, Long>> = listOf(
                ANILIST_ENDPOINT to 25_000L,
                "${com.arcane.core.net.SITE_ORIGIN}/api/anilist" to 25_000L,
                ANILIST_ENDPOINT to 18_000L,
            )
            var fallback: JsonObject? = null
            var result: JsonObject? = null
            for ((url, timeoutMs) in lanes) {
                val parsed = graphqlPost(url, body, headers, timeoutMs) ?: continue
                val data = parsed["data"]
                if (data != null && data is JsonObject) {
                    result = data
                    break
                }
                // a JSON error payload (rate limit, upstream hiccup) — remember
                // the direct answer but give the relay a chance too
                if (fallback == null) fallback = parsed
            }
            requestCount++
            result ?: fallback?.get("data")?.jsonObject
        }.getOrNull()
    }

private fun String.escapeJson(): String {
    val sb = StringBuilder()
    for (c in this) {
        when (c) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            else -> if (c.code < 32) {
                sb.append("\\u")
                val hex = c.code.toString(16)
                repeat(4 - hex.length) { sb.append('0') }
                sb.append(hex)
            } else sb.append(c)
        }
    }
    return sb.toString()
}

/* ---------------- media fields ---------------- */

private const val MEDIA_BASE = """
    id idMal format status episodes duration chapters volumes genres averageScore popularity season seasonYear countryOfOrigin isAdult type
    title { romaji english native userPreferred }
    coverImage { extraLarge large medium color }
    bannerImage description(asHtml: false)
"""

const val MEDIA_CARD = MEDIA_BASE + """
    studios(isMain: true) { edges { isMain node { name } } }
"""
const val MEDIA_FULL = MEDIA_BASE + """
    startDate { year month day } endDate { year month day }
    nextAiringEpisode { airingAt timeUntilAiring episode }
    studios(isMain: true) { edges { isMain node { name } } }
    characters(sort: ROLE, perPage: 12) { edges { role voiceActors(language: JAPANESE) { name { full } image { large } } node { name { full native } image { large } } } }
    relations { edges { relationType node { ... on Media { $MEDIA_BASE } } } }
    recommendations(sort: RATING_DESC, perPage: 10) { edges { node { rating mediaRecommendation { ... on Media { $MEDIA_BASE } } } } }
    streamingEpisodes { title thumbnail url site }
    externalLinks { url site type language color icon }
    trailer { id site thumbnail }
    tags { name rank isGeneralSpoiler }
"""

suspend fun fetchHomePage(page: Int = 1): HomeFeed {
    val q = """
      query (${"$"}season: MediaSeason, ${"$"}seasonYear: Int, ${"$"}nextSeason: MediaSeason, ${"$"}nextYear: Int, ${"$"}page: Int) {
        trending: Page(page: ${"$"}page, perPage: 24) { pageInfo { hasNextPage } media(type: ANIME, sort: TRENDING_DESC, isAdult: false) { $MEDIA_CARD } }
        popularThisSeason: Page(page: ${"$"}page, perPage: 24) { pageInfo { hasNextPage } media(season: ${"$"}season, seasonYear: ${"$"}seasonYear, type: ANIME, sort: POPULARITY_DESC, isAdult: false) { $MEDIA_CARD } }
        upcomingNextSeason: Page(page: ${"$"}page, perPage: 24) { pageInfo { hasNextPage } media(season: ${"$"}nextSeason, seasonYear: ${"$"}nextYear, type: ANIME, sort: POPULARITY_DESC, isAdult: false) { $MEDIA_CARD } }
        allTimePopular: Page(page: ${"$"}page, perPage: 24) { pageInfo { hasNextPage } media(type: ANIME, sort: POPULARITY_DESC, isAdult: false) { $MEDIA_CARD } }
        topRated: Page(page: ${"$"}page, perPage: 24) { pageInfo { hasNextPage } media(type: ANIME, sort: SCORE_DESC, isAdult: false) { $MEDIA_CARD } }
        ongoing: Page(page: ${"$"}page, perPage: 24) { pageInfo { hasNextPage } media(status: RELEASING, type: ANIME, sort: POPULARITY_DESC, isAdult: false) { $MEDIA_CARD } }
      }
    """
    val now = kotlinx.datetime.Clock.System.now().toLocalDateTime(kotlinx.datetime.TimeZone.currentSystemDefault())
    val (season, year) = seasonOf(now.monthNumber, now.year)
    val (ns, ny) = nextSeasonOf(season, year)
    val data = graphql(
        q,
        JsonObject(mapOf(
            "season" to JsonPrimitive(season),
            "seasonYear" to JsonPrimitive(year),
            "nextSeason" to JsonPrimitive(ns),
            "nextYear" to JsonPrimitive(ny),
            "page" to JsonPrimitive(page),
        )),
    ) ?: return HomeFeed()
    fun page(key: String): Pair<List<Media>, Boolean> {
        val obj = data[key]?.jsonObject ?: return emptyList<Media>() to false
        val media = obj["media"]?.jsonArray?.mapNotNull { e ->
            runCatching { JSON.decodeFromJsonElement(Media.serializer(), e.jsonObject) }.getOrNull()
        } ?: emptyList()
        val more = obj["pageInfo"]?.jsonObject?.get("hasNextPage")?.jsonPrimitive?.content?.toBoolean() ?: false
        return media to more
    }
    val (t, tMore) = page("trending")
    val (p, pMore) = page("popularThisSeason")
    val (u, uMore) = page("upcomingNextSeason")
    val (a, aMore) = page("allTimePopular")
    val (r, rMore) = page("topRated")
    val (o, oMore) = page("ongoing")
    return HomeFeed(trending = t, popularThisSeason = p, upcomingNextSeason = u, allTimePopular = a, topRated = r, ongoing = o)
}

@Serializable
data class HomeFeed(
    val trending: List<Media> = emptyList(),
    val popularThisSeason: List<Media> = emptyList(),
    val upcomingNextSeason: List<Media> = emptyList(),
    val allTimePopular: List<Media> = emptyList(),
    val topRated: List<Media> = emptyList(),
    val ongoing: List<Media> = emptyList(),
)

fun seasonOf(month: Int, year: Int): Pair<String, Int> = when (month) {
    1, 2, 3 -> "WINTER" to year
    4, 5, 6 -> "SPRING" to year
    7, 8, 9 -> "SUMMER" to year
    else -> "FALL" to year
}

fun nextSeasonOf(season: String, year: Int): Pair<String, Int> = when (season) {
    "WINTER" -> "SPRING" to year
    "SPRING" -> "SUMMER" to year
    "SUMMER" -> "FALL" to year
    else -> "WINTER" to year + 1
}

suspend fun searchAnime(
    query: String,
    page: Int = 1,
    genre: String? = null,
    season: String? = null,
    year: Int? = null,
    format: String? = null,
    sort: String = if (query.isBlank()) "POPULARITY_DESC" else "SEARCH_MATCH",
    status: String? = null,
): Pair<List<Media>, PageInfo> {
    val perPage = 30
    val q = """
      query (${"$"}page: Int, ${"$"}perPage: Int, ${"$"}search: String, ${"$"}genre: String, ${"$"}season: MediaSeason, ${"$"}seasonYear: Int, ${"$"}format: MediaFormat, ${"$"}sort: [MediaSort], ${"$"}status: MediaStatus, ${"$"}type: MediaType) {
        Page(page: ${"$"}page, perPage: ${"$"}perPage) {
          pageInfo { total currentPage lastPage hasNextPage }
          media(search: ${"$"}search, genre: ${"$"}genre, season: ${"$"}season, seasonYear: ${"$"}seasonYear, format: ${"$"}format, sort: ${"$"}sort, status: ${"$"}status, type: ${"$"}type, isAdult: false) { $MEDIA_CARD }
        }
      }
    """
    val vars = mutableMapOf<String, kotlinx.serialization.json.JsonElement>(
        "page" to JsonPrimitive(page),
        "perPage" to JsonPrimitive(perPage),
        "type" to JsonPrimitive("ANIME"),
        "sort" to kotlinx.serialization.json.JsonArray(listOf(JsonPrimitive(sort))),
    )
    if (query.isNotBlank()) vars["search"] = JsonPrimitive(query)
    genre?.let { vars["genre"] = JsonPrimitive(it) }
    season?.let { vars["season"] = JsonPrimitive(it) }
    year?.let { vars["seasonYear"] = JsonPrimitive(it) }
    format?.let { vars["format"] = JsonPrimitive(it) }
    status?.let { vars["status"] = JsonPrimitive(it) }
    val data = graphql(q, JsonObject(vars)) ?: return emptyList<Media>() to PageInfo()
    val pageObj = data["Page"]?.jsonObject ?: return emptyList<Media>() to PageInfo()
    val media = pageObj["media"]?.jsonArray?.mapNotNull { e ->
        runCatching { JSON.decodeFromJsonElement(Media.serializer(), e.jsonObject) }.getOrNull()
    } ?: emptyList()
    val info = runCatching { JSON.decodeFromJsonElement(PageInfo.serializer(), pageObj["pageInfo"]!!.jsonObject) }.getOrDefault(PageInfo())
    return media to info
}

suspend fun fetchMedia(id: Int, type: String = "ANIME"): Media? {
    val typeArg = if (type == "MANGA") "MANGA" else "ANIME"
    val q = """
      query (${"$"}id: Int, ${"$"}type: MediaType) {
        Media(id: ${"$"}id, type: ${"$"}type) { $MEDIA_FULL }
      }
    """
    val data = graphql(q, JsonObject(mapOf("id" to JsonPrimitive(id), "type" to JsonPrimitive(typeArg)))) ?: return null
    val m = data["Media"]?.jsonObject ?: return null
    return runCatching { JSON.decodeFromJsonElement(Media.serializer(), m) }.getOrNull()
}

/**
 * Batched media fetch — ONE graphql round-trip for up to 50 ids with the lean
 * fragment (base fields + relations, everything the Series list and the
 * franchise-chain walk need). Replaces the old per-hop fetchMedia() walks that
 * made the player's Series tab wait one network call per franchise entry.
 */
suspend fun fetchMediaBatch(ids: List<Int>, type: String = "ANIME"): List<Media> {
    if (ids.isEmpty()) return emptyList()
    val typeArg = if (type == "MANGA") "MANGA" else "ANIME"
    val q = """
      query (${"$"}ids: [Int], ${"$"}type: MediaType) {
        Page(page: 1, perPage: 50) {
          media(id_in: ${"$"}ids, type: ${"$"}type) {
            $MEDIA_BASE
            relations { edges { relationType node { ... on Media { $MEDIA_BASE } } } }
          }
        }
      }
    """
    val data = graphql(
        q,
        JsonObject(mapOf(
            "ids" to JsonArray(ids.map { JsonPrimitive(it) }),
            "type" to JsonPrimitive(typeArg),
        )),
    ) ?: return emptyList()
    val pageObj = data["Page"]?.jsonObject ?: return emptyList()
    return pageObj["media"]?.jsonArray?.mapNotNull { e ->
        runCatching { JSON.decodeFromJsonElement(Media.serializer(), e.jsonObject) }.getOrNull()
    } ?: emptyList()
}

/** Light media fetch used by the resolver (resolve.ts mediaLite). */
suspend fun mediaLite(id: Int): com.arcane.data.providers.MediaLite? {
    val cached = com.arcane.data.providers.cacheGet("mlite:$id") as? com.arcane.data.providers.MediaLite
    if (cached != null) return cached
    val q = """
      query (${"$"}id: Int) {
        Media(id: ${"$"}id, type: ANIME) { id idMal format seasonYear episodes title { romaji english native userPreferred } genres isAdult }
      }
    """
    val data = graphql(q, JsonObject(mapOf("id" to JsonPrimitive(id)))) ?: return null
    val m = data["Media"]?.jsonObject ?: return null
    val title = m["title"]?.jsonObject
    val lite = com.arcane.data.providers.MediaLite(
        id = m["id"]?.jsonPrimitive?.content?.toIntOrNull() ?: id,
        idMal = m["idMal"]?.let { if (it is JsonPrimitive && !it.isString) it.content.toLongOrNull()?.toInt() else null },
        format = m["format"]?.jsonPrimitive?.content,
        titleRomaji = title?.get("romaji")?.jsonPrimitive?.content ?: "",
        titleEnglish = title?.get("english")?.jsonPrimitive?.content,
        titlePreferred = title?.get("userPreferred")?.jsonPrimitive?.content,
        seasonYear = m["seasonYear"]?.let { if (it is JsonPrimitive && !it.isString) it.content.toIntOrNull() else null },
        episodes = m["episodes"]?.let { if (it is JsonPrimitive && !it.isString) it.content.toIntOrNull() else null },
        genres = m["genres"]?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList(),
    )
    com.arcane.data.providers.cacheSet("mlite:$id", lite, 24 * 60 * 60 * 1000L)
    return lite
}

/* ---------------- airing schedule (calendar) ---------------- */

suspend fun fetchWeekSchedule(startEpoch: Long, endEpoch: Long): List<AiringScheduleEdge> {
    val q = """
      query (${"$"}start: Int, ${"$"}end: Int, ${"$"}page: Int) {
        Page(page: ${"$"}page, perPage: 60) {
          pageInfo { hasNextPage lastPage }
          airingSchedules(airingAt_greater: ${"$"}start, airingAt_lesser: ${"$"}end, sort: TIME) { airingAt timeUntilAiring episode media { $MEDIA_CARD } }
        }
      }
    """
    val out = mutableListOf<AiringScheduleEdge>()
    var page = 1
    while (true) {
        val data = graphql(q, JsonObject(mapOf(
            "start" to JsonPrimitive(startEpoch),
            "end" to JsonPrimitive(endEpoch),
            "page" to JsonPrimitive(page),
        ))) ?: break
        val pageObj = data["Page"]?.jsonObject ?: break
        val edges = pageObj["airingSchedules"]?.jsonArray?.mapNotNull { e ->
            runCatching { JSON.decodeFromJsonElement(AiringScheduleEdge.serializer(), e.jsonObject) }.getOrNull()
        } ?: emptyList()
        out.addAll(edges)
        val hasNext = pageObj["pageInfo"]?.jsonObject?.get("hasNextPage")?.jsonPrimitive?.content?.toBoolean() ?: false
        if (!hasNext || edges.isEmpty() || page > 5) break
        page++
    }
    return out
}

/* ---------------- user lists (My List) ---------------- */

suspend fun fetchViewer(): User? {
    val q = "query { Viewer { id name avatar { large } bannerImage } }"
    val data = graphql(q) ?: return null
    val v = data["Viewer"]?.jsonObject ?: return null
    return runCatching { JSON.decodeFromJsonElement(User.serializer(), v) }.getOrNull()
}

/** Next airing episode for one media (notifications bell, web getNextAiringFor). */
suspend fun nextAiringFor(mediaId: Int): NextAiringEpisode? {
    val cached = com.arcane.data.providers.cacheGet("naired:$mediaId") as? NextAiringEpisode
    if (cached != null) return cached
    val q = """
      query (${"$"}id: Int) {
        Media(id: ${"$"}id, type: ANIME) { nextAiringEpisode { airingAt timeUntilAiring episode } }
      }
    """
    val data = graphql(q, JsonObject(mapOf("id" to JsonPrimitive(mediaId)))) ?: return null
    val m = data["Media"]?.jsonObject ?: return null
    val na = m["nextAiringEpisode"] ?: return null
    val ep = runCatching { JSON.decodeFromJsonElement(NextAiringEpisode.serializer(), na.jsonObject) }.getOrNull() ?: return null
    com.arcane.data.providers.cacheSet("naired:$mediaId", ep, 10 * 60 * 1000L)
    return ep
}

suspend fun fetchMediaListCollection(userId: Int, type: String = "ANIME"): MediaListCollection {
    val q = """
      query (${"$"}userId: Int, ${"$"}type: MediaType) {
        MediaListCollection(userId: ${"$"}userId, type: ${"$"}type, sort: UPDATED_TIME_DESC) {
          lists { name isCustomList entries { id status progress score(format: POINT_100) updatedAt media { $MEDIA_CARD } } }
        }
      }
    """
    val data = graphql(q, JsonObject(mapOf("userId" to JsonPrimitive(userId), "type" to JsonPrimitive(type)))) ?: return MediaListCollection()
    val c = data["MediaListCollection"]?.jsonObject ?: return MediaListCollection()
    return runCatching { JSON.decodeFromJsonElement(MediaListCollection.serializer(), c) }.getOrDefault(MediaListCollection())
}

/** Save one list entry (Watched/Planning/Watching etc.). */
suspend fun saveMediaListEntry(mediaId: Int, status: String, progress: Int? = null): Boolean {
    if (anilistToken == null) return false
    val q = """
      mutation (${"$"}mediaId: Int, ${"$"}status: MediaListStatus, ${"$"}progress: Int) {
        SaveMediaListEntry(mediaId: ${"$"}mediaId, status: ${"$"}status, progress: ${"$"}progress) { id status progress }
      }
    """
    val vars = mutableMapOf<String, kotlinx.serialization.json.JsonElement>("mediaId" to JsonPrimitive(mediaId), "status" to JsonPrimitive(status))
    progress?.let { vars["progress"] = JsonPrimitive(it) }
    return graphql(q, JsonObject(vars)) != null
}

/** AniList OAuth token exchange (PKCE-free; uses our fixed redirect). */
suspend fun exchangeAnilistToken(code: String, redirectUri: String): String? {
    val body = """{"grant_type":"authorization_code","client_id":"$ANILIST_CLIENT_ID","client_secret":"","redirect_uri":"${redirectUri.escapeJson()}","code":"${code.escapeJson()}"}"""
    val text = com.arcane.core.net.Http.post(
        "https://anilist.co/api/v2/oauth/token", body,
        mapOf("Content-Type" to "application/json", "Accept" to "application/json"), timeoutMs = 20_000,
    )
    return runCatching {
        val o = JSON.parseToJsonElement(text).jsonObject
        o["access_token"]?.jsonPrimitive?.content
    }.getOrNull()
}
