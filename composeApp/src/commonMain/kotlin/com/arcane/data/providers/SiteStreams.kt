package com.arcane.data.providers

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/**
 * The deployed-site resolver lane — GET /api/streams?anilist_id=&episode=
 *
 * This is the EXACT lane the web app uses for every playback (its
 * app/watch page calls the same endpoint). Resolution runs server-side on
 * the deployed origin, so it works from device networks where every
 * on-device provider lane is blocked or DNS-dead — the "player stuck at
 * Starting playback…" failure mode.
 *
 * Returned servers are proxy-absolutized by the site itself
 * (https://<site>/api/proxy?u=...), so they play identically on Android
 * (ExoPlayer) and iOS (AVPlayer) with no extra headers required.
 */
object SiteStreams {

    private val JSON = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    suspend fun servers(anilistId: Int, episode: Int): List<ResolvedServer> =
        withContext(Dispatchers.Default) {
            if (anilistId <= 0 || episode <= 0) return@withContext emptyList()
            val url =
                "${com.arcane.core.net.SITE_ORIGIN}/api/streams?anilist_id=$anilistId&episode=$episode"
            val text = runCatching {
                com.arcane.core.net.Http.text(
                    url,
                    mapOf("Accept" to "application/json"),
                    timeoutMs = 22_000,
                )
            }.getOrNull() ?: return@withContext emptyList()
            val parsed = runCatching { JSON.parseToJsonElement(text).jsonObject }
                .getOrNull() ?: return@withContext emptyList()
            // upstream failures surface as {"error": ...} with no servers
            if (parsed.containsKey("error")) return@withContext emptyList()
            val arr = parsed["servers"]?.jsonArray ?: return@withContext emptyList()
            arr.mapNotNull { e -> runCatching { parseServer(e.jsonObject) }.getOrNull() }
        }

    private fun prim(o: JsonObject, key: String): String? =
        (o[key] as? JsonPrimitive)?.content

    private fun parseServer(o: JsonObject): ResolvedServer? {
        val url = prim(o, "url") ?: return null
        if (url.isBlank()) return null
        fun skip(o: JsonObject): SkipWindow? {
            val s = prim(o, "start")?.toLongOrNull() ?: return null
            val e = prim(o, "end")?.toLongOrNull() ?: return null
            return SkipWindow(s, e)
        }
        return ResolvedServer(
            id = "site:${prim(o, "id").orEmpty()}",
            label = prim(o, "label").orEmpty().ifBlank { "Site" },
            group = prim(o, "group").orEmpty().ifBlank { "Site" },
            quality = prim(o, "quality") ?: "auto",
            url = url,
            type = prim(o, "type") ?: "hls",
            audio = prim(o, "audio"),
            validated = prim(o, "validated") == "true",
            headers = o["headers"]?.let { h ->
                (h as? JsonObject)?.entries?.mapNotNull { (k, v) ->
                    (v as? JsonPrimitive)?.content?.let { k to it }
                }?.toMap()
            } ?: emptyMap(),
            subtitles = o["subtitles"]?.let { a ->
                runCatching {
                    a.jsonArray.mapNotNull { t ->
                        val so = t.jsonObject
                        val label = prim(so, "label") ?: return@mapNotNull null
                        val su = prim(so, "url") ?: return@mapNotNull null
                        SubTrack(label, su)
                    }
                }.getOrDefault(emptyList())
            } ?: emptyList(),
            intro = o["intro"]?.let { (it as? JsonObject)?.let(::skip) },
            outro = o["outro"]?.let { (it as? JsonObject)?.let(::skip) },
        )
    }
}
