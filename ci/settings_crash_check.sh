#!/bin/bash
# Does the Settings surface actually open on a device, and does the icon row
# compose? 1.0.25 died the moment that row composed, and every test was green
# because nothing composes it. This runs the built APK on an emulator and looks
# at the screen rather than at the suite.
#
#   bash ci/settings_crash_check.sh <apk> [api-level-for-the-record]
set -u
P=com.bocchi.player
APK=${1:?usage: settings_crash_check.sh <apk> [api]}
API=${2:-unknown}
mkdir -p shots
OUT=shots/settings_check.txt
: > "$OUT"
log() { echo "$*" | tee -a "$OUT"; }

log "Settings crash check, $(date -u +%FT%TZ), API $API, apk $APK"
adb shell getprop ro.build.version.sdk | sed 's/^/  device sdk: /' | tee -a "$OUT"

if ! adb install -r "$APK" 2>&1 | tee -a "$OUT" | grep -qi success; then
  log "INSTALL FAILED"
  exit 1
fi
log "  installed"

alive() { [ -n "$(adb shell pidof $P | tr -d '\r')" ]; }

# The appearance page is where the app theme row and the icon row live, and it
# is reachable by an intent extra the release build honours.
adb logcat -c
adb shell am force-stop $P
adb shell am start -n $P/com.bocchi.player.MainActivity --es bocchi_screen appearance >/dev/null 2>&1
sleep 20
adb exec-out screencap -p > shots/appearance_page.png
if alive; then log "  appearance page: process alive"; else log "  appearance page: PROCESS DEAD"; fi

dump_ui() {  # $1 = local path
  adb shell rm -f /sdcard/ui.xml >/dev/null 2>&1 || true
  if adb shell uiautomator dump /sdcard/ui.xml 2>&1 | grep -qi "dumped to"; then
    adb pull /sdcard/ui.xml "$1" >/dev/null 2>&1 && [ -s "$1" ]
  else
    return 1
  fi
}

tap_label() {  # $1 = exact label
  dump_ui /tmp/ui.xml || return 1
  local xy
  xy=$(python3 - "$1" <<'PYPY'
import re, sys
want = sys.argv[1]
xml = open('/tmp/ui.xml', encoding='utf-8', errors='replace').read()
for m in re.finditer(r'<node[^>]*>', xml):
    node = m.group(0)
    t = re.search(r'text="([^"]*)"', node)
    b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node)
    if not t or not b:
        continue
    if t.group(1).strip() == want:
        x1, y1, x2, y2 = map(int, b.groups())
        print((x1 + x2) // 2, (y1 + y2) // 2)
        break
PYPY
)
  [ -n "$xy" ] || return 1
  adb shell input tap $xy
}

# The icon row: tap it if it is on this page, then look for the eight tiles.
if tap_label "App icon"; then
  log "  tapped the App icon row"
  sleep 6
  adb exec-out screencap -p > shots/icon_row.png
else
  log "  no App icon row on the appearance page, staying on it"
fi
if alive; then log "  after the icon row: process alive"; else log "  after the icon row: PROCESS DEAD"; fi

if dump_ui /tmp/ui_after.xml; then
  cp /tmp/ui_after.xml shots/ui_after.xml
  for want in "Christmas" "Nyan Cat" "Coral"; do
    if grep -q "text=\"$want\"" shots/ui_after.xml; then log "  tile present: $want"; else log "  tile NOT on screen: $want"; fi
  done
fi

adb logcat -d > shots/logcat.txt
if grep -q 'FATAL EXCEPTION' shots/logcat.txt; then
  log "  FATAL EXCEPTION in logcat:"
  grep -A6 'FATAL EXCEPTION' shots/logcat.txt | head -20 | tee -a "$OUT"
else
  log "  no FATAL EXCEPTION in logcat"
fi
if grep -q 'Only VectorDrawables and rasterized asset types are supported' shots/logcat.txt; then
  log "  THE 1.0.25 CRASH IS STILL PRESENT"
else
  log "  the 1.0.25 crash line does not appear"
fi
