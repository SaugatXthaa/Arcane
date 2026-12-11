package com.arcane.downloads

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.arcane.MainActivity
import com.arcane.core.store.DownloadItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * meetube MobileDownloadService parity: a foreground dataSync service that
 * owns the download progress notifications — one notification per active
 * download with Pause / Cancel actions, a completion notification, and a
 * self-stop when the queue drains. The transport itself stays in the shared
 * DownloadEngine; this service is the Android-visible shell of the queue.
 */
class DownloadService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val postedDone = mutableSetOf<String>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel(this)
        startForeground(NOTIF_PROGRESS_ID, idleNotification())
        scope.launch {
            var lastSerialized = ""
            while (isActive) {
                val items = DownloadManager.items.value
                val active = items.filter { it.state == "downloading" || it.state == "queued" }
                val done = items.filter { it.state == "done" && !postedDone.contains(it.id) }
                if (active.isEmpty()) {
                    postDoneNotifications(done)
                    stopSelf()
                    return@launch
                }
                postDoneNotifications(done)
                val signature = active.joinToString("|") { "${it.id}:${it.progressPct.toInt()}:${it.state}" }
                if (signature != lastSerialized) {
                    lastSerialized = signature
                    active.forEachIndexed { idx, item ->
                        notifyProgress(idx, item, active.size)
                    }
                }
                delay(700)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun postDoneNotifications(done: List<DownloadItem>) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        done.forEach { item ->
            val n = NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("Downloaded")
                .setContentText("${item.title} · EP ${item.episode}")
                .setContentIntent(openAppIntent())
                .setAutoCancel(true)
                .build()
            runCatching { nm.notify(item.id.hashCode() and 0x7FFFFFFF, n) }
            postedDone.add(item.id)
        }
    }

    private fun notifyProgress(index: Int, item: DownloadItem, total: Int) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val pct = item.progressPct.toInt().coerceIn(0, 100)
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(if (total > 1) "Downloading ${index + 1} of $total" else "Downloading")
            .setContentText(progressText(item))
            .setProgress(100, pct, item.bytesTotal <= 0L)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent())
            .addAction(0, "Pause", actionIntent(ACTION_PAUSE, item.id, 1))
            .addAction(0, "Cancel", actionIntent(ACTION_CANCEL, item.id, 2))
        val notification = builder.build()
        if (Build.VERSION.SDK_INT >= 29) {
            runCatching {
                startForeground(NOTIF_PROGRESS_ID + index, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            }.onFailure { nm.notify(NOTIF_PROGRESS_ID + index, notification) }
        } else {
            startForeground(NOTIF_PROGRESS_ID + index, notification)
        }
    }

    /** meetube DownloadProgressText: "45% · 120 MB of 260 MB · 2.4 MB/s · 1:23 left". */
    private fun progressText(item: DownloadItem): String {
        val parts = mutableListOf<String>()
        parts.add("${item.progressPct.toInt()}%")
        if (item.bytesTotal > 0) {
            parts.add("${mb(item.bytesDownloaded)} of ${mb(item.bytesTotal)}")
        }
        if (item.speedBps > 0) {
            val bps = item.speedBps.toDouble()
            parts.add(if (bps >= 1024 * 1024) "${"%.1f".format(bps / (1024.0 * 1024.0))} MB/s" else "${"%.1f".format(bps / 1024.0)} KB/s")
        }
        if (item.etaSec > 0) {
            val m = item.etaSec / 60
            val s = item.etaSec % 60
            parts.add("$m:${if (s < 10) "0" else ""}$s left")
        }
        return parts.joinToString(" · ")
    }

    private fun mb(bytes: Long): String {
        val v = bytes / (1024.0 * 1024.0)
        return if (v >= 1024) "${"%.2f".format(v / 1024.0)} GB" else "${"%.0f".format(v)} MB"
    }

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        this, 10,
        Intent(this, MainActivity::class.java).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun actionIntent(action: String, itemId: String, code: Int): PendingIntent =
        PendingIntent.getBroadcast(
            this, (itemId.hashCode() + code) and 0x7FFFFFFF,
            Intent(this, DownloadActionReceiver::class.java).setAction(action).putExtra("id", itemId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun idleNotification(): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentText("Preparing downloads…")
            .setOngoing(true)
            .build()

    companion object {
        const val CHANNEL_ID = "arcane_downloads"
        const val NOTIF_PROGRESS_ID = 4210
        const val ACTION_PAUSE = "com.arcane.DOWNLOAD_PAUSE"
        const val ACTION_CANCEL = "com.arcane.DOWNLOAD_CANCEL"
        const val ACTION_STOP = "com.arcane.DOWNLOAD_STOP"

        fun ensureChannel(ctx: Context) {
            if (Build.VERSION.SDK_INT >= 26) {
                val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                    nm.createNotificationChannel(
                        NotificationChannel(CHANNEL_ID, "Downloads", NotificationManager.IMPORTANCE_LOW),
                    )
                }
            }
        }

        fun start(ctx: Context) {
            ensureChannel(ctx)
            runCatching {
                ContextCompat.startForegroundService(ctx, Intent(ctx, DownloadService::class.java))
            }
        }
    }
}

/** Pause / Cancel notification actions (meTube notification actions parity). */
class DownloadActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra("id") ?: return
        val item = DownloadManager.byId(id) ?: return
        when (intent.action) {
            DownloadService.ACTION_PAUSE -> DownloadManager.pause(item)
            DownloadService.ACTION_CANCEL -> DownloadManager.remove(item)
        }
    }
}
