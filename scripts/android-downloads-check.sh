#!/usr/bin/env bash
# Breaks downloads in every way we know and checks that they recover without a corrupt chapter
# (docs/android/DOWNLOADS.md). Emulators only: it clears the app's data, fills the disk and reboots.
#
#   scripts/android-downloads-check.sh emulator-5580 [step...]
#
# Steps: refuse kill fuzz airplane offline_kill stop swipe metered content hostile poison limit gone disk full doze reboot
set -uo pipefail
cd "$(dirname "$0")/.."

serial="${1:?emulator serial}"; shift
case "$serial" in emulator-*) ;; *) echo "emulators only" >&2; exit 2 ;; esac
adb="${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools/adb"
app=app.shiori.android.debug
port="${PORT:-8799}"
server=scripts/android-downloads-server.py
failed=0

a() { "$adb" -s "$serial" "$@"; }
sh_() { a shell "$@"; }
tell() { curl -s "http://127.0.0.1:$port/set?$1" >/dev/null; }
requests() { curl -s "http://127.0.0.1:$port/log" | wc -l | tr -d ' '; }
app_pid() { sh_ pidof $app; }
launch() { sh_ am start -W -n $app/shiori.android.MainActivity >/dev/null; sleep 1; }
home() { sh_ input keyevent HOME; }
kill9() { local p; p="$(app_pid)"; [ -z "$p" ] || sh_ run-as $app kill -9 "$p"; }
drive() { local action=$1; shift; sh_ am broadcast --receiver-foreground -n $app/shiori.android.downloadcheck.DownloadCheckReceiver -a "$action" "$@" | grep -o 'data=.*'; }
queue() { drive enqueue --ei from 1 --ei to "$@" >/dev/null; }
pass() { echo "  ok    $1"; }
fail() { echo "  FAIL  $1"; failed=1; }
fresh() { drive remove >/dev/null; drive clear >/dev/null; home; launch; tell "mode=ok&delay=${1:-0.4}&size=200000"; }
whole() {
  local out; out="$(a exec-out "run-as $app tar cf - files/downloads 2>/dev/null" | python3 -I $server verify)" && pass "$out" || fail "$out"
}
until_status() { # pattern, seconds
  local status=""
  for _ in $(seq 1 "$2"); do
    status="$(drive status)"
    if echo "$status" | grep -qE "$1"; then pass "$status"; return; fi
    sleep 1
  done
  fail "waited $2 s for $1: $status"
}
# Usually seconds; up to four minutes, from the safety net, when the system forgets the job.
requests_go_on() { # seconds, what
  local before; before="$(requests)"
  for i in $(seq 1 "$1"); do
    if [ "$(requests)" -gt "$before" ]; then pass "$2: requests after ${i}s, app not opened"; return; fi
    sleep 1
  done
  fail "$2: no requests for $1 s"
}
no_requests() { # seconds, what
  local before; before="$(requests)"; sleep "$1"
  [ "$(requests)" = "$before" ] && pass "$2: no requests for $1 s" || fail "$2: requests were made"
}

