#!/usr/bin/env bash
# agent-testers custom iOS build — JDK 21 + 4g heap like build.yml, then
# package the Kotlin/Native simulator debug executable as a Simulator .app.
set -e
cd "$(dirname "$0")/.."
J21=$(ls -d /opt/hostedtoolcache/Java_Temurin-Hotspot_jdk/21*/x64 2>/dev/null | head -1)
[ -n "$J21" ] && export JAVA_HOME="$J21" && export PATH="$J21/bin:$PATH"
echo "JAVA_HOME=$JAVA_HOME"; java -version 2>&1 | head -1
mkdir -p ~/.gradle
printf 'org.gradle.jvmargs=-Xmx4g\nkotlin.daemon.jvmargs=-Xmx2g\n' > ~/.gradle/gradle.properties
LOG=/tmp/gradle-ios.log
./gradlew :composeApp:linkArcaneIosDebugExecutableIosSimulatorArm64 --no-daemon --console=plain > "$LOG" 2>&1 || {
  cp "$LOG" "$(pwd)/results/gradle-ios-error.log"
  echo "iOS build failed — see results/gradle-ios-error.log"
  tail -n 30 "$LOG"
  exit 1
}
cp /tmp/gradle-ios.log "$(pwd)/results/gradle-ios-full.log"
KEXE=$(find composeApp/build/bin -name "*.kexe" -path "*Simulator*" 2>/dev/null | head -1)
[ -z "$KEXE" ] && KEXE=$(find composeApp/build/bin -name "*.kexe" | head -1)
[ -z "$KEXE" ] && { echo "No .kexe produced"; tail -n 60 /tmp/gradle-ios.log; exit 1; }
echo "Executable: $KEXE"
APP=build/sim/App.app
rm -rf build/sim && mkdir -p "$APP"
cp "$KEXE" "$APP/Arcane"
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
