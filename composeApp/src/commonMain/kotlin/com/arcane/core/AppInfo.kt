package com.arcane.core

/**
 * Single source of truth for the native app version. Keep in sync with
 * composeApp/build.gradle.kts (versionName / versionCode) and with the
 * release workflow asset names (scripts in .github/workflows/build.yml).
 */
object AppInfo {
    const val VERSION = "3.25.0"
    const val VERSION_CODE = 46
}
