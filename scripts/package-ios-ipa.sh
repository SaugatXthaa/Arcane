#!/bin/bash
# Package ARCANE iOS IPA from the Kotlin/Native standalone executable.
# Repo-relative version — run from the repository root:
#   ./scripts/package-ios-ipa.sh [kexe-path] [output-ipa]
set -e
KEXE="${1:-composeApp/build/bin/iosArm64/releaseExecutable/ArcaneIos.kexe}"
OUT="${2:-ARCANE-3.20.0-ios-arm64.ipa}"
STAGE=$(mktemp -d /tmp/ipa-stage.XXXXXX)
APP=Arcane.app

[ -f "$KEXE" ] || { echo "ERROR: executable not found: $KEXE"; echo "Run: ./gradlew :composeApp:linkReleaseExecutableIosArm64"; exit 1; }
mkdir -p "$STAGE/Payload/$APP"

# 1. executable
cp "$KEXE" "$STAGE/Payload/$APP/Arcane"
chmod 755 "$STAGE/Payload/$APP/Arcane"

# 2. Info.plist
cat > "$STAGE/Payload/$APP/Info.plist" << 'PLIST'
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
	<key>CFBundleDevelopmentRegion</key><string>en</string>
	<key>CFBundleDisplayName</key><string>ARCANE</string>
	<key>CFBundleExecutable</key><string>Arcane</string>
	<key>CFBundleIdentifier</key><string>com.arcane</string>
	<key>CFBundleInfoDictionaryVersion</key><string>6.0</string>
	<key>CFBundleName</key><string>Arcane</string>
	<key>CFBundlePackageType</key><string>APPL</string>
	<key>CFBundleShortVersionString</key><string>3.20.0</string>
	<key>CFBundleVersion</key><string>41</string>
	<key>CFBundleIcons</key>
	<dict>
		<key>CFBundlePrimaryIcon</key>
		<dict>
			<key>CFBundleIconFiles</key>
			<array><string>AppIcon60x60</string></array>
			<key>CFBundleIconName</key><string>AppIcon</string>
		</dict>
	</dict>
	<key>LSRequiresIPhoneOS</key><true/>
	<key>MinimumOSVersion</key><string>14.0</string>
	<key>NSMicrophoneUsageDescription</key>
	<string>ARCANE uses the microphone for voice search.</string>
	<key>NSSpeechRecognitionUsageDescription</key>
	<string>ARCANE uses speech recognition for voice search.</string>
	<key>UIBackgroundModes</key>
	<array><string>audio</string><string>fetch</string><string>processing</string></array>
	<key>UILaunchScreen</key><dict/>
	<key>UIRequiredDeviceCapabilities</key><array><string>arm64</string></array>
	<key>UIRequiresFullScreen</key><true/>
	<key>UIStatusBarStyle</key><string>UIStatusBarStyleDarkContent</string>
	<key>UISupportedInterfaceOrientations</key>
	<array>
		<string>UIInterfaceOrientationPortrait</string>
		<string>UIInterfaceOrientationLandscapeLeft</string>
		<string>UIInterfaceOrientationLandscapeRight</string>
	</array>
	<key>UISupportedInterfaceOrientations~ipad</key>
	<array>
		<string>UIInterfaceOrientationPortrait</string>
		<string>UIInterfaceOrientationPortraitUpsideDown</string>
		<string>UIInterfaceOrientationLandscapeLeft</string>
		<string>UIInterfaceOrientationLandscapeRight</string>
	</array>
	<key>UITargetDeviceFamily</key><array><integer>1</integer><integer>2</integer></array>
</dict>
</plist>
PLIST

# 3. PkgInfo
printf 'APPL????' > "$STAGE/Payload/$APP/PkgInfo"

# 4. icons
ICON_SRC="composeApp/src/androidMain/res/mipmap-xxxhdpi/ic_launcher.png"
if [ -f "$ICON_SRC" ] && command -v python3 >/dev/null; then
  python3 - "$ICON_SRC" "$STAGE/Payload/$APP" << 'PYEOF' || true
import sys
try:
    from PIL import Image
except ImportError:
    sys.exit(0)
src = Image.open(sys.argv[1]).convert("RGBA")
for name, size in [("AppIcon60x60@2x.png", 120), ("AppIcon60x60@3x.png", 180)]:
    src.resize((size, size), Image.LANCZOS).save(f"{sys.argv[2]}/{name}")
PYEOF
fi

# 5. optional ad-hoc pseudo-sign (sideloaders re-sign anyway)
if command -v ldid >/dev/null 2>&1; then
  ldid -S "$STAGE/Payload/$APP/Arcane" || true
fi

# 6. zip → ipa
rm -f "$OUT"
cd "$STAGE" && zip -qry "$OLDPWD/$OUT" Payload
echo "IPA packaged: $OLDPWD/$OUT"
rm -rf "$STAGE"
