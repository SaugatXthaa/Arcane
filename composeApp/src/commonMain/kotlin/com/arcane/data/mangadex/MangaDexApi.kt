package com.arcane.data.mangadex

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.coroutines.Dispatchers
<<<<<<< HEAD
import kotlinx.coroutines.withContext
=======
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
>>>>>>> main

/**
 * MangaDex direct client — no proxy. Fixes the manga "502 Source failed"
 * error the web app hit through its serverless route.
 */

const val MANGADEX_API = "https://api.mangadex.org"
const val MANGADEX_UPLOADS = "https://uploads.mangadex.org"
/** Deployed web app's same-origin MangaDex passthrough — fallback when a
 *  device network/ISP blocks api.mangadex.org directly. */
private const val MANGADEX_RELAY = "https://anime-app-l6v5.zai-ai.site/api/mangadex"
val MANGADEX_UA = "Arcane/${com.arcane.core.AppInfo.VERSION} (Android; contact: arcane@users.noreply.github.com)"

@Serializable
data class MdChapter(
    val id: String,
    val chapter: String? = null,
    val title: String? = null,
    val translatedLanguage: String = "en",
    val pages: Int = 0,
    val publishAt: String? = null,
    val externalUrl: String? = null,
    val scanlationGroup: String? = null,
)

@Serializable
data class MdManga(
    val id: String,
    val title: String = "",
    val altTitles: List<String> = emptyList(),
    val description: String = "",
    val coverUrl: String = "",
    val bannerUrl: String? = null,
    val tags: List<String> = emptyList(),
    val status: String? = null,
    val year: Int? = null,
    val rating: Double? = null,
    val follows: Int? = null,
    val lastChapter: String? = null,
    val contentRating: String? = null,
    val originalLanguage: String? = null,
)

private val JSON = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

private suspend fun apiGet(path: String, params: String = ""): JsonObject? = withContext(Dispatchers.Default) {
    val q = if (params.isNotEmpty()) "?$params" else ""
<<<<<<< HEAD
    var parsed: JsonObject? = null
    runCatching {
        val text = com.arcane.core.net.Http.text(
            "$MANGADEX_API$path$q",
            mapOf("User-Agent" to MANGADEX_UA, "Accept" to "application/json"),
            timeoutMs = 12_000,
        )
        parsed = JSON.parseToJsonElement(text).jsonObject
    }.onFailure {
        // Direct hit failed (blocked/offline/flaky network) — ride the web
        // app's MangaDex passthrough, the same lane the site itself uses.
        runCatching {
            val text = com.arcane.core.net.Http.text(
                "$MANGADEX_RELAY$path$q",
                mapOf("User-Agent" to MANGADEX_UA, "Accept" to "application/json"),
                timeoutMs = 12_000,
            )
            parsed = JSON.parseToJsonElement(text).jsonObject
        }
    }
    parsed
=======
    val headers = mapOf("User-Agent" to MANGADEX_UA, "Accept" to "application/json")
    fun healthy(t: String): JsonObject? = runCatching {
        val o = JSON.parseToJsonElement(t).jsonObject
        // relay/direct both answer {"result":"ok"} collections or objects;
        // an error payload without data/result is treated as a dead lane
        if (o.containsKey("data") || o.containsKey("result") || o.containsKey("volume")) o else null
    }.getOrNull()
    // RACE direct + relay in parallel — first healthy JSON wins. The old
    // serial fallback (12s direct timeout, THEN 12s relay) put cold/blocked
    // networks 24s+ behind, which read as "stuck on loading" forever.
    coroutineScope {
        val results = Channel<JsonObject>(2)
        val jobs = listOf(
            launch {
                val t = runCatching {
                    com.arcane.core.net.Http.text("$MANGADEX_API$path$q", headers, timeoutMs = 8_000)
                }.getOrNull() ?: return@launch
                healthy(t)?.let { results.trySend(it) }
            },
            launch {
                val t = runCatching {
                    com.arcane.core.net.Http.text("$MANGADEX_RELAY$path$q", headers, timeoutMs = 9_000)
                }.getOrNull() ?: return@launch
                healthy(t)?.let { results.trySend(it) }
            },
        )
        val first = withTimeoutOrNull(11_000) { results.receive() }
        jobs.forEach { it.cancel() }
        first
    }
>>>>>>> main
}

