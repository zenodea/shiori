# Shiori — Design Decisions

> Status: **chosen direction, 2026-10-23.** This is the visual spec to build from. Product scope still lives in [`PROJECT_BRIEF.md`](../PROJECT_BRIEF.md).
>
> Updated 2026-11-27: the owner added a reader and chapter downloads. See §2 and §6.

## 1. What was chosen

| Mode | Mockup | Reference file |
| --- | --- | --- |
| Light | **1A · Soft cards** | [`mockups/workbench-light-1A.dc.html`](mockups/workbench-light-1A.dc.html) |
| Dark | **1E · Plum night** | [`mockups/workbench-dark-1E.dc.html`](mockups/workbench-dark-1E.dc.html) |

Both are the same layout ("three-pane workbench") with two themes. The app follows the system light/dark setting unless Settings says Light or Dark.

Reader, Downloads and small fixes (chosen 2026-11-27). The files are in [`mockups/reader-downloads/`](mockups/reader-downloads/). They are drawn in the dark theme only; light mode uses the same roles from the token table in §3.

| Mockup | What it shows | Status |
| --- | --- | --- |
| [`browse-save-to-mac.dc.html`](mockups/reader-downloads/browse-save-to-mac.dc.html) | Browse with the "Browse \| Downloads" switch, the "Export to Kindle \| Save to this Mac" switch, the Save pane, the saved check and the "Read" button on a chapter row. | Chosen |
| [`downloads-shelf-C.dc.html`](mockups/reader-downloads/downloads-shelf-C.dc.html) | Downloads: the shelf of saved covers with the detail pane. | Chosen |
| [`downloads-export.dc.html`](mockups/reader-downloads/downloads-export.dc.html) | Downloads: a saved manga opened, with chapter checkboxes and the Export pane, including "After export". | Chosen |
| [`reader-window-D.dc.html`](mockups/reader-downloads/reader-window-D.dc.html) | The reader in its own window, one page. | Chosen. Use it for the reader window only; the main window behind it shows older chapter-row buttons. |
| [`reader-spread-E.dc.html`](mockups/reader-downloads/reader-spread-E.dc.html) | Two pages side by side, with a chapter drawer. | Not chosen. Reference for the two-page spread only. Its toolbar toggles and drawer are not used. |
| [`reader-fullwindow-A.dc.html`](mockups/reader-downloads/reader-fullwindow-A.dc.html) | The reader taking over the main window. | Not chosen. |
| [`small-fixes.dc.html`](mockups/reader-downloads/small-fixes.dc.html) | The title bar row, the top-bar icons, the language arrow and the grouped Settings dialog. | Chosen. Icon pair "1 · Tray and sliders". |

The live design canvas (private to the owner) is at https://claude.ai/artifact/HB1DK3Xknz9wUxH2K8FuPw. Open the "Workbench variants" page for 1A, 1E and the app icon.

The `.dc.html` files are design-canvas mockups. They contain `{{…}}` template holes and inline styles. Read them for exact values. Do not ship them.

## 2. Layout

The main window has two views, chosen with the "Browse | Downloaded" switch in the top bar (added 2026-11-27). Browse is the three-pane workbench below. Downloads is the shelf in §6. The reader is a separate window, also in §6.

**Browse:** three panes side by side, wrapping to a stack on narrow windows:

1. **Sources** (basis 232px): the installed sources list and an "Add repository" button. No trust note (removed by the owner 2026-10-24).
2. **Manga and chapters** (flexible, min 520px):
   - Header: cover, title, author, source, chapter count and synopsis.
   - Selection bar: "30 of 42 selected", plus "Select range… / All / None".
   - Chapter list: checkbox, number and title on each row. No page count (removed by the owner 2026-10-24). A saved chapter shows a pink check at the right end. Hovering a row shows a rose "Read" button. Sizes are in §6.
