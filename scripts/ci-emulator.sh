#!/usr/bin/env bash
# Runs inside the emulator job: prepares the device, runs the UI tests, collects screenshots.
set -euo pipefail
cd "$(dirname "$0")/.."
api="${1:-35}"

adb wait-for-device
adb shell input keyevent 82 || true

if [ "$api" -ge 31 ]; then
  # Sample files for the walkthrough, and a teal system color so the dynamic theme matches the icon.
  ./scripts/push-samples.sh
  adb shell "settings put secure theme_customization_overlay_packages '{\"android.theme.customization.system_palette\":\"1B8A8F\",\"android.theme.customization.theme_style\":\"TONAL_SPOT\",\"android.theme.customization.color_source\":\"preset\"}'"
  # A tidy status bar for the screenshots.
  adb shell settings put global sysui_demo_allowed 1
  adb shell am broadcast -a com.android.systemui.demo -e command enter >/dev/null
  adb shell am broadcast -a com.android.systemui.demo -e command clock -e hhmm 0941 >/dev/null
  adb shell am broadcast -a com.android.systemui.demo -e command battery -e level 100 -e plugged false >/dev/null
  adb shell am broadcast -a com.android.systemui.demo -e command network -e wifi show -e level 4 -e mobile hide >/dev/null
  adb shell am broadcast -a com.android.systemui.demo -e command notifications -e visible false >/dev/null
  sleep 3
fi

./gradlew connectedDebugAndroidTest --stacktrace

mkdir -p screenshots-out
adb pull /sdcard/.clearfiles-screenshots/. screenshots-out/ || true
ls -la screenshots-out
