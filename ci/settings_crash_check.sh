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

# The icon row sits below the fold on the appearance page, and the settings
# page is one scrolling Column, so every row on it composes the moment the page
# opens. Scroll to it anyway and photograph it: "it composed" is what the crash
# was about, and the tiles on the glass are the proof of that.
find_label() {  # $1 = label; prints centre xy, exit 1 if absent
  dump_ui /tmp/ui.xml || return 1
  python3 - "$1" <<'PYPY'
import re, sys
want = sys.argv[1]
xml = open('/tmp/ui.xml', encoding='utf-8', errors='replace').read()
for m in re.finditer(r'<node[^>]*>', xml):
    node = m.group(0)
    vals = []
    for attr in ('text', 'content-desc'):
        v = re.search(attr + r'="([^"]*)"', node)
        if v:
            vals.append(v.group(1).strip())
    b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node)
    if not b:
        continue
    if want in vals:
        x1, y1, x2, y2 = map(int, b.groups())
        print((x1 + x2) // 2, (y1 + y2) // 2)
        break
PYPY
}

found=""
for i in 1 2 3 4 5 6 7 8 9 10; do
  if xy=$(find_label "App icon"); then found=$xy; break; fi
  adb shell input swipe 540 1900 540 700 300 >/dev/null 2>&1
  sleep 2
done
if [ -n "$found" ]; then
  log "  App icon row on screen after $i scrolls, at $found"
  # If the title came up near the bottom edge, lift it so the tiles under it
  # are on the glass rather than half off it.
  y=${found#* }
  if [ "$y" -gt 1500 ]; then
    adb shell input swipe 540 1900 540 1300 300 >/dev/null 2>&1
    sleep 2
  fi
else
  log "  App icon row not reachable by scrolling"
fi
sleep 4
adb exec-out screencap -p > shots/icon_row.png
if alive; then log "  after the icon row: process alive"; else log "  after the icon row: PROCESS DEAD"; fi

if dump_ui /tmp/ui_after.xml; then
  cp /tmp/ui_after.xml shots/ui_after.xml
  python3 - >> "$OUT" <<'PYPY'
import re
xml = open('shots/ui_after.xml', encoding='utf-8', errors='replace').read()
descs, texts = [], []
for m in re.finditer(r'<node[^>]*>', xml):
    node = m.group(0)
    d = re.search(r'content-desc="([^"]*)"', node)
    t = re.search(r'text="([^"]*)"', node)
    if d and d.group(1).strip():
        descs.append(d.group(1).strip())
    if t and t.group(1).strip():
        texts.append(t.group(1).strip())
tiles = ["Coral", "Violet", "Cyan", "Green", "Ink", "Light", "Christmas", "Nyan Cat"]
present = [t for t in tiles if t in descs]
print("  tiles on screen: %d of 8 -> %s" % (len(present), ", ".join(present) if present else "none"))
missing = [t for t in tiles if t not in descs]
if missing:
    print("  tiles missing: %s" % ", ".join(missing))
print("  icon row title on screen: %s" % ("App icon" in texts))
print("  icon row note on screen: %s" % any(t.startswith("Changing this changes the icon") for t in texts))
print("  all tile-like content-descs: %s" % ", ".join(descs))
PYPY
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
