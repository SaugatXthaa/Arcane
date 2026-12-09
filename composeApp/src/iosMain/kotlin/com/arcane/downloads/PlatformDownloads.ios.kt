package com.arcane.downloads

import com.arcane.core.store.DownloadItem
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSURL
import platform.Foundation.dataWithContentsOfURL
import platform.Foundation.writeToFile
import kotlin.coroutines.resume

/**
 * iOS download engine — native URLSession downloads into the app Documents
 * directory (real device storage, no proxy). HLS muxing happens in the
 * Swift layer when needed; MP4 downloads are direct.
 */
@OptIn(ExperimentalForeignApi::class)
actual suspend fun platformDownloadsStart() {}

@OptIn(ExperimentalForeignApi::class)
actual suspend fun platformDownloadsEnqueue(item: DownloadItem) {
    withContext(Dispatchers.Default) {
        runCatching {
        val url = NSURL(string = item.sourceUrl)
        val data: NSData = NSData.dataWithContentsOfURL(url) ?: NSData()
        val dir = com.arcane.core.store.dataDirPath() + "/downloads"
        NSFileManager.defaultManager.createDirectoryAtPath(
            dir, true, null, null,
        )
        val path = "$dir/${item.id}.mp4"
        data.writeToFile(path, atomically = true)
        val ok = data.length() > 0UL
        DownloadManager.updateByPlatform(item.id) {
            it.copy(
                state = if (ok) "done" else "failed",
                progressPct = if (ok) 1f else 0f,
                bytesDownloaded = data.length().toLong(),
                bytesTotal = data.length().toLong(),
                filePath = path,
                errorMsg = if (ok) "" else "Download failed",
            )
        }
        }.onFailure { e ->
            DownloadManager.updateByPlatform(item.id) { it.copy(state = "failed", errorMsg = e.message ?: "error") }
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
actual suspend fun platformDownloadsRemove(item: DownloadItem) {
    withContext(Dispatchers.Default) {
        runCatching {
            val path = com.arcane.core.store.dataDirPath() + "/downloads/${item.id}.mp4"
            NSFileManager.defaultManager.removeItemAtPath(path, null)
        }
    }
}
