#!/usr/bin/env bash
# Runs inside the emulator job: prepares the device, runs the UI tests, collects screenshots.
set -euo pipefail
cd "$(dirname "$0")/.."
api="${1:-35}"

adb wait-for-device
until [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1" ]; do sleep 2; done
# A freshly booted emulator on a shared runner is slow, and "System UI isn't responding" dialogs
# would steal the focus from the app under test. Don't show them.
adb shell settings put global hide_error_dialogs 1 || true
adb shell input keyevent 82 || true
# Shared storage is mounted a little after boot; wait until it takes writes.
for _ in $(seq 90); do
  adb shell "touch /sdcard/Download/.probe && rm /sdcard/Download/.probe" >/dev/null 2>&1 && break
  sleep 2
done

if [ "$api" -ge 31 ]; then
  # Sample files for the walkthrough, and a teal system color so the dynamic theme matches the icon.
  ./scripts/push-samples.sh
  adb shell "settings put secure theme_customization_overlay_packages '{\"android.theme.customization.system_palette\":\"1B8A8F\",\"android.theme.customization.theme_style\":\"TONAL_SPOT\",\"android.theme.customization.color_source\":\"preset\"}'"
  # The screenshot test puts the status bar in demo mode itself, right before the first picture:
  # the theme change above restarts parts of the system UI, which would drop it again.
  adb shell settings put global sysui_demo_allowed 1
fi

# The virtual memory card is mounted a little after boot too.
wait_for_card() {
  for _ in $(seq 30); do
    adb shell sm list-volumes public 2>/dev/null | grep -q " mounted" && return 0
    sleep 2
  done
}
wait_for_card
if [ "$api" -lt 30 ]; then
  # Older emulators don't mark their virtual card as one apps may see, as real phones do with
  # their card slot. This flag makes Android treat it like one; the card is mounted again.
  adb shell sm set-force-adoptable true || true
  sleep 5
  wait_for_card
fi
adb shell sm list-volumes all || true
adb shell "dumpsys mount | grep -E 'DiskInfo|VolumeInfo|flags=|mountFlags' | head -20" || true
adb shell ls -la /storage || true

# Let the system settle (media scan, theme change), then clear anything left on screen.
sleep 30
adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null || true
adb shell input keyevent 3 || true

# Which test runs when, and any crash, for the test results artifact.
mkdir -p app/build/outputs/androidTest-results
adb logcat -c || true
adb logcat -v time TestRunner:I HangWatch:E AndroidRuntime:E ExoPlayerImplInternal:E MediaSessionService:W '*:S' \
  > app/build/outputs/androidTest-results/logcat.txt 2>&1 &
logcat_pid=$!

# A test that hangs fails after 8 minutes instead of holding up the whole run.
status=0
./gradlew connectedDebugAndroidTest --stacktrace \
  -Pandroid.testInstrumentationRunnerArguments.timeout_msec=480000 || status=$?
kill "$logcat_pid" 2>/dev/null || true

mkdir -p screenshots-out
adb pull /sdcard/.clearfiles-screenshots/. screenshots-out/ || true
ls -la screenshots-out
exit "$status"
