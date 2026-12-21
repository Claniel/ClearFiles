# Changelog

## 0.2.1 (2026-12-21)

- Back now returns to where you came from, for example Home after opening a shortcut. This works for the system back button and gesture and for the arrow in the top bar, also after a breadcrumb jump and when coming back from a folder found in search. Breadcrumbs still go to the real parent folder.

## 0.2.0 (2026-12-21)

- Long copies, moves and ZIP jobs keep going when you leave the app or swipe it away. A notification shows the progress and has a Cancel button. On Android 13 and newer the app asks once for permission to show it; if you say no, jobs still run.
- ZIP files: tap one to extract it into its own folder or right where it is, and compress any selection into a new ZIP file. Both show progress and can be cancelled. Archives that try to write outside their folder (zip slip) are refused, and archive bombs are stopped by limits on size and number of entries.
- PDFs with a password: on Android 15 and newer the built in viewer asks for the password. Older versions explain why they can't and offer another app.
- Recent files on the home screen: the newest photos, videos, music, documents and downloads from the last week. Tap to open, long press for the usual actions or "Show in folder". Hidden files stay hidden unless you show them.
- `Android/data` and `Android/obb` now explain why Android keeps them private, instead of looking empty.
- New README screenshots with a clean status bar.
- Bulgarian translation for everything new.

## 0.1.1 (2026-12-21)

- Bulgarian translation. The app follows the phone's language, and on Android 13 and newer you can pick it per app in Settings.
- Sizes use the right unit symbols for the language.

## 0.1.0 (2026-12-21)

- First release: browse internal storage, SD cards and USB drives; list and grid view; sort and hidden files; new folder, rename, delete; copy and move with name clash questions; share and open with; file info; search with wildcards; built in viewers for photos, PDFs and text.