3. **Right pane** (basis 320px). At the top is a switch "Export to Kindle | Save to this Mac" (added 2026-11-27). "Save to this Mac" shows the Save pane in §6. "Export to Kindle" shows the Export pane. Layout "A · Grouped sections", chosen by the owner 2026-10-24 (mock: Export Pane Options canvas, board A). The pane itself has no background. Each section is a 13px/600 `text-muted` label with its control 8px below; sections are 20px apart. Controls sit on `surface` cards (radius 12, `surface-border`). From top to bottom:
   - Header row: "Export" (17px/700) and the file count ("3 files") right-aligned in `text-muted`.
   - **Device:** a 56px picker card with the model name (14px/600) and a second line "6″ · 1072 × 1448" (12px `text-faint`) inside it, chevron at the right. The menu opens below the card (never covering it), max height ~360px, scrolls. No support-tier pill (removed 2026-10-24); only a "Default" tag inside the list.
   - **Delivery:** segmented control (Send to Kindle / USB cable) on a `surface` track, then a one-line 12px explanation. When a Kindle is connected over USB, the "Kindle connected · <name>" line sits under the explanation.
   - **Pages:** one card with two 52px rows split by a divider: "Crop margins" with the subtitle "Trim plain white or black borders" and a rose on/off switch (38×22) at the right; then "Chapters per file" with the − 16 + stepper at the right.
   - **Book:** a 52px card showing the book title (the manga title until edited) and a subline "Cover text: off", or the label template when cover text is on. "Edit" is at the right end in rose (`#FFCAD4` in dark). The whole card opens the Title & cover editor. With no manga open it reads "Open a manga to set its title" and is disabled.
   - **Save to:** a 46px card with a folder icon, the full path, and a rose text button "Choose…" at the right end. A long path wraps onto a second line; it is never cut off. This is the folder for Kindle files. Downloads have their own fixed folder (§6).
   - **After export** (added 2026-11-27): one 52px card with the label "Keep chapters on this Mac" (14px/600) and a rose on/off switch (38×22) at the right. No subtitle.
   - **Files:** the files to be created as rows (name + page count) inside an inset `surface` group (radius 16). Empty state: "Select chapters to preview files." inside the same group. This section takes the remaining height and scrolls with edge fades.
   - Bottom: "Preview" (secondary, 50px) and "Export" (primary, 50px) side by side, equal width.

Above the panes there is a top bar, 52px tall (updated 2026-11-27). From left to right:

- On macOS, the three window buttons. They share this row with the app bar; there is no separate title bar row above it.
- The app icon (24px) and the name "Shiori" (14px/700).
- The "Browse | Downloaded" switch: a `surface` track (radius 12, padding 3, hairline border) with two 30px items (radius 9, padding 0 14px, 13px/600). The selected item is rose with `#FFF1F5` text; the other is `text-muted`. "Downloads" shows the number of saved manga after its label (11px/600, tabular).
- The search field, centred, 36px tall and at most 340px wide. Its placeholder is "Search manga" in Browse and "Search downloads" in Downloads.
- The "Activity" button: a tray-with-down-arrow icon (18px), the label "Activity" (13px/600, `text-2`) and a rose count badge (18px tall) while jobs run. It is 36px tall with radius 10. It replaces the old "Exports" button and lists downloads and exports.
- The Settings button: 36×36, radius 10, a sliders icon (18px), not a gear.

The search field has no source pill (removed 2026-10-24). While a search runs, a small spinner shows at its right end and the current results stay visible; the full loading state appears only when there is nothing to show yet.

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

- **Inter** for body text, labels and numbers in both modes. **Figtree** (SemiBold and Bold, bundled in `app/src/main/resources/fonts/`, SIL OFL) for manga titles and pane or dialog headings (owner, 2026-11-27).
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
| Pills, search field | 999 | 36 (search, since 2026-11-27) |

