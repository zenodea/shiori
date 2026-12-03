# Releasing Shiori for Android

Nothing here happens on its own. The owner creates the key, adds the secrets, pushes the tag and publishes the draft.

## Create the key (owner, once)

Outside the repository; keytool asks for the password and the name:

```sh
keytool -genkeypair -v -keystore ~/shiori-release.p12 -storetype PKCS12 \
  -alias shiori -keyalg RSA -keysize 4096 -validity 10000
keytool -list -v -keystore ~/shiori-release.p12 -alias shiori   # note the SHA-256 fingerprint
```

PKCS12 has one password for the store and the key. `10000` days is 27 years.

Done on 2026-12-03. The key is outside the repository, its password in the owner's Keychain. The certificate's SHA-256 (public):
`81:14:D5:EA:61:4D:50:4D:05:37:79:C7:FF:97:43:AB:50:7A:69:61:65:2D:3A:04:0E:BB:42:2A:04:91:C8:D9`.

**Back it up before the first release.** Android only updates an app with the same key: without it, everyone must
uninstall, which deletes their downloads, and install again. Keep the file and the password in two places each (for
example a password manager and an offline drive), not only on this Mac and not only in GitHub, whose secrets cannot be
read back. Write down the fingerprint. Never commit the key, mail it or put it in a synced folder without encryption. `.gitignore` covers
`*.jks`, `*.keystore`, `*.p12`, `*.pfx`, `keystore.properties` and `local.properties`.

## Signing values

| Gradle property | Environment | GitHub secret |
| --- | --- | --- |
| `shioriKeystore` (path) | `SHIORI_KEYSTORE` | `ANDROID_KEYSTORE_BASE64` (the file, `base64 -i ~/shiori-release.p12`) |
| `shioriKeystorePassword` | `SHIORI_KEYSTORE_PASSWORD` | `ANDROID_KEYSTORE_PASSWORD` |
| `shioriKeyAlias` | `SHIORI_KEY_ALIAS` | `ANDROID_KEY_ALIAS` |
| `shioriKeyPassword` | `SHIORI_KEY_PASSWORD` | `ANDROID_KEY_PASSWORD` |

Locally, put the properties in `~/.gradle/gradle.properties` (not the project's) or export the variables. With none of
them the release is built unsigned; with only some of them the build stops and says so.

```sh
./gradlew :android:app:assembleRelease :android:app:bundleRelease -PshioriVersion=0.2.0
$ANDROID_HOME/build-tools/37.0.0/apksigner verify --print-certs android/app/build/outputs/apk/release/app-release.apk
```

## Protect the key on GitHub (owner, once)

1. Settings, Environments: create `android-release`, require your own review, and allow only tags `v*`.
2. Put the four secrets into that environment, **not** into the repository's secrets, which every workflow can read. Anyone
   who may push a tag could otherwise have something signed. GitHub makes a missing environment by itself, unprotected.
3. Settings, Secrets and variables, Actions, Variables: set `ANDROID_CERTIFICATE_SHA256` to the fingerprint you wrote down
   (colons and case do not matter). The release then fails when an APK is signed with anything else; unset, it only warns.

From then on the `android` job waits for your review on every tag. The desktop release does not wait for it.

## Versions

Desktop and Android share the tag `vX.Y.Z`. The version name is `X.Y.Z` and the version code is
`X * 1000000 + Y * 1000 + Z` (0.2.0 is 2000), so Y and Z stay below 1000. Android refuses a lower code than the installed
one. Builds without `-PshioriVersion` are 1.0.0 (code 1000000): never hand one to users, because 0.x could not update it.

## What a tag does

`release.yml` builds the desktop draft exactly as before. Its `android` job does nothing without the four secrets. With
them it tests, builds a signed APK and AAB, verifies them, and adds the APK to the draft. The AAB and the R8 mapping file
are workflow artifacts for 7 days: save the mapping file, crash traces cannot be read without it. A failing Android job
never fails the desktop release.

## targetSdk: 36

Decided 2026-12-03, checked on Android 16 and 17 emulators with a minified, signed build.

- The app built for target 36 and for target 37 installs, starts and passes its instrumented tests on both. Target 36 runs
  on Android 17 without a warning.
- Target 37 blocks the local network unless the user grants `ACCESS_LOCAL_NETWORK`: on Android 17 a request from the app's
  user to the host computer (10.0.2.2) answered with target 36 and timed out with 37. Sources on the user's own network
  (Komga, Kavita and the like) would silently stop working.
- Target 37 also makes `static final` fields unchangeable by reflection, requires native libraries to be read-only before
  `System.load` and turns on certificate transparency. Extensions are other people's code in our process; the two first
  are untested with them. (From Android's behavior-change list, not tried here.)
- Google Play asks for 36 since 2026-08-31. Nothing requires 37 today.

Before moving to 37: ask for the permission when a source needs it, run real extensions, switch `usesCleartextTraffic` to
a network security configuration (Android plans to deprecate the attribute), and raise `sdk` in
`android/testing/resources/robolectric.properties`. Lint's `OldTargetApi` warning stays until then.

## minSdk: 29

Raised from 26 on 2026-12-03. MangaDex's servers refuse everything below TLS 1.3 (`openssl s_client -tls1_2` is turned
away, and the app could not reach it on API 26), which Android has built in since 10 (API 29). Bringing a TLS library for
older versions (Conscrypt) was tried and worked, but is not worth a native library. Tested on API 30, 36 and 37; API 29
itself only runs in CI.

## Checklist

1. CI is green on the commit, and `docs/android/PLAN.md` "Release bar" holds.
2. No `STUB, must not be released` is left: builds with `-PshioriVersion` refuse it (`checkNoStubs`).
3. `./gradlew :android:app:checkNotices` passes; new licence texts are in `assets/licenses`.
4. A real extension works in the minified build: add repository, trust, install, search, open, download, read offline.
5. Install the signed APK **over** the previous release: downloads, settings and extensions are still there.
6. Cover screen, unfolded and half-opened; light and dark; font size 200%.
7. The release log says "Signed with the expected certificate" (`ANDROID_CERTIFICATE_SHA256` is set), and the fingerprint is
   the one written down.
8. Review the draft, save the mapping file, publish by hand.

Not covered: Google Play (its policies on apps that download executable code need a decision first), F-Droid.
