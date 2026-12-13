package com.arcane.core

/**
 * Single source of truth for the native app version — EXPECT/ACTUAL so the
 * value can NEVER drift from the real build again. The old hardcoded
 * constants (3.35.0/56) lagged behind the actual releases, so Settings kept
 * claiming "ARCANE 3.37.0 available — you are on 3.35.0" to users who were
 * already on the latest build.
 *
 *   Android → BuildConfig.VERSION_NAME / VERSION_CODE (composeApp gradle)
 *   iOS     → the IPA shell's CFBundleShortVersionString / CFBundleVersion
 *             (injected by scripts/package-ios-ipa.sh from ARCANE_VERSION).
 *
 * The gradle versionName/versionCode and the CI ARCANE_VERSION/ARCANE_BUILD
 * stamp remain the upstream sources; they now flow into the app untouched.
 */
expect object AppInfo {
    val VERSION: String
    val VERSION_CODE: Int
}