private fun objString(o: JsonObject, key: String): String? =
    o[key]?.let { if (it is JsonPrimitive) it.content.takeIf { c -> c != "null" } else null }

private fun attrs(o: JsonObject): JsonObject = o["attributes"]?.jsonObject ?: JsonObject(emptyMap())

private fun parseManga(e: JsonObject): MdManga? {
    val a = attrs(e)
    val id = objString(e, "id") ?: return null
    val titleObj = a["title"]?.jsonObject
    val title = titleObj?.get("en")?.jsonPrimitive?.content
        ?: titleObj?.get("ja-ro")?.jsonPrimitive?.content
        ?: titleObj?.get("ja")?.jsonPrimitive?.content
        ?: titleObj?.values?.firstOrNull()?.jsonPrimitive?.content
        ?: "Untitled"
    val alts = a["altTitles"]?.jsonArray?.mapNotNull { t ->
        (t.jsonObject["en"] ?: t.jsonObject["ja-ro"])?.jsonPrimitive?.content
    } ?: emptyList()
    val desc = a["description"]?.jsonObject?.get("en")?.jsonPrimitive?.content ?: ""
    val tags = a["tags"]?.jsonArray?.mapNotNull { t ->
        t.jsonObject["attributes"]?.jsonObject?.get("name")?.jsonObject?.get("en")?.jsonPrimitive?.content
    } ?: emptyList()
    val rel = e["relationships"]?.jsonArray ?: kotlinx.serialization.json.JsonArray(emptyList())
    var cover = ""
    var banner: String? = null
    for (r in rel) {
        val rObj = r.jsonObject
        val type = objString(rObj, "type") ?: ""
        if (type == "cover_art") {
            val file = attrs(rObj)["fileName"]?.jsonPrimitive?.content
            if (file != null) {
                cover = "$MANGADEX_UPLOADS/covers/$id/$file"
                banner = cover.replace("/covers/", "/mangacovers/")
            }
        }
        if (type == "banner") {
            val file = attrs(rObj)["fileName"]?.jsonPrimitive?.content
            if (file != null) banner = "$MANGADEX_UPLOADS/mangacovers/$id/$file"
        }
    }
    return MdManga(
        id = id, title = title, altTitles = alts, description = desc ?: "",
        coverUrl = cover, bannerUrl = banner, tags = tags,
        status = objString(a, "status"),
        year = a["year"]?.let { if (it is JsonPrimitive && !it.isString) it.content.toIntOrNull() else null },
        rating = a["rating"]?.let { if (it is JsonPrimitive) it.content.toDoubleOrNull() else null },
        follows = a["follows"]?.let { if (it is JsonPrimitive && !it.isString) it.content.toInt() else null },
        lastChapter = objString(a, "lastChapter"),
        contentRating = objString(a, "contentRating"),
        originalLanguage = objString(a, "originalLanguage"),
    )
}

private fun parseChapter(e: JsonObject): MdChapter? {
    val a = attrs(e)
    val id = objString(e, "id") ?: return null
    var group: String? = null
    for (r in e["relationships"]?.jsonArray ?: kotlinx.serialization.json.JsonArray(emptyList())) {
        if (objString(r.jsonObject, "type") == "scanlation_group") {
            group = attrs(r.jsonObject)["name"]?.jsonPrimitive?.content
        }
    }
    return MdChapter(
        id = id,
        chapter = objString(a, "chapter"),
        title = objString(a, "title"),
        translatedLanguage = objString(a, "translatedLanguage") ?: "en",
        pages = a["pages"]?.let { if (it is JsonPrimitive && !it.isString) it.content.toInt() else 0 } ?: 0,
        publishAt = objString(a, "publishAt"),
        externalUrl = objString(a, "externalUrl"),
        scanlationGroup = group,
    )
}

/* ---------------- public API ---------------- */

/**
 * Failure-aware search: returns NULL when both the direct API and the relay
 * are unreachable (network error), so the UI can show a retry instead of a
 * misleading "no results".
 */
suspend fun searchOrNull(
    query: String,
    limit: Int = 30,
    order: String = "relevance",
    tag: String? = null,
    contentRating: List<String> = listOf("safe", "suggestive"),
): List<MdManga>? = withContext(Dispatchers.Default) {
    runCatching { searchInternal(query, limit, order, tag, contentRating) }.getOrNull()
}

