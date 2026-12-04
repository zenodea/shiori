# Shiori — Project Brief

> Discussion summary, not an implementation specification. The product direction is agreed; technical choices and unconfirmed suggestions are identified below.

## 1. The idea

**Shiori is a simple macOS and Linux desktop app for browsing manga, selecting chapters, and exporting Kindle-ready files. It also reads manga in the app and downloads chapters to the computer.**

It should combine the source flexibility of Mihon/Tachiyomi with a focused Kindle-export workflow, without making the user juggle separate downloaders and converters.

Reading in the app and downloading chapters were added by the owner on 2026-11-27. Before that date the brief said "no library" and "no full reader"; those two limits are gone. "No reading-progress tracking" stays.

An Android app was added by the owner on 2026-12-03 (see §11). Everything else in this brief is about the desktop app unless it says otherwise.

The guiding preference is: **keep it simple, with a nice, clean UI.**

## 2. Confirmed decisions

| Area | Decision |
| --- | --- |
| Platforms | macOS and Linux. Android as a separate app since 2026-12-03 (§11); no iOS. |
| Main purpose | Browse manga, select chapters, and export files for Kindle reading. Since 2026-11-27 also read chapters in the app and download them to the computer. |
| Sources | Let users add existing Mihon-compatible extension repositories and install their source extensions. |
| Kindle coverage | Aim to support as many Kindle e-readers as reasonably possible, not just one personal device. |
| Delivery | Save ready-to-use files locally. When a Kindle is plugged in over USB, the app can also copy finished files onto it on request ("Copy to Kindle"): mass-storage Kindles by file copy, MTP Kindles via optional libmtp. No wireless/email delivery. Changed by the owner 2026-10-24. |
| Transfer preference | Either Send to Kindle or USB is acceptable; the app should present understandable export choices. |
| Chapter grouping | Allow selected chapters to be divided into multiple smaller files instead of one huge EPUB. |
| In-app reading | A reader in its own window: one page by default, a floating page toolbar, a chapter picker and a fill-the-screen button. "Pages shown" (one or two pages) and "Page order" (right to left or left to right) are in Settings. No long-strip mode. Page previews of the processed Kindle page stay. Changed by the owner 2026-11-27. |
| Downloads | Chapters can be saved to the computer in `~/Documents/Shiori/<manga title>/`. There is no folder picker for downloads. A saved chapter is never downloaded again. Kindle exports are built from saved pages when they exist. Added by the owner 2026-11-27. |
| Library and tracking | The Downloads view is a shelf of the manga saved on this computer. It is not a library to manage. No reading-progress tracking and no tracking of previously exported chapters. Changed by the owner 2026-11-27. |
| UI | Clean and simple. The top bar switches between Browse and Downloads. |
| Visual design | Three-pane "workbench": light theme 1A, dark theme 1E, rose/pink palette, 栞 app icon. Spec in [`design/DESIGN.md`](design/DESIGN.md). Chosen 2026-10-23. Reader and Downloads screens added 2026-11-27. |
| Implementation stack | Kotlin + Compose Multiplatform for Desktop. One JVM runtime hosts both the UI and the source engine. Decided 2026-10-23. |
| Source engine | Suwayomi-Server runs the Mihon extensions. How it is embedded (in-process vs bundled subprocess) is still to be spiked. Decided 2026-10-23. |
| Export routes in v1 | Both. Send to Kindle produces EPUB built in-app. USB produces AZW3/KF8 via Calibre's `ebook-convert` **only if Calibre is installed**; otherwise the USB option explains what is missing. Decided 2026-10-23. |
| Splitting controls in v1 | Chapters-per-file stepper only, as in the mockup. The Send to Kindle route also applies an automatic per-file size cap silently. Size-cap and custom-group controls are deferred. Decided 2026-10-23. |
| Test device | The owner has a basic 6-inch Kindle (1072 × 1448). It is the only model that can carry the **Tested** label in v1; all others are Expected to work or Experimental. Decided 2026-10-23. |

