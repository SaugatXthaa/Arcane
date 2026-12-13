package com.arcane.core

import platform.Foundation.NSBundle

/**
 * iOS actual — read from the IPA shell's Info.plist. CI injects
 * CFBundleShortVersionString/CFBundleVersion from ARCANE_VERSION/ARCANE_BUILD
 * (scripts/package-ios-ipa.sh); the fallbacks below only matter for a
 * locally-built shell whose plist was never stamped.
 */
actual object AppInfo {
    private inline fun <reified T> info(key: String): T? =
        NSBundle.mainBundle.objectForInfoDictionaryKey(key) as? T

    actual val VERSION: String =
        info<String>("CFBundleShortVersionString").takeIf { it?.isNotEmpty() == true } ?: "3.38.0"

    actual val VERSION_CODE: Int =
        info<String>("CFBundleVersion")?.toIntOrNull() ?: 59
}
