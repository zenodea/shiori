# Shiori — Design Decisions

> Status: **chosen direction, 2026-10-23.** This is the visual spec to build from. Product scope still lives in [`PROJECT_BRIEF.md`](../PROJECT_BRIEF.md).

## 1. What was chosen

| Mode | Mockup | Reference file |
| --- | --- | --- |
| Light | **1A · Soft cards** | [`mockups/workbench-light-1A.dc.html`](mockups/workbench-light-1A.dc.html) |
| Dark | **1E · Plum night** | [`mockups/workbench-dark-1E.dc.html`](mockups/workbench-dark-1E.dc.html) |

Both are the same layout ("three-pane workbench") with two themes. The app follows the system light/dark setting.

The live design canvas (private to the owner) is at https://claude.ai/artifact/HB1DK3Xknz9wUxH2K8FuPw. Open the "Workbench variants" page for 1A, 1E and the app icon.

The `.dc.html` files are design-canvas mockups. They contain `{{…}}` template holes and inline styles. Read them for exact values. Do not ship them.

## 2. Layout

One window with three panes side by side, wrapping to a stack on narrow windows:

1. **Sources** (basis 232px): the installed sources list and an "Add repository" button. No trust note (removed by the owner 2026-10-24).
2. **Manga and chapters** (flexible, min 520px):
   - Header: cover, title, author, source, chapter count and synopsis.
   - Selection bar: "30 of 42 selected", plus "Select range… / All / None".
   - Chapter list: checkbox, number and title on each row. No page count (removed by the owner 2026-10-24).
3. **Export** (basis 320px). Layout "A · Grouped sections", chosen by the owner 2026-10-24 (mock: Export Pane Options canvas, board A). The pane itself has no background. Each section is a 13px/600 `text-muted` label with its control 8px below; sections are 20px apart. Controls sit on `surface` cards (radius 12, `surface-border`). From top to bottom:
   - Header row: "Export" (17px/700) and the file count ("3 files") right-aligned in `text-muted`.
   - **Device:** a 56px picker card with the model name (14px/600) and a second line "6″ · 1072 × 1448" (12px `text-faint`) inside it, chevron at the right. The menu opens below the card (never covering it), max height ~360px, scrolls. No support-tier pill (removed 2026-10-24); only a "Default" tag inside the list.
   - **Delivery:** segmented control (Send to Kindle / USB cable) on a `surface` track, then a one-line 12px explanation. When a Kindle is connected over USB, the "Kindle connected · <name>" line sits under the explanation.
   - **Pages:** one card with two 52px rows split by a divider: "Crop margins" with the subtitle "Trim plain white or black borders" and a rose on/off switch (38×22) at the right; then "Chapters per file" with the − 16 + stepper at the right.
   - **Book:** a 52px card showing the book title (the manga title until edited) and a subline "Cover text: off", or the label template when cover text is on. "Edit" is at the right end in rose (`#FFCAD4` in dark). The whole card opens the Title & cover editor. With no manga open it reads "Open a manga to set its title" and is disabled.
   - **Save to:** a 46px card with a folder icon, the full path, and a rose text button "Choose…" at the right end. A long path wraps onto a second line; it is never cut off.
   - **Files:** the files to be created as rows (name + page count) inside an inset `surface` group (radius 16). Empty state: "Select chapters to preview files." inside the same group. This section takes the remaining height and scrolls with edge fades.
   - Bottom: "Preview" (secondary, 50px) and "Export" (primary, 50px) side by side, equal width.

Above the panes there is a top bar with the app icon and name, a search field, and a settings button. The search field has no source pill (removed 2026-10-24). While a search runs, a small spinner shows at its right end and the current results stay visible; the full loading state appears only when there is nothing to show yet.

No "Manga details" heading (removed 2026-10-24).

Outer padding is 12px, with a 12px gap between panes. In light mode the panes are floating cards. In dark mode they are panels with a hairline inset border.

## 3. Color tokens

The user's palette is #EADBDD, #FCD5CE, #FFCAD4, #FADDE1, #FFF1F5 and #F6EEE9. Three colors were added: **rose #B4436A** for actions, and **plum #3B2A30** and dark tints for text and dark mode.

**Rule: buttons, checkboxes and selected states use rose #B4436A. Never use plum or brown for buttons.** Plum is only for text.

