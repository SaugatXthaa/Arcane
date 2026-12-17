#!/bin/bash
# Builds the FRAMEWORK-FREE single-binary ARCANE IPA from the Kotlin/Native
# linkReleaseExecutableIosArm64 output (the pure-Kotlin UIApplicationMain
# entry in AppLauncher.kt). No Swift compiler, no Xcode, and critically NO
# embedded framework: the .app contains exactly ONE Mach-O binary + Info.plist
# + icons.
#
# Ported from Scriptura's iosApp/build-kt-ipa.sh — the script whose output is
# PROVEN to open and run on the user's iPhone via SideStore, after the
# framework-embedding variant was killed on-device by the re-signing tool.
#
# Why this shape: on-device re-signing tools (ESign/SideStore class) corrupt
# the replacement of an existing signature blob on LARGE binaries — launch
# validation passes, then a silent SIGKILL when a corrupted code page first
# executes. A VIRGIN single-binary .app (zero pre-existing signatures) is the
# shape every such tool handles cleanly.
#
# Usage:
#   ./scripts/package-ios-ipa.sh <executable> <output.ipa> [--adhoc]
#       default  → VIRGIN IPA: every pre-existing signature (the linker's
#                  ad-hoc LC_CODE_SIGNATURE) is stripped, so re-signing tools
#                  start from zero.
#       --adhoc  → keep/sign an ad-hoc signature (simulator installs).
set -euo pipefail

EXE_IN="${1:?usage: package-ios-ipa.sh <executable> <output.ipa> [--adhoc]}"
OUT_IPA="${2:?usage: package-ios-ipa.sh <executable> <output.ipa> [--adhoc]}"
shift 2

ADHOC=0
while [ $# -gt 0 ]; do
  case "$1" in
    --adhoc) ADHOC=1 ;;
    *) echo "unknown option: $1" >&2; exit 2 ;;
  esac
  shift
done

HERE="$(cd "$(dirname "$0")/.." && pwd)"   # repo root
INVOCATION_DIR="$PWD"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

APP="$WORK/Payload/Arcane.app"
mkdir -p "$APP"

echo "▸ single-binary bundling (framework-free kt variant)"
cp "$EXE_IN" "$APP/Arcane"
chmod +x "$APP/Arcane"

# ── Info.plist ──────────────────────────────────────────────────────────────
# UIBackgroundModes carries ONLY `audio` (background playback) — `fetch` and
# `processing` stay out (free SideStore profiles cannot grant them and the
# older plist carrying all three broke installs). NSPhotoLibraryAddUsage
# Description is required by the download export feature. Mic + speech strings
# stay for voice search. Version/CFBundleVersion stamped from gradle below.
APP_VERSION="${ARCANE_VERSION:-3.23.0}"
APP_BUILD="${ARCANE_BUILD:-44}"
cat > "$APP/Info.plist" << PLIST
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
        <key>CFBundleDevelopmentRegion</key>
        <string>en</string>
        <key>CFBundleURLTypes</key>
        <array>
                <dict>
                        <key>CFBundleURLName</key>
                        <string>app.arcane.watch</string>
                        <key>CFBundleURLSchemes</key>
                        <array>
                                <string>arcane</string>
                        </array>
                </dict>
        </array>
        <key>CFBundleDisplayName</key>
        <string>ARCANE</string>
        <key>CADisableMinimumFrameDurationOnPhone</key>
        <true/>
        <key>CFBundleIcons</key>
        <dict>
                <key>CFBundlePrimaryIcon</key>
                <dict>
                        <key>CFBundleIconFiles</key>
                        <array>
                                <string>AppIcon60x60</string>
                        </array>
                        <key>CFBundleIconName</key>
                        <string>AppIcon</string>
                </dict>
        </dict>
        <key>CFBundleExecutable</key>
        <string>Arcane</string>
        <key>CFBundleIdentifier</key>
        <string>com.arcane</string>
        <key>CFBundleInfoDictionaryVersion</key>
        <string>6.0</string>
        <key>CFBundleName</key>
        <string>Arcane</string>
        <key>CFBundlePackageType</key>
        <string>APPL</string>
        <key>CFBundleShortVersionString</key>
        <string>${APP_VERSION}</string>
        <key>CFBundleVersion</key>
        <string>${APP_BUILD}</string>
        <key>LSRequiresIPhoneOS</key>
        <true/>
        <key>MinimumOSVersion</key>
        <string>14.0</string>
        <key>NSAppTransportSecurity</key>
        <dict>
                <key>NSAllowsArbitraryLoads</key>
                <true/>
                <key>NSAllowsArbitraryLoadsForMedia</key>
                <true/>
        </dict>
        <key>NSMicrophoneUsageDescription</key>
        <string>ARCANE uses the microphone for voice search.</string>
        <key>NSSpeechRecognitionUsageDescription</key>
        <string>ARCANE uses speech recognition for voice search.</string>
        <key>NSPhotoLibraryAddUsageDescription</key>
        <string>ARCANE saves downloaded episodes to your Photos when you export them.</string>
        <key>UIBackgroundModes</key>
        <array>
                <string>audio</string>
        </array>
        <key>UILaunchScreen</key>
        <dict/>
        <key>UIRequiredDeviceCapabilities</key>
        <array>
                <string>arm64</string>
        </array>
        <key>UISupportedInterfaceOrientations</key>
        <array>
                <string>UIInterfaceOrientationPortrait</string>
                <string>UIInterfaceOrientationLandscapeLeft</string>
                <string>UIInterfaceOrientationLandscapeRight</string>
        </array>
