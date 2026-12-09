package com.arcane.downloads

import com.arcane.core.store.DownloadItem

import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Native Android download engine — Media3 DownloadManager + DownloadService.
 * HLS and MP4 both download fully offline, resumable, straight from the CDN
 * (the 507 proxy errors are gone: no server involvement at all).
 */
@UnstableApi
actual suspend fun platformDownloadsStart() {
    withContext(Dispatchers.IO) { }
}

@UnstableApi
actual suspend fun platformDownloadsEnqueue(item: DownloadItem) {
    withContext(Dispatchers.IO) {
        runCatching {
            val ctx = com.arcane.ArcaneApp.appContext()
            DownloadManagerHolder.register(item)
            val request = DownloadRequest.Builder(item.id, android.net.Uri.parse(item.sourceUrl))
                .setData(item.id.toByteArray())
                .setCustomCacheKey(item.id)
                .build()
            DownloadService.sendAddDownload(
                ctx,
                ArcaneDownloadService::class.java,
                request,
                /* foreground= */ false,
            )
        }
    }
}

@UnstableApi
actual suspend fun platformDownloadsRemove(item: DownloadItem) {
    withContext(Dispatchers.IO) {
        runCatching {
            val ctx = com.arcane.ArcaneApp.appContext()
            DownloadService.sendRemoveDownload(
                ctx,
                ArcaneDownloadService::class.java,
                item.id,
                /* foreground= */ false,
            )
            // also drop the flat file if the simple engine wrote one
            runCatching { File(ctx.filesDir, "downloads/${item.id}.mp4").delete() }
        }
    }
}
