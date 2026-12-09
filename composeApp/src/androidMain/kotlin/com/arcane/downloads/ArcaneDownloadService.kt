package com.arcane.downloads

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.Requirements
import com.arcane.core.store.DownloadItem
import java.io.File
import java.util.concurrent.Executors

/**
 * Media3 DownloadService — real background downloads with progress
 * notifications. HLS and MP4 both download natively, resumable, straight
 * from the CDN (the 507 proxy errors are gone: no server involvement).
 */
@UnstableApi
class ArcaneDownloadService : DownloadService(
    /* foregroundNotificationId = */ 4711,
    /* foregroundNotificationUpdateInterval = */ 1000,
) {

    override fun getDownloadManager(): DownloadManager {
        val ctx = applicationContext
        val cache: Cache = SimpleCache(
            File(ctx.filesDir, "downloads/media"),
            androidx.media3.datasource.cache.NoOpCacheEvictor(),
            StandaloneDatabaseProvider(ctx),
        )
        val okhttpClient = okhttp3.OkHttpClient.Builder()
            .connectTimeout(java.time.Duration.ofSeconds(20))
            .readTimeout(java.time.Duration.ofSeconds(60))
            .build()
        val upstream: DataSource.Factory = OkHttpDataSource.Factory(okhttpClient)
            .setUserAgent("Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 Chrome/140 Mobile Safari/537.36")
        val dsFactory: DataSource.Factory = CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(DefaultDataSource.Factory(ctx, upstream))
        val manager = DownloadManager(
            ctx,
            StandaloneDatabaseProvider(ctx),
            cache,
            dsFactory,
            Executors.newSingleThreadExecutor(),
        )
        manager.requirements = Requirements(Requirements.NETWORK)
        manager.addListener(object : DownloadManager.Listener {
            override fun onDownloadChanged(
                manager: DownloadManager,
                download: Download,
                finalException: Exception?,
            ) {
                val id = download.request.id
                val item = DownloadManagerHolder.byDownloadId(id) ?: return
                val state = when {
                    finalException != null -> "failed"
                    download.state == Download.STATE_COMPLETED -> "done"
                    download.state == Download.STATE_FAILED -> "failed"
                    else -> "downloading"
                }
                com.arcane.downloads.DownloadManager.updateByPlatform(id) {
                    it.copy(
                        state = state,
                        progressPct = (download.percentDownloaded / 100f).coerceIn(0f, 1f),
                        bytesDownloaded = download.bytesDownloaded,
                        bytesTotal = download.contentLength,
                        errorMsg = finalException?.message ?: "",
                    )
                }
            }
        })
        return manager
    }

    override fun getScheduler(): androidx.media3.exoplayer.scheduler.Scheduler? = null

    override fun getForegroundNotification(downloads: MutableList<Download>, notMetRequirements: Int): Notification {
        val active = downloads.firstOrNull()
        val pct = active?.percentDownloaded?.toInt() ?: 0
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel("arcane_dl", "Downloads", NotificationManager.IMPORTANCE_LOW))
        }
        return NotificationCompat.Builder(this, "arcane_dl")
            .setContentTitle("ARCANE download")
            .setContentText(if (active != null) "Downloading • $pct%" else "Download service")
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOnlyAlertOnce(true)
            .setProgress(100, pct, false)
            .build()
    }
}

/** Bridge between the common download state and Media3 ids. */
@UnstableApi
object DownloadManagerHolder {
    private val map = HashMap<String, DownloadItem>()

    @Synchronized
    fun register(item: DownloadItem) { map[item.id] = item }

    @Synchronized
    fun byDownloadId(id: String): DownloadItem? = map[id]
}
