package com.arcane.downloads

import com.arcane.core.store.DownloadItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Android download bridge. The transport now lives entirely in the shared
 * Kotlin engine (com.arcane.downloads.DownloadEngine — parallel ranged
 * chunks + sidecar resume), so this platform file only cleans up legacy
 * Media3 artifacts left behind by versions before v3.22.
 */
actual suspend fun platformDownloadsRemove(item: DownloadItem) {
    withContext(Dispatchers.IO) {
        runCatching {
            val ctx = com.arcane.ArcaneApp.appContext()
            // legacy Media3 cache + flat-file locations from the old engine
            java.io.File(ctx.filesDir, "downloads/${item.id}.mp4").delete()
            java.io.File(ctx.filesDir, "downloads/${item.id}.mp4.chunks").delete()
            val mediaDir = java.io.File(ctx.filesDir, "downloads/media")
            mediaDir.listFiles()?.forEach { f ->
                if (f.name.contains(item.id)) f.deleteRecursively()
            }
        }
    }
}
<<<<<<< HEAD
=======

actual fun platformDownloadsKick() {
    runCatching { com.arcane.downloads.DownloadService.start(com.arcane.ArcaneApp.appContext()) }
}
>>>>>>> main
