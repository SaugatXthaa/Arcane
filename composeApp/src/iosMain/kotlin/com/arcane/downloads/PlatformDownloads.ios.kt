package com.arcane.downloads

import com.arcane.core.store.DownloadItem
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import platform.Foundation.NSFileManager

/**
 * iOS download bridge. The transport now lives entirely in the shared
 * Kotlin engine (com.arcane.downloads.DownloadEngine), so this platform
 * file only cleans up artifacts left behind by versions before v3.22.
 */
@OptIn(ExperimentalForeignApi::class)
actual suspend fun platformDownloadsRemove(item: DownloadItem) {
    withContext(Dispatchers.Default) {
        runCatching {
            val dir = com.arcane.core.store.dataDirPath() + "/downloads"
            val id = item.id.replace(Regex("[^a-zA-Z0-9_-]"), "_")
            NSFileManager.defaultManager.removeItemAtPath("$dir/$id.mp4", null)
            NSFileManager.defaultManager.removeItemAtPath("$dir/$id.mp4.chunks", null)
        }
    }
}
<<<<<<< HEAD
=======

actual fun platformDownloadsKick() {
    // iOS: no foreground-service model — the shared engine's coroutines and
    // the in-app queue UI carry the progress (system notifications are not
    // available to an unsigned build)
}
>>>>>>> main
