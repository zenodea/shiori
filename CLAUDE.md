# Shiori

macOS/Linux desktop app: browse manga from Mihon-compatible sources, pick chapters, export Kindle-ready files. It also reads manga (inside the main window by default) and downloads chapters to the computer (decided 2026-11-27).

An Android app (browse, download, read; no Kindle export) was added on 2026-12-03. The rules below apply to it too.

Read before starting work:
- `PROJECT_BRIEF.md` covers product scope, confirmed decisions and open questions.
- `design/DESIGN.md` is the chosen UI: workbench layout, light theme 1A and dark theme 1E. It has the color tokens, type, radii and the app icon. Follow it for any UI work.
- `design/icon/shiori-icon.svg` is the app icon.
- `design/mockups/` holds reference mockups for the light and dark themes. Read them for exact values; don't ship them.
- `design/mockups/reader-downloads/` holds the Reader, Downloads and small-fixes mockups. `design/DESIGN.md` §6 says which ones were chosen.
- For Android work: `docs/android/PLAN.md` (scope and release bar), `docs/android/DEVELOPING.md` (modules, contracts, who owns what, how to test) and `docs/android/RELEASING.md` (signing, versions). Mockups are in `design/mockups/android/`.

UI rules that matter most:
- Buttons, checkboxes and selected states are rose `#B4436A`, never brown or plum.
- Text is plum `#3B2A30` in light mode and `#FFF1F5` in dark mode.
- Keep the UI simple. The reader and the Downloads shelf are in scope since 2026-11-27. Don't add reading-progress tracking, a long-strip reading mode or a folder picker for downloads (see the brief §8). Android only, since 2026-12-03: it has a library to add manga to, and remembers the chapter and page where reading stopped, on the device only, and looks for new chapters of the library while it is open. Since 2026-12-04 Android also has a long-strip reading mode and a list of finished manga.

Android rules (2026-12-03):
- Desktop must build and pass its tests without an Android SDK: check with `ANDROID_HOME= ANDROID_SDK_ROOT= ./gradlew build`.
- `:core` and `:library` are shared: no Android APIs, and no JDK APIs newer than Android 10.
- No Google Play Services, no analytics. Never commit a key, a password or `local.properties`.
- Choose layouts by window size and reported fold, never by device name.
- A new dependency or adapted code goes into `THIRD_PARTY_NOTICES.md` (`./gradlew :android:app:checkNotices`).
