package com.arcane.core

import com.arcane.BuildConfig

/** Android actual — straight from the APK's own generated BuildConfig. */
actual object AppInfo {
    actual val VERSION: String = BuildConfig.VERSION_NAME
    actual val VERSION_CODE: Int = BuildConfig.VERSION_CODE
}
