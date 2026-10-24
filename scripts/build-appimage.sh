#!/usr/bin/env bash
# Wrap the Linux jpackage image without changing its relative launcher/runtime layout.
set -euo pipefail
cd "$(dirname "$0")/.."
[[ "$(uname -s)" == Linux && "$(uname -m)" == x86_64 ]] || {
  echo 'AppImage packaging requires Linux x86_64; this is not a cross-compiler.' >&2; exit 1;
}
input="${1:-app/build/compose/binaries/main/app/Shiori}"
output="${2:-dist/Shiori-linux-x86_64.AppImage}"
version="${VERSION:-1.0.0}"
[[ "$version" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || { echo 'VERSION must be X.Y.Z.' >&2; exit 1; }
[[ -d "$input" ]] || { echo "Missing $input; run :app:createDistributable first." >&2; exit 1; }
input="$(cd "$input" && pwd)"
[[ -x "$input/bin/Shiori" && -x "$input/lib/runtime/bin/java" ]] || {
  echo 'Missing native launcher or child-JVM bin/java in Linux distribution.' >&2; exit 1;
}
"$input/lib/runtime/bin/java" -version
modules="$("$input/lib/runtime/bin/java" --list-modules)"
for module in java.desktop java.sql java.naming java.management java.net.http jdk.crypto.ec jdk.unsupported; do
  grep -q "^${module}@" <<< "$modules"
done
[[ -s app/build/native-icons/shiori.png ]] || { echo 'Run :app:renderAppIcons first.' >&2; exit 1; }
mkdir -p "$(dirname "$output")"
output="$(cd "$(dirname "$output")" && pwd)/$(basename "$output")"
[[ ! -e "$output" ]] || { echo "Refusing to overwrite existing artifact: $output" >&2; exit 1; }
work="$(mktemp -d "${TMPDIR:-/tmp}/shiori-appimage.XXXXXX")"
trap 'rm -rf "$work"' EXIT
appdir="$work/Shiori.AppDir"
mkdir -p "$appdir/usr/lib" "$appdir/usr/share/licenses/shiori"
cp -a "$input" "$appdir/usr/lib/shiori"
cp app/build/native-icons/shiori.png "$appdir/shiori.png"
ln -s shiori.png "$appdir/.DirIcon"
cp LICENSE THIRD_PARTY_NOTICES.md "$appdir/usr/share/licenses/shiori/"
cp app/src/main/resources/licenses/AppImage-runtime-LICENSE.txt "$appdir/usr/share/licenses/shiori/"
cat > "$appdir/AppRun" <<'APPRUN'
#!/usr/bin/env bash
set -euo pipefail
appdir="$(cd "$(dirname "$0")" && pwd)"
exec "$appdir/usr/lib/shiori/bin/Shiori" "$@"
APPRUN
chmod +x "$appdir/AppRun"
cat > "$appdir/shiori.desktop" <<'DESKTOP'
[Desktop Entry]
Type=Application
Name=Shiori
Comment=Browse manga sources and export Kindle-ready books
Exec=AppRun
Icon=shiori
Terminal=false
Categories=Graphics;Office;
StartupWMClass=Shiori
DESKTOP
desktop-file-validate "$appdir/shiori.desktop"

download_verified() {
  local url="$1" digest="$2" target="$3"
  curl --fail --location --retry 2 --max-time 180 "$url" -o "$target"
  printf '%s  %s\n' "$digest" "$target" | sha256sum --check --strict
}
# Versioned upstream assets and SHA-256 digests, not moving continuous downloads.
# Explicit overrides support offline builds; their provenance is the caller's responsibility.
tool="${APPIMAGETOOL:-$work/appimagetool}"
if [[ -z "${APPIMAGETOOL:-}" ]]; then
  download_verified \
    https://github.com/AppImage/appimagetool/releases/download/1.9.1/appimagetool-x86_64.AppImage \
    ed4ce84f0d9caff66f50bcca6ff6f35aae54ce8135408b3fa33abfc3cb384eb0 "$tool"
  chmod +x "$tool"
fi
runtime="${APPIMAGE_RUNTIME:-$work/runtime-x86_64}"
if [[ -z "${APPIMAGE_RUNTIME:-}" ]]; then
  download_verified \
    https://github.com/AppImage/type2-runtime/releases/download/20251108/runtime-x86_64 \
    2fca8b443c92510f1483a883f60061ad09b46b978b2631c807cd873a47ec260d "$runtime"
fi
[[ -x "$tool" && -s "$runtime" ]] || { echo 'Missing appimagetool executable or AppImage runtime.' >&2; exit 1; }
ARCH=x86_64 VERSION="$version" APPIMAGE_EXTRACT_AND_RUN=1 \
  "$tool" --runtime-file "$runtime" "$appdir" "$output"
chmod +x "$output"
magic="$(dd if="$output" bs=1 skip=8 count=3 2>/dev/null | od -An -tx1 | tr -d ' \n')"
[[ "$magic" == 414902 ]] || { echo 'Output lacks the Type 2 AppImage magic.' >&2; exit 1; }
"$output" --appimage-version
printf 'Built %s\n' "$output"
