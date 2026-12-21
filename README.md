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

Open your files, see what is there, make folders, copy and move things, and look at photos, PDFs and text files. That is the whole idea. No pop ups, no "cleaner" upsell, no account, nothing in the way.

## The promise

**Clear Files does not have the internet permission.** Android itself blocks it from connecting to anything, so it can't show ads, can't track you and can't send your files anywhere. This is not a setting that could change later by accident: every build is checked in CI and fails if the permission ever shows up.

There is no analytics library, no crash reporter and no "phone home" of any kind. Thumbnails, the PDF viewer and search all work on the phone itself.

## Screenshots

<table>
  <tr>
    <td><img src="docs/screenshots/01-home.png" width="200" alt="Home with storage and quick access"></td>
    <td><img src="docs/screenshots/03-photos-grid.png" width="200" alt="Camera folder in grid view with photo thumbnails"></td>
    <td><img src="docs/screenshots/04-photo-viewer.png" width="200" alt="Photo viewer"></td>
    <td><img src="docs/screenshots/07-pdf-viewer.png" width="200" alt="Built in PDF viewer"></td>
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
- Quick access to Downloads, Camera, Pictures, Documents, Music and Movies
- Breadcrumbs to jump to any parent folder; the back button goes up one folder
- List or grid view, with photo and video thumbnails
- Sort by name, date, size or type; folders first; show or hide hidden files
- Pull to refresh, and your view settings are remembered

**Organize**
- New folder, rename, delete (always with a confirmation)
- Long press to select several items
- Copy, move and paste with a progress bar and a cancel button
- When a name already exists: skip, replace or keep both, with "do the same for all"
- Share files, or open them with any other app
- File info: size (also for whole folders), date, type, location, photo dimensions
- Search names in the current folder and every folder inside it, with `*` and `?` wildcards

**View, built in**
- Photos: pinch to zoom, double tap, swipe to the next photo in the folder
- PDFs: scroll through the pages, pinch to zoom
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

Things Clear Files does **not** ask for: internet, location, contacts, camera, microphone, phone, notifications, or anything to do with accounts.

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

- `core/` plain Kotlin with no Android in it: listing, sorting, naming rules, copy and move with conflicts, delete, search, folder sizes. This is where the unit tests live.
- `data/` the Android side: storage volumes, permissions, settings, sharing through a FileProvider, telling the media index about changes.
- `ui/` Jetpack Compose screens: home, browser, the three viewers, dialogs.

Copy and move run in chunks on a background thread, so they can be cancelled at any point; a half written file is removed when you cancel. Moves on the same storage are a simple rename and finish instantly.

## Known limitations

This is an early version. Things it does not do yet:

- Android 11 and newer keep `Android/data` and `Android/obb` private to each app. No normal file manager can open them.
- No archive (zip) extraction yet. Zip files open in another app.
- Copies run while the app is alive. A very long copy can be interrupted if Android closes the app in the background.
- Password protected PDFs open in another app.
- English and Bulgarian so far. All text is in [`strings.xml`](app/src/main/res/values/strings.xml), so more translations are easy to add; a unit test checks that each one covers every string.

Ideas and bug reports are welcome in [Issues](https://github.com/Claniel/ClearFiles/issues).

## License

Clear Files is free software under the [GNU General Public License v3.0](LICENSE).

GPL means you can use, study, change and share it freely, and anyone who publishes a changed version has to keep it open source too. Nobody can take this code, close it up and fill it with ads.