Interaction rules (owner feedback 2026-10-24):
- Segmented controls use one rose thumb that slides (~200ms ease) to the selected option; labels crossfade.
- The Kindle picker menu is as wide as the field and attached below it with no gap, sharing its border and surface.
- Stepper: the value sits centered between − and +, which get rose hover/pressed circles and a disabled look at limits.
- Full-pane "Loading source…" appears only when switching source. Searches and Popular/Latest keep current content and show the field spinner.
- Preview modal has a fixed max width (~880px), never full window width. No "Right-to-left order" tag.
- Back navigation is a compact icon button in the pane header, never a standalone row.
- Exports run as background jobs: the progress dialog can be closed without cancelling, up to 2 run at once and the rest queue. The top-bar "Activity" button (left of settings; called "Exports" before 2026-11-27) shows a count/progress badge and opens an attached popover listing jobs (progress, Cancel, Show in folder, dismiss). It lists downloads as well as exports. Jobs live in memory only; no export history.
- Source avatars show the extension's real icon; the letter tile is only the placeholder/fallback.
  - The icon fills its tile edge to edge. It is center-cropped and scaled up (~140%) so the white padding or border baked into many extension icons is never visible, then clipped to the tile's radius. Losing a little of the icon's edge is fine.
- Staggered reveal: when a new set of items appears, they reveal in order from top to bottom (left to right within a grid row). This covers search, Popular/Latest, a source switch, opening a manga (chapter rows) and the sources list at startup. Each item in the initial viewport fades in and slides 8px into place over ~180ms. Item i starts at i × 30ms with no cap, preserving a constant cadence even beyond 12 items; later items never bunch up. The cohort is captured from the first measured viewport, not lazy prefetch. Items scrolled into view later appear immediately. Scrolling, selection changes and appending "Load more" results never replay it. With reduced motion turned on there is no reveal.
- Hover and pressed highlights always stay inside the element's own rounded shape (clip first, then highlight).
- Menus and popovers (Kindle picker, Activity) overlay the content with a soft shadow; opening one never moves anything else.
- Scrollable lists and grids fade at the edge that has more content (~16–24px); never a hard cut-off.
- Panes (all three), the search field, picker fields, secondary and primary buttons and segmented tracks carry a subtle shadow. Segmented tracks use the sunken tone so they contrast with the card.
- Kindle options are single rows named "<Family> — <year>" (e.g. "Kindle (basic) — 2024"), newest first within a family; no greyed-out family headers.
- The manga view's back button is flat, as wide as the cover, and sits directly below it.
- Opening a manga shows a small spinner on that manga's card only, never in the search field.
- The output folder shows the full path (wrapping, never cut off) in the "Save to" card, with "Choose…" at the card's right end.
- No fake/demo controls in the UI.
- Source language: the earlier dropdown field ("EN ⌄") with its menu attached below, sharing its border and surface, made narrower (just wide enough for the code and chevron: 60×32px, radius 10). Each menu row shows the language; the current one has only a rose checkmark, no background change. A source with one language shows the code without a chevron and is not clickable.
  - The arrow (updated 2026-11-27) is 14px, sits on the field's middle line 8px from the right edge, and is drawn in `#FFCAD4` with the same 2.4px rounded stroke as the checkmark. It rotates 180° in 200ms (ease) when the menu opens and back when it closes. With reduced motion on, it flips with no animation.
