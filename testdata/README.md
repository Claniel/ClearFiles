# Sample files

`sample-storage/` mirrors the top of a phone's internal storage. The photos, the PDFs, the
short video and the tune were made for this project and are free to use with it. None of the
photos carry location or camera data.

They are used by the [Emulator workflow](../.github/workflows/emulator.yml) to take the README
screenshots, and you can put them on your own test device with:

```bash
./scripts/push-samples.sh
```

Two files are there to show newer features:

- `Download/Holiday photos.zip` is a small archive for "Extract here" and "Extract to folder".
- `Download/Insurance policy.pdf` is a made up document protected with the password `1234`.
