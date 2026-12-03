#!/usr/bin/env bash
# Emulators shaped like the devices Shiori for Android is designed for (docs/android/PLAN.md).
#
#   scripts/android-avds.sh create                  make or refresh all three
#   scripts/android-avds.sh start shiori-cover      boot one without a window and wait for it
#   scripts/android-avds.sh posture half|flat|fold  bend shiori-inner (fold: cover size)
#   scripts/android-avds.sh stop shiori-cover       (or: stop all)
#
# Each AVD has its own port, so they run side by side with other people's emulators; always pass
# the serial printed by "start" to adb -s. Needs an installed system image; installs nothing.
# API=37.0 picks another image.
set -euo pipefail

sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
avds="${ANDROID_AVD_HOME:-$HOME/.android/avd}"
api="${API:-36}"
case "$(uname -m)" in arm64|aarch64) abi=arm64-v8a ;; *) abi=x86_64 ;; esac
image="system-images/android-$api/google_apis/$abi"

# name port width height density
table="shiori-cover 5580 1248 1972 425
shiori-inner 5582 2448 1848 408
shiori-phone 5584 1080 2400 420"

row() { echo "$table" | awk -v n="$1" '$1 == n' ; }
port() {
  local line; line="$(row "$1")"
  [ -n "$line" ] || { echo "unknown AVD: $1 (shiori-cover, shiori-inner or shiori-phone)" >&2; exit 2; }
  echo "$line" | awk '{print $2}'
}

create() {
  [ -d "$sdk/$image" ] || { echo "missing $sdk/$image" >&2; exit 1; }
  echo "$table" | while read -r name _ width height density; do
    local_dir="$avds/$name.avd"
    mkdir -p "$local_dir"
    cat > "$avds/$name.ini" <<INI
avd.ini.encoding=UTF-8
path=$local_dir
path.rel=avd/$name.avd
target=android-$api
INI
    cat > "$local_dir/config.ini" <<INI
AvdId=$name
PlayStore.enabled=false
abi.type=$abi
avd.ini.displayname=$name
avd.ini.encoding=UTF-8
disk.dataPartition.size=4G
hw.accelerometer=yes
hw.cpu.arch=$([ "$abi" = arm64-v8a ] && echo arm64 || echo x86_64)
hw.cpu.ncore=4
hw.gpu.enabled=yes
hw.gpu.mode=auto
hw.initialOrientation=$([ "$width" -gt "$height" ] && echo landscape || echo portrait)
hw.keyboard=yes
hw.lcd.density=$density
hw.lcd.height=$height
hw.lcd.width=$width
hw.mainKeys=no
hw.ramSize=3072
hw.sdCard=no
image.sysdir.1=$image/
showDeviceFrame=no
skin.dynamic=yes
skin.name=${width}x${height}
skin.path=_no_skin
tag.display=Google APIs
tag.id=google_apis
INI
    if [ "$name" = shiori-inner ]; then
      # One vertical hinge in the middle, 0 to 180 degrees; folded, the left half is the display.
      cat >> "$local_dir/config.ini" <<INI
hw.displayRegion.0.1.height=$height
hw.displayRegion.0.1.width=$((width / 2))
hw.displayRegion.0.1.xOffset=0
hw.displayRegion.0.1.yOffset=0
hw.sensor.hinge=yes
hw.sensor.hinge.areas=$((width / 2))-0-0-$height
hw.sensor.hinge.count=1
hw.sensor.hinge.defaults=180
hw.sensor.hinge.ranges=0-180
hw.sensor.hinge.sub_type=0
hw.sensor.hinge.type=1
hw.sensor.hinge_angles_posture_definitions=0-30, 30-150, 150-180
hw.sensor.hinge.fold_to_displayRegion.0.1_at_posture=1
hw.sensor.posture_list=1, 2, 3
INI
    fi
    echo "$name: ${width}x${height} at $density dpi"
  done
}

start() {
  local name="$1" p serial
  p="$(port "$name")"; serial="emulator-$p"
  [ -f "$avds/$name.ini" ] || create
  if ! "$sdk/platform-tools/adb" -s "$serial" get-state >/dev/null 2>&1; then
    nohup "$sdk/emulator/emulator" -avd "$name" -port "$p" -no-window -no-audio -no-boot-anim -no-snapshot \
      -gpu "${GPU:-$([ "$(uname -s)" = Darwin ] && echo host || echo swiftshader_indirect)}" >"${TMPDIR:-/tmp}/$name.log" 2>&1 &
  fi
  for _ in $(seq 1 "${BOOT_TRIES:-150}"); do
    if [ "$("$sdk/platform-tools/adb" -s "$serial" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; then
      echo "$serial"; return
    fi
    sleep 2
  done
  echo "$name did not boot; see ${TMPDIR:-/tmp}/$name.log" >&2
  tail -n 30 "${TMPDIR:-/tmp}/$name.log" >&2 || true
  exit 1
}

# Apps read the fold from the image's own table (device state to posture: 1 none, 2 half, 3 flat),
# which does not match the emulator's hinge angle, so pick the state by what apps will see.
# Folding also shrinks the display to the cover screen.
posture() {
  local wanted size density state adb="$sdk/platform-tools/adb" serial
  serial="emulator-$(port shiori-inner)"
  case "$1" in
    fold) wanted=1 size=1248x1972 density=425 ;;
    half) wanted=2 size=reset density=reset ;;
    flat) wanted=3 size=reset density=reset ;;
    *) echo "half, flat or fold" >&2; exit 2 ;;
  esac
  state="$("$adb" -s "$serial" shell cmd overlay lookup android android:array/config_device_state_postures |
    tr -d ' \r' | awk -F: -v want="$wanted" '$2 == want && $1 > 0 { print $1; exit }')"
  "$adb" -s "$serial" shell cmd device_state state "$state" >/dev/null
  "$adb" -s "$serial" shell wm size "$size"
  "$adb" -s "$serial" shell wm density "$density"
  "$adb" -s "$serial" shell input keyevent WAKEUP
}

stop() {
  local names="$1" name
  [ "$names" != all ] || names="$(echo "$table" | awk '{print $1}')"
  for name in $names; do "$sdk/platform-tools/adb" -s "emulator-$(port "$name")" emu kill >/dev/null 2>&1 || true; done
}

case "${1:-}" in
  create) create ;;
  start) start "${2:?which AVD}" ;;
  posture) posture "${2:?half, flat or fold}" ;;
  stop) stop "${2:-all}" ;;
  *) sed -n '2,12s/^# \{0,1\}//p' "$0"; exit 2 ;;
esac
