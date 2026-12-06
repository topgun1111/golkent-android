#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
adb wait-for-device
adb shell getprop ro.build.version.sdk
adb shell dumpsys webviewupdate | head -n 30 || true
adb logcat -c
trap 'rc=$?; if [ "$rc" -ne 0 ]; then adb logcat -d -s AndroidRuntime:E chromium:E TestRunner:I || true; fi; exit "$rc"' EXIT
gradle --no-daemon :app:connectedDebugAndroidTest --stacktrace

if [[ -n "${GOLKENT_CANDIDATE:-}" ]]; then
  if adb shell pm path tr.golkent.portal | grep -q '^package:'; then
    adb uninstall tr.golkent.portal
  fi
  previous=$(find "$GOLKENT_CANDIDATE/verified-bases" -maxdepth 1 -name '*.apk' -printf '%f\n' | sort -nr | head -n 1)
  if [[ -n "$previous" ]]; then
    adb install "$GOLKENT_CANDIDATE/verified-bases/$previous"
  fi
  adb install -r "$GOLKENT_CANDIDATE/assets/Golkent.apk"
  adb shell am start -W -n tr.golkent.portal/.MainActivity | tee "$RUNNER_TEMP/golkent-launch.log"
  grep -q '^Status: ok' "$RUNNER_TEMP/golkent-launch.log"
  adb shell pidof tr.golkent.portal
fi
