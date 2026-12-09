package com.arcane.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arcane.core.AppInfo
import com.arcane.core.net.Http
import com.arcane.core.store.openExternalUrl
import com.arcane.core.store.platformName
import com.arcane.core.theme.LocalArcaneColors
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * In-app OTA update banner — 1:1 port of the web UpdateBanner.tsx.
 *
 * Fetches /ota-manifest.json from the deployed site, falling back to the
 * GitHub latest release. Shown ONLY when the released build code is newer
 * than this build's code — users on the newest version never see it. The
 * action button opens the release asset in the system browser (APK on
 * Android, IPA on iOS).
 */
private data class OtaManifest(
    val latestVersion: String,
    val latestVersionCode: Int,
    val apkUrl: String,
    val ipaUrl: String,
)

/** Session cache — one fetch per 10 minutes, shared across screen visits. */
private var otaCache: OtaManifest? = null
private var otaCacheAt = 0L
private val otaMutex = Mutex()

private val OTA_JSON = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; isLenient = true }

private fun parseManifest(text: String): OtaManifest? = runCatching {
    val o = OTA_JSON.parseToJsonElement(text).let { it as? kotlinx.serialization.json.JsonObject } ?: return null
    val v = o["latestVersion"]?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content } ?: return null
    val code = o["latestVersionCode"]?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull() } ?: return null
    val apk = o["apkUrl"]?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content } ?: ""
    val ipa = o["ipaUrl"]?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content } ?: ""
    OtaManifest(v, code, apk, ipa)
}.getOrNull()

private fun parseGithubRelease(text: String): OtaManifest? = runCatching {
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
    OtaManifest(version, Int.MAX_VALUE, apk, ipa)
}.getOrNull()

private suspend fun fetchOtaManifest(): OtaManifest? = otaMutex.withLock {
    if (otaCache != null && com.arcane.core.store.nowMs() - otaCacheAt < 10 * 60 * 1000L) return otaCache
    otaCacheAt = com.arcane.core.store.nowMs()
    val sources = listOf(
        "https://anime-app-l6v5.zai-ai.site/ota-manifest.json",
        "https://api.github.com/repos/SaugatXthaa/Arcane/releases/latest",
    )
    for (u in sources) {
        runCatching {
            val text = Http.text(u, timeoutMs = 12_000)
            val m = if (u.contains("api.github.com")) parseGithubRelease(text) else parseManifest(text)
            if (m != null) {
                otaCache = m
                return m
            }
        }
    }
    return null
}

@Composable
fun UpdateBanner(modifier: Modifier = Modifier) {
    val arcane = LocalArcaneColors.current
    var manifest by remember { mutableStateOf<OtaManifest?>(null) }
    var dismissed by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val m = fetchOtaManifest()
        if (m != null && m.latestVersionCode > AppInfo.VERSION_CODE) manifest = m
    }

    val m = manifest
    if (m == null || dismissed) return

    val isAndroid = platformName().startsWith("Android")
    val actionUrl = if (isAndroid) m.apkUrl.ifEmpty { m.ipaUrl } else m.ipaUrl.ifEmpty { m.apkUrl }
    val actionLabel = if (isAndroid) "APK" else "IPA"

    Row(
        modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 4.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(arcane.surface)
            .border(0.5.dp, arcane.line, RoundedCornerShape(16.dp))
            .padding(start = 12.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // brand-tinted download icon (web: h-9 w-9 rounded-full bg-brand/15 text-brand)
        Box(
            Modifier.size(36.dp).clip(CircleShape).background(arcane.brand.copy(alpha = 0.15f)),
            contentAlignment = Alignment.Center,
        ) {
            WebIcon("download", size = 18.dp, color = arcane.brand, strokeWidth = 2.dp)
        }
        Spacer(Modifier.width(12.dp))
        androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
            Text(
                "ARCANE ${m.latestVersion} available",
                color = arcane.text,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "You are on ${AppInfo.VERSION} (build ${AppInfo.VERSION_CODE}) — update for the latest features",
                color = arcane.text2,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(6.dp))
        if (actionUrl.isNotEmpty()) {
            Text(
                actionLabel,
                color = arcane.bg,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(RoundedCornerShape(100.dp))
                    .background(arcane.text)
                    .clickable { openExternalUrl(actionUrl) }
                    .padding(horizontal = 14.dp, vertical = 7.dp),
            )
        }
        Box(
            Modifier.size(30.dp).clip(CircleShape).clickable { dismissed = true },
            contentAlignment = Alignment.Center,
        ) {
            WebIcon("x", size = 16.dp, color = arcane.text2)
        }
    }
}