suspend fun search(
    query: String,
    limit: Int = 30,
    order: String = "relevance",
    tag: String? = null,
    contentRating: List<String> = listOf("safe", "suggestive"),
): List<MdManga> = searchOrNull(query, limit, order, tag, contentRating).orEmpty()

private suspend fun searchInternal(
    query: String,
    limit: Int,
    order: String,
    tag: String?,
    contentRating: List<String>,
): List<MdManga> {
    val p = mutableListOf(
        "limit=$limit",
        "order[$order]=desc",
        "includes[]=cover_art",
        "includes[]=banner",
        "hasAvailableChapters=true",
    )
    if (query.isNotBlank()) p.add("title=${com.arcane.data.providers.urlEncode(query)}")
    tag?.let { p.add("includedTags[]=$it") }
    for (c in contentRating) p.add("contentRating[]=$c")
    val data = apiGet("/manga", p.joinToString("&")) ?: return emptyList()
    val arr = data["data"]?.jsonArray ?: return emptyList()
    return arr.mapNotNull { parseManga(it.jsonObject) }
}

suspend fun popularMangaOrNull(limit: Int = 24): List<MdManga>? = withContext(Dispatchers.Default) {
    runCatching { searchInternal("", limit, order = "followedCount", tag = null, contentRating = listOf("safe", "suggestive")) }.getOrNull()
}

suspend fun popularManga(limit: Int = 24): List<MdManga> = popularMangaOrNull(limit).orEmpty()

suspend fun latestUpdatesOrNull(limit: Int = 24): List<MdManga>? = withContext(Dispatchers.Default) {
    runCatching { latestInternal(limit) }.getOrNull()
}

suspend fun latestUpdates(limit: Int = 24): List<MdManga> = latestUpdatesOrNull(limit).orEmpty()

private suspend fun latestInternal(limit: Int): List<MdManga> {
    val p = mutableListOf(
        "limit=$limit", "order[latestUploadedChapter]=desc",
        "includes[]=cover_art", "hasAvailableChapters=true",
    )
    for (c in listOf("safe", "suggestive")) p.add("contentRating[]=$c")
    val data = apiGet("/manga", p.joinToString("&")) ?: return emptyList()
    val arr = data["data"]?.jsonArray ?: return emptyList()
    return arr.mapNotNull { parseManga(it.jsonObject) }
}

suspend fun topRatedMangaOrNull(limit: Int = 24): List<MdManga>? = withContext(Dispatchers.Default) {
    runCatching { searchInternal("", limit, order = "rating", tag = null, contentRating = listOf("safe", "suggestive")) }.getOrNull()
}

suspend fun topRatedManga(limit: Int = 24): List<MdManga> = topRatedMangaOrNull(limit).orEmpty()

suspend fun byTag(tagId: String, limit: Int = 24): List<MdManga> = search("", limit, order = "followedCount", tag = tagId)

suspend fun manga(id: String): MdManga? = withContext(Dispatchers.Default) {
    runCatching { mangaInternal(id) }.getOrNull()
}

private suspend fun mangaInternal(id: String): MdManga? {
    val data = apiGet("/manga/$id", "includes[]=cover_art&includes[]=banner") ?: return null
    val obj = data["data"]?.jsonObject ?: return null
    return parseManga(obj)
}

suspend fun chapters(mangaId: String, lang: String = "en", limit: Int = 500): List<MdChapter> = withContext(Dispatchers.Default) {
<<<<<<< HEAD
    runCatching { chaptersInternal(mangaId, lang, limit) }.getOrDefault(emptyList())
}

private suspend fun chaptersInternal(mangaId: String, lang: String, limit: Int): List<MdChapter> {
    // MangaDex caps the feed endpoint at limit=100 (HTTP 400 above) — walk it
    // in pages of 100, ascending per chapter, up to 2000 rows like the web.
=======
    runCatching { chaptersInternal(mangaId, lang, limit) }.getOrNull().orEmpty()
}

/** Failure-aware chapter fetch: NULL when the feed API is unreachable on
 *  both lanes, so the detail page can show a retry instead of a misleading
 *  "no results". */
suspend fun chaptersOrNull(mangaId: String, lang: String = "en", limit: Int = 500): List<MdChapter>? = withContext(Dispatchers.Default) {
    runCatching { chaptersInternal(mangaId, lang, limit) }.getOrNull()
}