- Search result cards hug their content: 14px padding, cover (radius 12) at the top-left, text column 12px to its right. The card is as tall as the cover plus padding; no empty band. Text column: title, author, "<N> chapters" (13px `text-muted`) stacked 2–4px apart at the top; "Open manga →" sits at the bottom of the text column, aligned with the cover's bottom edge and left-aligned with the title. Its color transitions on hover (~150ms; light rose `#B4436A` to `#8F3354`, dark `#FFCAD4` to `#FFF1F5`) and the arrow nudges 2px right. The chapter count loads lazily for visible cards only, at most 2 requests at a time, and is cached; a short skeleton line shows until it arrives. If it fails, the line is left out.
- Window background: a soft rose glow from the top-left corner behind the panes. One large radial gradient, light `#FFCAD4` at ~50% fading to transparent, dark `#B4436A` at ~16%. It sits under the panes and never reduces text contrast.
- macOS title bar (changed by the owner 2026-11-27): the window buttons share one 52px row with the app bar. There is no separate title bar row. The buttons sit at the left, 16px from the edge, before the app icon. This replaces the 2026-10-24 rule that kept the native title bar; window dragging on the merged bar still has to be verified in the app. Linux keeps the system title bar.
- **Settings dialog** (2026-11-27; mock: `small-fixes`). Grouped like the Export pane. Radius 20, padding 24, 20px between groups. Header: "Settings" (22px/700) and a 36px close ×. Each group is a 13px/600 `text-muted` label with its control 8px below:
  - **Appearance:** a segmented control System | Light | Dark, each with a small icon (36px items on a `sunken` track).
  - **Reading:** one `raised` card (radius 12) with two 52px rows split by a divider. "Pages shown" with One page | Two pages. "Page order" with Right to left | Left to right. Both are small segmented controls at the right of the row: `sunken` track (radius 10, padding 3), 30px items (radius 8, 13px/600), rose thumb. Defaults: One page, Right to left.
  - **Downloads:** a 52px card with a folder icon, the path `~/Documents/Shiori` and a "Show" text button. There is no "Choose…" button, because the downloads folder cannot be changed.
  - **Sources:** a 56px card "Repositories and extensions" with a subline such as "2 repositories · 3 sources installed" (12px `text-faint`) and a chevron. It opens the Source extensions dialog.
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
- **Activity popover** (owner pick "Popover 2", 2026-10-24; mock board "Popover 2 · Compact rows"; called the Exports popover before 2026-11-27). 348px wide, radius 16, padding 8, attached under the Activity button, max height ~420px, scrolls with fades. It lists download jobs and export jobs. Download rows are not mocked yet; they use the same row with a status such as "Downloading 7 of 12". One 64px row per job, divided by hairlines:
  - Each row has a cover thumbnail (34×48, radius 6), the title (14px/600) and a status line.
  - Running: the percent at the right plus a 4px rose progress bar, with a 32px cancel × at the end.
  - Queued: "Queued" with cancel ×.
  - Done: "5 files · 499.8 MB". When the job is USB, a Kindle is connected and it hasn't been copied, a small filled rose "Copy to Kindle" (32px) appears. Then a ⋯ menu (Show in folder, Dismiss, and Copy to Kindle when it is not shown inline).
  - Copying: "Copying to Kindle" with percent and bar.
  - Copied: "On Kindle · 5 files" in `#FFCAD4` (dark) or rose (light).
  - Failed: a one-line reason with Retry in the ⋯ menu.
  - Footer (`sunken`, radius 10): a status dot and "<Kindle name> connected" or "No Kindle connected", plus a "Clear finished" text button. Empty popover: "No exports yet" (wording to revisit now that it also lists downloads).
- Popovers and menus (Activity, language, Kindle picker) open at their final size on the first frame. Measure first, then show; no oversized flash.
- "Load more" swaps its label for a small spinner while loading and keeps its size.
- The Source extensions dialog has a fixed height (~600px, or the window height minus margins if smaller). While extensions load it shows skeleton rows in the list area; filters and search stay visible.
- Search field: the placeholder disappears as soon as the field is focused, the caret starts at the left padding, a clear (×) button appears when there is text, Esc clears and Enter searches.
- When a Kindle is plugged in over USB, the Export pane shows a small "Kindle connected · <name>" line, and finished exports get a "Copy to Kindle" button with per-file progress. Copying happens only on click.
- MTP Kindles: Shiori opens one session about 3s after the Kindle settles on the bus and keeps it open, so the Kindle stays on "Connected to computer". The session closes only on Eject, unplug or quit; closing it makes the Kindle leave USB mode. The "Kindle connected" line has an "Eject" text button at its right end (rose; `#FFCAD4` in dark). After Eject the line reads "Kindle ejected" and Shiori does not grab the Kindle again until it is unplugged. A failed open is never retried on a timer, because libmtp resets the device; "Check again" allows one more attempt.