refuse() {
  sh_ pm clear $app >/dev/null; point_at_server; launch; queue 2
  local bounds=""
  for _ in 1 2 3 4 5; do
    sleep 2; sh_ uiautomator dump /sdcard/u.xml >/dev/null 2>&1
    bounds="$(sh_ cat /sdcard/u.xml 2>/dev/null | tr '>' '\n' | grep permission_deny_button | grep -oE '\[[0-9,]+\]\[[0-9,]+\]' | tr -c '0-9\n' ' ')"
    [ -z "$bounds" ] || break
  done
  read -r x1 y1 x2 y2 <<<"$bounds"
  if [ -n "${x1:-}" ]; then sh_ input tap $(((x1 + x2) / 2)) $(((y1 + y2) / 2)); pass "asked for notifications, refused"; else fail "nobody asked for notifications"; fi
  home; until_status "COMPLETE 2/2" 60; whole
}
kill_() { fresh; queue 4; sleep 2; home; sleep 6; kill9; whole; requests_go_on 300 "after kill -9"; until_status "1, 2, 3, 4\]" 90; whole; }
fuzz() {
  fresh 0.05; queue 30
  for i in $(seq 1 12); do
    python3 -c "import time, random; time.sleep(random.uniform(.3, 2.5))"
    kill9; whole
    [ $((i % 3)) != 0 ] || launch
  done
  launch; until_status " 30\]" 180; whole
}
airplane() {
  fresh; tell "mode=slow&delay=0.1"; queue 1; sleep 4
  sh_ cmd connectivity airplane-mode enable; sleep 3; until_status "wait=WIFI" 5; whole; home; sleep 5
  sh_ cmd connectivity airplane-mode disable; tell mode=ok; until_status "COMPLETE 1/1" 90; whole
}
offline_kill() {
  fresh; queue 2; sleep 4; home; sh_ cmd connectivity airplane-mode enable; sleep 3; kill9; sleep 5
  sh_ cmd connectivity airplane-mode disable; requests_go_on 300 "network back"; until_status "1, 2\]" 60; whole
}
stop() { fresh; queue 3; sleep 6; sh_ am force-stop $app; sleep 1; no_requests 10 "force-stopped"; whole; launch; until_status "COMPLETE 3/3" 60; whole; }
swipe() {
  fresh; queue 3; sleep 4
  local task; task="$(sh_ am stack list | grep "$app/" | grep -oE 'taskId=[0-9]+' | head -1 | cut -d= -f2)"
  home; sh_ am stack remove "$task"; requests_go_on 20 "swiped away"; until_status "1, 2, 3\]" 60; whole
}
metered() {
  fresh; sh_ svc wifi disable; sleep 6; queue 1; until_status "wait=WIFI" 5; no_requests 5 "on mobile data"
  drive wifi --ez only false >/dev/null; until_status "COMPLETE 1/1" 30; drive wifi --ez only true >/dev/null
  sh_ svc wifi enable; sleep 8
}
content() {
  for mode in html cut 500; do fresh; tell "mode=$mode&delay=0.1"; queue 1; until_status "FAILED" 60; whole; done
  tell mode=ok; drive retry >/dev/null; until_status "COMPLETE 1/1" 30; whole
}
# The most memory the process has had at once.
peak() { sh_ run-as $app grep VmHWM "/proc/$(app_pid)/status" | grep -oE '[0-9]+ kB'; }
# Pictures that take gigabytes to decode are refused, the largest allowed ones are not, and the process stays.
hostile() {
  fresh; local before; before="$(app_pid)"
  for mode in webp jpeg30k jpeg65k gainmap strip bigjpeg bigwebp; do
    tell "mode=$mode&delay=0.1&pages=3"; queue 1
    case "$mode" in
      strip | big*) until_status "COMPLETE 1/1" 60 ;;
      *) until_status "FAILED.*too large to open" 60; whole ;;
    esac
    drive remove >/dev/null; drive clear >/dev/null
    [ "$(app_pid)" = "$before" ] && pass "$mode: same process, at most $(peak) so far" || fail "$mode: the process died"
  done
  tell "mode=ok&pages=12"
}
# A page during whose decoding the process dies: twice, then the chapter fails and the rest goes on.
poison() {
  fresh; tell "mode=bigjpeg&delay=2&pages=1"
  # The mark counts the decodes that began and never ended.
  sh_ "run-as $app sh -c 'for n in 1 2; do i=0; while [ \$i -lt 3000 ]; do i=\$((i+1)); [ \"\$(cat no_backup/download-checks/* 2>/dev/null)\" = \$n ] && kill -9 \$(pidof $app) && echo \"  ok    killed while decoding, \$n\" && break; done; done'" &
  local killer=$!
  queue 1; wait $killer; launch; until_status "FAILED.*closed Shiori twice" 30; whole
  tell "mode=ok&pages=12"; drive retry >/dev/null; until_status "COMPLETE 1/1" 60; whole
}
limit() { fresh; tell "mode=429&delay=0.1"; queue 1; sleep 5; tell mode=ok; no_requests 8 "Retry-After: 20"; until_status "COMPLETE 1/1" 60; }
gone() { fresh; queue 1 --es source gone; until_status "FAILED.*not installed or not trusted" 30; }
free_kb() { sh_ df -k /data | tail -1 | awk '{print $4}'; }
disk() {
  fresh; tell "size=4000000&delay=0.5"; sh_ fallocate -l $((($(free_kb) - 160 * 1024) * 1024)) /data/local/tmp/fill
  queue 2; until_status "wait=STORAGE" 60; whole; no_requests 35 "nearly full"
  sh_ rm /data/local/tmp/fill; until_status "COMPLETE 2/2" 90; whole
}
full() {
  fresh; tell "size=4000000&delay=0.5"; queue 2; sleep 5
  sh_ fallocate -l $((($(free_kb) - 8) * 1024)) /data/local/tmp/fill; sh_ "dd if=/dev/zero of=/data/local/tmp/fill2 bs=4096 2>/dev/null"
  sleep 5; until_status "wait=STORAGE" 20; whole; sh_ am force-stop $app
  sh_ rm -f /data/local/tmp/fill /data/local/tmp/fill2; launch; until_status "COMPLETE 2/2" 90; whole
}
doze() {
  fresh 0.5; queue 12; sleep 4; sh_ dumpsys battery unplug; sh_ input keyevent SLEEP; sleep 1; sh_ dumpsys deviceidle force-idle >/dev/null
  requests_go_on 20 "Doze ($(sh_ dumpsys deviceidle get deep))"; sleep 10; requests_go_on 20 "10 s into Doze"
  kill9; sleep 1; requests_go_on 300 "killed in Doze"
  sh_ dumpsys deviceidle unforce >/dev/null; sh_ dumpsys battery reset; sh_ input keyevent WAKEUP; until_status "12\]" 180; whole
}
reboot_() {
  fresh 0.5; queue 6; sleep 8; home; a reboot; sleep 5; a wait-for-device
  until [ "$(sh_ getprop sys.boot_completed | tr -d '\r')" = 1 ]; do sleep 1; done
  requests_go_on 180 "rebooted"; until_status "6\]" 120; whole
}
point_at_server() { sh_ "run-as $app mkdir -p files; echo http://10.0.2.2:$port | run-as $app tee files/download-check >/dev/null"; }

python3 $server "$port" & server_pid=$!
trap 'kill $server_pid' EXIT
sleep 1
a install -r -g android/app/build/outputs/apk/debug/app-debug.apk >/dev/null || exit 1
sh_ pm clear $app >/dev/null; point_at_server; launch
[ $# -gt 0 ] || set -- refuse kill fuzz airplane offline_kill stop swipe metered content hostile poison limit gone disk full doze reboot
for step; do
  echo "$step (API $(sh_ getprop ro.build.version.sdk | tr -d '\r'))"
  case "$step" in kill | reboot) "${step}_" ;; *) "$step" ;; esac
done
exit $failed
