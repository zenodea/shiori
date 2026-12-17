# Packaging Shiori for desktop

Run these commands from the repository root on the OS and architecture you're building for. Use Amazon Corretto 21 or Eclipse Temurin 21. Compose rejects Homebrew's JDK for packaging.

## macOS (Apple Silicon)

Set `JAVA_HOME` to the JDK's `Contents/Home` directory.

```sh
./gradlew :app:packageDmg
./scripts/verify-macos-package.sh
```

The app is in `app/build/compose/binaries/main/app/Shiori.app`. The DMG is in `app/build/compose/binaries/main/dmg/`. Use the packaged app to see the Shiori name and icon in the Dock. Development builds may appear as Java.

The default version is `1.0.0`. To build a specific version:

```sh
./gradlew :app:packageDmg -PshioriVersion=0.1.0
VERSION=0.1.0 ./scripts/verify-macos-package.sh
hdiutil verify app/build/compose/binaries/main/dmg/Shiori-0.1.0.dmg
```

On macOS, `jpackage` requires a positive major version. Shiori adds one to the major version for `CFBundleVersion`, so `0.1.0` becomes `1.1.0` internally. The app-image task sets `CFBundleShortVersionString` back to `0.1.0` and restores the ad-hoc signature before creating the DMG. Finder, About and the DMG filename all show the original version.

## Linux (x86_64)

Install `desktop-file-utils`, `squashfs-tools` and `curl`, then run:

```sh
./gradlew :app:createDistributable :app:renderAppIcons
./scripts/build-appimage.sh
```

The script downloads appimagetool and the Type 2 runtime, checks their SHA-256 hashes and writes `dist/Shiori-linux-x86_64.AppImage`. It won't overwrite an existing file. For an offline build, set `APPIMAGETOOL` and `APPIMAGE_RUNTIME` to trusted local copies.

To build a Debian package instead, install the Debian packaging tools and run `./gradlew :app:packageDeb`.

## Releases

The [release workflow](../.github/workflows/release.yml) builds both packages for `vX.Y.Z` tags. It mounts the DMG to check the app's version and signature, and tests the extracted AppImage on Ubuntu 22.04. It uploads the files to a draft GitHub release. A maintainer publishes it after review.
