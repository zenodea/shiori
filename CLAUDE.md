# Shiori

macOS/Linux desktop app: browse manga from Mihon-compatible sources, pick chapters, export Kindle-ready files.

Read before starting work:
- `PROJECT_BRIEF.md` covers product scope, confirmed decisions and open questions.
- `design/DESIGN.md` is the chosen UI: workbench layout, light theme 1A and dark theme 1E. It has the color tokens, type, radii and the app icon. Follow it for any UI work.
- `design/icon/shiori-icon.svg` is the app icon.
- `design/mockups/` holds reference mockups for the light and dark themes. Read them for exact values; don't ship them.

UI rules that matter most:
- Buttons, checkboxes and selected states are rose `#B4436A`, never brown or plum.
- Text is plum `#3B2A30` in light mode and `#FFF1F5` in dark mode.
- Keep the UI simple. Don't add a library, reading-progress tracking or a full reader (see the brief §8).
