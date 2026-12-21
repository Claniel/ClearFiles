# Changelog

## 0.3.1 (2026-12-21)

- Going back is quick and smooth everywhere: from a photo, a video, a document or a folder. The screen you return to is there at once, scrolled where you left it, while the one you leave fades away in a moment. Before, both screens faded into each other for most of a second, which looked like lag.
- With the back gesture on Android 14 and newer, the screen follows your thumb and shows where back goes. Let go to go back, or move back to stay.
- Closing a photo or a video no longer makes the folder jump or flicker at the end: the status bar and screen rotation switch back as soon as you go back, and the video picture no longer stays on screen while the player closes.
- Thumbnails no longer blink when a folder comes back on screen, and Home no longer reads the storage while it draws.
- Quick access now comes right after the storage cards, with Downloads first. Downloads is always there, even on a phone that has no Downloads folder yet.

## 0.3.0 (2026-12-21)

- Built in player for videos and music, so they no longer ask for another app. Videos play full screen with a seek bar, double tap to jump 10 seconds, a rotation lock, `.srt` subtitles next to the video, and they continue where you stopped. Music shows the title, artist and cover, plays the songs in the same folder one after the other, and keeps playing in the background with controls in the notification and on the lock screen.
- Document reader for Word, Excel and PowerPoint files (.docx, .xlsx, .pptx), their OpenDocument cousins (.odt, .ods, .odp) and CSV files. Read only and offline; old .doc, .xls and .ppt files offer another app.
- Text files: search with highlighted matches, and a simple editor with Save, Save as and a question before leaving with unsaved changes.
- "Open with another app" in every viewer and in the player.
- Copy to and Move to: pick a folder on the phone, an SD card or a USB drive in one step, besides copy and paste.
- Memory cards on Android 11 and newer work like the phone's own storage. On Android 8 to 10 the card can be read and copied from; writing to it is not supported there yet, and Copy to explains why.
- The privacy note on the home screen can be hidden. Its text stays in About.
- Bulgarian translation for everything new.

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
