# Developing Shiori for Android

What to build is in [PLAN.md](PLAN.md). This page says where things are, what to code against and how to check it.

## Modules

| Module | Package | What |
| --- | --- | --- |
| `:core` | `shiori.core`, `shiori.engine` | Models and the source contracts. Shared with desktop; JVM 17 bytecode, no desktop-only APIs. |
| `:library` | `shiori.app.library` | `DownloadLibrary`, `DownloadManager`, `LibraryBackedEngine`. Shared with desktop, same rules. Avoid JDK APIs newer than Android 10 (`Files.readString`, `Path.of`). |
| `:android:design` | `shiori.android.design` | Theme, motion, fold-aware layout, shared parts. Not in PLAN.md: the reader needs it and cannot depend on the app. |
| `:android:sourceapi` | `eu.kanade.tachiyomi.*`, `shiori.sourceapi` | Mihon extension ABI. |
| `:android:sources` | `shiori.android.sources` | Implements `SourcesFacade`. |
| `:android:reader` | `shiori.android.reader` | The reader. Knows `ReaderContent`, nothing about sources or files. |
| `:android:app` | `shiori.android` | Everything else. |

The Android modules join the build only when `ANDROID_HOME`, `ANDROID_SDK_ROOT` or `sdk.dir` in `local.properties`
points at an SDK with a `platforms` folder. Versions are in `gradle/libs.versions.toml`; settings all Android modules
share are in `android/build.gradle.kts`, so a module declares only its namespace and dependencies.

Version limits, so nobody has to find them again:
- AGP 9.3.1 is the newest one Kotlin 2.4.21 supports (8.5.2 to 9.3.1). Gradle 9.8.2 is newer than the 9.7.0 that Kotlin was tested with; it works.
- Compose 1.13 needs compileSdk 37.1. With 37.0 installed, the BOM stays at 2026.09.00 (Compose 1.12).
- `targetSdk` is 36; the reasons and what 37 needs are in [RELEASING.md](RELEASING.md). Lint's `OldTargetApi` warning is expected.

## Who owns what

Edit only your own packages. Every screen's composable keeps its signature, so nobody needs to touch `shell` or `nav`.

| Area | Files |
| --- | --- |
| Shelf | `app/.../ui/shelf` |
| Browse | `app/.../ui/browse` |
| Manga | `app/.../ui/manga` |
| Activity | `app/.../ui/activity` |
| Settings, licences | `app/.../ui/settings` |
| Repositories, extensions, trust | `app/.../ui/repositories` |
| Reader | `:android:reader` |
| Downloads (service, Wi-Fi, restart) | `app/.../downloads` |
| Sources | `:android:sourceapi`, `:android:sources` |
| Shared, ask before changing | `:android:design`, `app/.../{nav,shell,di,catalog,covers,readerhost,settings}`, the manifest, Gradle files |

New strings, small composables and view models live in your package. If you need something in a shared place, ask its
owner or the orchestrator first; adding to it is fine once agreed, changing it breaks other people.

## Contracts

| Contract | Where | Notes |
| --- | --- | --- |
| `SourcesFacade` | `:core`, `shiori.engine` | Browse, search, details, chapters, pages, covers, repositories, extensions, trust, source preferences. Ids are stable strings; `Page.imageUrl` is opaque. |
| `ExtensionTrust` | `:core` | `check` first. `NeedsConfirmation` means: show repository and fingerprint, then `trust`, then `installExtension`. `SignatureChanged` and `Rejected` are refused, with no way round. |
| `DownloadsFacade` | `app/.../downloads` | What is saved (`library`), what is running (`items`), and the actions. `WaitReason` says why a queued item waits. |
| `SettingsStore` | `app/.../settings` | One `ShioriSettings` value; `update { it.copy(...) }`. |
| `MangaCatalog` | `app/.../catalog` | Details, chapters and pages from the source, or from the device when offline. Use it instead of `sources.chapters` and `sources.pages`. `knownChapters` is the source's answer of the last half hour, so the reader does not load the manga screen's list again. |
| `Throwable.forUser()` | `app/.../catalog` | The sentence to show for a failure. Never show exception messages directly. `Throwable.browserCheck()` is set when a site's browser check would help: offer it with `rememberBrowserCheck`. |
| `ReaderContent`, `Reader` | `:android:reader` | `readerhost` connects them to the catalog. `ChapterStates` there says saved, queued, downloading or missing for chapter rows. |
| `readingOrder()`, `neighbour()` | `app/.../catalog` | The one list of a manga's listed and saved chapters, first chapter first, and the chapter to read next. Screens and reader use these; nobody sorts chapters themselves. |
| `VolumeKeys` | `:android:reader` | `LocalVolumeKeys.current.handler` while the reader shows; clear it on leave. |
| `AppContainer` | `app/.../di` | Every screen receives it. No service locator, no DI library. |

`RealContainer` gets its sources from `createSourcesFacade(context)`; how they work is in [SOURCES.md](SOURCES.md).
How downloads run in the background is in [DOWNLOADS.md](DOWNLOADS.md).

## Navigation and state

