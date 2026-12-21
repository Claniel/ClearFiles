# Sample files

`sample-storage/` mirrors the top of a phone's internal storage. The photos, the PDFs, the
videos, the tunes and the office documents were made for this project and are free to use with
it. None of the photos carry location or camera data.

They are used by the [Emulator workflow](../.github/workflows/emulator.yml) to take the README
screenshots, and you can put them on your own test device with:

```bash
./scripts/push-samples.sh
```

Some files are there to show newer features:

- `Download/Holiday photos.zip` is a small archive for "Extract here" and "Extract to folder".
- `Download/Insurance policy.pdf` is a made up document protected with the password `1234`.
- `Movies/Mountain morning.mp4` has subtitles next to it (`Mountain morning.srt`).
- `Music` has two songs with a title, an artist and a cover, for the music player.
- `Documents` has a Word document, a spreadsheet, a presentation and a CSV file for the
  document reader. The unit tests read them too.
