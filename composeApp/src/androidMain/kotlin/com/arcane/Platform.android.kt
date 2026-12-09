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


actual fun nowMs(): Long = System.currentTimeMillis()
