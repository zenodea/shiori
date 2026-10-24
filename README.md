# Shiori

A macOS/Linux desktop workbench for browsing manga sources, selecting chapters, and exporting Kindle-ready files. Built with Kotlin and Compose Desktop. No library, reading-progress tracking, or full reader.

## Run from source

Install **JDK 21**, set `JAVA_HOME`, then:

```sh
./gradlew :app:run
```

The default mode uses real sources. On first launch Shiori downloads a pinned Suwayomi-Server JAR, then starts it as a local child process. Internet access is needed for this download, repositories, source requests, and manga images. The server binds to loopback on a dynamically selected port; its web UI and system tray are disabled.

For the self-contained demo, with no source server:

```sh
./gradlew :app:run --args="--fake"
# Equivalent: SHIORI_FAKE=1 ./gradlew :app:run
```

## Sources and export

1. Open **Add repository**, enter a Mihon-compatible extension repository URL, and confirm trust. Install a source from its extension list.
2. Select the source and its language, browse or search, and open a manga.
3. Select chapters, pick a Kindle model, and set **Chapters per file**. **Crop margins** trims uniform white/black scan borders before fitting pages to the device.
4. Choose a delivery route, output folder, and optionally **Title & cover**. The custom title applies to filenames and book metadata. Cover labels are off by default; enabling them adds upright stacked text along the cover's left edge. Edit the template (`{part}` and `{chapters}`) and inspect each part in the right-side live preview. Chapter artwork is not labelled.
5. **Preview** shows processed sample pages; **Export** writes local files. Up to two export jobs run concurrently; others queue. The **Exports** popover shows progress, cancellation, results and folder links. Jobs are session-only, not an export history.

### Delivery routes

