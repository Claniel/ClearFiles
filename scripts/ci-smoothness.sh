#!/usr/bin/env bash
# Runs inside the smoothness job: prepares the emulator, then measures going back in the build
# before the change and the one after it (apks/before.apk and apks/after.apk).
set -euo pipefail
cd "$(dirname "$0")/.."
api="${1:-35}"
out="smoothness-out/android-$api"
mkdir -p "$out"

adb wait-for-device
until [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1" ]; do sleep 2; done
adb shell settings put global hide_error_dialogs 1 || true
adb shell input keyevent 82 || true
adb shell svc power stayon true || true
adb shell settings put system screen_off_timeout 1800000 || true
# This job is about animations: keep them on, at normal speed.
for s in window_animation_scale transition_animation_scale animator_duration_scale; do
  adb shell settings put global "$s" 1
done
# The one time "Viewing full screen" tip would catch the first back press in the video player.
adb shell settings put secure immersive_mode_confirmations confirmed || true
# The cloud emulator draws in software. A smaller screen with the same layout in dp (a quarter of
# the pixels) keeps the drawing itself from being all that is measured. Same for both builds.
adb shell wm size 540x1200
adb shell wm density 210
# Gesture navigation, as on most phones since Android 10.
if [ "$api" -ge 29 ]; then
  adb shell cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.gestural || true
fi
for _ in $(seq 90); do
  adb shell "touch /sdcard/Download/.probe && rm /sdcard/Download/.probe" >/dev/null 2>&1 && break
  sleep 2
done

python3 scripts/smoothness.py prepare
# Let the system settle after boot, then clear anything left on screen.
sleep 30
adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS >/dev/null || true
adb shell input keyevent 3 || true

# The emulator gets a little faster as it warms up. The two Android versions measure the builds
# in opposite order, so a difference that is only the order shows up as a contradiction.
if [ "$api" -ge 30 ]; then order="before after"; else order="after before"; fi
for label in $order; do
  python3 scripts/smoothness.py measure --apk "apks/$label.apk" --label "$label" --out "$out"
done

status=0
python3 scripts/smoothness.py report "$out/before.json" "$out/after.json" --strict > "$out/report.md" || status=$?
cat "$out/report.md"
if [ -n "${GITHUB_STEP_SUMMARY:-}" ]; then cat "$out/report.md" >> "$GITHUB_STEP_SUMMARY"; fi
exit "$status"
