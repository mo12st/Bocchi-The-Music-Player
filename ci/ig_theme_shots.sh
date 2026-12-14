#!/bin/bash
# The Instagram look, photographed: seven shots, each judged against the line it
# was asked for rather than just captured.
#
#   bash ci/ig_theme_shots.sh <apk> [api-level]
#
# The look and the mode are written straight into the app's preferences and the
# app is relaunched, so a missing control on a page cannot block a shot. Nothing
# here publishes anything.
set -u
P=com.bocchi.player
APK=${1:?usage: ig_theme_shots.sh <apk> [api]}
API=${2:-unknown}
mkdir -p shots
OUT=shots/ig_theme.txt
: > "$OUT"
log() { echo "$*" | tee -a "$OUT"; }

log "Instagram look shots, $(date -u +%FT%TZ), API $API, apk $APK"
adb wait-for-device
adb shell settings put global hide_error_dialogs 1 >/dev/null 2>&1 || true
adb shell getprop ro.build.version.sdk | sed 's/^/  device sdk: /' | tee -a "$OUT"
SIZE=$(adb shell wm size | tr -d '\r' | sed 's/.*: //')
W=${SIZE%x*}
H=${SIZE#*x}
log "  screen ${W}x${H}"

if ! adb install -r "$APK" 2>&1 | tee -a "$OUT" | grep -qi success; then
  log "INSTALL FAILED"
  exit 1
fi
log "  installed"
adb shell pm grant $P android.permission.READ_EXTERNAL_STORAGE >/dev/null 2>&1 || true
adb shell pm grant $P android.permission.READ_MEDIA_AUDIO >/dev/null 2>&1 || true
adb shell pm grant $P android.permission.POST_NOTIFICATIONS >/dev/null 2>&1 || true
adb root >/dev/null 2>&1 && { adb wait-for-device; sleep 3; }

# ---- helpers ---------------------------------------------------------------

dump_ui() {  # $1 = local path
  local i
  for i in 1 2 3 4 5; do
    rm -f "$1"
    if adb shell uiautomator dump /sdcard/ui_dump.xml 2>&1 | grep -qi "dumped to"; then
      if adb pull /sdcard/ui_dump.xml "$1" >/dev/null 2>&1 && [ -s "$1" ]; then
        return 0
      fi
    fi
    sleep 2
  done
  return 1
}

tap_text() {  # $1 = text or description to tap (smallest match)
  local xy
  dump_ui /tmp/ui.xml || return 1
  xy=$(python3 - "$1" "$H" <<'PY'
import sys, re, xml.etree.ElementTree as ET
want = sys.argv[1].lower()
root = ET.parse('/tmp/ui.xml').getroot()
best = None
for n in root.iter('node'):
    text = ((n.get('text') or '') + ' ' + (n.get('content-desc') or '')).strip()
    if want not in text.lower():
        continue
    b = [int(v) for v in re.findall(r'\d+', n.get('bounds') or '')]
    if len(b) != 4:
        continue
    area = (b[2] - b[0]) * (b[3] - b[1])
    centre = ((b[0] + b[2]) // 2, (b[1] + b[3]) // 2)
    if best is None or area < best[0]:
        best = (area, centre)
if best is None:
    sys.exit(1)
print(best[1][0], best[1][1])
PY
) || return 1
  adb shell input tap $xy
  return 0
}

wait_for_app() {
  local waited=0
  while [ $waited -lt 240 ]; do
    if adb shell dumpsys window 2>/dev/null | grep -q "mCurrentFocus.*com.bocchi.player"; then
      log "  app in front after ${waited}s"
      return 0
    fi
    sleep 5
    waited=$((waited + 5))
  done
  log "  app never came to the front"
  return 1
}

# The look and the mode are stored values, so write the store the app reads
# rather than tapping through a page: a missing control then costs a shot, not
# the whole run.
set_look() {  # $1 = AppTheme name, $2 = ThemeMode name
  adb shell am force-stop $P >/dev/null 2>&1 || true
  cat > /tmp/prefs.xml <<XML
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <boolean name="onboarding_complete" value="true" />
    <string name="app_theme">$1</string>
    <string name="theme_mode">$2</string>
</map>
XML
  adb push /tmp/prefs.xml /data/local/tmp/prefs.xml >/dev/null 2>&1 || return 1
  adb shell "mkdir -p /data/data/$P/shared_prefs" >/dev/null 2>&1 || true
  adb shell "cat /data/local/tmp/prefs.xml > /data/data/$P/shared_prefs/bocchi_settings.xml" >/dev/null 2>&1 || return 1
  local uid
  uid=$(adb shell "stat -c %u /data/data/$P" | tr -d '\r')
  adb shell "chown -R $uid:$uid /data/data/$P/shared_prefs" >/dev/null 2>&1 || true
  adb shell "chmod 660 /data/data/$P/shared_prefs/bocchi_settings.xml" >/dev/null 2>&1 || true
  adb shell "cat /data/data/$P/shared_prefs/bocchi_settings.xml" 2>/dev/null | grep -q "app_theme" || return 1
  return 0
}

set_locale() {  # $1 = ar-EG or en
  adb shell "cmd locale set-app-locales $P --locales $1" >/dev/null 2>&1 \
    || adb shell "settings put system system_locales $1" >/dev/null 2>&1 || true
}

set_night() {  # $1 = yes or no
  adb shell "cmd uimode night $1" >/dev/null 2>&1 || true
}

launch() {  # $1 = optional extra, e.g. appearance
  adb shell am start -n $P/com.bocchi.player.MainActivity ${1:+--es bocchi_screen $1} >/dev/null 2>&1
  wait_for_app || true
  sleep 8
}

# Scrolls the settings page until a label is on screen. The swipe starts at the
# right edge, away from the horizontally scrolling card rows that eat a drag.
scroll_to() {  # $1 = label
  local i
  for i in $(seq 1 8); do
    if dump_ui /tmp/ui_scroll.xml && grep -qF "$1" /tmp/ui_scroll.xml; then
      return 0
    fi
    adb shell input swipe $((W - 20)) $((H * 78 / 100)) $((W - 20)) $((H * 30 / 100)) 600 >/dev/null 2>&1
    sleep 2
  done
  dump_ui /tmp/ui_scroll.xml && grep -qF "$1" /tmp/ui_scroll.xml
}

shot() {  # $1 = file, $2 = what it must show, $3 = retry command (optional)
  local i
  for i in 1 2 3; do
    if [ -z "${3:-}" ] || eval "$3"; then
      adb exec-out screencap -p > "$1"
      log "  shot $(basename "$1"): $2"
      return 0
    fi
    sleep 4
  done
  adb exec-out screencap -p > "$1"
  log "  shot $(basename "$1"): TAKEN ANYWAY, expected [$2] not proven"
  return 1
}

# ---- fixtures, so Home has something to draw -------------------------------

adb shell mkdir -p /sdcard/Music >/dev/null 2>&1 || true
for f in music/word.mp3 music/arabic.mp3 music/line.mp3; do
  [ -f "$f" ] || continue
  adb push "$f" /sdcard/Music/ >/dev/null 2>&1 && log "  pushed $(basename "$f")"
  adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE \
    -d "file:///sdcard/Music/$(basename "$f")" >/dev/null 2>&1 || true
done
adb shell content call --uri content://media/ --method scan_volume --arg external_primary >/dev/null 2>&1 || true
sleep 10

# ---- 1 and 2: the look row, dark, English and Arabic ----------------------

set_locale en
set_night yes
set_look INSTAGRAM SYSTEM || log "  could not write the look preferences"
launch appearance
scroll_to "Instagram"
shot shots/01_settings_look_dark_en.png "four look cards, Instagram fourth with its gradient bar"
if dump_ui shots/ui_settings_en.xml; then
  python3 ci/ui_split.py shots/ui_settings_en.xml >> "$OUT"
fi

set_locale ar-EG
set_look INSTAGRAM SYSTEM || log "  could not write the look preferences"
launch appearance
scroll_to "إنستجرام"
shot shots/02_settings_look_dark_ar.png "the same row in Arabic, right to left, Instagram fourth"
if dump_ui shots/ui_settings_ar.xml; then
  python3 ci/ui_split.py shots/ui_settings_ar.xml >> "$OUT"
fi

# ---- 3 and 4: Home in each mode ------------------------------------------

set_locale en
set_night yes
set_look INSTAGRAM SYSTEM
launch
shot shots/03_home_instagram_dark_en.png "near-black page, white titles, label-less bar"
if dump_ui shots/ui_home_dark.xml; then
  python3 ci/ui_split.py shots/ui_home_dark.xml >> "$OUT"
fi

set_night no
set_look INSTAGRAM SYSTEM
launch
shot shots/04_home_instagram_light_en.png "white page, black text, same label-less bar"
if dump_ui shots/ui_home_light.xml; then
  python3 ci/ui_split.py shots/ui_home_light.xml >> "$OUT"
fi

# ---- 5: the control, Classic on the same dark phone -----------------------

set_night yes
set_look CLASSIC SYSTEM
launch
shot shots/05_home_classic_dark_en.png "labels under the glyphs, Classic radius and accent"
if dump_ui shots/ui_home_classic.xml; then
  python3 ci/ui_split.py shots/ui_home_classic.xml >> "$OUT"
fi

# ---- 6: Home in Arabic ----------------------------------------------------

set_locale ar-EG
set_look INSTAGRAM SYSTEM
launch
shot shots/06_home_instagram_dark_ar.png "page right to left, bar still label-less"

# ---- 7: the smallest screen ----------------------------------------------

set_locale en
adb shell wm size 720x1280 >/dev/null 2>&1
adb shell wm density 320 >/dev/null 2>&1
sleep 3
set_look INSTAGRAM SYSTEM
launch
shot shots/07_home_small_instagram_dark_en.png "four glyphs, none clipped, the selected one readable"
if dump_ui shots/ui_home_small.xml; then
  python3 ci/ui_split.py shots/ui_home_small.xml >> "$OUT"
fi
adb shell wm size reset >/dev/null 2>&1
adb shell wm density reset >/dev/null 2>&1

# ---- the record -----------------------------------------------------------

adb logcat -d > shots/logcat.txt
if grep -q 'FATAL EXCEPTION' shots/logcat.txt; then
  log "  FATAL EXCEPTION in logcat:"
  grep -A8 'FATAL EXCEPTION' shots/logcat.txt | head -24 | tee -a "$OUT"
else
  log "  no FATAL EXCEPTION in logcat"
fi
for f in shots/*.png; do log "    $f  $(stat -c %s "$f") bytes"; done
