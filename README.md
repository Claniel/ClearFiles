<p align="center">
  <img src="docs/icon.svg" width="112" alt="Clear Files icon">
</p>

<h1 align="center">Clear Files</h1>

<p align="center">
  A simple, fast file manager for Android.<br>
  <b>No ads. No tracking. No internet.</b>
</p>

<p align="center">
  <a href="https://github.com/Claniel/ClearFiles/releases/latest"><b>Download the APK</b></a>
  &nbsp;·&nbsp;
  <a href="#features">Features</a>
  &nbsp;·&nbsp;
  <a href="#permissions">Permissions</a>
  &nbsp;·&nbsp;
  <a href="#build-it-yourself">Build it yourself</a>
</p>

Open your files, see what is there, make folders, copy and move things (also to and from a memory card), unpack ZIP files, play videos and music, and read photos, PDFs, Word and Excel files and text. That is the whole idea. No pop ups, no "cleaner" upsell, no account, nothing in the way.

## The promise

**Clear Files does not have the internet permission.** Android itself blocks it from connecting to anything, so it can't show ads, can't track you and can't send your files anywhere. This is not a setting that could change later by accident: every build is checked in CI and fails if the permission ever shows up.

There is no analytics library, no crash reporter and no "phone home" of any kind. Thumbnails, the player, the PDF and document viewers and search all work on the phone itself.

## Screenshots

<table>
  <tr>
    <td><img src="docs/screenshots/01-home.png" width="200" alt="Home with the phone storage, an SD card, quick access and recent files"></td>
    <td><img src="docs/screenshots/03-photos-grid.png" width="200" alt="Camera folder in grid view with photo thumbnails"></td>
    <td><img src="docs/screenshots/04-photo-viewer.png" width="200" alt="Photo viewer"></td>
    <td><img src="docs/screenshots/07-pdf-viewer.png" width="200" alt="Built in PDF viewer"></td>
  </tr>
  <tr>
    <td><img src="docs/screenshots/12-recent-menu.png" width="200" alt="Long press on a recent file shows its actions"></td>
    <td><img src="docs/screenshots/10-zip.png" width="200" alt="Tapping a ZIP file offers to extract it"></td>
    <td><img src="docs/screenshots/11-extracted.png" width="200" alt="The ZIP file extracted into its own folder"></td>
    <td><img src="docs/screenshots/13-pdf-password.png" width="200" alt="Password prompt for a protected PDF"></td>
  </tr>
  <tr>
    <td><img src="docs/screenshots/05-select.png" width="200" alt="Two photos selected with copy, move, share and delete"></td>
    <td><img src="docs/screenshots/06-paste.png" width="200" alt="Paste bar after copying"></td>
    <td><img src="docs/screenshots/08-text-viewer.png" width="200" alt="Text viewer with line numbers"></td>
    <td><img src="docs/screenshots/09-dark.png" width="200" alt="Dark theme"></td>
  </tr>
  <tr>
    <td><img src="docs/screenshots/17-video-player.png" width="200" alt="Video player with subtitles"></td>
    <td><img src="docs/screenshots/18-music-player.png" width="200" alt="Music player with the album cover"></td>
    <td><img src="docs/screenshots/19-music-notification.png" width="200" alt="Music controls in the notification"></td>
    <td><img src="docs/screenshots/20-word-document.png" width="200" alt="A Word document in the document reader"></td>
  </tr>
  <tr>
    <td><img src="docs/screenshots/21-spreadsheet.png" width="200" alt="A spreadsheet with sheet tabs"></td>
    <td><img src="docs/screenshots/16-copy-to.png" width="200" alt="Copy to: pick the phone or the SD card"></td>
    <td><img src="docs/screenshots/15-sd-card.png" width="200" alt="Home with an SD card and its free space"></td>
    <td></td>
  </tr>
</table>

These are real screenshots of the app, taken automatically by the [Emulator workflow](.github/workflows/emulator.yml) on an Android emulator with the sample files in [`testdata/sample-storage`](testdata/sample-storage).

## Features

**Browse**
- Internal storage, SD cards and USB drives, each with a used and free space bar
- Recent files on the home screen: the newest photos, videos, music, documents and downloads from the last week. Tap to open, long press for the usual actions or "Show in folder"
- Quick access to Downloads, Camera, Pictures, Documents, Music and Movies, right under the storage cards. Downloads is always there
- Breadcrumbs to jump to any parent folder; back always returns to where you came from (Home after a shortcut)
- Going back is instant: the screen you return to is already there, scrolled where you left it, while the one you leave fades away. On Android 14 and newer the back gesture shows where you are going while your thumb moves
- List or grid view, with photo and video thumbnails
- Sort by name, date, size or type; folders first; show or hide hidden files
- Pull to refresh, and your view settings are remembered