private suspend fun chaptersInternal(mangaId: String, lang: String, limit: Int): List<MdChapter>? {
    // MangaDex caps the feed endpoint at limit=100 (HTTP 400 above) — walk it
    // in pages of 100, ascending per chapter, up to 2000 rows like the web.
    // NULL (only) when the very first page is unreachable on BOTH lanes.
>>>>>>> main
    val out = mutableListOf<MdChapter>()
    var offset = 0
    while (offset < limit && offset < 2000) {
        val page = minOf(100, limit - offset)
        val p = mutableListOf(
            "limit=$page", "offset=$offset", "translatedLanguage[]=$lang",
            "order[chapter]=desc", "includeExternalUrl=0",
            "includes[]=scanlation_group",
        )
        for (c in listOf("safe", "suggestive", "erotica")) p.add("contentRating[]=$c")
<<<<<<< HEAD
        val data = apiGet("/manga/$mangaId/feed", p.joinToString("&")) ?: break
        val arr = data["data"]?.jsonArray ?: break
=======
        val data = apiGet("/manga/$mangaId/feed", p.joinToString("&"))
        if (data == null) return if (out.isEmpty()) null else out
        val arr = data["data"]?.jsonArray ?: return if (out.isEmpty()) null else out
>>>>>>> main
        val rows = arr.mapNotNull { parseChapter(it.jsonObject) }
        out.addAll(rows)
        if (rows.size < page) break
        offset += page
    }
    return out
}

@Serializable
data class MdPage(val url: String, val width: Int = 800, val height: Int = 1200)

/** Chapter pages via atHome server (fixes the old mangadex-img proxy). */
suspend fun chapterPages(chapterId: String): Pair<String, List<MdPage>>? = withContext(Dispatchers.Default) {
    runCatching { chapterPagesInternal(chapterId) }.getOrNull()
}

private suspend fun chapterPagesInternal(chapterId: String): Pair<String, List<MdPage>>? {
    val home = apiGet("/at-home/server/$chapterId") ?: return null
    val host = home["baseUrl"]?.jsonPrimitive?.content ?: return null
    val chapterObj = home["chapter"]?.jsonObject ?: return null
    val hash = objString(chapterObj, "hash") ?: return null
    val data = chapterObj["data"]?.jsonArray ?: return null
    val pages = data.mapNotNull { f ->
        val file = (f as? JsonPrimitive)?.content
        if (file == null) null else MdPage(url = "$host/data/$hash/$file")
    }
    return host to pages
}

@Serializable
data class MdTag(val id: String, val name: String)

suspend fun tags(): List<MdTag> = withContext(Dispatchers.Default) {
    runCatching { tagsInternal() }.getOrDefault(emptyList())
}

private suspend fun tagsInternal(): List<MdTag> {
    val data = apiGet("/manga/tag") ?: return emptyList()
    val arr = data["data"]?.jsonArray ?: return emptyList()
    val skip = setOf("Oneshot", "Anthology", "Award Winning", "Fan Colored", "4-Koma")
    return arr.mapNotNull { e ->
        val a = attrs(e.jsonObject)
        val id = objString(e.jsonObject, "id") ?: return@mapNotNull null
        val name = a["name"]?.jsonObject?.get("en")?.jsonPrimitive?.content ?: return@mapNotNull null
        if (name in skip) null else MdTag(id, name)
    }
}

/** Cover/byte fetch helper for downloads. */
suspend fun fetchBytes(url: String): ByteArray = withContext(Dispatchers.Default) {
    runCatching {
        com.arcane.core.net.Http.bytes(url, mapOf("User-Agent" to MANGADEX_UA), timeoutMs = 30_000)
    }.getOrDefault(ByteArray(0))
}

/** Web app's same-origin image relay (base64url-wrapped, optional referer). */
private const val IMG_RELAY = "https://anime-app-l6v5.zai-ai.site/api/manga-img"

private fun b64url(s: String): String =
    com.arcane.data.providers.b64encode(s).replace("+", "-").replace("/", "_").trimEnd('=')

/**
 * Relay fallback for cover images: uploads.mangadex.org is hotlink-guarded /
 * sometimes blocked on carrier networks. Same lane the web uses
 * (/api/manga-img?u=<base64url>[&r=<base64url referer>]).
 */
fun coverRelayUrl(url: String): String {
    if (url.isBlank()) return ""
    return "$IMG_RELAY?u=${b64url(url)}&r=${b64url("https://mangadex.org/")}"
}
