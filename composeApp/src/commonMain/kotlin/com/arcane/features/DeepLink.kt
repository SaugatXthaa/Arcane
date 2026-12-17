package com.arcane.features

import androidx.compose.runtime.mutableStateOf

/**
 * Deep links — the ytkace "open links directly" feature. Shared watch links
 * (arcane://watch?v=..&ep=..&t=..) open the app straight on the watch page.
 * The platform entry points (Android MainActivity intents / iOS onOpenURL)
 * feed [handle]; AppRoot consumes the pending link once composed.
 */
object DeepLink {

    /** Last incoming link URL (null = none pending). */
    val pending = mutableStateOf<String?>(null)

    /** Feed an incoming URL from the platform layer. */
    fun handle(url: String) {
        if (url.isNotBlank()) pending.value = url
    }

    /** Clear after the router consumed the link. */
    fun consume() {
        pending.value = null
    }

    /**
     * Parse a watch deep link — accepts both the shared `arcane://watch?…`
     * form and the legacy `https://arcane.app/watch?…` form. Returns
     * (mediaId, episode, startAtSec) or null when the link is not a watch link.
     */
    fun parseWatch(url: String): Triple<Int, Int, Long>? = runCatching {
        val u = url.trim()
        val query = when {
            u.startsWith("arcane://watch?", ignoreCase = true) -> u.substringAfter("arcane://watch?", "")
            u.startsWith("arcane:///watch?", ignoreCase = true) -> u.substringAfter("arcane:///watch?", "")
            u.contains("arcane.app/watch?") -> u.substringAfter("arcane.app/watch?", "")
            else -> return null
        }
        var mediaId = -1
        var ep = 1
        var startAt = 0L
        query.split('&').forEach { pair ->
            val k = pair.substringBefore('=').lowercase()
            val v = pair.substringAfter('=', "")
            when (k) {
                "v" -> mediaId = v.toIntOrNull() ?: -1
                "ep" -> ep = v.toIntOrNull()?.coerceAtLeast(1) ?: 1
                "t" -> startAt = (v.toDoubleOrNull() ?: 0.0).times(1000).toLong().coerceAtLeast(0L)
            }
        }
        if (mediaId <= 0) null else Triple(mediaId, ep, startAt)
    }.getOrNull()
}

/** Swift bridge — ArcaneApp.onOpenURL forwards the incoming URL here. */
fun handleIncomingLink(url: String) {
    DeepLink.handle(url)
}
