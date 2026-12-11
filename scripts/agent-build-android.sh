#!/usr/bin/env bash
# agent-testers custom Android build: module-scoped debug APK.
# The runner has 7 GB — cap the Gradle heap like the release workflow does,
# and print the error tail into $GITHUB_STEP_SUMMARY (summaries are not
# encrypted, unlike the plugin's build log).
set -e
cd "$(dirname "$0")/.."
mkdir -p ~/.gradle
printf 'org.gradle.jvmargs=-Xmx3g\nkotlin.daemon.jvmargs=-Xmx1g\n' >> ~/.gradle/gradle.properties
chmod +x gradlew
LOG=/tmp/gradle-android.log
./gradlew :composeApp:assembleDebug --no-daemon > "$LOG" 2>&1 || {
  {
    echo "## Android build failed — gradle tail (last 150 lines)"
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
ls -la composeApp/build/outputs/apk/debug/*.apk