These describe the intended product. No application implementation or device-compatibility testing has been completed.

## 3. Main workflow

**Add sources → browse/search → select chapters → then export to Kindle, save to this Mac, or read.**

The top bar has a "Browse | Downloaded" switch (added 2026-11-27).

**Browse** is the three-pane workbench, as before:

1. **Sources:** add a repository URL, install extensions, and choose a source.
2. **Manga and chapters:** find manga, open its chapter list, and select the desired chapters. A saved chapter shows a pink check. Hovering a chapter row shows a "Read" button.
3. **Right pane:** a switch "Export to Kindle | Save to this Mac".
   - **Export to Kindle:** choose the Kindle target and export route, divide the selection into files, preview pages, and save the results. An "After export" switch, "Keep chapters on this Mac", decides whether the downloaded chapters stay.
   - **Save to this Mac:** shows the folder, how many selected chapters are already saved, how many are left to download, and a "Download N chapters" button.

**Downloads** is a shelf: a grid of saved manga covers with a detail pane. Opening a saved manga shows its saved chapters with checkboxes and the normal Export pane, so a saved manga can be exported without downloading it again.

**Reading:** "Read" opens the chapter in a separate reader window.

Keep advanced options out of the main workflow unless they are needed. Prefer labels such as **Export for Send to Kindle** and **Export for USB** over requiring users to understand ebook file extensions.

## 4. Sources and extensions

### The intended behavior

Users should be able to add the same kind of extension-repository URLs they use in Mihon, install source extensions, and browse those sources.

The app should not be tied to a fixed catalog of manga websites. New source extensions and source updates should not require a new release of Shiori itself.

### Important clarification from the discussion

An earlier answer appeared to favor a separate Shiori extension ecosystem. That was clarified: **the actual intention is to reuse existing Mihon-compatible repositories and extensions**, not require everyone to write new Shiori-specific plugins.

A repository URL identifies a catalog of extensions. It does not, by itself, make those extensions compatible with a desktop app.

### Technical direction to investigate

Mihon extensions are Android packages. Reusing them on macOS and Linux requires compatible execution support rather than simply loading the repository URL.

**Suwayomi is a candidate to investigate**, because it already runs Mihon/Tachiyomi extensions on desktop platforms. It has not been selected as a final dependency or integrated into this project.

The source integration would need to support operations such as:

- Searching and browsing manga.
- Retrieving manga details and chapter lists.
- Retrieving the pages of selected chapters.

Compatibility must be checked in practice. Supporting the ecosystem does not mean every extension or website is guaranteed to work.

### Trust

Third-party extensions are executable code, not just bookmarks. Repository and extension trust should be explicit. Mihon's own documentation warns that third-party extensions may contain malware.

## 5. Exporting smaller books

### Confirmed requirement

A chapter selection must be splittable into several files. Users should not be forced to export an entire selection as one enormous EPUB.

### Proposed controls — not all individually confirmed

| Method | Example |
| --- | --- |
| Chapters per file | Put 10 selected chapters in each file. |
| Maximum file size | Keep each output below a chosen limit, such as 150 MB. |
| Custom groups | Put chapters 1–8 together, then chapters 9–20. |

Example: select chapters 1–30 and choose 10 chapters per file.

```text
Manga — Part 01 — Chapters 001–010.epub
Manga — Part 02 — Chapters 011–020.epub
Manga — Part 03 — Chapters 021–030.epub
```

The example filenames illustrate the idea; the naming convention is not finalized.

### Proposed safeguards

- Preserve chapter and page order.
- Keep individual chapters intact by default.
- If one chapter alone exceeds a size limit, explain the situation and ask before splitting that chapter.
- Show the proposed output groups before export.
- Verify actual output sizes after conversion; estimates alone are not enough to enforce a file-size limit.

