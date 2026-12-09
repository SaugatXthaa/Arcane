# ARCANE iOS — IPA build paths

ARCANE is a pure-native KMP + Compose Multiplatform app. There is **no WebView, no
Capacitor, no Xcode requirement** for building the iOS app itself: the `iosArm64`
standalone executable produced from `composeApp` IS the app (pure-Kotlin
`UIApplicationMain` bootstrap in `composeApp/src/iosMain/kotlin/com/arcane/ios/AppLauncher.kt`).

Two supported paths to a distributable IPA:

## Path A — Offline pipeline (any machine, no Apple account)

Builds an **unsigned arm64 IPA** installable with Sideloadly, AltStore/PAL, esign,
Scarlet, TrollStore (these tools sign it with your own Apple ID at install time).

```bash
# 1. build the iOS executable (cross-compiles from Linux/macOS/Windows CI)
./gradlew :composeApp:linkReleaseExecutableIosArm64

# 2. package
./scripts/package-ios-ipa.sh \
  composeApp/build/bin/iosArm64/releaseExecutable/ArcaneIos.kexe \
  ARCANE-3.20.0-ios-arm64.ipa
```

What it produces:

```
ARCANE-3.20.0-ios-arm64.ipa
└── Payload/
    └── Arcane.app/
        ├── Arcane              # Mach-O arm64 executable (Kotlin/Native)
        ├── Info.plist          # bundle id com.arcane, MinOS 14.0, all orientations
        ├── PkgInfo
        └── AppIcon60x60@2x/@3x.png
```

## Path B — xtool (signed IPA, Apple Developer ID or personal Apple ID)

[xtool](https://github.com/xtool-org/xtool) 2.0 (beta) builds Xcode projects on
Linux/Windows. The repo ships a minimal `iosApp/Arcane.xcodeproj` whose only Swift
code is the app shell (`ArcaneApp.swift`) embedding `ComposeApp.framework`.

```bash
# on your machine (not CI):
brew install xtool-org/tap/xtool@beta     # or the AppImage for Linux
xtool setup                               # Apple ID login + Xcode.xip → installs iOS Swift SDK

# 1. build the framework from the shared codebase
./gradlew :composeApp:linkReleaseFrameworkIosArm64
#    → composeApp/build/bin/iosArm64/releaseFramework/ComposeApp.framework

# 2. build + sign + package the shell app with xtool
cd iosApp
xtool dev build --triple arm64-apple-ios
```

Requirements for Path B: a Swift 6.4 toolchain and an `Xcode.xip` (xtool extracts
the iOS SDK from it), plus Apple ID authentication — that is why Path A exists.

## Device installation (Path A)

- **Sideloadly / AltStore PAL / esign / Scarlet**: open the IPA, sign with your
  Apple ID, install.
- **TrollStore**: installs the unsigned IPA directly.
- Voice search needs Microphone + Speech Recognition permissions granted on first
  run (both usage strings are in Info.plist).

## Version

Current: **3.20.0 (build 41)** — set in `composeApp/build.gradle.kts` (Android),
`iosApp/Arcane/Info.plist` (Swift shell) and `scripts/package-ios-ipa.sh` (offline IPA).