| Token | Light (1A) | Dark (1E) |
| --- | --- | --- |
| `bg` window | `#F6EEE9` | `#160E11` |
| `surface` pane | `#FFFAFB` | `#21161A` |
| `surface-border` | shadow (below) | inset 1px `#2E2025` |
| `sunken` tracks, inset lists | `#F6EEE9` | `#160E11` |
| `raised` list item in sunken area | `#FFFAFB` | `#261A1F` |
| `row-selected` chapter row | `#FFF1F5` | `#3A1F2A` |
| `divider` | `#F3E6E8` | `#2E2025` |
| `control-border` | `#E0C8CC` | `#3A2830` |
| `text` | `#3B2A30` | `#FFF1F5` |
| `text-2` | `#4F3B42` | `#E2CCD3` |
| `text-muted` | `#6B5359` | `#C9AEB6` |
| `text-faint` (≥12px only) | `#6B5359` | `#B39AA2` |
| `accent` (buttons, checkboxes, selected source, active toggle) | `#B4436A` | `#B4436A` |
| `on-accent` | `#FFF1F5` | `#FFF1F5` |
| `pill-tint` e.g. "in Hoshi Scans" | `#FADDE1` / text `#3B2A30` | `#3A1F2A` / text `#FFCAD4` |
| `pill-status` e.g. "Expected to work" | `#FCD5CE` / text `#3B2A30` | `#3A1F2A` / text `#FFCAD4` |
| source avatar tiles | pastel bg (`#FFCAD4`, `#FCD5CE`, `#EADBDD`, `#F6EEE9`) + plum letter | dark tile (`#3A2529`, `#33262B`, `#3A2A2B`) + pastel letter |
| selected source avatar | `rgba(255,241,245,0.22)` on rose | same |
| text on selected / active items | `#FFF1F5` on rose; `#3B2A30` elsewhere | `#FFF1F5` |
| text-selection highlight (`::selection`) | bg `#FFCAD4`, text `#3B2A30` | bg `#B4436A`, text `#FFF1F5` |

Selected and interactive items never use green or any system or default link color. Set every text color explicitly from this table.

Shadows:
- Light pane: `0 1px 2px rgba(59,42,48,.05), 0 8px 24px rgba(59,42,48,.06)`
- Light toggle thumb: `0 1px 2px rgba(59,42,48,.10), 0 1px 6px rgba(59,42,48,.06)`
- Primary button: `0 1px 2px rgba(180,67,106,.25), 0 6px 16px rgba(180,67,106,.22)` (dark: `0 8px 22px rgba(180,67,106,.30)`)

All text pairs above pass 4.5:1 contrast at their sizes. `#FFF1F5` on `#B4436A` is about 4.9:1.

## 4. Type

- **Inter** in both modes. The 1E mockup shows Figtree, but use Inter for consistency unless the owner says otherwise.
- Pane titles are 17px/700. The manga title is 24px/700 with letter-spacing −0.02em.
- Labels are 13px/600. Body text is 14px, and meta text is 12–13px.
- Use `font-variant-numeric: tabular-nums` for chapter numbers, counts and sizes.

## 5. Shape and spacing

| Element | Radius | Height |
| --- | --- | --- |
| Pane / card | 20 | – |
| Inset group (files list) | 16 | – |
| Primary button / cover | 14 | 50 (primary), 46 (secondary) |
| Rows, inputs, picker, nav items | 12 | 44–46 |
| Segmented track / thumb | 12 / 9 | 40 / 36 |
| Avatar tile | 8 | 28 |
| Pills, search field | 999 | 40 (search) |

Interaction rules (owner feedback 2026-10-24):
- Segmented controls use one rose thumb that slides (~200ms ease) to the selected option; labels crossfade.
- The Kindle picker menu is as wide as the field and attached below it with no gap, sharing its border and surface.
- Stepper: the value sits centered between − and +, which get rose hover/pressed circles and a disabled look at limits.
- Full-pane "Loading source…" appears only when switching source. Searches and Popular/Latest keep current content and show the field spinner.
- Preview modal has a fixed max width (~880px), never full window width. No "Right-to-left order" tag.
- Back navigation is a compact icon button in the pane header, never a standalone row.
- Exports run as background jobs: the progress dialog can be closed without cancelling, up to 2 run at once and the rest queue. A top-bar "Exports" button (left of settings) shows a count/progress badge and opens an attached popover listing jobs (progress, Cancel, Show in folder, dismiss). Jobs live in memory only; no export history.
- Source avatars show the extension's real icon; the letter tile is only the placeholder/fallback.
  - The icon fills its tile edge to edge. It is center-cropped and scaled up (~140%) so the white padding or border baked into many extension icons is never visible, then clipped to the tile's radius. Losing a little of the icon's edge is fine.
