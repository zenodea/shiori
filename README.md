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
| macOS · Apple Silicon | [Shiori.dmg](https://github.com/zenodea/Shiori/releases/latest/download/Shiori-macOS-arm64.dmg) |
| Linux · x86_64 | [Shiori.AppImage](https://github.com/zenodea/Shiori/releases/latest/download/Shiori-linux-x86_64.AppImage) |

This repository is private: downloads require repository access. Builds are uploaded as **draft releases** for review; the latest-download links work only after a release is published. Maintainers can find drafts on the [Releases page](https://github.com/zenodea/Shiori/releases).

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
- Light and dark themes. No library, reading-progress tracking, or full reader.

## Install notes

### macOS

Open the DMG and copy **Shiori.app** to Applications. The current build is **unsigned and unnotarized**. If macOS blocks it, try opening it once, then go to **System Settings → Privacy & Security → Open Anyway** and confirm the prompt. Do this only for a build you created or obtained from a source you trust; it permits this app without disabling Gatekeeper globally.

Use the packaged app for the native **Shiori** Dock name/icon. Development runs may still appear as Java.

### Linux

```sh
chmod +x Shiori-linux-x86_64.AppImage
./Shiori-linux-x86_64.AppImage
```

If FUSE is unavailable, the AppImage runtime supports extraction and execution:

```sh
./Shiori-linux-x86_64.AppImage --appimage-extract-and-run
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

The app is in `app/build/compose/binaries/main/app/Shiori.app`; the DMG is in `app/build/compose/binaries/main/dmg/`. The default version is `1.0.0`; release builds pass `-PshioriVersion=X.Y.Z` from a `vX.Y.Z` tag.

On a Linux x86_64 build host, install `desktop-file-utils`, `squashfs-tools`, and `curl`, then use the AppImage assembly script:

```sh
./gradlew :app:createDistributable :app:renderAppIcons
./scripts/build-appimage.sh
```

The script downloads versioned appimagetool and Type 2 runtime assets and verifies their SHA-256 checksums. Offline builders may provide trusted `APPIMAGETOOL` and `APPIMAGE_RUNTIME` paths. Existing output files are never silently overwritten.

Alternatively, `./gradlew :app:packageDeb` builds a Debian package with the required Debian packaging tools installed. Native distributions must be built on their target OS and architecture.

The [CI workflow](.github/workflows/ci.yml) builds/tests on Ubuntu. The [release workflow](.github/workflows/release.yml) builds macOS Apple Silicon DMGs and Linux x86_64 AppImages for `vX.Y.Z` tags, then uploads both to a **draft** GitHub Release. Publishing remains a manual maintainer action.

## Contributing

Discuss larger changes before implementing them. Keep changes focused, run `./gradlew build`, and check UI changes in both themes. Follow [PROJECT_BRIEF.md](PROJECT_BRIEF.md) for scope and [design/DESIGN.md](design/DESIGN.md) for UI conventions. Use isolated data for live-source tests; do not disturb another running app instance.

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

**Extensions execute third-party code with your user privileges and are not sandboxed.** Add only repositories you trust.

## License

Copyright 2026 Zeno de Angeli.

Licensed under the [Apache License, Version 2.0](LICENSE). Third-party components, fonts, extensions, and content retain their own licenses; see [third-party notices](THIRD_PARTY_NOTICES.md).

---

## Usage and limitations

1. Add a trusted extension repository, confirm trust, and install a source.
2. Select the source/language, browse or search, open a manga, and select chapters.
3. Choose the Kindle model, delivery route, chapters per file, margin cropping, and output folder.
4. Optionally open **Title & cover**. The title applies to filenames and book metadata. Cover labels start off; enabling them adds editable stacked text. Templates support `{part}` and `{chapters}`. Chapter artwork is never labelled.
5. **Preview** shows processed sample pages; **Export** writes local files. Jobs are session-only, not a persistent export history.

**Send to Kindle:** export fixed-layout EPUB, then upload the saved file through Amazon's service yourself. Shiori does not send email or upload files. A Kindle cannot read an EPUB copied directly over USB. Exports target a conservative **190 MiB cap**, splitting oversized groups at chapter boundaries and warning if a single chapter remains oversized.

**USB:** export AZW3/KF8 through Calibre. Availability is rechecked when selecting USB and before export. Lookup includes `PATH`, `/Applications/calibre.app`, common Linux locations, and the Calibre Flatpak. Successful conversion and cover/metadata checks do not prove fixed-layout geometry or fidelity on every Kindle. The basic 6-inch **1072×1448 Kindle** is the project's test target; other models are not device-verified.

**Copy to Kindle:** copying happens only when explicitly requested, never automatically. Shiori does not delete unrelated device files or kill processes holding a device. Where available, busy-device errors identify the macOS process holding the USB interface. See [Kindle USB / MTP troubleshooting](docs/kindle-mtp-troubleshooting.md). Hardware connection behavior remains under testing.

Sources can fail or rate-limit independently of Shiori. Removing an extension or repository does not guarantee deletion of all associated server/cache records.

## Settings and data

| Data | macOS default | Linux default |
| --- | --- | --- |
| Settings | `~/Library/Application Support/Shiori/settings.json` | `$XDG_CONFIG_HOME/shiori/settings.json`, or `~/.config/shiori/settings.json` |
| Server data/cache | `~/Library/Application Support/Shiori/` | `$XDG_DATA_HOME/shiori/`, or `~/.local/share/shiori/` |
| Exports | `~/Downloads/Shiori/` | `~/Downloads/Shiori/` |

Settings retain Kindle selection, delivery route, chapters per file, crop preference, and output folder. Title/cover edits are session/selection settings. Suwayomi separately retains repositories, extensions, and source/cache data.

The native package retains all JDK modules and **`bin/java`**, because Suwayomi starts a child JVM and loads extension dependencies dynamically. `app/build.gradle.kts` disables Compose 1.12.2's internal `stripNativeCommands` flag; recheck this when upgrading Compose. Runtime licenses remain in `legal/` inside the bundled runtime. Suwayomi itself is downloaded on first use.

The macOS bundle ID is `app.shiori.desktop`. Its verification script checks the native launcher, bundle identity, icon sizes, and runtime without opening a window or touching normal app data. Visual Dock-hover checking remains manual. Icons are generated from the shared SVG using `:app:renderAppIcons` and `:app:generateMacIcon`, under `app/build/native-icons/`.

## Isolated diagnostics

Unit tests cover export splitting, image processing, EPUB structure, custom title/cover labels, job queues/cancellation, settings, source parsing, UI interactions/layout, and device-command behavior. Passing unit tests does not imply hardware/network acceptance.

Installed-Calibre metadata and cover audit:

```sh
SHIORI_CALIBRE_AUDIT=1 \
SHIORI_EXPORT_ARTIFACTS=/tmp/shiori-calibre-audit \
./gradlew :export:test --tests '*ExportAppearanceTest' --rerun-tasks
```

Deterministic offscreen demo screenshots, with no visible window:

```sh
SHIORI_DATA_DIR="$(mktemp -d)" \
SHIORI_SCREENSHOTS=/tmp/shiori-screenshots \
SHIORI_AUDIT_SCREENSHOTS=/tmp/shiori-screenshots/audit \
./gradlew :app:run
```

| Environment variable | Effect |
| --- | --- |
| `SHIORI_DATA_DIR` | Override settings and server data/cache together. Use a fresh directory for isolation, never normal app data. |
| `SHIORI_SUWAYOMI_JAR` | Reuse a compatible existing server JAR instead of downloading it. |
| `SHIORI_FAKE=1` | Demo controller, with no real source requests. |
| `SHIORI_SCREENSHOTS` | Render offscreen screenshots to this directory, then exit. |
| `SHIORI_AUDIT_SCREENSHOTS` | Include additional demo dialog/loading/layout renders. |
| `SHIORI_REAL_SCREENSHOTS=1` | Real-source screenshot audit; adds Keiyoushi and installs MangaDex if missing. Requires a fresh isolated data directory and executes extension code/network requests. |
