#!/usr/bin/env bash
# agent-testers custom iOS build: Kotlin/Native simulator debug executable
# packaged as a minimal Simulator .app (same layout the device IPA uses)
set -e
cd "$(dirname "$0")/.."
mkdir -p ~/.gradle
printf 'org.gradle.jvmargs=-Xmx3g\nkotlin.daemon.jvmargs=-Xmx1g\n' >> ~/.gradle/gradle.properties
chmod +x gradlew
LOG=/tmp/gradle-ios.log
./gradlew :composeApp:linkDebugExecutableIosSimulatorArm64 --no-daemon > "$LOG" 2>&1 || {
  {
    echo "## Ios build failed — gradle tail (last 150 lines)"
    echo '```'
    tail -n 150 "$LOG"
    echo '```'
    echo "Environment:"
    echo '```'
    java -version 2>&1 | head -3
    echo "ANDROID_HOME=$ANDROID_HOME"
    ls -la gradlew | head -1
    echo '```'
  } >> "${GITHUB_STEP_SUMMARY:-/dev/stdout}"
  exit 1
}
APP=build/sim/App.app
rm -rf build/sim && mkdir -p "$APP"
cp composeApp/build/bin/iosSimulatorArm64/debugExecutable/ArcaneIos.kexe "$APP/Arcane"
cat > "$APP/Info.plist" << 'PLIST'
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
  <key>CFBundleExecutable</key><string>Arcane</string>
  <key>CFBundleIdentifier</key><string>com.arcane</string>
  <key>CFBundlePackageType</key><string>APPL</string>
  <key>CFBundleShortVersionString</key><string>3.33.0</string>
  <key>CFBundleVersion</key><string>54</string>
  <key>CFBundleSupportedPlatforms</key><array><string>iPhoneSimulator</string></array>
  <key>MinimumOSVersion</key><string>14.0</string>
  <key>UIDeviceFamily</key><array><integer>1</integer><integer>2</integer></array>
  <key>UILaunchScreen</key><dict/>
</dict>
</plist>
PLIST
ls -la "$APP"
