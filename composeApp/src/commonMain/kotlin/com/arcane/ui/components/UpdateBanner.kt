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

/** true when semver a > b ("3.27.0" > "3.26.0"). */
private fun semverGreater(a: String, b: String): Boolean {
    val pa = a.split('.').map { it.filter { c -> c.isDigit() }.toIntOrNull() ?: 0 }
    val pb = b.split('.').map { it.filter { c -> c.isDigit() }.toIntOrNull() ?: 0 }
    for (i in 0 until maxOf(pa.size, pb.size)) {
        val x = pa.getOrElse(i) { 0 }
        val y = pb.getOrElse(i) { 0 }
        if (x != y) return x > y
    }
    return false
}

suspend fun fetchUpdateInfo(): UpdateInfo? = updateMutex.withLock {
    if (updateCache != null && com.arcane.core.store.nowMs() - updateCacheAt < 10 * 60 * 1000L) return updateCache
    updateCacheAt = com.arcane.core.store.nowMs()
    val sources = listOf(
        "https://ytplayer-media3-bju7.zai-ai.site/ota-manifest.json",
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
 *
 * Version-code comparison for the manifest lane; semver comparison for the
 * GitHub lane (whose code is a sentinel). A DIFFERENT-but-older version must
 * never show as "available" (the "3.25.0 available — you are on 3.26.0" bug).
 */
suspend fun checkForAppUpdate(): UpdateInfo? {
    // Consult BOTH lanes and take the newest candidate. The site manifest can
    // lag releases (site deploys are independent of tag pushes) — a stale
    // manifest must never shadow a newer GitHub release ("up to date" while a
    // new version exists), and vice versa.
    fun isNewer(m: UpdateInfo): Boolean =
        m.versionCode > AppInfo.VERSION_CODE ||
            (m.versionCode == Int.MAX_VALUE && semverGreater(m.version, AppInfo.VERSION))

    val manifest = runCatching { fetchManifestInfo() }.getOrNull()
    val github = runCatching { fetchGithubInfo() }.getOrNull()
    return listOfNotNull(manifest, github)
        .filter { isNewer(it) }
        .maxByOrNull { it.versionCode }
}

/** Site OTA manifest lane. */
suspend fun fetchManifestInfo(): UpdateInfo? = runCatching {
    val text = Http.text("https://ytplayer-media3-bju7.zai-ai.site/ota-manifest.json", timeoutMs = 12_000)
    parseManifest(text)
}.getOrNull()

/** GitHub latest-release lane. */
suspend fun fetchGithubInfo(): UpdateInfo? = runCatching {
    val text = Http.text("https://api.github.com/repos/SaugatXthaa/Arcane/releases/latest", timeoutMs = 12_000)
    parseGithubRelease(text)
}.getOrNull()
