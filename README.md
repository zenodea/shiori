<div align="center">

<img src=".github/assets/logo.png" alt="Shiori 栞 logo" width="80" />

<h1>Shiori</h1>

<p>From manga sources to your Kindle.</p>

Browse manga, pick chapters, and export Kindle-ready books from a simple desktop workbench for macOS and Linux.

[![License: Apache-2.0](https://img.shields.io/badge/license-Apache--2.0-B4436A?labelColor=3B2A30)](LICENSE)
![Platforms: macOS and Linux](https://img.shields.io/badge/platform-macOS%20%7C%20Linux-B4436A?labelColor=3B2A30)

</div>

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="website/assets/dark.png" />
  <img src="website/assets/light.png" alt="Shiori showing a manga source on the left, series in the middle and Kindle export settings on the right" />
</picture>

## Download

| Platform | File | Install |
| --- | --- | --- |
| macOS (Apple Silicon) | [DMG](https://github.com/zenodea/shiori/releases/latest) | Open the DMG and drag Shiori to Applications. |
| Linux (x86_64) | [AppImage](https://github.com/zenodea/shiori/releases/latest) | Run `chmod +x Shiori-*.AppImage` in the download folder, then open the file. |
| Android 10 or newer | [APK (beta)](https://github.com/zenodea/shiori/releases/tag/android-v0.5.0-beta) | Open the APK on your phone and tap **Install**. |

Downloads require access to this repository. The desktop apps include Java.

The Mac app isn't notarized. If macOS blocks a copy you trust, go to **System Settings → Privacy & Security → Open Anyway**.

## Make a Kindle book

Only install extensions you trust. They run with the same permissions as Shiori.

1. Click **Add repository** and paste the URL of a Mihon-compatible extension repository.
2. Install a source, open a series and pick the chapters you want.
3. Choose your Kindle model, preview the pages and click **Export**.

**Send to Kindle** creates an EPUB. Upload it to [Send to Kindle](https://www.amazon.com/sendtokindle).

**USB cable** uses [Calibre](https://calibre-ebook.com/download) to create an AZW3 file. Plug in your Kindle and click **Copy to Kindle** when the export finishes.

If your Kindle uses [MTP](docs/kindle-mtp-troubleshooting.md), run `brew install libmtp` on macOS or `sudo apt install libmtp-runtime mtp-tools` on Ubuntu.

## Read on Android

Download chapters to read offline. Shiori saves your place on your phone. On a foldable, you can open the phone and keep reading on the same page. Kindle export is desktop only.

## Build from source

Install JDK 21 and set `JAVA_HOME`. You don't need the Android SDK to run the desktop app.

```sh
./gradlew :app:run                 # Run Shiori
./gradlew :app:run --args="--fake" # Try it with sample manga
./gradlew build                    # Build and run tests
```

[Desktop packages](docs/desktop-packaging.md) · [Android development](docs/android/DEVELOPING.md) · [Android releases](docs/android/RELEASING.md)

## License

Copyright 2026 Zeno de Angeli. [Apache 2.0](LICENSE) · [Third-party notices](THIRD_PARTY_NOTICES.md)

Demo covers by [Freepik](https://www.freepik.com). Shiori hosts no manga and is not affiliated with Amazon or any manga source. Only use content you have permission to access.
