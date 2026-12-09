package com.arcane.core.store

import com.arcane.ArcaneApp

actual fun dataDirPath(): String = ArcaneApp.appContext().filesDir.absolutePath

actual fun platformStorageBytesFree(path: String): Long = try {
    val f = java.io.File(path.ifEmpty { dataDirPath() })
    f.usableSpace
} catch (_: Throwable) { 0L }

actual fun platformStorageBytesTotal(path: String): Long = try {
    val f = java.io.File(path.ifEmpty { dataDirPath() })
    f.totalSpace
} catch (_: Throwable) { 0L }

actual fun platformModel(): String = try {
    android.os.Build.MODEL
} catch (_: Throwable) { "Android" }

actual fun platformName(): String = "Android ${android.os.Build.VERSION.RELEASE}"


actual fun openExternalUrl(url: String) {
    runCatching {
        val ctx = ArcaneApp.appContext()
        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(intent)
    }
}


actual fun nowMs(): Long = System.currentTimeMillis()


/** Metered-network probe (meeteube Wi-Fi-only gating) — ConnectivityManager. */
actual fun isMeteredNetwork(): Boolean = try {
    val ctx = ArcaneApp.appContext()
    val cm = ctx.getSystemService(android.content.Context.CONNECTIVITY_SERVICE)
        as android.net.ConnectivityManager
    if (android.os.Build.VERSION.SDK_INT >= 23) cm.isActiveNetworkMetered else false
} catch (_: Throwable) { false
}