The 150 MB value is an example, not an agreed default. **v1 exposes only chapters-per-file** (decided 2026-10-23). Send to Kindle limits each uploaded file to roughly 200 MB (*recalled, not re-verified*), so the Send to Kindle route must enforce a size cap automatically even though no control is shown.

## 6. Kindle formats and previews

### Export route matters

There is no single assumed export format that will work identically across both transfer routes and every Kindle generation.

| Route | Direction discussed | Important qualification |
| --- | --- | --- |
| Send to Kindle | Export EPUB for the user to upload to Amazon. | Amazon converts the upload into a Kindle-readable format. A standard Kindle does not natively read an EPUB copied over USB. |
| USB | Export AZW3/KF8 through Calibre's `ebook-convert` when Calibre is installed. | Amazon no longer distributes KindleGen, and Kindle Previewer's converter may not be redistributed, so Calibre is the practical path. The exact format and packaging need validation for the target model; this is not a promise of universal AZW3 support. |

For Kindle delivery, the app's responsibility ends with the exported files, plus an optional "Copy to Kindle" action for a Kindle connected over USB (added 2026-10-24). Automatic wireless delivery stays out of scope.

Exports are built from the pages saved on the computer when they exist, so nothing is downloaded twice (added 2026-11-27).

### Manga-specific concerns

The export should preserve the artwork and panel arrangement rather than treating manga as a flowing text novel. Topics identified for the exporter include:

- Right-to-left reading order where appropriate.
- Double-page spreads.
- Image sizing and compression that preserve speech-bubble readability.
- Color versus grayscale handling for different devices.

Exact processing defaults remain undecided.

### Previews and the reader

Changed by the owner 2026-11-27. This section used to be "Previews, not a reader".

Shiori has both a preview and a reader. They do different jobs.

- **Preview** shows the **processed Kindle page**, not only the original image, so users can inspect readability, margins, and spread handling before producing the final files.
- **Reader** shows the original pages for reading on the computer. It opens in its own window. It shows one page by default and has a floating page toolbar, a chapter picker and a fill-the-screen button.
- Two reading settings live in Settings, not in the reader: "Pages shown" (One page or Two pages) and "Page order" (Right to left or Left to right).
- There is no long-strip mode.
- There is still no reading-progress tracking. The reader does not remember the last page or mark chapters as read.

## 7. Kindle display research

**This is a research reference, not a tested support matrix.** Screen dimensions help determine image-processing presets, but do not prove that a device can open a particular export format.

Screen sizes below are diagonal. Resolutions are width × height in portrait orientation. Models with the same display specifications are grouped.

### Recent released models

| Model | Release year(s) | Screen | Resolution |
| --- | --- | --- | --- |
| Kindle, basic model | 2022, 2024 | 6 inches | 1072 × 1448 |
| Kindle / Kindle Aluminum | 2026 | 6 inches | 1072 × 1448 |
| Paperwhite / Signature Edition | 2021 | 6.8 inches | 1236 × 1648 |
| Paperwhite / Signature Edition | 2024 | 7 inches | 1264 × 1680 |
| Colorsoft Signature Edition | 2024 | 7 inches | 1264 × 1680* |
| Colorsoft | 2025 | 7 inches | 1264 × 1680* |
| Scribe | 2022, 2024 | 10.2 inches | 1860 × 2480 |
| Scribe, third generation | 2025 | 11 inches | 1980 × 2640 |
| Scribe without front light | 2026 | 11 inches | 1980 × 2640 |
| Scribe Colorsoft | 2025 | 11 inches | 1980 × 2640* |

*Colorsoft values describe the black-and-white pixel grid: 300 ppi for black-and-white content and 150 ppi for color.*

Kids editions use the display specifications of their corresponding standard model. Storage capacity and case color do not require separate image-sizing presets.

### Older models

