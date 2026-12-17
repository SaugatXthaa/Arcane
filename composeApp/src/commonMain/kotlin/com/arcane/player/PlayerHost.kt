package com.arcane.player

import com.arcane.data.providers.ResolvedServer

/**
 * What the player needs from its page — the watch page and the offline
 * player both implement it. The player itself is the created YouTube-style
 * player (native Media3/ExoPlayer video on Android, native AVPlayer on iOS,
 * the shared Compose chrome in PlayerScreen.kt — no WebView anywhere); this
 * contract is the app glue around it.
 */
interface PlayerHost {
    fun onBack()
    fun onNextEpisode()
    fun onPrevEpisode()
    fun hasNext(): Boolean
    fun hasPrev(): Boolean
    fun introWindow(): Pair<Long, Long>?   // seconds
    fun outroWindow(): Pair<Long, Long>    // seconds, (0, 0) = none
    fun onProgressSave(positionMs: Long, durationMs: Long)
    fun onEpisodeEnded()
    fun serverLabel(): String
    fun onServersClicked()
    fun episodeLabel(): String
    fun title(): String
    fun onQualityPicked(q: String)
    fun onPipEntered()

    /** Fullscreen toggle notify — the page must reflow the player to fill the
     *  whole screen (YouTube: fullscreen video covers everything, chrome hidden). */
    fun onFullscreenChanged(fs: Boolean) {}

    // YouTube-parity page actions (optional — default no-ops keep the offline player compiling)
    fun onMinimize() {}

    /** The floating window's X / the PiP close mark closes the playing tab
     *  completely (never expands back to fullscreen) — YouTube parity. */
    fun onCloseTab() {}
    fun likedState(): String? = null
    fun onLikeToggle() {}
    fun onDislikeToggle() {}
    fun onSaveToList() {}
    fun onShareClick() {}
    fun onDownloadClick() {}
    fun onCommentsClick() {}
    fun onOpenSubtitleStyle() {}

    fun serverGroup(): String = ""
    fun servers(): List<ResolvedServer> = emptyList()
    fun serverId(): String = ""
    fun onPickServer(id: String) {}
    fun serversLoading(): Boolean = false
    fun onAudioPick(lang: String) {}
    fun audioLang(): String = "sub"
    fun epNumber(): Int = 0
    fun totalEps(): Int = 0
    fun onGoEp(n: Int) {}

    // ---- v3.41 (ytkace-parity feature hooks) ----

    /** YouTube video key for the playing content — powers SponsorBlock,
     *  Return YouTube Dislike and DeArrow. Empty = none (features idle). */
    fun videoId(): String = ""

    /** Caption file URL for a track label — the transcript feature. */
    fun subtitleUrlFor(label: String): String? = null

    /** The user tapped a queued item (possibly another series) in the queue sheet. */
    fun onPlayFromQueue(mediaId: Int, episode: Int) {}
}