| Route | Output | Requirement |
| --- | --- | --- |
| Send to Kindle | Fixed-layout EPUB | No Calibre needed. Upload the saved file through Amazon's Send to Kindle service yourself. |
| USB cable | AZW3/KF8 | Install [Calibre](https://calibre-ebook.com/download); Shiori invokes `ebook-convert`. It rechecks availability when switching to USB and before export. |

Calibre lookup includes `PATH`, `/Applications/calibre.app` on macOS, common Linux installation locations, and the Calibre Flatpak. Shiori does not send email or upload files to Amazon. A Kindle cannot directly read an EPUB copied over USB.

Finished AZW3 exports can be copied to a connected Kindle **only when you click Copy to Kindle**. Mounted devices use file copy; MTP devices need optional libmtp tools (`mtp-detect`, `mtp-folders`, `mtp-sendfile`). On macOS, install them with `brew install libmtp`. On Linux, install the distribution's libmtp tools package and ensure USB permissions are configured. Another MTP application may hold exclusive device access. No automatic copying or unrelated device-file deletion is performed.

**Limitations:** source availability varies; individual extensions may fail or rate-limit. Send to Kindle exports target a conservative 190 MiB size cap, splitting oversized groups at chapter boundaries and warning if a single chapter remains oversized. Successful AZW3 conversion and cover/metadata checks do not establish fixed-layout geometry or fidelity on every Kindle. The basic 6-inch 1072×1448 Kindle is the project's test target; other models are not device-verified. USB connection lifecycle is under active testing.

## Build native packages

Use a supported **JDK 21 distribution such as Amazon Corretto or Eclipse Temurin**. Compose packaging rejects Homebrew's JDK because of known packaging problems; do not disable that vendor check. `JAVA_HOME` must point to the JDK's `Contents/Home` on macOS.

```sh
export JAVA_HOME="/path/to/supported-jdk-21/Contents/Home"
export PATH="$JAVA_HOME/bin:$PATH"
./gradlew :app:packageDmg
./scripts/verify-macos-package.sh
```

Outputs:

- App: `app/build/compose/binaries/main/app/Shiori.app`
- DMG: `app/build/compose/binaries/main/dmg/Shiori-1.0.0.dmg`

The native launcher and bundle are named **Shiori**, with bundle ID `app.shiori.desktop` and a generated ICNS icon. Use the packaged `.app` for the native Dock identity; a development `:app:run` process may still appear as Java. The verification script checks bundle identity, icon sizes, the native launcher and bundled Java **without opening a window or touching normal app data**. Visual Dock-hover verification is a separate manual check.

The app includes a Java runtime: end users do not need to install Java. All JDK modules and `bin/java` are retained because Suwayomi runs as a child JVM and loads extension dependencies dynamically. `app/build.gradle.kts` explicitly disables Compose 1.12.2's internal `stripNativeCommands` flag; recheck the packaged runtime when upgrading the Compose plugin. The Suwayomi JAR itself is downloaded on first use.

Icons are rendered from the same padded SVG as the window/taskbar icon:

```sh
./gradlew :app:renderAppIcons :app:generateMacIcon
```

PNG/iconset/ICNS assets are generated under `app/build/native-icons/`, not manually edited.

On a Linux build host with JDK 21 and Debian packaging tools:

```sh
./gradlew :app:packageDeb
```

Native distributions must be built on their target OS/architecture. The macOS package is currently an unsigned/unnotarized local development build; it is not a signed public release. Linux packaging is configured but has not been runtime-verified on a Linux host.

To open this unsigned build on another Mac, copy `Shiori.app` to Applications and try opening it once. If macOS blocks it, open **System Settings → Privacy & Security → Open Anyway**, then confirm the prompt. Do this only for a build you created or obtained from a source you trust; it permits this app without disabling Gatekeeper globally.

## Settings, data and trust

| Data | macOS default | Linux default |
| --- | --- | --- |
| Settings | `~/Library/Application Support/Shiori/settings.json` | `$XDG_CONFIG_HOME/shiori/settings.json`, or `~/.config/shiori/settings.json` |
| Server data/cache | `~/Library/Application Support/Shiori/` | `$XDG_DATA_HOME/shiori/`, or `~/.local/share/shiori/` |
| Exports | `~/Downloads/Shiori/` | `~/Downloads/Shiori/` |

Shiori remembers the selected Kindle, delivery route, chapters-per-file, crop preference and output folder. Export title/cover edits are session/selection settings, not a manga library. Suwayomi separately retains installed extensions, repositories and its source/cache data. Removing a repository or extension is not a promise to erase all related cached records.

**Extensions execute third-party code with your user privileges and are not sandboxed.** Add only repositories you trust, and use sources/content you are authorized to access. See [third-party notices](THIRD_PARTY_NOTICES.md).

## Verification and isolated diagnostics

```sh
./gradlew build
```

Tests cover export splitting, image processing, EPUB structure, custom titles/cover labels, queue/cancellation, settings, source API parsing, UI layout/interactions and device-command behavior. Hardware/network integration is not implied by a passing unit-test run.

To exercise the installed Calibre conversion and inspect generated metadata/cover:

```sh
SHIORI_CALIBRE_AUDIT=1 \
SHIORI_EXPORT_ARTIFACTS=/tmp/shiori-calibre-audit \
./gradlew :export:test --tests '*ExportAppearanceTest' --rerun-tasks
```

For deterministic offscreen demo screenshots (no visible app window):

```sh
SHIORI_DATA_DIR="$(mktemp -d)" \
SHIORI_SCREENSHOTS=/tmp/shiori-screenshots \
SHIORI_AUDIT_SCREENSHOTS=/tmp/shiori-screenshots/audit \
./gradlew :app:run
```

Useful environment variables:

- `SHIORI_DATA_DIR`: override **both** application settings and server data/cache for isolation. Use a fresh directory for tests, never the normal data directory.
- `SHIORI_SUWAYOMI_JAR`: use a compatible existing server JAR instead of downloading it.
- `SHIORI_FAKE=1`: demo controller; no real source requests.
- `SHIORI_SCREENSHOTS`: offscreen output directory, then exit.
- `SHIORI_REAL_SCREENSHOTS=1`: real-source screenshot audit. **Use only with a fresh isolated data directory:** this audit adds the Keiyoushi repository and installs MangaDex if missing. It performs network requests and executes extension code.

See [PROJECT_BRIEF.md](PROJECT_BRIEF.md) for product scope and [design/DESIGN.md](design/DESIGN.md) for UI conventions.

## Kindle USB troubleshooting

If a USB transfer reports that the Kindle is busy, Shiori identifies the process macOS reports as owning the Kindle's USB interface when available. It does not kill system or user processes. See [Kindle USB / MTP troubleshooting](docs/kindle-mtp-troubleshooting.md) for safe recovery steps.
