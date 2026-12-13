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

dump_ui() {  # $1 = local path
  adb shell rm -f /sdcard/ui.xml >/dev/null 2>&1 || true
  if adb shell uiautomator dump /sdcard/ui.xml 2>&1 | grep -qi "dumped to"; then
    adb pull /sdcard/ui.xml "$1" >/dev/null 2>&1 && [ -s "$1" ]
  else
    return 1
  fi
}

# locate <label>: prints "x y" of the first node whose text or content-desc is
# exactly the label. Fails when the node is not in the tree.
locate() {  # $1 = exact label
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

# The name field on the first-run page carries no text, only the EditText class.
locate_edit() {
  dump_ui /tmp/ui.xml || return 1
  python3 - <<'PYPY'
import re
xml = open('/tmp/ui.xml', encoding='utf-8', errors='replace').read()
for m in re.finditer(r'<node[^>]*>', xml):
    node = m.group(0)
    if 'android.widget.EditText' not in node:
        continue
    b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node)
    if not b:
        continue
    x1, y1, x2, y2 = map(int, b.groups())
    print((x1 + x2) // 2, (y1 + y2) // 2)
    break
PYPY
}

adb logcat -c
adb shell am force-stop $P

# A fresh install opens on the first-run pages, and they are drawn over
# everything: the appearance page composes behind them but nothing on it can be
# photographed. Name the app and skip the sign-in so the pages after it are on
# the glass.
adb shell am start -n $P/com.bocchi.player.MainActivity >/dev/null 2>&1
sleep 15
if xy=$(locate_edit); then
  adb shell input tap $xy
  sleep 2
  adb shell input text "Bocchi"
  sleep 2
  # Enter is the field's onDone, which is the Next button.
  adb shell input keyevent 66
  sleep 4
  log "  onboarding: typed a name and pressed Next"
fi
if xy=$(locate "Skip, use my own files"); then
  adb shell input tap $xy
  sleep 6
  log "  onboarding: skipped the sign-in"
fi
sleep 4
adb exec-out screencap -p > shots/onboarding_done.png
if dump_ui /tmp/ui_onb.xml && grep -q 'What should we call you' /tmp/ui_onb.xml; then
  log "  ONBOARDING STILL ON SCREEN, the pages behind it cannot be checked"
else
  log "  onboarding cleared"
fi

# The appearance page is where the app theme row and the icon row live, and it
# is reachable by an intent extra the release build honours.
adb shell am force-stop $P
adb shell am start -n $P/com.bocchi.player.MainActivity --es bocchi_screen appearance >/dev/null 2>&1
sleep 20
adb exec-out screencap -p > shots/appearance_page.png
if alive; then log "  appearance page: process alive"; else log "  appearance page: PROCESS DEAD"; fi
if dump_ui /tmp/ui_ap.xml; then
  cp /tmp/ui_ap.xml shots/ui_appearance.xml
  if grep -q 'text="Appearance"' shots/ui_appearance.xml; then
    log "  appearance page heading on screen"
  else
    log "  no Appearance heading on screen, the extra did not land"
  fi
fi

# The icon row sits below the fold on the appearance page, and a drag on that
# page did not move it: ten swipes left the tree byte-identical. The main
# Settings page searches every category at once, so typing "icon" into its
# field lays out the rows that answer, the icon row among them, near the top.
adb shell am force-stop $P
adb shell am start -n $P/com.bocchi.player.MainActivity --es bocchi_screen settings >/dev/null 2>&1
sleep 20
adb exec-out screencap -p > shots/settings_page.png
if alive; then log "  settings page: process alive"; else log "  settings page: PROCESS DEAD"; fi
if xy=$(locate_edit); then
  adb shell input tap $xy
  sleep 2
  adb shell input text "icon"
  sleep 6
  log "  typed icon into the settings search field"
else
  log "  no search field on the settings page"
fi
adb exec-out screencap -p > shots/icon_row.png
if alive; then log "  after the search: process alive"; else log "  after the search: PROCESS DEAD"; fi

if ! locate "App icon" >/dev/null; then
  for i in 1 2 3 4 5; do
    adb shell input swipe 540 1900 540 700 800 >/dev/null 2>&1
    sleep 2
    locate "App icon" >/dev/null && break
  done
fi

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
print("  every content-desc on the glass: %s" % ", ".join(descs))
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