The minimum click target is 44px. Chapter rows are 46px tall with a 2px gap. Selected rows are tinted, never marked with a left border.

## 6. Reader and Downloads

Added by the owner 2026-11-27. Sizes and colours are read from the mockups in `mockups/reader-downloads/`. Those are dark only, so the hex values below are the dark theme. In light mode use the same token from §3; where a value has no token, the light value is still to be designed.

Words used here: a chapter is "saved" or "on this Mac" when its pages are in the downloads folder.

### Where downloads go

- Chapters are saved in `~/Documents/Shiori/<manga title>/`. There is no folder picker for downloads.
- A chapter that is already saved is never downloaded again.
- Kindle exports are built from the saved pages when they exist.
- "Keep chapters on this Mac" in the Export pane's "After export" section decides whether the chapters downloaded for an export stay.

### Chapter rows in Browse

Mock: `browse-save-to-mac`. Rows stay 46px tall with radius 12.

- **Saved check:** a 14px check (2.6px rounded stroke) centred in a 32px slot at the right end of the row. Pink `#FFCAD4` in dark. It has the accessible label "On this Mac". A chapter that is not saved keeps the 32px slot empty, so titles line up.
- **Read button:** shown while the row is hovered, left of the check slot. 32px tall, padding 0 14px, radius 9, rose `#B4436A` with `#FFF1F5` text, 13px/600.
- **Hovered row:** background `#4A2636` when the row is selected.
- **Manga header:** the meta line gains "27 on this Mac" in `#FFCAD4` after the chapter count.

### Save to this Mac pane

Mock: `browse-save-to-mac`. It replaces the Export pane while the switch is on "Save to this Mac". Same 20px padding and 20px between sections.

- **Switch:** "Export to Kindle | Save to this Mac". A `surface` track (radius 12, padding 4, hairline border) with two equal 36px items (radius 9, 14px/600). The selected item is rose; the other is `text-muted`. It slides like every segmented control.
- **Header row:** "Download" (17px/700) and "30 chapters selected" right-aligned (13px `text-muted`).
- **Saved in:** a card (min 52px, radius 12) with a folder icon, the full path (13px, wraps, never cut off) and a "Show" text button. No "Choose…".
- **Chapters:** an inset group (radius 16, padding 4) with two 44px `raised` rows (radius 12), 4px apart:
  - "Already on this Mac" (13px/600) with a pink check at the left and the count at the right (13px `text-muted`, tabular).
  - "To download" with a download icon at the left and the count and size at the right, such as "3 · ~[size]".
- Under the group, one 12px `text-faint` line: "Saved chapters are never downloaded twice. Kindle exports use them too."
- **Bottom:** one primary button, 50px, radius 14, with a download icon: "Download 3 chapters". The number is the "To download" count, not the selection count.

### Downloads shelf

Mock: `downloads-shelf-C`. Two panes with the usual 12px gap. There is no Sources pane.

- **Shelf pane** (flexible, min 560px, radius 20):
  - Header (padding 18px 24px, divider below): "On this Mac" (17px/700), a 12px `text-muted` line "5 manga · 96 chapters · ~[size] in ~/Documents/Shiori", and a "Show folder" text button at the right.
  - Grid: columns of at least 150px that fill the width, 18px between columns, 22px between rows, 24px padding.
  - Each item: the cover (5:7, radius 14), then 10px below it the title (14px/600) and "30 chapters · ~[size]" (12px `text-muted`).
  - Selected item: a 2px rose ring around the cover with a 3px `surface` gap. No tint.
  - No cover: a letter tile (44px/700) in the source-avatar colours.
  - Downloading: a strip over the bottom of the cover, 8px in from the edges, radius 10, background `rgba(22,14,17,0.88)`. It holds "Downloading 7 of 12" (11px/600) and a 4px rose progress bar on a `#3A2830` track.