| Model | Release year(s) | Screen | Resolution |
| --- | --- | --- | --- |
| Original Kindle / Kindle 2 | 2007, 2009 | 6 inches | 600 × 800 |
| Kindle Keyboard | 2010 | 6 inches | 600 × 800 |
| Kindle 4 / Kindle 5 | 2011, 2012 | 6 inches | 600 × 800 |
| Kindle Touch | 2011 | 6 inches | 600 × 800 |
| Kindle, basic models | 2014, 2016, 2019 | 6 inches | 600 × 800 |
| Paperwhite 1 / 2 | 2012, 2013 | 6 inches | 758 × 1024 |
| Paperwhite 3 / 4 | 2015, 2018 | 6 inches | 1072 × 1448 |
| Voyage | 2014 | 6 inches | 1072 × 1448 |
| Oasis, first model | 2016 | 6 inches | 1072 × 1448 |
| Oasis, second / third models | 2017, 2019 | 7 inches | 1264 × 1680 |
| DX / DX Graphite, including international variants | 2009, 2010 | 9.7 inches | 824 × 1200 |

### Announced models at the time of research

As of the October 23, 2026 lookup, the 2026 Paperwhite and Colorsoft refreshes, including Signature editions, were listed with 7-inch, 1264 × 1680 displays and preorder availability. The comparison source listed October 28, 2026 availability.

Treat those specifications as provisional until rechecked. Availability can vary by region. Fire tablets and Kindle phone/tablet apps are not included in this e-reader list.

### Suggested support approach

Let the user select a recognizable model and year, such as **Paperwhite — 2021**, rather than manually entering pixel dimensions.

Aim for broad coverage, while distinguishing **tested**, **expected to work**, and **experimental** compatibility. Older Kindles and newer Scribes need particular attention to format support.

## 8. Keep out of the first version

Changed by the owner 2026-11-27: "a saved manga library" and "a full desktop manga reader" were on this list and are now in scope as the Downloads shelf and the reader (see §2, §3 and §6).

- Reading-progress tracking. The reader does not remember the last page or mark chapters as read.
- Library management beyond the Downloads shelf: no categories, tags, favourites or update checks.
- A long-strip (webtoon) reading mode.
- A folder picker for downloads. They always go to `~/Documents/Shiori/<manga title>/`.
- Tracking previously exported chapters or an “export only new chapters” workflow.
- Automatic wireless/email delivery to Kindle. (USB "Copy to Kindle" on request is in scope since 2026-10-24; no other device management, e.g. no deleting or browsing books on the Kindle.)
- A new, incompatible extension ecosystem.
- A UI crowded with advanced conversion controls.

The Downloads shelf shows what is in the downloads folder. It is not reading history. Source configuration, the last selected Kindle preset and the two reading settings are application settings; their persistence is covered in §9.

## 9. Decisions still open

Resolved on 2026-10-23 and moved to §2: implementation stack, source engine, export routes, splitting controls, test device.

1. **Suwayomi embedding:** in-process library vs bundled subprocess talking over its GraphQL API. Needs a short spike.
2. **Packaging:** macOS signing and notarization, Linux format (AppImage, Flatpak or deb), bundled JRE size, icon PNG/ICNS export.
3. **EPUB builder:** which library or hand-rolled writer produces the fixed-layout image EPUB, and the default chapters-per-file value.
4. **Preview and image processing:** margins, spread treatment, compression, grayscale vs colour per device, right-to-left order.
5. **Book metadata:** series name and part numbering so the Kindle groups the exported parts together.
6. **Chapter-list handling:** duplicate chapters from several scanlators, decimal chapter numbers, sort order.
7. **Settings persistence:** Suwayomi already stores repositories and installed extensions on disk, so some persistence is unavoidable. Proposed: also remember the last Kindle preset and the output folder, nothing else. Not yet confirmed. Since 2026-11-27 Settings also holds "Pages shown" and "Page order", so those two are remembered as well.
8. **Output location and filenames:** for Kindle exports: default folder, ask-every-time vs remembered, final naming convention. Downloads are settled: `~/Documents/Shiori/<manga title>/`, no folder picker (2026-11-27).
9. **Downloads and reader details (opened 2026-11-27):** the file layout inside a manga's folder, the wording on Linux (the mockups say "this Mac"), what "Remove from this Mac" asks before deleting, and the reader's light theme (the mockup is dark only).

