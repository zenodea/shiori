<div align="center">

<img src=".github/assets/logo.png" alt="Shiori 栞 logo" width="80" />

<h1>Shiori</h1>

<p>From manga sources to your Kindle.</p>

Browse manga, pick chapters, and export Kindle-ready books from a simple desktop workbench for macOS and Linux.

[![License: Apache-2.0](https://img.shields.io/badge/license-Apache--2.0-B4436A?labelColor=3B2A30)](LICENSE)
![Platforms: macOS and Linux](https://img.shields.io/badge/platform-macOS%20%7C%20Linux-B4436A?labelColor=3B2A30)

</div>

## Download

| Platform | Download |
| --- | --- |
| macOS · Apple Silicon | [Shiori-X.Y.Z-macOS-arm64.dmg](https://github.com/zenodea/Shiori/releases/latest) |
| Linux · x86_64 | [Shiori-X.Y.Z-linux-x86_64.AppImage](https://github.com/zenodea/Shiori/releases/latest) |

This repository is private: downloads require repository access. Builds are uploaded as **draft releases** for review; choose the versioned asset on the latest published release. Maintainers can find drafts on the [Releases page](https://github.com/zenodea/Shiori/releases).

**Requirements**

- Internet access for the first-run source-server download, extensions, and manga sources. Java is bundled; no separate Java installation is needed for packaged apps.
- [Calibre](https://calibre-ebook.com/download) for USB **AZW3/KF8** export. EPUB export does not require Calibre.
- **libmtp tools** for copying to MTP Kindles: `mtp-detect`, `mtp-folders`, and `mtp-sendfile`. On macOS: `brew install libmtp`. On Ubuntu: `sudo apt install mtp-tools`. Linux USB permissions may need configuration. Mounted-storage Kindles do not need these tools.

## Features

- Mihon-compatible sources powered by a local Suwayomi server, with repository and extension management.
- Browse/search, grouped source-language selection, manga details, and chapter selection.
- Kindle device presets, optional margin cropping, and processed page previews.
- Chapters-per-file splitting, with a conservative automatic size cap for Send to Kindle.
- Custom book titles and optional upright vertical cover labels, with a live preview for each part.
- EPUB for Send to Kindle; AZW3/KF8 through Calibre for USB delivery.
- Up to two background export jobs, a queue, cancellation, and explicit **Copy to Kindle** actions.
- Light and dark themes. No reading-progress tracking.

**Planned** (decided 2026-11-27, not built yet):

- Read manga in the app, in a separate reader window.
- Download chapters to `~/Documents/Shiori/<manga title>/` and browse them on a Downloads shelf. Kindle exports reuse the saved pages.

## Android (in development)

An Android app was added to the project on 2026-12-03. It browses the same Mihon-compatible sources, downloads chapters to the device and reads them, on phones and foldables with Android 10 or newer. It does not export to Kindle and does not track reading progress. No build has been released yet.

- [docs/android/DEVELOPING.md](docs/android/DEVELOPING.md) — modules, building and testing.
- [docs/android/RELEASING.md](docs/android/RELEASING.md) — signing, versions and the release checklist.

The Android modules join the build only when an Android SDK is found. The desktop app never needs one.

## Install notes

### macOS

Open the DMG and copy **Shiori.app** to Applications. The current build is **ad-hoc signed, not Developer ID signed or notarized**. If macOS blocks it, try opening it once, then go to **System Settings → Privacy & Security → Open Anyway** and confirm the prompt. Do this only for a build you created or obtained from a source you trust; it permits this app without disabling Gatekeeper globally.

Use the packaged app for the native **Shiori** Dock name/icon. Development runs may still appear as Java.

### Linux

```sh
# Replace 0.1.0 with the version you downloaded.
chmod +x Shiori-0.1.0-linux-x86_64.AppImage
./Shiori-0.1.0-linux-x86_64.AppImage
```

If FUSE is unavailable, the AppImage runtime supports extraction and execution:

```sh
./Shiori-0.1.0-linux-x86_64.AppImage --appimage-extract-and-run
```

Linux artifacts are built on Ubuntu 22.04; portability to other distributions needs testing. Linux runtime verification has not yet been performed from this macOS development environment.

## Building from source

Install **JDK 21**, set `JAVA_HOME`, then:

```sh
./gradlew :app:run
./gradlew build
```

Real sources are the default. First launch downloads a pinned Suwayomi-Server JAR and starts it as a child JVM on loopback with a dynamically selected port. Its web UI and system tray are disabled.

For a self-contained demo without a source server:

```sh
./gradlew :app:run --args="--fake"
# Equivalent: SHIORI_FAKE=1 ./gradlew :app:run
```

### Native packages

Use a supported JDK such as **Amazon Corretto 21** or **Eclipse Temurin 21**. Compose packaging rejects Homebrew's JDK because of known packaging problems; do not disable the vendor check. On macOS, `JAVA_HOME` must point to the JDK's `Contents/Home`.

```sh
./gradlew :app:packageDmg
./scripts/verify-macos-package.sh
```

The app is in `app/build/compose/binaries/main/app/Shiori.app`; the DMG is in `app/build/compose/binaries/main/dmg/`. The default version is `1.0.0`; release builds pass `-PshioriVersion=X.Y.Z` from a `vX.Y.Z` tag, including `v0.1.0`.

```sh
./gradlew :app:packageDmg -PshioriVersion=0.1.0
VERSION=0.1.0 ./scripts/verify-macos-package.sh
hdiutil verify app/build/compose/binaries/main/dmg/Shiori-0.1.0.dmg
```

macOS jpackage requires a positive major version. Its internal version and `CFBundleVersion` use `(major + 1).minor.patch` (for example, `1.1.0`), while Finder/About's `CFBundleShortVersionString` and the DMG filename remain `0.1.0`. The app-image task patches the visible version and restores its ad-hoc signature **before** the DMG task consumes that image. Linux versions are unchanged. The release workflow also mounts the finished DMG read-only and verifies its embedded version and signature.

On a Linux x86_64 build host, install `desktop-file-utils`, `squashfs-tools`, and `curl`, then use the AppImage assembly script:

```sh
./gradlew :app:createDistributable :app:renderAppIcons
./scripts/build-appimage.sh
```

The script downloads versioned appimagetool and Type 2 runtime assets and verifies their SHA-256 checksums. Offline builders may provide trusted `APPIMAGETOOL` and `APPIMAGE_RUNTIME` paths. Existing output files are never silently overwritten.

Alternatively, `./gradlew :app:packageDeb` builds a Debian package with the required Debian packaging tools installed. Native distributions must be built on their target OS and architecture.

The [CI workflow](.github/workflows/ci.yml) builds/tests the desktop app on Ubuntu, and the Android app in a separate job. The [release workflow](.github/workflows/release.yml) builds macOS Apple Silicon DMGs and Linux x86_64 AppImages for `vX.Y.Z` tags, then uploads both to a **draft** GitHub Release. Publishing remains a manual maintainer action.

## Credits

- [Suwayomi-Server](https://github.com/Suwayomi/Suwayomi-Server) — the local source engine.
- [Mihon](https://github.com/mihonapp/mihon) and the Mihon-compatible extension ecosystem — source compatibility and README inspiration.
- [Calibre](https://calibre-ebook.com) — AZW3 conversion.
- [libmtp](https://libmtp.sourceforge.net) — MTP device communication.
- [Noto Serif JP](https://github.com/notofonts/noto-cjk) — the outlined 栞 glyph in the app icon.
- [Inter](https://rsms.me/inter/) — interface typography.

Full component details and bundled-license locations are in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

## Disclaimer

Shiori is not affiliated with the sources or content providers accessible through extensions and hosts no manga content. Use only sources and content you are authorized to access. It is not affiliated with Amazon or Kindle.

**Extensions execute third-party code with your user privileges and are not sandboxed.** On Android they run inside Shiori's own process and permissions. Add only repositories you trust.

## License

Copyright 2026 Zeno de Angeli.

Licensed under the [Apache License, Version 2.0](LICENSE). Third-party components, fonts, extensions, and content retain their own licenses; see [third-party notices](THIRD_PARTY_NOTICES.md).