- **Detail pane** (basis 340px, radius 20, padding 20, 18px between blocks) for the selected manga:
  - Cover (72×102, radius 10), title (17px/700), "Author · Source" (13px `text-muted`), "30 of 42 chapters on this Mac" (12px `text-faint`).
  - Two equal 46px buttons (radius 14): "Read" (primary, book icon) and "Export to Kindle" (secondary).
  - "Chapters" label with a "Get the other 12" text button at the right. Below it a `sunken` group (radius 16, padding 4) of 44px `raised` rows: number (12px `text-faint`), title (13px/600), "24 pages" (12px `text-faint`) and a "Read" text button.
  - Footer: "Show in folder" at the left and "Remove from this Mac" in `text-muted` at the right. Both are 44px tall text buttons.

### A saved manga, opened

Mock: `downloads-export`. Reached from the shelf with "Export to Kindle" or by opening the manga. Two panes.

- **Chapters pane** (flexible, min 560px):
  - Header: the cover (88×124, radius 14) with the flat back button below it (32px, as wide as the cover). Title (24px/700). Meta line "Author · Source · 30 chapters on this Mac · ~[size]".
  - Three 40px buttons (radius 12, 13px/600): "Read" (primary, book icon), "Get the other 12 chapters" and "Show in folder" (both secondary).
  - Selection bar, as in Browse: "20 of 30 selected" and "Select range… / All / None".
  - Chapter rows (46px): checkbox, number, title, "23 pages" (13px `text-faint`) and a "Read" text button (32px tall). The page count is shown here because the pages are on disk.
- **Export pane** (basis 320px): the normal Export pane from §2, titled "Export to Kindle", with the "After export" section. There is no "Export to Kindle | Save to this Mac" switch here, because the chapters are already saved. The mockup leaves some sections out to fit; the pane is the same one.

### Reader

Mock: `reader-window-D`. The reader opens in its own window, next to the main window. The main window stays usable.

- **Window:** background `#130B0E` with a soft rose glow from the top centre (`#B4436A` at ~14%, fading out). The mockup draws it at 548×744.
- **Top row** (48px): the window buttons at the left, the chapter picker in the centre, the fill-the-screen button at the right.
  - Chapter picker: a pill, 34px tall, radius 17, `surface` with a hairline border `#33232A`. It shows the chapter number (`text-faint`, tabular), the title (13px/600) and a `#FFCAD4` chevron. It opens the list of chapters.
  - Fill-the-screen button: 34×34, radius 10, a four-corners icon in `text-2`.
- **Page:** centred, scaled to fit the window (410×584 in the mockup), radius 6, shadow `0 0 0 1px rgba(255,241,245,0.06), 0 18px 50px rgba(0,0,0,0.6)`.
- **Page toolbar:** a floating pill 16px below the page. 48px tall, radius 24, `surface`, border `#3A2830`, shadow `0 10px 28px rgba(0,0,0,0.45)`. Inside, 6px apart:
  - Two round 36px buttons, one at each end, for the next and the previous page.
  - A 200×4px track (`#3A2830`) with a rose fill and a 16px `#FFF1F5` thumb.
  - The counter "12 / 23" (13px, tabular; current page in `text`, the rest `text-muted`).
- **Page order:** with "Right to left" the next-page button is on the left and the track fills from the right. With "Left to right" both are mirrored.
- **Pages shown:** one page by default. With "Two pages" the two pages sit side by side with a 1px seam (`reader-spread-E` shows the spread) and the counter reads "12–13 / 23".
- "Pages shown" and "Page order" are set in Settings, not in the reader toolbar.
- No long-strip mode. No reading-progress tracking: the reader does not remember the last page or mark chapters as read.

## 7. App icon

