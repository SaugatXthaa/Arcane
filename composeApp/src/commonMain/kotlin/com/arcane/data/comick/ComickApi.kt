package com.arcane.data.comick

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/**
 * Comick catalogue — the SAME source scancore uses for comics/manga/manhwa
 * (src/sources/catalogue/Catalogue.cpp in medium-gh/scancore):
 *
 *   top lists : GET https://api.comick.dev/top?accept_mature_content=false
 *               (trending + topFollowNewComics are period maps {"7","30","90"},
 *                news / comicsByCurrentSeason{data} / completions are arrays)
 *   search    : GET /v1.0/search/?q=&page=&limit=&showall=false[&sort=..&country=..&status=..]
 *   details   : GET /v1.0/comic/<hid>/
 *   chapters  : GET /comic/<hid>/chapters?page=&limit=&order=desc[&lang=]
 *   read      : GET /chapter/<chapterHid>/  -> chapter.md_images (meo.comick.pictures)
 *               chapters carrying a MangaDex `mdid` read through the at-home flow.
 *
 * A browser User-Agent is REQUIRED — without it the API answers Cloudflare's
 * challenge page ("Just a moment...") instead of JSON (verified live).
 */

const val COMICK_API = "https://api.comick.dev"
const val COMICK_IMAGES = "https://meo.comick.pictures"
/** Browser-grade UA (Cloudflare on api.comick.dev rejects app-grade UAs). */
const val COMICK_UA =
    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
private val COMICK_HEADERS = mapOf(
    "User-Agent" to COMICK_UA,
    "Referer" to "https://comick.dev/",
    "Accept" to "application/json",
)

@Serializable
data class ComickEntry(
    val hid: String,
    val title: String = "",
    val altTitles: List<String> = emptyList(),
    val cover: String = "",
    val type: String = "",          // Manga | Manhwa | Manhua
    val status: String = "",        // Ongoing | Completed | Cancelled | Hiatus
    val year: Int = 0,
    val lastChapter: String = "",
    val rating: String = "",        // bayesian_rating
    val follows: Int = 0,
    val description: String = "",
    val slug: String = "",
    val adult: Boolean = false,
    val genres: List<String> = emptyList(),
    val chapterCount: Int = 0,
) {
    val webUrl: String get() = if (slug.isNotBlank()) "https://comick.dev/comic/$slug" else ""
}

@Serializable
data class ComickChapter(
    val hid: String,
    val chapter: String? = null,    // "200" / "200.5" / null (volume extra)
    val volume: String? = null,
    val title: String? = null,
    val lang: String = "en",
    val mdid: String? = null,       // MangaDex chapter UUID when mirrored there
    val group: String? = null,
    val createdAt: String? = null,
) {
    /** Sort key — chapter number when present, otherwise recency keeps order. */
    val sortNum: Float get() = chapter?.toFloatOrNull() ?: -1f
}

@Serializable
data class ComickPage(val url: String)

private val JSON = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

private suspend fun apiGetAny(path: String, timeoutMs: Long = 15_000): kotlinx.serialization.json.JsonElement? =
    withContext(Dispatchers.Default) {
        val t = runCatching {
            com.arcane.core.net.Http.text("$COMICK_API$path", COMICK_HEADERS, timeoutMs = timeoutMs)
        }.getOrNull() ?: return@withContext null
        // a Cloudflare challenge answers as HTML — not JSON; treat as a dead lane
        runCatching { JSON.parseToJsonElement(t) }.getOrNull()
    }

private suspend fun apiGet(path: String, timeoutMs: Long = 15_000): JsonObject? =
    apiGetAny(path, timeoutMs) as? JsonObject

/* ---------------- entry mapping (scancore comickEntry) ---------------- */

private fun objString(o: JsonObject, key: String): String? =
    o[key]?.let { if (it is JsonPrimitive) it.content.takeIf { c -> c != "null" } else null }

