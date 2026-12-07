package com.anime.app

/**
 * In-memory carrier for the MangaReader session.
 *
 * The full page-source array (potentially a whole chapter of offline base64
 * pages) MUST NOT travel through the Binder transaction — a big array blows
 * Android's 1MB TransactionTooLargeException limit. The Capacitor call parks
 * the sources here and MangaCurlActivity picks them up when it starts.
 */
object MangaReaderSessionHolder {
    var pages: List<String> = emptyList()
    var startIndex: Int = 0
    var isRTL: Boolean = true
    var title: String = ""
    var autoTurnIntervalSec: Int = 0 // 0 = off; 3 / 5 / 8 / 12 otherwise
    var volumePageTurn: Boolean = true
    var tapZones: Boolean = true

    fun clear() {
        pages = emptyList()
        startIndex = 0
        autoTurnIntervalSec = 0
    }
}
