package com.arcane.ui.components

import com.arcane.core.AppInfo
import com.arcane.core.net.Http
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * OTA update checker — headless (the home-feed banner UI was removed by
 * product decision). Fetches /ota-manifest.json from the deployed site,
 * falling back to the GitHub latest release. `check()` returns the update
 * ONLY when the released build code is newer than this build's code —
 * users on the newest version never see the "ARCANE x.y.z available"
 * notice in Settings → You.
 */

data class UpdateInfo(
    val version: String,
    val versionCode: Int,
    val apkUrl: String,
    val ipaUrl: String,
) {
    /** Platform-appropriate asset url (APK on Android, IPA on iOS). */
    fun assetUrlFor(isAndroid: Boolean): String =
        if (isAndroid) apkUrl.ifEmpty { ipaUrl } else ipaUrl.ifEmpty { apkUrl }
}

/** Session cache — one fetch per 10 minutes, shared across screen visits. */
private var updateCache: UpdateInfo? = null
private var updateCacheAt = 0L
private val updateMutex = Mutex()

private val OTA_JSON = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; isLenient = true }

private fun parseManifest(text: String): UpdateInfo? = runCatching {
    val o = OTA_JSON.parseToJsonElement(text).let { it as? kotlinx.serialization.json.JsonObject } ?: return null
    val v = o["latestVersion"]?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content } ?: return null
    val code = o["latestVersionCode"]?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull() } ?: return null
    val apk = o["apkUrl"]?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content } ?: ""
    val ipa = o["ipaUrl"]?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content } ?: ""
    UpdateInfo(v, code, apk, ipa)
}.getOrNull()

private fun parseGithubRelease(text: String): UpdateInfo? = runCatching {
    val o = OTA_JSON.parseToJsonElement(text).let { it as? kotlinx.serialization.json.JsonObject } ?: return null
    val tag = o["tag_name"]?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content } ?: return null
    val version = tag.removePrefix("v")
    val assets = o["assets"]?.let { it as? kotlinx.serialization.json.JsonArray } ?: return null
    var apk = ""
    var ipa = ""
    for (a in assets) {
        val ao = a as? kotlinx.serialization.json.JsonObject ?: continue
        val name = ao["name"]?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content } ?: ""
        val url = ao["browser_download_url"]?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content } ?: ""
        if (name.endsWith(".apk") && !name.endsWith(".idsig")) apk = url
        if (name.endsWith(".ipa")) ipa = url
    }
    if (apk.isEmpty() && ipa.isEmpty()) return null
    UpdateInfo(version, Int.MAX_VALUE, apk, ipa)
}.getOrNull()

suspend fun fetchUpdateInfo(): UpdateInfo? = updateMutex.withLock {
    if (updateCache != null && com.arcane.core.store.nowMs() - updateCacheAt < 10 * 60 * 1000L) return updateCache
    updateCacheAt = com.arcane.core.store.nowMs()
    val sources = listOf(
        "https://anime-app-l6v5.zai-ai.site/ota-manifest.json",
        "https://api.github.com/repos/SaugatXthaa/Arcane/releases/latest",
    )
    for (u in sources) {
        runCatching {
            val text = Http.text(u, timeoutMs = 12_000)
            val m = if (u.contains("api.github.com")) parseGithubRelease(text) else parseManifest(text)
            if (m != null) {
                updateCache = m
                return m
            }
        }
    }
    return null
}

/**
 * The update the user can install, or null when this build is current
 * (or the check failed — never nag on a failed fetch).
 */
suspend fun checkForAppUpdate(): UpdateInfo? {
    val m = runCatching { fetchUpdateInfo() }.getOrNull() ?: return null
    return if (m.versionCode > AppInfo.VERSION_CODE || m.version != AppInfo.VERSION) m else null
}
