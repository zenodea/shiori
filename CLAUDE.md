# Shiori

macOS/Linux desktop app: browse manga from Mihon-compatible sources, pick chapters, export Kindle-ready files. It also reads manga (inside the main window by default) and downloads chapters to the computer (decided 2026-11-27).

Read before starting work:
- `PROJECT_BRIEF.md` covers product scope, confirmed decisions and open questions.
- `design/DESIGN.md` is the chosen UI: workbench layout, light theme 1A and dark theme 1E. It has the color tokens, type, radii and the app icon. Follow it for any UI work.
- `design/icon/shiori-icon.svg` is the app icon.
- `design/mockups/` holds reference mockups for the light and dark themes. Read them for exact values; don't ship them.
- `design/mockups/reader-downloads/` holds the Reader, Downloads and small-fixes mockups. `design/DESIGN.md` §6 says which ones were chosen.

UI rules that matter most:
- Buttons, checkboxes and selected states are rose `#B4436A`, never brown or plum.
- Text is plum `#3B2A30` in light mode and `#FFF1F5` in dark mode.
- Keep the UI simple. The reader and the Downloads shelf are in scope since 2026-11-27. Don't add reading-progress tracking, a long-strip reading mode or a folder picker for downloads (see the brief §8).
