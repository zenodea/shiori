# How sources work on Android

Shiori runs the extensions Mihon runs, inside its own process. `:android:sourceapi` is the interface extensions are
compiled against; `:android:sources` manages repositories, checks, stores and loads extensions, and answers the app
through one object: `createSourcesFacade(context)`, a `shiori.engine.SourcesFacade`.

## From a repository to a running extension

1. **Repository.** `addRepository` accepts HTTPS addresses only. It reads `index.pb` and `index.json` (the current
   format, gzipped or not), `repo.json`, and `index.min.json`, which leads to the `repo.json` next to it. A `repo.json`
   that names an `index_v2` leads there; without one the repository is *legacy* and its old list is used, as on desktop.
   The signing key a repository names is remembered when it is added. Lists are kept on disk and show offline. No
   repository is built in. Redirects may not leave HTTPS, and no cookies are sent.
2. **Choice.** When two repositories offer the same package, an installed extension stays with its own repository (or
   one that names its key); otherwise a repository whose key is trusted wins, then the one added first.
3. **Check.** `check(package)` downloads the APK to a private staging directory and verifies it without running it:
   size and path limits of the zip, a valid signature by exactly one key (with Google's apksig), the key the repository
   names, package name and version as listed, and a supported extension-lib version.
4. **Trust.** `trust(signer)` stores that the user confirmed this fingerprint. Nothing installs or loads without it. A
   different key for an extension that was installed or confirmed before is `SignatureChanged` and is refused, even when
   that other key is trusted; the user has to uninstall and revoke first. `revoke` unloads at once. Removing a repository
   does not revoke trust or uninstall anything.
5. **Install.** The verified file is made read-only and moved to `filesDir/extensions`, never to the system's package
   installer. Its SHA-256 and signer are recorded in `filesDir/sources/sources.json`. Older versions are refused.
6. **Load**, at each start and after each change: every check above again, plus the recorded SHA-256. Then a child-first
   class loader with no native library path creates the sources; factories may create many (MangaDex: 62). When two
   extensions claim the same source id, the one installed first keeps it.

Supported extension-lib versions: **1.4 and 1.6**, as in Mihon. All 1,727 extensions of the Keiyoushi repository used
1.6 on 2026-12-03.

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
userAgent)`; on `RESULT_OK` repeat the request. Cookies and user agent are the same in both.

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
- Extensions that need the separate *Keiyoushi Runtime* package, or its settings screens, do not work.
- Search uses a source's default filters. Filters have no interface yet.
- Buttons and headings in a source's settings are left out; switches, lists and text fields work. Uninstalling forgets
  the settings. A cover-quality choice nobody touched is set to its lowest value before the first list, as on desktop.
- Extensions use reflection on private members of the interface (`HttpSource.headers$delegate`), so the shrinker rules
  keep those too. Reflection on private members of libraries is not covered.
- The titles of opened manga (at most 500) are kept in `filesDir/sources/manga`, because some extensions need them back
  after a restart; no chapter, page or time is. Responses are cached in `cacheDir/network_cache` (5 MB).
- Tested on API 36 and 37 (arm64 emulators). Not tested below API 36, on a real device, or against the real Cloudflare:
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
# In a new process, with the ids of the run before:
adb -s <emulator> shell am instrument -w -e restart true \
  -e class shiori.android.sources.live.LiveExtensionTest#idsWorkAfterRestart $runner
adb -s <emulator> logcat -d -s SourcesLive
```