private fun objInt(o: JsonObject, key: String): Int =
    o[key]?.let { if (it is JsonPrimitive && !it.isString) it.content.toIntOrNull() ?: 0 else 0 } ?: 0

/** meo.comick.pictures/<b2key> with the "-m.jpg" medium size (scancore). */
fun comickCoverUrl(mdCovers: kotlinx.serialization.json.JsonArray?): String {
    val first = mdCovers?.firstOrNull() as? JsonObject ?: return ""
    var key = (first["b2key"] as? JsonPrimitive)?.content ?: return ""
    if (key.isBlank()) return ""
    val dot = key.lastIndexOf('.')
    if (dot > 0) key = key.substring(0, dot) + "-m.jpg"
    return "$COMICK_IMAGES/$key"
}

private val STATUS_NAMES = listOf("", "Ongoing", "Completed", "Cancelled", "Hiatus")
private val COUNTRY_KINDS = mapOf("kr" to "Manhwa", "cn" to "Manhua", "jp" to "Manga")

fun parseComickEntry(c: JsonObject): ComickEntry? {
    val hid = objString(c, "hid") ?: return null
    val titles = mutableListOf<String>()
    objString(c, "title")?.let { titles.add(it) }
    (c["md_titles"] as? kotlinx.serialization.json.JsonArray)?.forEach { t ->
        (t as? JsonObject)?.let { objString(it, "title")?.let { v -> titles.add(v) } }
    }
    val clean = titles.filter { it.isNotBlank() }.distinct()
    val genres = (c["md_comic_md_genres"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { g ->
        ((g as? JsonObject)?.get("md_genres") as? JsonObject)?.let { objString(it, "name") }
    } ?: emptyList()
    val lastChap = c["last_chapter"]?.let {
        if (it is JsonPrimitive) it.content.takeIf { v -> v != "null" && v != "0" } else null
    } ?: ""
    return ComickEntry(
        hid = hid,
        title = clean.firstOrNull() ?: "Untitled",
        altTitles = clean.drop(1),
        cover = comickCoverUrl(c["md_covers"] as? kotlinx.serialization.json.JsonArray),
        type = COUNTRY_KINDS[objString(c, "country")] ?: "",
        status = STATUS_NAMES.getOrNull(objInt(c, "status")) ?: "",
        year = objInt(c, "year"),
        lastChapter = lastChap,
        rating = objString(c, "bayesian_rating") ?: "",
        follows = objInt(c, "user_follow_count"),
        description = objString(c, "desc") ?: "",
        slug = objString(c, "slug") ?: "",
        adult = objString(c, "content_rating") == "erotica",
        genres = genres,
        chapterCount = objInt(c, "chapter_count"),
    )
}

/* ---------------- shelves (scancore kComickShelves) ---------------- */

/** The shelves scancore shows, in its order — top lists + search shelves. */
val COMICK_SHELF_KEYS = listOf(
    "trending", "ongoing", "newfollow", "popular", "top",
    "newest", "manhwa", "manga", "manhua", "season", "finished", "completed",
)

private data class ShelfDef(val key: String, val top: String?, val periods: Boolean, val search: String?)
private val SHELVES = listOf(
    ShelfDef("trending", "trending", true, null),
    ShelfDef("ongoing", null, false, "sort=follow&status=1"),
    ShelfDef("newfollow", "topFollowNewComics", true, null),
    ShelfDef("popular", null, false, "sort=view"),
    ShelfDef("top", null, false, "sort=rating"),
    ShelfDef("newest", "news", false, null),
    ShelfDef("manhwa", null, false, "sort=follow&country=kr"),
    ShelfDef("manga", null, false, "sort=follow&country=jp"),
    ShelfDef("manhua", null, false, "sort=follow&country=cn"),
    ShelfDef("season", "comicsByCurrentSeason", false, null),
    ShelfDef("finished", null, false, "sort=follow&status=2"),
    ShelfDef("completed", "completions", false, null),
)

private val PERIODS = listOf("7", "30", "90")

/* ---------------- top lists (30-minute memory cache — 4 MB payload) ---------------- */

private var topCache: Map<String, List<ComickEntry>> = emptyMap()
private var topCacheAt = 0L
private const val TOP_TTL_MS = 30 * 60 * 1000L

private fun parseEntries(arr: kotlinx.serialization.json.JsonArray): List<ComickEntry> =
    arr.mapNotNull { e ->
        val o = e as? JsonObject ?: return@mapNotNull null
        // Comick's search mixes anime in — scancore skips it too
        if (objString(o, "media_type") == "anime") return@mapNotNull null
        parseComickEntry(o)
    }.filter { !it.adult }

private suspend fun topLists(): Map<String, List<ComickEntry>> {
    if (topCache.isNotEmpty() && com.arcane.core.store.nowMs() - topCacheAt < TOP_TTL_MS) return topCache
    val data = apiGet("/top?accept_mature_content=false", timeoutMs = 25_000) ?: return topCache
    val out = mutableMapOf<String, List<ComickEntry>>()
    fun putList(key: String, arr: kotlinx.serialization.json.JsonArray) {
        val list = parseEntries(arr)
        if (list.isNotEmpty()) out[key] = list
    }
    for (def in SHELVES) {
        val topKey = def.top ?: continue
        val value = data[topKey] ?: continue
        if (!def.periods) {
            // comicsByCurrentSeason comes as {year, season, data: [...]}
            val arr = (value as? JsonObject)?.get("data")?.jsonArray
                ?: (value as? kotlinx.serialization.json.JsonArray)
            if (arr != null) putList(def.key, arr)
            continue
        }
        val byDays = value as? JsonObject ?: continue
        var best: List<ComickEntry> = emptyList()
        for (days in PERIODS) {
            val arr = byDays[days]?.jsonArray ?: continue
            val list = parseEntries(arr)
            if (list.isNotEmpty()) out["${def.key}|$days"] = list
            if (list.isNotEmpty() && best.isEmpty()) best = list
        }
        if (best.isNotEmpty()) out[def.key] = best
    }
    topCache = out
    topCacheAt = com.arcane.core.store.nowMs()
    return out
}

private fun searchParams(query: String, page: Int, limit: Int, extra: String?): String {
    val p = mutableListOf<String>()
    if (query.isNotBlank()) p.add("q=${com.arcane.data.providers.urlEncode(query.take(100))}")
    p.add("page=$page")
    p.add("limit=$limit")
    p.add("showall=false")
    p.add("excluded_content_rating=erotica") // SFW default like scancore's non-mature lane
    extra?.let { p.add(it) }
    return "/v1.0/search/?${p.joinToString("&")}"
}

private suspend fun searchPage(query: String, page: Int, limit: Int, extra: String?): List<ComickEntry>? {
    // Comick's search now answers a BARE JSON array (verified live 2026-12:
    // GET /v1.0/search/?q=.. returns [...] — the old {"results":[..]} envelope
    // is gone). Accept both shapes so search never dies on the envelope.
    val data = apiGetAny(searchParams(query, page, limit, extra)) ?: return null
    val arr = when {
        data is JsonPrimitive -> null
        data is kotlinx.serialization.json.JsonArray -> data
        else -> (data as? JsonObject)?.get("results")?.jsonArray
            ?: (data as? JsonObject)?.get("data")?.jsonArray
    } ?: return null
    return parseEntries(arr)
}

/**
 * One shelf page. Top-list shelves come out of the cached /top payload;
 * search shelves page through /v1.0/search. NULL when Comick is unreachable.
 */
suspend fun shelfPage(key: String, page: Int, limit: Int = 24): List<ComickEntry>? =
    withContext(Dispatchers.Default) {
        val def = SHELVES.firstOrNull { it.key == key } ?: return@withContext null
        if (def.search == null) {
            val lists = topLists()
            val list = lists[key].orEmpty()
            val from = (page - 1) * limit
            if (from >= list.size) emptyList() else list.drop(from).take(limit)
        } else {
            searchPage("", page, limit, def.search)
        }
    }

suspend fun search(query: String, page: Int = 1, limit: Int = 30): List<ComickEntry>? =
    withContext(Dispatchers.Default) { searchPage(query, page, limit, null) }

suspend fun details(hid: String): ComickEntry? = withContext(Dispatchers.Default) {
    // one free retry — the Cloudflare gate on api.comick.dev answers an HTML
    // challenge page intermittently, and a single retry clears most of them
    for (attempt in 1..2) {
        val data = apiGet("/v1.0/comic/$hid/", timeoutMs = 20_000) ?: continue
        val comic = data["comic"] as? JsonObject ?: continue
        parseComickEntry(comic)?.let { return@withContext it }
    }
    null
}

/* ---------------- chapters ---------------- */

private fun parseChapterRow(o: JsonObject): ComickChapter? {
    val hid = objString(o, "hid") ?: return null
    // Comick renamed the chapter-number field to "chap" (verified live
    // 2026-12: the /comic/<hid>/chapters rows carry "chap"; the old
    // "chapter" key is gone) — reading "chapter" made EVERY row render
    // as "Chapter —" with no number and broke ordering/downloads.
    val num = objString(o, "chap") ?: objString(o, "chapter")
    return ComickChapter(
        hid = hid,
        chapter = num,
        volume = objString(o, "vol"),
        title = objString(o, "title"),
        lang = objString(o, "lang") ?: "en",
        // the list endpoint no longer carries mdid — the per-chapter
        // payload (/chapter/<hid>/) still does; chapterPages resolves it
        mdid = objString(o, "mdid"),
        group = (o["group_name"] as? kotlinx.serialization.json.JsonArray)
            ?.firstOrNull()?.let { (it as? JsonPrimitive)?.content },
        createdAt = objString(o, "created_at"),
    )
}

/**
 * Chapter list for a comic — paged (limit max 100/page), newest first,
 * language-filtered like the app's manga lane. NULL = Comick unreachable.
 */
suspend fun chapters(
    hid: String,
    lang: String = "en",
    maxChapters: Int = 2000,
    withLangFallback: Boolean = true,
): List<ComickChapter>? = withContext(Dispatchers.Default) {
    var offset = 0
    val out = mutableListOf<ComickChapter>()
    var firstPageDead = true
    while (offset < maxChapters) {
        val pageIdx = offset / 100 + 1
        val p = "/comic/$hid/chapters?page=$pageIdx&limit=100&order=desc" +
            (if (lang.isNotBlank()) "&lang=$lang" else "")
        val data = apiGet(p, timeoutMs = 20_000)
        if (data == null) {
            if (out.isEmpty()) return@withContext null
            break
        }
        firstPageDead = false
        val rows = (data["chapters"]?.jsonArray ?: break)
            .mapNotNull { (it as? JsonObject)?.let(::parseChapterRow) }
        out.addAll(rows)
        val total = objInt(data, "total")
        offset += 100
        if (rows.isEmpty() || offset >= total) break
    }
    if (firstPageDead) return@withContext null
    // fall back to any language when the requested one has nothing
    if (out.isEmpty() && withLangFallback && lang.isNotBlank()) {
        return@withContext chapters(hid, lang = "", maxChapters = maxChapters, withLangFallback = false)
    }
    out
}

/**
 * Page images for one chapter — FIVE live lanes, first success wins:
 *  1. a MangaDex mirror known upfront (mdid -> at-home flow)
 *  2. Comick's own md_images on the /chapter/<hid>/ payload
 *  3. the payload's mdid (the list endpoint no longer carries it — verified
 *     live 2026-12) -> MangaDex at-home
 *  4. Comick's new get_images endpoint (the web reader's own lane:
 *     GET /chapter/<hid>/get_images)
 *  5. MangaDex title match: search MangaDex by the series title, find the
 *     chapter with the same number, read it through at-home — this is what
 *     rescues series whose Comick pages are gated (md_images empty AND no
 *     mdid), which read as "manga not working, same error while opening".
 */
suspend fun chapterPages(
    chapter: ComickChapter,
    fallbackTitle: String? = null,
    fallbackLang: String = "en",
): List<ComickPage>? = withContext(Dispatchers.Default) {
    if (!chapter.mdid.isNullOrBlank()) {
        val md = com.arcane.data.mangadex.chapterPages(chapter.mdid)
        if (md != null && md.second.isNotEmpty()) {
            return@withContext md.second.map { ComickPage(it.url) }
        }
    }
    val payload = apiGet("/chapter/${chapter.hid}/", timeoutMs = 20_000)
    val ch = payload?.get("chapter") as? JsonObject

    // lane 2 — payload md_images
    if (ch != null) {
        val images = ch["md_images"]?.jsonArray
        val pages = images?.mapNotNull { e ->
            val b2 = ((e as? JsonObject)?.get("b2key") as? JsonPrimitive)?.content
            if (b2.isNullOrBlank()) null else ComickPage("$COMICK_IMAGES/$b2")
        } ?: emptyList()
        if (pages.isNotEmpty()) return@withContext pages
    }

    // lane 3 — payload mdid -> MangaDex at-home
    if (ch != null) {
        val mdid = objString(ch, "mdid")
        if (!mdid.isNullOrBlank() && mdid != chapter.mdid) {
            val md = runCatching { com.arcane.data.mangadex.chapterPages(mdid) }.getOrNull()
            if (md != null && md.second.isNotEmpty()) {
                return@withContext md.second.map { ComickPage(it.url) }
            }
        }
    }

    // lane 4 — the web reader's own get_images endpoint (array of {b2key,...})
    val gi = apiGetAny("/chapter/${chapter.hid}/get_images", timeoutMs = 15_000)
    val giPages = (gi as? kotlinx.serialization.json.JsonArray)?.mapNotNull { e ->
        val o = e as? JsonObject ?: return@mapNotNull null
        val b2 = (o["b2key"] as? JsonPrimitive)?.content
        when {
            !b2.isNullOrBlank() -> ComickPage("$COMICK_IMAGES/$b2")
            else -> {
                val direct = objString(o, "url") ?: objString(o, "gpurl")
                if (!direct.isNullOrBlank()) ComickPage(direct) else null
            }
        }
    }.orEmpty()
    if (giPages.isNotEmpty()) return@withContext giPages

    // lane 5 — MangaDex title + chapter-number match
    val title = fallbackTitle?.takeIf { it.isNotBlank() }
    if (title != null && !chapter.chapter.isNullOrBlank()) {
        val wanted = chapter.chapter!!.toFloatOrNull()
        if (wanted != null) {
            val hits = runCatching {
                com.arcane.data.mangadex.searchOrNull(title, limit = 5)
            }.getOrNull().orEmpty()
            val wantedLower = title.trim().lowercase()
            val best = hits.firstOrNull { h ->
                h.title.trim().lowercase() == wantedLower ||
                    h.altTitles.any { it.trim().lowercase() == wantedLower }
            } ?: hits.firstOrNull()
            if (best != null) {
                val chs = runCatching {
                    com.arcane.data.mangadex.chaptersOrNull(best.id, fallbackLang)
                }.getOrNull().orEmpty()
                val match = chs.firstOrNull { (it.chapter?.toFloatOrNull()) == wanted }
                    ?: chs.firstOrNull { (it.chapter?.toFloatOrNull()) == kotlin.math.floor(wanted) }
                if (match != null) {
                    val md = com.arcane.data.mangadex.chapterPages(match.id)
                    if (md != null && md.second.isNotEmpty()) {
                        return@withContext md.second.map { ComickPage(it.url) }
                    }
                }
            }
        }
    }
    null
}