- Staggered reveal: when a new set of items appears, they reveal in order from top to bottom (left to right within a grid row). This covers search, Popular/Latest, a source switch, opening a manga (chapter rows) and the sources list at startup. Each item in the initial viewport fades in and slides 8px into place over ~180ms. Item i starts at i × 30ms with no cap, preserving a constant cadence even beyond 12 items; later items never bunch up. The cohort is captured from the first measured viewport, not lazy prefetch. Items scrolled into view later appear immediately. Scrolling, selection changes and appending "Load more" results never replay it. With reduced motion turned on there is no reveal.
- Hover and pressed highlights always stay inside the element's own rounded shape (clip first, then highlight).
- Menus and popovers (Kindle picker, Exports) overlay the content with a soft shadow; opening one never moves anything else.
- Scrollable lists and grids fade at the edge that has more content (~16–24px); never a hard cut-off.
- Panes (all three), the search field, picker fields, secondary and primary buttons and segmented tracks carry a subtle shadow. Segmented tracks use the sunken tone so they contrast with the card.
- Kindle options are single rows named "<Family> — <year>" (e.g. "Kindle (basic) — 2024"), newest first within a family; no greyed-out family headers.
- The manga view's back button is flat, as wide as the cover, and sits directly below it.
- Opening a manga shows a small spinner on that manga's card only, never in the search field.
- The output folder shows the full path (wrapping, never cut off) in the "Save to" card, with "Choose…" at the card's right end.
- No fake/demo controls in the UI.
- Source language: the earlier dropdown field ("EN ⌄") with its menu attached below, sharing its border and surface, made narrower (just wide enough for the code and chevron, 56px). Each menu row shows the language; the current one has only a rose checkmark, no background change. A source with one language shows the code without a chevron and is not clickable.
- Search result cards hug their content: 14px padding, cover (radius 12) at the top-left, text column 12px to its right. The card is as tall as the cover plus padding; no empty band. Text column: title, author, "<N> chapters" (13px `text-muted`) stacked 2–4px apart at the top; "Open manga →" sits at the bottom of the text column, aligned with the cover's bottom edge and left-aligned with the title. Its color transitions on hover (~150ms; light rose `#B4436A` to `#8F3354`, dark `#FFCAD4` to `#FFF1F5`) and the arrow nudges 2px right. The chapter count loads lazily for visible cards only, at most 2 requests at a time, and is cached; a short skeleton line shows until it arrives. If it fails, the line is left out.
- Window background: a soft rose glow from the top-left corner behind the panes. One large radial gradient, light `#FFCAD4` at ~50% fading to transparent, dark `#B4436A` at ~16%. It sits under the panes and never reduces text contrast.
- macOS title bar: the native title bar stays (a merged transparent bar was tried, but window dragging could not be verified). Its appearance follows the app theme (Aqua in light, DarkAqua in dark), not the system. Linux keeps the system title bar.
- **Title & cover editor:** three labelled sections with 22px between them and no helper paragraphs:
  - **Title:** a single text field.
  - **Numbering:** "Start at" with a − Part NN + stepper.
  - **Cover label:** "Show on cover" with a rose switch. When it is on: the label text field, a "Use {part} and {chapters}" hint with a "Reset" text button, and a four-way segmented control for the position (Left | Right | Top | Bottom).
  - Left and right draw a black vertical strip of upright stacked letters; top and bottom draw a black horizontal band with one centred line.
  - The preview on the right always shows the first file's cover.
- **Export complete dialog** (owner pick "Dialog 1", 2026-10-24; mock: Export Pane Options canvas, board "Dialog 1 · Cover header"). About 560px wide, radius 20, padding 24, 18px between blocks:
  - Header: the manga's real cover (72×104, radius 10; letter tile as fallback) at the top-left. Beside it: "✓ Export complete" (13px/600, rose in light, `#FFCAD4` in dark), the title (22px/700), and a meta line "Chapters 149–232 · 5 files · 499.8 MB · AZW3" (13px `text-muted`, tabular). A 32px close × at the top-right.
  - Files: an inset `sunken` group (radius 16) of 40px `raised` rows: "Part 01" (13px/600, fixed column), "Ch 149–168" (`text-muted`) and the size at the right. More than 5 rows scroll with edge fades. During a copy each row shows its own state (small progress, then a check).
  - Kindle strip (USB route only; a `sunken` row, radius 12, min 52px, device icon at the left). No Kindle: "No Kindle connected" with the subline "Plug it in over USB to copy these files." and a "Check again" text button. Busy: the message names the real holder, plus "Check again". Connected: "<Kindle name> connected" and a filled rose 36px "Copy N files" button. Copying: "Copying 2 of 5…" and Cancel. Done: "Copied to Kindle" with a check. Error: a one-line reason and a "Retry" text button. Never a full-width error box or a full-width Retry button.
  - Footer: a path button (folder icon, path middle-ellipsized, "Show" at its right end) filling the width, then "Done" (primary). Done is the only primary button.
