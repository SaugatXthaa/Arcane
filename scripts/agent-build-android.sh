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
  { echo "## Android build failed — gradle tail"; echo '```'; tail -n 60 "$LOG"; echo '```'; } >> "${GITHUB_STEP_SUMMARY:-/dev/stdout}"
  exit 1
}
ls -la composeApp/build/outputs/apk/debug/*.apk
