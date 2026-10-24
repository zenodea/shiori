#!/usr/bin/env bash
# Verify the bundle without opening a window or accessing normal application data.
set -euo pipefail
cd "$(dirname "$0")/.."
bundle="${1:-app/build/compose/binaries/main/app/Shiori.app}"
plist="$bundle/Contents/Info.plist"
[[ "$(uname -s)" == Darwin ]] || { echo 'Run this check on macOS.' >&2; exit 1; }
[[ -f "$plist" ]] || { echo "Missing bundle: $bundle (run :app:packageDmg first)" >&2; exit 1; }
for key in CFBundleName CFBundleExecutable; do
  [[ "$(/usr/libexec/PlistBuddy -c "Print :$key" "$plist")" == Shiori ]]
done
[[ "$(/usr/libexec/PlistBuddy -c 'Print :CFBundleIdentifier' "$plist")" == app.shiori.desktop ]]
icon="$(/usr/libexec/PlistBuddy -c 'Print :CFBundleIconFile' "$plist")"
[[ -s "$bundle/Contents/Resources/$icon" ]]
java="$bundle/Contents/runtime/Contents/Home/bin/java"
[[ -x "$java" ]] || { echo 'Missing bundled bin/java: Suwayomi cannot start.' >&2; exit 1; }
"$java" -version
modules="$("$java" --list-modules)"
for module in java.desktop java.sql java.naming java.management java.net.http jdk.crypto.ec jdk.unsupported; do
  grep -q "^${module}@" <<< "$modules"
done
scratch="$(mktemp -d "${TMPDIR:-/tmp}/shiori-package-check.XXXXXX")"
trap 'rm -rf "$scratch"' EXIT
# This command exits before engine creation and before Compose opens any window.
"$bundle/Contents/MacOS/Shiori" --export-icons "$scratch/generated"
[[ -s "$scratch/generated/Shiori.iconset/icon_512x512@2x.png" ]]
/usr/bin/iconutil -c iconset "$bundle/Contents/Resources/$icon" -o "$scratch/bundled.iconset"
[[ -s "$scratch/bundled.iconset/icon_512x512@2x.png" ]]
/usr/bin/sips -g pixelWidth -g pixelHeight "$scratch/bundled.iconset/icon_512x512@2x.png"
echo "PASS: native Shiori launcher, bundle/Dock identity, ICNS and child-JVM runtime."
