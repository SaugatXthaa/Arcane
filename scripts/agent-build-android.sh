#!/usr/bin/env bash
# agent-testers custom Android build: module-scoped debug APK with a public
# error tail (the plugin's own log is encrypted, which hides build errors)
set -e
cd "$(dirname "$0")/.."
LOG=/tmp/gradle-android.log
./gradlew :composeApp:assembleDebug --no-daemon > "$LOG" 2>&1 || { tail -n 80 "$LOG"; exit 1; }
ls -la composeApp/build/outputs/apk/debug/*.apk
