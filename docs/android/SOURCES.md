# How sources work on Android

Shiori runs the extensions Mihon runs, inside its own process. `:android:sourceapi` is the interface extensions are
compiled against; `:android:sources` manages repositories, checks, stores and loads extensions, and answers the app
through one object: `createSourcesFacade(context)`, a `shiori.engine.SourcesFacade`.

## From a repository to a running extension

1. **Repository.** `addRepository` accepts HTTPS addresses only. It reads `index.pb` and `index.json` (the current
   format, gzipped or not), `repo.json`, and `index.min.json`, which leads to the `repo.json` next to it. A `repo.json`
   that names an `index_v2` leads there; without one the repository is *legacy* and its old list is used, as on desktop.
   The signing key a repository names is remembered when it is added. Lists are kept on disk and show offline. No
   repository is built in. Redirects may not leave HTTPS, and no cookies are sent. An address is kept as it is asked
   for, without a fragment, and has at most 2,000 characters.
2. **Choice.** When two repositories offer the same package, an installed extension stays with its own repository (or
   one that names its key). Otherwise the one that names the key the package had before wins, then one whose key is
   trusted, then the one added first.
3. **Check.** `check(package)` downloads the APK to a private staging directory and verifies it without running it:
   size and path limits of the zip, a valid signature by exactly one key (with Google's apksig), the key the repository
   names, package name and version as listed, and a supported extension-lib version. Every download has a file of its
   own that nobody writes again; the check and the install work on finished files, never on the network.
4. **Trust.** `trust(signer)` stores that the user confirmed this fingerprint. Nothing installs or loads without it. A
   confirmed key is good for other packages too, but each package keeps its own: see below. Removing a repository does
   not revoke trust or uninstall anything. For `revoke`, see "Stopping an extension".
5. **Install.** The verified file is made read-only and moved to `filesDir/extensions`, never to the system's package
   installer. Its SHA-256 and signer are recorded in `filesDir/sources/sources.json`. Older versions are refused.
6. **Load**, at each start and after each change: every check above again, plus the recorded SHA-256. Then a child-first
   class loader with no native library path creates the sources; factories may create many (MangaDex: 62). When two
   extensions claim the same source id, the one installed first keeps it.

Supported extension-lib versions: **1.4 and 1.6**, as in Mihon. All 1,727 extensions of the Keiyoushi repository used
1.6 on 2026-12-03.

## Stopping an extension

`revoke` and `uninstallExtension` take the extension's sources away and cancel every request Shiori made to it: the
callers get `ExtensionFailed("The extension was stopped.")` at once. `revoke` does not wait for anything first, and
stops the extension even when the change cannot be saved.

**That does not end its code.** A request it makes in a blocking way runs until it ends or times out, and threads,
timers, WebViews or handlers it made itself go on as long as the process does: Android cannot unload classes. So
`restartNeeded` turns true, and stays true, once code of an extension that ran in this process has been revoked or
uninstalled and that is saved. The app then offers a restart; only that stops the extension for good. An update keeps the
old version's code in memory too, but does not ask for a restart.

## What others may write

Names, versions and languages from a repository or a manifest are cleaned where they enter (`cleanName`): no control or
format characters (which include the ones that turn text around), blanks as one space, at most three marks on a letter,
100 characters, or 30 for versions and languages. A name that shows nothing becomes the package name or the host.

| What | Limit | Beyond it |
| --- | --- | --- |
| Index, also unzipped | 8 MiB | typed error, the old list stays |
| Extensions in it | 10,000 | typed error |
| Extensions and sources, or JSON objects | 50,000, counted before they are read | typed error |
| Manga id / chapter id (addresses in base64) | 8,192 / 16,384 characters | this entry is left out |
| Title, author, chapter name, team | 500 characters | cut |
| Description | 20,000 characters | cut |
| Cover address | `http(s)`, 4,096 characters | no cover |
| Page image / cover | 24 MiB / 8 MiB | `ExtensionFailed`, also when memory runs out |
| Chapter number | finite, below 1,000,000,000 | no number |

Keiyoushi's index on 2026-12-03: 0.87 MB as protobuf, 1.79 MB as JSON, 1,727 extensions, 2,835 sources. An entry or
chapter that lacks an address is left out; it does not fail the list. The image limit counts what Shiori reads: an
extension that reads a whole answer itself can still run out of memory, which is `ExtensionFailed` for that call, but
memory is shared and another part of the app may fail at that moment.

## When the key changes

Shiori remembers the key of every package that was ever installed or confirmed, also after it is uninstalled. Another
key is `SignatureChanged` and is refused, even when that key is trusted for other packages. `trust` refuses it as well.

If the change is genuine, the user recovers in three steps: uninstall the extension, revoke the old key, install again.
Shiori then asks about the new key, even if it is already trusted, and keeps the package with it from then on. Other
extensions with the old key stop until that key is confirmed again; confirm the new key first, because confirming the
old key binds the packages it had to it again.

States written before this rule existed are read as they are: installed packages and the one package each key was
confirmed with are remembered. That format did not note other packages uninstalled earlier, so those are not.

## When storage fails

- **`sources.json` makes no sense or is missing.** It is set aside as `sources.json.unreadable` (a later one replaces
  it). Nothing is trusted and repositories have to be added again. Installed extensions stay: they are found again from
  their files, shown with a `loadError` that says why, and run once their own key is confirmed. `retryExtension` throws
  the `NeedsConfirmation` with the signer to show, so this works before a repository is added. Keys of packages that
  were not installed are forgotten. A file that is itself damaged cannot be shown and is removed at the next start.
- **It exists but cannot be read.** It is never replaced, no file is deleted, nothing loads, and every call that manages
  extensions fails with a typed error until a later start can read it.
- **The disk is full.** A change that cannot be saved has not happened: `EngineError.Other` says so, and the version,
  trust and installs from before stay. Catalog copies, remembered titles and start attempts are skipped without an
  error; while attempts cannot be written, an extension that kills the app is not skipped at the next start.

## Ids

Manga, chapter and page ids are opaque text that contains the source id and the source's own addresses, so they need no
database and survive restarts, updates and reinstalls. `IdsTest` pins the format. A page id is a token for
`fetchPageImage` only; covers go through `fetchCover`, because many sites want the source's headers and cookies.
After a restart `pages(chapterId)` first lists the chapters again, since some sources need more than an address.

## Errors

Everything is an `EngineException` or, for signatures, an `ExtensionNotTrustedException`.

| What happened | Error |
| --- | --- |
| Offline, timed out, connection broken | `NetworkUnavailable` |
| HTTP 429, or 503 with `Retry-After` | `RateLimited`, with `retryAfter` when the site said |
| Cloudflare wants the user | `CloudflareChallenge(url, userAgent)` |
| Anything else the extension or its site did | `ExtensionFailed(message)` |
| Another extension-lib version | `IncompatibleExtension(libVersion)` |
| Not trusted, changed, altered | `ExtensionNotTrustedException(check)` |

`CloudflareChallenge` and some messages contain an address. Show them; never log them.

**Cloudflare.** A hidden WebView tries for up to 30 seconds. If that fails, start `ChallengeActivity.intent(context, url,
userAgent)`; on `RESULT_OK` repeat the request. Cookies and user agent are the same in both. The bar of that screen names
the host of the page it shows, which a site may change.

Requests end after 90 seconds, images after 120, starting an extension after 15. Cancelling returns at once.

## One broken extension

- Each extension has at most six threads of its own, so a stuck one does not starve the others. A call that ignores
  cancellation keeps its thread until it ends; callers have long had their answer.
- Every failure, `LinkageError` and `StackOverflowError` included, becomes a typed error for that call.
- Exceptions on threads an extension started itself are dropped (`CrashGuard`) when they come from its own classes.
- An extension that was starting when the process died twice in a row is skipped until it is updated or
  `retryExtension` is called. `SourceExtension.loadError` says so.

## Limits

- **No sandbox.** A trusted extension has every right the app has: its files, its network, its memory. It could read
  Shiori's downloads or the trust list. Trust is the only barrier, as in Mihon.
- `CrashGuard` cannot help on the main thread, against a native crash, or against running out of memory. Then the app
  does close; the rule above keeps it from closing on every start.
- Cookies are shared by all extensions and the challenge screen.
- **Keiyoushi Runtime.** 2 of 1,727 Keiyoushi extensions (0.12 %: CatharsisWorld and TempleScanEsp, 2026-12-03) use this
  separate package, only to log in. They load and list manga without it; what needs it fails with their own message as
  `ExtensionFailed`. That message says to install an app, which does not help here: Shiori does not see other apps.
  The Runtime is itself an extension and installs from its own repository like any other, but logging in needs a
  browser on the site, which Shiori does not have. It also rewrites WebView's code in memory for the whole app.
- **Classes Shiori lacks.** 6 of 1,727 refer to an image decoder (ProComic, GalleryEpic, ToonLook, WebtoonLib, HV2TComics)
  or to libarchive (Jellyfin). Whatever needs them fails as `ExtensionFailed`; the rest of the extension works.
- 5 of 1,727 bring Cronet, which loads code from Google Play services and needs `ACCESS_NETWORK_STATE`.
- Some extensions ask for a newer WebView than the device has, and say so.
- Search uses a source's default filters. Filters have no interface yet.
- Buttons and headings in a source's settings are left out; switches, lists and text fields work. Uninstalling forgets
  the settings. A cover-quality choice nobody touched is set to the middle of three or more values before the first list
  (MangaDex: 512 px), because the lowest is blurred on an unfolded screen. Desktop takes the lowest.
- Extensions use reflection on private members of the interface (`HttpSource.headers$delegate`), so the shrinker rules
  keep those too. Reflection on private members of libraries is not covered.
- The titles of opened manga (at most 500) are kept in `filesDir/sources/manga`, because some extensions need them back
  after a restart; no chapter, page or time is. Responses are cached in `cacheDir/network_cache` (5 MB).
- Tested on API 30, 36 and 37 (arm64 emulators; MangaDex inside a minified release of the app on all three). Not tested
  on API 29, on a real device, or against the real Cloudflare:
  the challenge is tested with a local server that answers like it.

## Tests

`./gradlew :android:sourceapi:testDebugUnitTest :android:sources:testDebugUnitTest` needs no device.

`:android:sources:live` is a small app, not shipped, that runs a real extension in a debug and in a minified build. Its
live test is skipped unless asked for, because it needs the network and runs third-party code. **Only on an emulator.**
It needs a freshly installed app:

```sh
./gradlew :android:sources:live:assembleDebug :android:sources:live:assembleDebugAndroidTest
./gradlew -PliveMinified :android:sources:live:assembleMinified :android:sources:live:assembleMinifiedAndroidTest

build=minified   # or debug
out=android/sources/live/build/outputs/apk
adb -s <emulator> uninstall shiori.sources.live
adb -s <emulator> install $out/$build/live-$build.apk
adb -s <emulator> install -r $out/androidTest/$build/live-$build-androidTest.apk
runner=shiori.sources.live.test/androidx.test.runner.AndroidJUnitRunner
adb -s <emulator> shell am instrument -w -e live true -e repository <https index address> \
  -e extension <package> -e language en -e query <text> $runner
# Each in a new process, after the run before:
adb -s <emulator> shell am instrument -w -e restart true \
  -e class shiori.android.sources.live.LiveExtensionTest#idsWorkAfterRestart $runner
adb -s <emulator> shell am instrument -w -e damaged true -e extension <package> \
  -e class shiori.android.sources.live.LiveExtensionTest#damagedStateLosesNoExtension $runner
adb -s <emulator> logcat -d -s SourcesLive
```
