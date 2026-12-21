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

Open your files, see what is there, make folders, copy and move things, unpack ZIP files, and look at photos, PDFs and text files. That is the whole idea. No pop ups, no "cleaner" upsell, no account, nothing in the way.

## The promise

**Clear Files does not have the internet permission.** Android itself blocks it from connecting to anything, so it can't show ads, can't track you and can't send your files anywhere. This is not a setting that could change later by accident: every build is checked in CI and fails if the permission ever shows up.

There is no analytics library, no crash reporter and no "phone home" of any kind. Thumbnails, the PDF viewer and search all work on the phone itself.

## Screenshots

<table>
  <tr>
    <td><img src="docs/screenshots/01-home.png" width="200" alt="Home with storage, recent files and quick access"></td>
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
</table>

These are real screenshots of the app, taken automatically by the [Emulator workflow](.github/workflows/emulator.yml) on an Android emulator with the sample files in [`testdata/sample-storage`](testdata/sample-storage).

## Features

**Browse**
- Internal storage, SD cards and USB drives, each with a used and free space bar
- Recent files on the home screen: the newest photos, videos, music, documents and downloads from the last week. Tap to open, long press for the usual actions or "Show in folder"
- Quick access to Downloads, Camera, Pictures, Documents, Music and Movies
- Breadcrumbs to jump to any parent folder; back always returns to where you came from (Home after a shortcut)
- List or grid view, with photo and video thumbnails
- Sort by name, date, size or type; folders first; show or hide hidden files
- Pull to refresh, and your view settings are remembered

**Organize**
- New folder, rename, delete (always with a confirmation)
- Long press to select several items
- Copy, move and paste with a progress bar and a cancel button
- Long jobs keep going when you leave the app, with a progress notification and a Cancel button in it
- When a name already exists: skip, replace or keep both, with "do the same for all"
- Share files, or open them with any other app
- File info: size (also for whole folders), date, type, location, photo dimensions
- Search names in the current folder and every folder inside it, with `*` and `?` wildcards

**ZIP files**
- Tap a ZIP file to extract it into its own folder or right where it is
- Compress any selection of files and folders into a new ZIP file
- Progress and cancel like any copy; a cancelled or failed job leaves nothing half done behind
- Safe with hostile archives: entries that try to escape the folder (`../` or absolute paths) are refused before anything is written, and archive bombs are stopped by limits on size (16 GB, or a thousand times the packed size) and on the number of entries (50,000), each with a clear message

**View, built in**
- Photos: pinch to zoom, double tap, swipe to the next photo in the folder
- PDFs: scroll through the pages, pinch to zoom; PDFs with a password ask for it (Android 15 and newer)
- Text and code: line numbers, monospaced, line wrapping on or off
- Videos, music and everything else open in the app you already use for them

**Feels right**
- Material 3 with your phone's colors (Android 12 and newer), light and dark theme
- Big touch targets, no clutter
- Small: the APK is under 2 MB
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

Things Clear Files does **not** ask for: internet, location, contacts, camera, microphone, phone, or anything to do with accounts.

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
./scripts/push-samples.sh            # optional: the sample photos, PDF and notes
./gradlew connectedDebugAndroidTest  # UI tests for the main flows
```

The debug build installs next to the release build (it is called `io.github.claniel.clearfiles.debug`).

### How it is put together

- `core/` plain Kotlin with no Android in it: listing, sorting, naming rules, copy and move with conflicts, delete, search, folder sizes, ZIP extract and compress with their safety checks. This is where the unit tests live.
- `data/` the Android side: storage volumes, permissions, settings, sharing through a FileProvider, telling the media index about changes, recent files, and the foreground service that keeps long jobs alive.
- `ui/` Jetpack Compose screens: home, browser, the three viewers, dialogs.

Copy and move run in chunks on a background thread, so they can be cancelled at any point; a half written file is removed when you cancel. Moves on the same storage are a simple rename and finish instantly. ZIP files are unpacked into a hidden work folder first and only show up when they are complete.

## Known limitations

Things it does not do, or not yet:

- `Android/data` and `Android/obb`: since Android 11 only the app that owns a folder there can look inside. No file manager can open them, so Clear Files explains this when you tap them. It does not use root or Shizuku to get around it.
- PDFs with a password open in the built in viewer on Android 15 and newer. Older Android versions can't do that, so the viewer says so and offers to open the file in another app.
- ZIP only: no 7z, RAR or tar yet. ZIP files that are protected with a password open in another app.
- Recent files come from Android's media index. A file the index has not seen yet shows up a little later, and files in hidden folders only show when you turn on hidden files.
- English and Bulgarian so far. All text is in [`strings.xml`](app/src/main/res/values/strings.xml), so more translations are easy to add; a unit test checks that each one covers every string.

What changed in each version is in the [changelog](CHANGELOG.md).

Ideas and bug reports are welcome in [Issues](https://github.com/Claniel/ClearFiles/issues).

## License

Clear Files is free software under the [GNU General Public License v3.0](LICENSE).

GPL means you can use, study, change and share it freely, and anyone who publishes a changed version has to keep it open source too. Nobody can take this code, close it up and fill it with ads.
