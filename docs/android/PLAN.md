# Shiori for Android: build plan

Owner decision, 2026-12-03: build an Android app that browses Mihon-compatible sources, downloads chapters to the
device and reads them. Android only, no iOS. Work happens on `feat/android`; nothing is pushed or released without the owner.

## Scope

In: sources (repositories, extensions, trust), browse/search/popular/latest, manga and chapters, downloads, the
Downloaded shelf, reader, activity, settings, light and dark themes, phone and unfolded-foldable layouts, animation.

Out: Kindle export, USB, Calibre, reading-progress tracking, favourites/categories, update checks, long-strip mode,
accounts, analytics, folder picker for downloads. `CLAUDE.md` rules still apply (rose `#B4436A` controls, plum text).

## Design

`design/mockups/android/` holds the approved mockups: the plain names are the phone, `Tablet*` is the Fold 8 unfolded
(960x720). Read them for exact values; tokens come from `design/DESIGN.md` §3 and §4. Figtree and Inter only.
`art/` is sample artwork for mockups and test fakes; it must never be presented as real content in the shipped app.

- The primary device is a Galaxy Z Fold8: cover screen 1248x1972 (about 470x744 dp, estimated; short and wide, so
  nothing may need a tall phone), inner screen 2448x1848 (about 4:3, hinge vertical in the middle when landscape).
- Choose layouts by window size and by the reported fold (androidx.window), never by device name. Two panes meet at a
  separating or half-opened hinge; no control sits on the hinge.
- Folding and unfolding keep the current screen, manga, chapter, page and scroll position. So does process death, for
  the screen and page only. This is UI state, not reading-progress tracking: closing the reader forgets the page.
- Wording: "on this phone" (the app may say "on this tablet" on large non-foldables).
- Motion: page follows the finger and settles; chapter sheet (phone, bottom) and drawer (unfolded, right half); reader
  controls glide away; cover shared-element from shelf/results to manga; predictive back; sliding segmented thumb;
  staggered reveal (DESIGN.md §5); page to spread on unfold. Everything respects "remove animations".
- Accessibility: 48dp targets, TalkBack labels, font scale 200% without clipped controls, 4.5:1 text contrast.

## Settings

Appearance (System/Light/Dark), Page order (right to left default), Two pages when unfolded or sideways, Volume keys
turn pages, Trim page margins (off), Cover on the back (off; only where the device offers it), Keep screen on, Download on Wi-Fi only (default on), downloads summary, Repositories and extensions, licences.

## Modules

| Module | What | Rules |
| --- | --- | --- |
| `:core` | existing models | JVM, shared, no Android |
| `:library` | `shiori.app.library` download code shared with desktop | JVM, shared; desktop behaviour and tests stay unchanged |
| `:android:sourceapi` | Mihon extension ABI (`eu.kanade.tachiyomi.*`, Injekt, network) | adapted from Mihon, Apache-2.0, attributed |
| `:android:sources` | extension repos, install, trust, loader; implements the engine contracts | no UI |
| `:android:reader` | reader UI and state | no knowledge of sources |
| `:android:app` | app, theme, navigation, screens, downloads service, settings | |

Application id `app.shiori.android`. Min SDK 29 (raised from 26 on 2026-12-03: sites such as MangaDex accept
TLS 1.3 only). Desktop must keep building and passing its tests on every commit, and
desktop builds must not need an Android SDK (include the Android modules only when an SDK is present).

## Security

Extensions are executable code. An extension installs only after an explicit per-signature trust confirmation naming
the repository and fingerprint; the signature is re-checked at load and on update, and a changed signature is refused.
Extensions are stored in app-private storage, verified and loaded read-only. No hardcoded repositories. HTTPS only for
repositories. No broad storage permission. Nothing is logged that identifies what the user reads.

## Release bar

1. `./gradlew` desktop tests, Android unit tests, lint and instrumented tests all pass from a clean checkout.
2. A minified release APK and AAB build. R8 keeps the extension ABI, proven by running a real extension in the
   minified build on an emulator: add repository, trust, install, search, open, download, read offline.
3. Cover-screen, phone, unfolded and half-opened layouts, dark and light, font scale 200%, checked on emulator screenshots.
4. Downloads survive screen off, app swipe-away, process death, network loss and full disk without corrupt chapters.
5. Signing reads from Gradle properties/environment. No key or secret in git.
6. README, brief, CLAUDE.md, third-party notices and CI updated. No known crash or data-loss bug open.
