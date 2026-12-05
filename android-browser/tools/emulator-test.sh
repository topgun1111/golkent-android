#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
adb wait-for-device
adb shell getprop ro.build.version.sdk
adb shell dumpsys webviewupdate | head -n 30 || true
adb logcat -c
trap 'rc=$?; if [ "$rc" -ne 0 ]; then adb logcat -d -s AndroidRuntime:E chromium:E TestRunner:I || true; fi; exit "$rc"' EXIT
gradle --no-daemon :app:connectedDebugAndroidTest --stacktrace