### UI states still to design

The mockups show one happy-path state. These are not designed yet:

- Browse and search results in the middle pane (the mockup only shows a manga already open).
- The preview screen opened by "Preview pages".
- Export progress with cancel.
- Repository management: list and remove repositories, install, update and uninstall extensions, language filter.
- Empty, loading and error states: no sources yet, extension failed to load, fetch failed, rate-limited.
- The "Select range…" interaction.
- The USB option when Calibre is not installed.

The Reader, the Downloads shelf, "Save to this Mac" and the grouped Settings dialog were designed on 2026-11-27 (mockups in `design/mockups/reader-downloads/`).

These are future design questions, not permission to expand the product beyond browsing, reading, downloading and exporting.

## 10. References

### Source ecosystem

- [Mihon repository](https://github.com/mihonapp/mihon)
- [Mihon getting started](https://mihon.app/docs/guides/getting-started)
- [Mihon extensions FAQ and trust warning](https://mihon.app/docs/faq/browse/extensions)
- [Suwayomi Server](https://github.com/Suwayomi/Suwayomi-Server)

### Kindle formats and devices

- [Amazon Send to Kindle](https://www.amazon.com/sendtokindle)
- [Kindle Comic Converter — existing manga-conversion reference, not a selected dependency](https://github.com/ciromattia/kcc)
- [Amazon: Identify Your Kindle E-Reader](https://www.amazon.com/gp/help/customer/display.html?nodeId=GK33S847NN4V6Y83)
- [Kindle model comparison table](https://comparisontabl.es/kindle-e-readers/)
- [Amazon Kindle device history](https://en.wikipedia.org/wiki/Amazon_Kindle_devices)
- [Amazon Scribe lineup announcement](https://www.aboutamazon.com/news/devices/new-amazon-kindle-scribe-color)
- [Amazon 2026 Kindle lineup announcement](https://www.aboutamazon.com/news/devices/new-kindle-lineup-2026)

## 11. Android app

Added by the owner 2026-12-03. The plan is [`docs/android/PLAN.md`](docs/android/PLAN.md); the design is `design/mockups/android/`.

- **In:** Mihon-compatible repositories and extensions with explicit trust, browse/search/popular/latest, manga and chapters, downloads to the device, the Downloaded shelf, the reader, light and dark themes, phone and foldable layouts.
- **Library and Home (owner, 2026-12-03):** manga can be added to a library, downloaded or not. The app remembers the chapter and page where reading stopped, only on the device, and Home leads back there. The sections are Library, Browse, Home, Updates and Downloads. Updates lists new chapters of the library; the app looks for them only while it is open. Manga can be marked as finished; they move to a list in Library that is hidden until opened. The reader can show a chapter as a long strip (manhwa), by default or for one manga (owner, 2026-12-04).
- **Out:** Kindle export, USB, Calibre, marking chapters as read, categories, accounts, analytics, and a folder picker for downloads.
- The primary device is a Galaxy Z Fold8. Layouts follow the window and the reported fold, never the device name.
- Downloads are stored in the app's own storage, not in `~/Documents/Shiori`, and no broad storage permission is asked for. The reader is inside the app, not in its own window.
- The screen and page survive folding and the system ending the app.
- It shares the models, source contracts and download code with desktop (`:core`, `:library`). Desktop must keep building, and passing its tests, without an Android SDK.
- It targets API 36 and needs Android 10 (API 29). Reasons are in [`docs/android/RELEASING.md`](docs/android/RELEASING.md). Whether it is published on Google Play is not decided.
