# Acceptance checks

## Offline checks

```sh
./gradlew build
```

`RealSourceAcceptanceTest` is **skipped unless `SHIORI_APP_ACCEPTANCE=1`**. Normal CI never installs extensions or calls live manga sources. Other live-source/Calibre audits also require their own explicit environment flags.

For release automation:

```sh
actionlint .github/workflows/ci.yml .github/workflows/release.yml
shellcheck scripts/build-appimage.sh scripts/verify-macos-package.sh
bash -n scripts/build-appimage.sh scripts/verify-macos-package.sh
```

## macOS packaged app and live controller

Use a supported JDK 21 (`JAVA_HOME`), and build the package first:

```sh
./gradlew build :app:packageDmg
./scripts/verify-macos-package.sh
```

The following audit installs MangaDex from Keiyoushi in a **new temporary directory**, executes that extension, makes real network requests, and writes test exports. Do not substitute normal application data. It does not open a visible window, connect to a Kindle, or stop another app instance.

```sh
audit="$(mktemp -d /tmp/shiori-acceptance.XXXXXX)"
export SHIORI_ACCEPTANCE_ROOT="$audit"
export SHIORI_DATA_DIR="$audit/data"
# Optional: reuse an existing compatible JAR read-only; otherwise first use downloads it.
# export SHIORI_SUWAYOMI_JAR="/path/to/Suwayomi-Server-v2.4.2366.jar"

SHIORI_REAL_SCREENSHOTS=1 \
SHIORI_METADATA_AUDIT=1 \
SHIORI_SCREENSHOTS="$audit/screenshots" \
app/build/compose/binaries/main/app/Shiori.app/Contents/MacOS/Shiori

SHIORI_APP_ACCEPTANCE=1 \
SHIORI_ACCEPTANCE_JAVA="$PWD/app/build/compose/binaries/main/app/Shiori.app/Contents/runtime/Contents/Home/bin/java" \
./gradlew :app:test --tests '*RealSourceAcceptanceTest' --rerun-tasks
```

The two checks have distinct scopes:

- The **native packaged launcher** starts the bundled child JVM/Suwayomi, installs the extension, browses live English MangaDex, loads covers and metadata, and renders light/dark workbench/detail/menu screenshots. The audit intentionally loads only the first eight covers and six metadata entries; later cards can retain placeholders.
- The **Gradle-run live controller test** uses that isolated server data and the packaged Java executable for its child server. It drives actual chapter selection, processed Preview, title/cover customization and queued EPUB export through `WorkbenchStateHolder`. It verifies exactly two chapter entries, progress totals, custom title metadata and cover references, and writes preview/result renders in both themes. The test runner itself uses the development test classpath, not the native launcher.

Artifacts stay under `$audit`, including `acceptance.txt`, `processed-preview.jpg`, theme PNGs and `exports/*.epub`. Check `app/build/test-results/test/TEST-shiori.app.RealSourceAcceptanceTest.xml`: a real acceptance run must show **one test, zero skips, zero failures**. Default builds should show the live test skipped. Review both themes visually. Dynamic source/catalog failures are acceptance failures, not grounds to weaken assertions.

The selected live Popular manga must have at least two chapters; catalogue changes can invalidate that fixture. Adjust it deliberately after examining the source failure rather than silently switching to fake data.

## Coverage and remaining manual checks

Verified during local development:

- macOS DMG creation, native launcher/bundle identity, full-size ICNS and retained Java runtime.
- Tag-derived package version, including a `1.0.1` build override.
- Live MangaDex browsing, two-chapter EPUB export and processed preview.
- Installed-Calibre custom title and labelled-cover propagation (separate export audit).
- Workflow/action pins, actionlint/shellcheck, pinned AppImage download hashes and AppDir assembly fixtures.

Not established by these checks:

- Actual Linux execution or AppImage portability. The release workflow builds on Ubuntu 22.04, extracts the real AppImage, runs its bundled Java, and invokes `AppRun --export-icons`; its first GitHub run is still required.
- A completed GitHub draft release/upload. Only the maintainer pushes tags and triggers that workflow.
- Visual Dock-hover identity, Gatekeeper behavior on another Mac, signing or notarization.
- Kindle hardware connection/reconnection, copying onto a physical device, or fixed-layout fidelity on every Kindle model. No device copy/delete is part of this audit.