- **Exports popover** (owner pick "Popover 2", 2026-10-24; mock board "Popover 2 · Compact rows"). 348px wide, radius 16, padding 8, attached under the Exports button, max height ~420px, scrolls with fades. One 64px row per job, divided by hairlines:
  - Each row has a cover thumbnail (34×48, radius 6), the title (14px/600) and a status line.
  - Running: the percent at the right plus a 4px rose progress bar, with a 32px cancel × at the end.
  - Queued: "Queued" with cancel ×.
  - Done: "5 files · 499.8 MB". When the job is USB, a Kindle is connected and it hasn't been copied, a small filled rose "Copy to Kindle" (32px) appears. Then a ⋯ menu (Show in folder, Dismiss, and Copy to Kindle when it is not shown inline).
  - Copying: "Copying to Kindle" with percent and bar.
  - Copied: "On Kindle · 5 files" in `#FFCAD4` (dark) or rose (light).
  - Failed: a one-line reason with Retry in the ⋯ menu.
  - Footer (`sunken`, radius 10): a status dot and "<Kindle name> connected" or "No Kindle connected", plus a "Clear finished" text button. Empty popover: "No exports yet".
- Popovers and menus (Exports, language, Kindle picker) open at their final size on the first frame. Measure first, then show; no oversized flash.
- "Load more" swaps its label for a small spinner while loading and keeps its size.
- The Source extensions dialog has a fixed height (~600px, or the window height minus margins if smaller). While extensions load it shows skeleton rows in the list area; filters and search stay visible.
- Search field: the placeholder disappears as soon as the field is focused, the caret starts at the left padding, a clear (×) button appears when there is text, Esc clears and Enter searches.
- When a Kindle is plugged in over USB, the Export pane shows a small "Kindle connected · <name>" line, and finished exports get a "Copy to Kindle" button with per-file progress. Copying happens only on click.
- MTP Kindles: Shiori opens one session about 3s after the Kindle settles on the bus and keeps it open, so the Kindle stays on "Connected to computer". The session closes only on Eject, unplug or quit; closing it makes the Kindle leave USB mode. The "Kindle connected" line has an "Eject" text button at its right end (rose; `#FFCAD4` in dark). After Eject the line reads "Kindle ejected" and Shiori does not grab the Kindle again until it is unplugged. A failed open is never retried on a timer, because libmtp resets the device; "Check again" allows one more attempt.

The minimum click target is 44px. Chapter rows are 46px tall with a 2px gap. Selected rows are tinted, never marked with a left border.

## 6. App icon

- **Files:** [`icon/shiori-icon.svg`](icon/shiori-icon.svg) is the main icon, used in both light and dark mode. The alternates are `-soft`, `-inverted` and `-peach`.
- **Design:** Mihon-style circular badge. Rose ring `#B4436A`, inner disc `#FFF1F5`, and 栞 (*shiori*, "bookmark") in plum `#3B2A30`.
- **Construction** (viewBox 0 0 100 100):
  - Ring: circle r=50. Inner disc: r=39.5, so the ring is 10.5% of the diameter.
  - The glyph is a vector path. Its bounding box is centered on (50, 50), and its height is 58% of the inner diameter.
  - Being a path, it is centered exactly and needs no font installed.
- **Glyph source:** Noto Serif JP Black (SIL Open Font License 1.1). The outline was extracted from the font and converted to a path.
- **Still to do:** export PNG/ICNS sizes and a Linux `.desktop` icon set from the SVG.

## 7. Copy rules (from the brief)

- Prefer "Export for Send to Kindle" and "Export for USB" over file-format names.
- Name Kindles by model and year, for example "Paperwhite — 2021".
- Support tiers ("Tested", "Expected to work", "Experimental") are not shown in the UI (removed 2026-10-24).
- File parts are named "Part 01 · Ch 1–10".

## 8. Notes for implementers

- Use real `<button>`, `<input>` and `<select>` elements and native focus rings.
  - The mockups use `<a role="button">` only to work around a rendering quirk in the design canvas. That quirk does not apply to the app.
- Page counts, sizes ("~[size]"), chapter titles and source names in the mockups are placeholders.
- Decided 2026-10-23 (see `PROJECT_BRIEF.md` §2): Kotlin + Compose Desktop, Suwayomi engine, both export routes (USB via Calibre if installed), chapters-per-file only, basic 6-inch Kindle as the Tested device.
- The mockup's default Kindle should therefore be "Kindle — 2024" (6″ · 1072 × 1448, Tested), not Paperwhite — 2021.
- Still open, and the UI states still to design, are listed in `PROJECT_BRIEF.md` §9.
