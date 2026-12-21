#!/usr/bin/env bash
# Copies the sample files in testdata/sample-storage onto a connected device or emulator,
# with believable dates, for screenshots and manual testing. Needs adb on the PATH.
set -euo pipefail
cd "$(dirname "$0")/.."
SRC=testdata/sample-storage

for top in "$SRC"/*; do
  adb push "$top" /sdcard/ >/dev/null
done

# Camera files get the date from their name (IMG_YYYYMMDD_HHMMSS).
find "$SRC/DCIM" -type f \( -name 'IMG_*' -o -name 'VID_*' \) | while read -r f; do
  name=$(basename "$f")
  stamp="${name:4:8}${name:13:4}"
  adb shell "touch -m -t $stamp '/sdcard/${f#"$SRC"/}'" </dev/null
done

# Everything else: path|YYYYMMDDhhmm
while IFS='|' read -r path stamp; do
  adb shell "touch -m -t $stamp '/sdcard/$path'" </dev/null
done <<'LIST'
Pictures/Holidays/Alps sunrise.jpg|202610110712
Pictures/Holidays/Forest walk.jpg|202610120945
Pictures/Holidays|202610120945
Documents/Weekend trip plan.pdf|202612181930
Documents/Notes/Shopping list.txt|202612200915
Documents/Notes/Trip notes.md|202612172140
Documents/Notes|202612200915
Documents/Work/Reports/meeting-notes.txt|202612161105
Documents/Work/Reports|202612161105
Documents/Work|202612161105
Download/Lemon pasta recipe.pdf|202612111820
Download/settings-backup.json|202612031012
Download/Insurance policy.pdf|202610020915
Music/Morning walk.mp3|202611280830
Music/Evening light.mp3|202611290830
Movies/Mountain morning.mp4|202611150900
Movies/Mountain morning.srt|202611150900
Documents/Mountain weekend.docx|202611201900
Documents/Trip budget.xlsx|202611211000
Documents/Trip slides.pptx|202611221015
Documents/Contacts.csv|202611100930
LIST

# A few files changed in the last days, for "Recent files" on the home screen: path|minutes ago
while IFS='|' read -r path minutes; do
  stamp=$(adb shell "date -d @\$(( \$(date +%s) - $minutes * 60 )) +%Y%m%d%H%M" </dev/null | tr -d '\r')
  adb shell "touch -m -t $stamp '/sdcard/$path'" </dev/null
done <<'LIST'
DCIM/Camera/IMG_20261220_193045.jpg|35
Download/Holiday photos.zip|130
Documents/Weekend trip plan.pdf|310
DCIM/Camera/IMG_20261220_143320.jpg|560
Documents/Notes/Trip notes.md|1500
DCIM/Camera/VID_20261214_103540.mp4|2900
LIST
echo "Sample files are on the device."
