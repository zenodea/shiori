#!/usr/bin/env bash
# Called after Compose creates its app image, before jpackage wraps that image in a DMG.
# Only the outer bundle plist changes; nested code retains jpackage's original signatures.
set -euo pipefail
[[ "$(uname -s)" == Darwin ]] || { echo 'Bundle version patching requires macOS.' >&2; exit 1; }
bundle="${1:?Usage: patch-macos-version.sh BUNDLE RELEASE_VERSION BUILD_VERSION}"
version="${2:?Missing release version}"
build_version="${3:?Missing internal build version}"
[[ "$version" =~ ^(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)$ ]]
[[ "$build_version" =~ ^[1-9][0-9]*\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)$ ]]
plist="$bundle/Contents/Info.plist"
[[ "$(/usr/libexec/PlistBuddy -c 'Print :CFBundleIdentifier' "$plist")" == app.shiori.desktop ]]
[[ "$(/usr/libexec/PlistBuddy -c 'Print :CFBundleVersion' "$plist")" == "$build_version" ]]
/usr/libexec/PlistBuddy -c "Set :CFBundleShortVersionString $version" "$plist"
/usr/libexec/PlistBuddy -c "Set :CFBundleVersion $build_version" "$plist"
/usr/bin/codesign --force --sign - --timestamp=none --preserve-metadata=identifier,entitlements,flags,runtime "$bundle"
/usr/bin/codesign --verify --deep --strict "$bundle"
printf 'Bundle version: %s (internal build %s)\n' "$version" "$build_version"
