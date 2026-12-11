#!/usr/bin/env bash
# agent-testers custom Android build — mirrors build.yml exactly:
# JDK 21 (temurin from the runner cache), 4g heap, module-scoped task.
# Gradle output lands in results/ so it is captured by the encrypted
# artifact (decrypt with scripts/collect.sh + the owner's private key).
set -e
cd "$(dirname "$0")/.."
J21=$(ls -d /opt/hostedtoolcache/Java_Temurin-Hotspot_jdk/21*/x64 2>/dev/null | head -1)
[ -n "$J21" ] && export JAVA_HOME="$J21" && export PATH="$J21/bin:$PATH"
echo "JAVA_HOME=$JAVA_HOME"; java -version 2>&1 | head -1
mkdir -p ~/.gradle
printf 'org.gradle.jvmargs=-Xmx4g -XX:MaxMetaspaceSize=1g -Xmx4g\nkotlin.daemon.jvmargs=-Xmx2g\n' > ~/.gradle/gradle.properties
LOG=/tmp/gradle-android.log
./gradlew :composeApp:assembleDebug --no-daemon --console=plain > "$LOG" 2>&1 || {
  cp "$LOG" "$ROOT_RESULTS/gradle-android-error.log" 2>/dev/null || cp "$LOG" "$(pwd)/results/gradle-android-error.log"
  echo "Android build failed — see results/gradle-android-error.log (encrypted artifact)"
  tail -n 30 "$LOG"
  exit 1
}
ls -la composeApp/build/outputs/apk/debug/*.apk
