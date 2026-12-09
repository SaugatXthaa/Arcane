# ARCANE iOS — IPA build paths

ARCANE is a pure-native KMP + Compose Multiplatform app. There is **no WebView, no
Capacitor, no Xcode requirement** for building the iOS app itself: the `iosArm64`
standalone executable produced from `composeApp` IS the app (pure-Kotlin
`UIApplicationMain` bootstrap in `composeApp/src/iosMain/kotlin/com/arcane/ios/AppLauncher.kt`,
registered with the Scriptura-proven `UIResponder + Meta` pattern and passed to
`UIApplicationMain` via a direct `NSStringFromClass(ArcaneAppDelegate)` reference).

## v3.21.0 launch-crash fix — what changed and why

The v3.20.0 IPA died instantly on the user's iPhone (SideStore). Root causes, all
fixed here — the same fixes Scriptura shipped for the identical on-device crash:

1. **AppDelegate registration** — `ArcaneAppDelegate::class as ObjCClass` KClass cast
   was not a supported bridge: at runtime it throws before anything renders or hands
   `UIApplicationMain` an unresolvable class name (black screen, instant death).
   Now: `class ArcaneAppDelegate : UIResponder, UIApplicationDelegateProtocol` with
   `companion object : UIResponderMeta(), UIApplicationDelegateProtocolMeta`,
   `@ObjCObjectBase.OverrideInit` constructor, explicit window property override, and
   the direct class reference in `NSStringFromClass(ArcaneAppDelegate)`.
2. **Missing icons** — the old CI generated icons with a Python step that failed
   silently, shipping a bundle with ZERO icon files (blank white icon in SideStore).
   Icons are now committed at `iosApp/Icons/` and verified by a structure gate.
3. **`UIBackgroundModes: [audio, fetch, processing]`** — free SideStore profiles
   cannot grant `fetch`/`processing`. Removed; the audio session is configured in code.
4. **Signature shape** — the packaging now ships a VIRGIN single-binary IPA (every
   pre-existing signature stripped and verified gone), the shape every re-signing
   tool handles cleanly on ~20 MB binaries.
5. **Structure gates** — the packaging script FAILS the build if: a Frameworks/ dir
   exists, the binary links ComposeApp.framework, the binary is smaller than 8 MB
   (Compose/Skia missing), icons are missing, or the plist executable mismatches.
6. **Runtime verification** — `.github/workflows/ios-sim-test.yml` boots the REAL
   app on an iOS simulator and requires it to survive TWO 45 s/30 s launches before
   any IPA ships.
7. **Crash black box** — NSUserDefaults-backed forensics (`ar_*` keys): uncaught
   Kotlin exception hook, 4 Hz heartbeat with jetsam headroom, stage timeline, and
   a previous-run verdict dialog in the app, so a device-only death can never be
   silent again.

Two supported paths to a distributable IPA:

## Path A — Offline pipeline (any machine, no Apple account) — THIS IS WHAT CI SHIPS

Builds a **virgin unsigned arm64 IPA** installable with SideStore, Sideloadly,
AltStore/PAL, ESign, Scarlet, TrollStore (these tools sign it with your own Apple ID
at install time). The virgin shape (zero pre-existing signatures) is the input those
tools handle cleanly.

```bash
# 1. build the iOS executable (cross-compiles on Linux/macOS CI)
./gradlew :composeApp:linkReleaseExecutableIosArm64

# 2. package (virgin mode + structure gates)
./scripts/package-ios-ipa.sh \
  composeApp/build/bin/iosArm64/releaseExecutable/ArcaneIos.kexe \
  ARCANE-3.21.0-ios-arm64.ipa
```

What it produces:

```
ARCANE-3.21.0-ios-arm64.ipa
└── Payload/
    └── Arcane.app/
        ├── Arcane              # Mach-O arm64 executable (Kotlin/Native, virgin)
        ├── Info.plist          # bundle id com.arcane, MinOS 14.0, all orientations
        ├── PkgInfo
        └── AppIcon60x60@2x/@3x.png   # committed real icons
```

## Path B — xtool (signed IPA with YOUR OWN Apple ID) — recommended install path

[xtool](https://github.com/xtool-org/xtool) signs the IPA with a development
certificate provisioned from your own Apple ID and installs it over USB — no
third-party signer, no shared purchased certificate, no on-device patching. This is
the zero-re-sign install path (Msg 36 request):

```bash
# on your PC (Linux/macOS), with the iPhone connected over USB:
./iosApp/install-with-xtool.sh ARCANE-3.21.0-ios-arm64.ipa
```

The script downloads/installs xtool, lists devices, walks Apple ID + 2FA (first run
only), signs with your own certificate and installs. Free Apple ID signatures are
valid for 7 days; re-run to refresh. After install: Settings > General > VPN &
Device Management → trust the developer profile, then launch ARCANE.

## Device installation (Path A)

- **SideStore / Sideloadly / AltStore PAL / ESign / Scarlet**: open the IPA, sign with
  YOUR OWN Apple ID, install. (Shared/bought certificates get rejected by Apple's
  online validation and the app dies online — always use your own.)
- **TrollStore**: installs the virgin IPA directly.
- Voice search needs Microphone + Speech Recognition permissions granted on first
  run (both usage strings are in Info.plist).

## Version

Current: **3.21.0 (build 42)** — set in `composeApp/build.gradle.kts` (Android),
`scripts/package-ios-ipa.sh` (offline IPA) and the workflows.