`Route` lists every screen. `Navigator.open(route)` pushes, `back()` pops, `select(section)` switches section. `AppRoot` gives each screen its own with
`navigator.from(screen)`, which does nothing once another screen is current, so a second quick tap is ignored. Each
section keeps its own stack, scroll positions and view models.

- Folding, unfolding and rotating do **not** recreate the activity (`configChanges`), so a page can animate into a
  spread. Never read the size once: use `LocalWindowLayout.current`.
- Process death restores the route and everything in `rememberSaveable`. Use it for scroll (`rememberLazyListState`
  already does), selection, search text (`rememberTextFieldState`) and the reader's page. Nothing about reading goes to disk.
- View models: `viewModel { MyViewModel(container.sources) }`. They live as long as their screen is on the stack.
- Cover transitions: `Modifier.sharedCover(ref)` on the list's cover and on the manga screen's cover, once per manga.

## Layout rules

`WindowLayout.useRail` (600dp and wider), `twoPane` (a vertical fold, or 840dp wide and not short) and `isShort` decide;
never the device model. `TwoPane(first, second)` meets at the fold, also next to the rail; around a half-opened
horizontal fold it puts the panes above each other. `hinge.isSeparating` means nothing may sit on the hinge.
Draw below `ScreenHeader` (it pads for the status bar) and pad your own bottom with `WindowInsets.navigationBars`; the
bar and rail consume theirs.

Use the parts in `shiori.android.design.parts` before writing one: `ScreenHeader`, `SearchField`, `SegmentedControl`,
`SwitchRow`, `ListRow`, `Cover`, `PrimaryButton`, `SecondaryButton`, `TextAction`, `ShioriIconButton`, `ProgressBar`,
`Badge`, `SkeletonRows`, `ErrorState`, `EmptyState`, `Modifier.surface`, `Modifier.fadingEdges`. Colors come from
`Shiori.colors`, type from `ShioriType`, motion from `Motion.spec` (instant when animations are removed) and
`rememberStaggeredReveal`. Let heights grow (`heightIn(min = ...)`), so 200% text is never clipped.

## Fakes

`app/src/debug/.../fake` (debug builds and tests only; a release build cannot contain it):
`Demo` (the mockups' manga), `FakeSources`, `FakeDownloads`, `FakeSettings`, `FakeContainer`. Debug builds run on the
fakes; `-PshioriFakes=false` builds the real thing. Change the fakes freely as long as `Demo` keeps the mockups' content;
put bigger test doubles in your own test package. The artwork in `src/debug/assets/demo` is rendered from
`design/mockups/android/art` and must never ship.

## Build and test

```sh
export ANDROID_HOME=$HOME/Library/Android/sdk
export JAVA_HOME=$(/usr/libexec/java_home -v 21)
./gradlew :android:app:assembleDebug
./gradlew :android:app:testDebugUnitTest :android:design:testDebugUnitTest :android:reader:testDebugUnitTest
./gradlew :android:app:lintDebug
./gradlew :app:test :core:test :engine:test :export:test :library:test   # desktop; also works without an SDK
```

Unit tests run on the JVM with Robolectric, Compose UI tests included. Helpers are in `android/testing`:
`TestWindow(Screens.cover) { ... }` with `@Config(qualifiers = Screens.COVER)`, and `saveScreenshot("name")`, which writes
`build/screenshots/name.png` in the module to look at. Nothing is compared automatically. Animations are off in `TestWindow`.

Emulators:

```sh
scripts/android-avds.sh create
scripts/android-avds.sh start shiori-cover      # prints emulator-5580
scripts/android-avds.sh start shiori-inner      # emulator-5582, vertical fold
scripts/android-avds.sh posture half            # or flat, or fold (cover size)
ANDROID_SERIAL=emulator-5580 ./gradlew :android:app:connectedDebugAndroidTest
scripts/android-avds.sh stop all
```

Others use the same Mac: always pass `-s` to adb (or set `ANDROID_SERIAL`). When two checkouts need emulators at once,
copy the script's table with other names and ports.

If a resource is suddenly "not found" after renaming a folder, the Gradle build cache holds a bad merge: run
`./gradlew :android:app:mergeDebugResources --rerun` (and `mergeReleaseResources`).

CI (`.github/workflows/ci.yml`) builds desktop with `ANDROID_HOME` empty, and runs the Android checks in their own job.
A new library or code adapted from elsewhere must be named in `THIRD_PARTY_NOTICES.md`:
`./gradlew :android:app:checkNotices` fails otherwise. Signing and releases are in [RELEASING.md](RELEASING.md).

Every dependency is compared with `gradle/verification-metadata.xml`, desktop included, and Gradle itself with the
checksum in `gradle-wrapper.properties`. "Dependency verification failed" after a version change is expected: run
`scripts/update-dependency-checksums.sh`, which also covers what only Linux or an Intel Mac needs, and read the diff. Without
a version change it means that a repository now serves other bytes: find out why first. Only files are compared, not POMs: a
changed POM can only bring in files that have no checksum, which fails too. The checksums were first recorded on 2026-12-03
from what the repositories served then. Robolectric fetches its Android images itself and is not covered.