</dict>
</plist>
PLIST

# PkgInfo
printf 'APPL????' > "$APP/PkgInfo"

# home-screen icons (committed real PNGs — never generated on CI, the old
# PIL step failed silently there and shipped a bundle with NO icons, which
# is the blank white icon SideStore showed)
if [ -d "$HERE/iosApp/Icons" ]; then
  cp "$HERE/iosApp/Icons/"*.png "$APP/"
fi

# NO web player bundle — playback is 100% native now (AVPlayer engine +
# shared Compose chrome compiled into the binary). The old iosApp/webplayer
# WKWebView bundle was removed permanently with the WebView engine.

if [ "$ADHOC" = "1" ]; then
  echo "▸ ad-hoc signing (simulator/sideload fallback)"
  codesign --force --sign - --timestamp=none "$APP" >/dev/null 2>&1 || codesign --force --sign - "$APP"
  codesign --verify --strict --verbose=1 "$APP"
  echo "  ad-hoc signature verified OK"
else
  echo "▸ virgin mode — stripping the linker's pre-existing ad-hoc signature"
  codesign --remove-signature "$APP/Arcane" 2>/dev/null || true
  rm -rf "$APP/_CodeSignature"
  if otool -l "$APP/Arcane" | grep -q LC_CODE_SIGNATURE; then
    echo "!! main binary still carries LC_CODE_SIGNATURE — virgin strip failed" >&2
    exit 1
  fi
  echo "  single binary carries zero code signatures"
fi

# ── Structure gate: prove the framework-free shape ──────────────────────
if [ -d "$APP/Frameworks" ]; then
  echo "!! Frameworks/ dir present — this must be a SINGLE-binary .app" >&2
  exit 1
fi
if otool -l "$APP/Arcane" | grep -q 'ComposeApp.framework'; then
  echo "!! binary still links ComposeApp.framework — wrong binary?" >&2
  exit 1
fi
if [ ! -f "$APP/AppIcon60x60@2x.png" ]; then
  echo "!! icon files missing from the bundle — SideStore would show a blank icon" >&2
  exit 1
fi
ARCH=$(lipo -info "$APP/Arcane" 2>/dev/null | awk -F': ' '{print $NF}')
echo "  binary architecture: $ARCH"
SIZE=$(stat -f%z "$APP/Arcane" 2>/dev/null || stat -c%s "$APP/Arcane")
echo "  single binary: $SIZE bytes (all Kotlin/Compose/Skia linked in)"
if [ "$SIZE" -lt 8000000 ]; then
  echo "!! binary suspiciously small (< 8 MB) — Compose/Skia did not link; the app would die at launch" >&2
  exit 1
fi
if ! plutil -extract CFBundleExecutable raw -o - "$APP/Info.plist" 2>/dev/null | grep -q Arcane; then
  echo "!! Info.plist CFBundleExecutable mismatch" >&2
  exit 1
fi
echo "  framework-free shape OK"

echo "▸ packing $OUT_IPA"
mkdir -p "$(dirname "$INVOCATION_DIR/$OUT_IPA")"
rm -f "$INVOCATION_DIR/$OUT_IPA"
(cd "$WORK" && zip -q -r "$INVOCATION_DIR/$OUT_IPA" Payload)

echo "✓ $OUT_IPA"