**Organize**
- New folder, rename, delete (always with a confirmation)
- Long press to select several items
- Copy, move and paste with a progress bar and a cancel button
- Copy to and Move to: pick a folder on the phone, an SD card or a USB drive. Moving to another storage copies first and removes the original only when its copy is complete
- Long jobs keep going when you leave the app, with a progress notification and a Cancel button in it
- When a name already exists: skip, replace or keep both, with "do the same for all"
- Share files, or open them with another app (every viewer and the player have an "Open with another app" button too)
- File info: size (also for whole folders), date, type, location, photo dimensions
- Search names in the current folder and every folder inside it, with `*` and `?` wildcards

**ZIP files**
- Tap a ZIP file to extract it into its own folder or right where it is
- Compress any selection of files and folders into a new ZIP file
- Progress and cancel like any copy; a cancelled or failed job leaves nothing half done behind
- Safe with hostile archives: entries that try to escape the folder (`../` or absolute paths) are refused before anything is written, and archive bombs are stopped by limits on size (16 GB, or a thousand times the packed size) and on the number of entries (50,000), each with a clear message

**Play, built in**
- Video: full screen, play and pause, a seek bar, double tap left or right to jump 10 seconds, lock the rotation or let it follow the phone. The screen stays on while it plays
- Subtitles from an `.srt` file next to the video with the same name (`Holiday.mp4` and `Holiday.srt`, or `Holiday.en.srt`)
- Videos longer than a minute continue where you stopped them
- Music: title, artist and cover from the file, next and previous through the songs in the same folder
- Music keeps playing when you leave the app or lock the phone, with controls in the notification and on the lock screen. It pauses when headphones are unplugged, and for calls and other apps that play sound
- Plays mp4, mkv, webm, 3gp, mp3, m4a, aac, flac, ogg, opus and wav. A file the player can't play says so and offers another app

**View, built in**
- Photos: pinch to zoom, double tap, swipe to the next photo in the folder
- PDFs: scroll through the pages, pinch to zoom; PDFs with a password ask for it (Android 15 and newer)
- Word (.docx) and OpenDocument text (.odt): headings, bold, italic and underline, lists, tables and pictures
- Excel (.xlsx) and OpenDocument spreadsheets (.ods): sheet tabs and a grid, with numbers, dates and percentages shown the way the file formats them. Formulas show their last calculated value
- PowerPoint (.pptx) and OpenDocument presentations (.odp): the text and pictures of each slide, one after the other
- CSV and TSV files as a table, with "Edit as text"
- Documents are read on the phone and never load anything from outside the file. Hostile files are refused: no DTDs or external entities, and the same size and entry limits as for ZIP files
- Text and code: line numbers, monospaced, line wrapping on or off, search with the matches highlighted
- Edit plain text files (txt, md, json, csv, log and other text) up to 512 KB, with Save, Save as, and a question before leaving with unsaved changes
- APKs, other archives and unknown files open in the app you pick

**Feels right**
- Material 3 with your phone's colors (Android 12 and newer), light and dark theme
- Big touch targets, no clutter
- The note about privacy on the home screen can be hidden; it stays in About
- Small: the APK is about 3 MB, with the player and the document reader built in
- Translations: English, Bulgarian

## Download

