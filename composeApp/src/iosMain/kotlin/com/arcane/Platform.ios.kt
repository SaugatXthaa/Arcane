package com.arcane.core.store

import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileSystemFreeSize
import platform.Foundation.NSFileSystemSize
import platform.Foundation.NSNumber
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask
import platform.UIKit.UIDevice

@OptIn(ExperimentalForeignApi::class)
actual fun dataDirPath(): String {
    val docs = NSSearchPathForDirectoriesInDomains(NSDocumentDirectory, NSUserDomainMask, true)
    return (docs.firstOrNull() as? String) ?: "/tmp/arcane"
}

@OptIn(ExperimentalForeignApi::class)
actual fun platformStorageBytesFree(path: String): Long = try {
    val dict = NSFileManager.defaultManager.attributesOfFileSystemForPath(path.ifEmpty { dataDirPath() }, null)
    (dict?.get(NSFileSystemFreeSize) as? NSNumber)?.longLongValue ?: 0L
} catch (_: Throwable) { 0L }

@OptIn(ExperimentalForeignApi::class)
actual fun platformStorageBytesTotal(path: String): Long = try {
    val dict = NSFileManager.defaultManager.attributesOfFileSystemForPath(path.ifEmpty { dataDirPath() }, null)
    (dict?.get(NSFileSystemSize) as? NSNumber)?.longLongValue ?: 0L
} catch (_: Throwable) { 0L }

actual fun platformModel(): String = UIDevice.currentDevice.model

actual fun platformName(): String = "iOS ${UIDevice.currentDevice.systemVersion}"


actual fun openExternalUrl(url: String) {
    runCatching {
        val nsurl = platform.Foundation.NSURL(string = url)
        if (nsurl != null) {
            platform.UIKit.UIApplication.sharedApplication.openURL(nsurl)
        }
    }
}


actual fun nowMs(): Long = kotlinx.datetime.Clock.System.now().toEpochMilliseconds()

/** Metered-network probe — iOS treats the active network as unmetered
 *  (meeteube Wi-Fi-only gating is enforced on Android via ConnectivityManager;
 *  iOS keeps downloads running so the queue never stalls silently). */
actual fun isMeteredNetwork(): Boolean = false