- **Files:** [`icon/shiori-icon.svg`](icon/shiori-icon.svg) is the main icon, used in both light and dark mode. The alternates are `-soft`, `-inverted` and `-peach`.
- **Design:** Mihon-style circular badge. Rose ring `#B4436A`, inner disc `#FFF1F5`, and 栞 (*shiori*, "bookmark") in plum `#3B2A30`.
- **Construction** (viewBox 0 0 100 100):
  - Ring: circle r=50. Inner disc: r=39.5, so the ring is 10.5% of the diameter.
  - The glyph is a vector path. Its bounding box is centered on (50, 50), and its height is 58% of the inner diameter.
  - Being a path, it is centered exactly and needs no font installed.
- **Glyph source:** Noto Serif JP Black (SIL Open Font License 1.1). The outline was extracted from the font and converted to a path.
- **Still to do:** export PNG/ICNS sizes and a Linux `.desktop` icon set from the SVG.

## 8. Copy rules (from the brief)

- Say "on this Mac" and "Save to this Mac" for downloads, as in the mockups. The Linux wording is still open (see `PROJECT_BRIEF.md` §9).

- Prefer "Export for Send to Kindle" and "Export for USB" over file-format names.
- Name Kindles by model and year, for example "Paperwhite — 2021".
- Support tiers ("Tested", "Expected to work", "Experimental") are not shown in the UI (removed 2026-10-24).
- File parts are named "Part 01 · Ch 1–10".

## 9. Notes for implementers

- Use real `<button>`, `<input>` and `<select>` elements and native focus rings.
  - The mockups use `<a role="button">` only to work around a rendering quirk in the design canvas. That quirk does not apply to the app.
- Page counts, sizes ("~[size]"), chapter titles and source names in the mockups are placeholders.
- Decided 2026-10-23 (see `PROJECT_BRIEF.md` §2): Kotlin + Compose Desktop, Suwayomi engine, both export routes (USB via Calibre if installed), chapters-per-file only, basic 6-inch Kindle as the Tested device.
- The mockup's default Kindle should therefore be "Kindle — 2024" (6″ · 1072 × 1448, Tested), not Paperwhite — 2021.
- Still open, and the UI states still to design, are listed in `PROJECT_BRIEF.md` §9.

## 10. Owner feedback after the first build (2026-11-27)

These rules replace anything above that says otherwise.

- **Reader placement:** the reader covers the main window by default and follows mock `reader-spread-E`: a "‹ manga title" back button at the top left, the page or two-page spread centred, a floating pill toolbar (next, slider, count, previous, then round toggles for two pages, right to left, chapters and full screen) and a 320px chapters drawer at the right with "Download all", a saved check, download percentage or download button on each row, and a footer "<n> of <m> on this Mac · <size>" with "Show folder". The drawer starts closed under about 900px of window width. Full screen keeps the same layout. Settings › Reading has a third row, "Open in its own window" (rose switch, off by default), which opens the reader as the separate window from `reader-window-D` instead. The workbench keeps its scroll positions while the reader is open.
- **Naming:** the top-bar switch reads "Browse | Downloaded" and shows no count. The shelf header is only the title "Downloaded" with the "Show folder" button; no "On this Mac" title and no summary line.
- **Settings › Downloaded:** the folder card shows the path and, under it, "<n> manga · <m> chapters · <size>" (12px `text-faint`, tabular), or "Nothing saved yet".
- **Delivery warnings:** missing Calibre or missing MTP tools are never shown as inline paragraphs. A 44px warning-triangle button (rose in light, `#FFCAD4` in dark) sits at the right end of the one-line delivery description. It opens an attached popover (about 300px, radius 16): a 14px/600 title, one sentence on what does not work, numbered steps with any command in a selectable monospace chip, and a muted last line saying Send to Kindle works without it. Two problems share one button, split by a divider.
- **Language selector:** the field and every menu row use the same padding (10px start, 8px end); the chevron sits 8px from the right edge; a single-language source centres its code.
- **Result cards:** the arrow of "Open manga →" follows the label after 6px and stays at least 16px from the card edge, hover nudge included.
- **Shelf selection:** the selected cover has a 3px rose ring drawn on its own edge, so selected and unselected covers are the same size. It is there from the first frame, around the placeholder too.