Get `ClearFiles-<version>.apk` from the [latest release](https://github.com/Claniel/ClearFiles/releases/latest) and open it on your phone. Android will ask you to allow installing from your browser or file app the first time.

Each release lists the SHA-256 checksum of the APK. Releases are signed with this certificate:

```
SHA-256: B0:5E:2C:B2:BF:94:78:C0:DD:AD:40:E3:3F:C0:1D:0F:FC:14:D2:B4:65:85:AE:1B:82:6B:DC:51:4E:1A:83:D8
```

You can check it with `apksigner verify --print-certs ClearFiles-<version>.apk`.

Clear Files works on Android 8.0 and newer.

## Permissions

This is the complete list. You can confirm it in the [manifest](app/src/main/AndroidManifest.xml).

| Permission | Why |
| --- | --- |
| All files access (Android 11 and newer) | A file manager has to see every folder, not only photos and music. Android only allows that through this switch, which you turn on yourself in Settings. |
| Storage (Android 8 to 10) | The older way of asking for the same access. |
| Install apps | Only used when you tap an APK file, so Android can offer to install it. Android still asks you first. |
| Notifications (Android 13 and newer) | Shows the progress of a long copy, move or ZIP job with a Cancel button. Asked once, the first time such a job runs. If you say no, jobs still run, just without the notification. |
| Run in the foreground (data sync) | Keeps a long copy, move or ZIP job going while you use other apps. It only runs while a job does and stops by itself. |
| Run in the foreground (media playback) | Keeps music playing when you leave the app or lock the phone, with the music notification and lock screen controls. Android shows those controls without asking for the notification permission. |
| Keep the phone awake | Lets music go on while the screen is off. |

Things Clear Files does **not** ask for: internet, location, contacts, camera, microphone, phone, or anything to do with accounts. The player library would like to know the network state (for streaming); Clear Files only plays files on the phone and removes that permission from the app.

If you say no to file access, the app simply explains why it needs it and waits. You can change your mind at any time in Settings.

## Build it yourself

You need JDK 17 or newer and the Android SDK (platform 37).

```bash
git clone https://github.com/Claniel/ClearFiles.git
cd ClearFiles
./gradlew assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest      # file operation tests, run on your computer
./gradlew lintDebug
```

With a phone or emulator connected:

```bash
./scripts/push-samples.sh            # optional: sample photos, PDFs, documents, a video and music
./gradlew connectedDebugAndroidTest  # UI tests for the main flows
```

The debug build installs next to the release build (it is called `io.github.claniel.clearfiles.debug`).

The [Smoothness workflow](.github/workflows/smoothness.yml) checks that going back stays smooth. On Android 8 and 15 emulators with animations on, it goes back from a photo, a video, a document, a subfolder and a folder (and with the back gesture), once with the build before a change and once with the build after it. It compares the frame timings Android records for the app and keeps a short screen recording of every case. `scripts/smoothness.py` does the same with a phone connected.

### How it is put together

- `core/` plain Kotlin with no Android in it: listing, sorting, naming rules, copy and move with conflicts, delete, search, folder sizes, ZIP extract and compress with their safety checks, text editing, and in `core/docs` the document reader. This is where the unit tests live.
- `data/` the Android side: storage volumes, permissions, settings, sharing through a FileProvider, telling the media index about changes, recent files, and the foreground service that keeps long jobs alive.
- `media/` the player: the music service with its media session, playlists from a folder, subtitles and resume positions. It uses [AndroidX Media3](https://developer.android.com/media/media3) (Apache 2.0).
- `ui/` Jetpack Compose screens: home, browser, the viewers, the players, the document reader, dialogs.

Copy and move run in chunks on a background thread, so they can be cancelled at any point; a half written file is removed when you cancel. Moves on the same storage are a simple rename and finish instantly. ZIP files are unpacked into a hidden work folder first and only show up when they are complete.

## Known limitations

Things it does not do, or not yet:

- `Android/data` and `Android/obb`: since Android 11 only the app that owns a folder there can look inside. No file manager can open them, so Clear Files explains this when you tap them. It does not use root or Shizuku to get around it.
- PDFs with a password open in the built in viewer on Android 15 and newer. Older Android versions can't do that, so the viewer says so and offers to open the file in another app.
- ZIP only: no 7z, RAR or tar yet. ZIP files that are protected with a password open in another app.
- Documents are read only. Word, Excel, PowerPoint and OpenDocument files can't be edited in Clear Files; plain text files can.
- The document reader shows the text, tables and pictures, not the exact page layout: no fonts, columns, headers and footers, charts or shapes. Very long documents and sheets show their first part and say so.
- Old Office files from before 2007 (.doc, .xls, .ppt) are not supported. Clear Files says so and offers another app.
- Memory cards on Android 8 to 10: Android only lets apps write to a removable card through its own folder picker, which Clear Files does not use yet. There Clear Files can show the card and copy files from it to the phone, but can't write, rename or delete on the card; Copy to and Move to explain this when you pick the card. On Android 11 and newer, with All files access, the card works like the phone's own storage.
- The player plays files on the phone only, no streams. Subtitles come from `.srt` files next to the video; subtitles inside a video file only show when the file marks them as the default.
- Recent files come from Android's media index. A file the index has not seen yet shows up a little later, and files in hidden folders only show when you turn on hidden files.
- English and Bulgarian so far. All text is in [`strings.xml`](app/src/main/res/values/strings.xml), so more translations are easy to add; a unit test checks that each one covers every string.

What changed in each version is in the [changelog](CHANGELOG.md).

Ideas and bug reports are welcome in [Issues](https://github.com/Claniel/ClearFiles/issues).

## License

Clear Files is free software under the [GNU General Public License v3.0](LICENSE).

GPL means you can use, study, change and share it freely, and anyone who publishes a changed version has to keep it open source too. Nobody can take this code, close it up and fill it with ads.
