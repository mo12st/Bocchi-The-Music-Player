#!/bin/bash
# The lyric themes, photographed on a device: one shot per theme, taken while a
# word-timed line is mid-wipe, plus the menu, an Arabic line and a line-timed
# file. Every frame is paused at the moment it is taken, so the picture shows
# where the singing actually was rather than wherever the capture landed.
#
#   bash ci/lyric_theme_shots.sh <apk> [api-level-for-the-record]
#
# Expects music/word.mp3, music/arabic.mp3 and music/line.mp3 — see
# ci/make_lyric_fixtures.py, which writes the lyrics into the files themselves.
set -u
P=com.bocchi.player
APK=${1:?usage: lyric_theme_shots.sh <apk> [api]}
API=${2:-unknown}
mkdir -p shots
OUT=shots/lyric_themes.txt
: > "$OUT"
log() { echo "$*" | tee -a "$OUT"; }

log "Lyric theme shots, $(date -u +%FT%TZ), API $API, apk $APK"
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
# API 29 predates READ_MEDIA_AUDIO: the grant that matters here is the storage
# one, and without it Home only ever draws its "Allow access to your music"
# card and the fixtures are never listed. Grant both, then press the card's own
# button in case the grant alone is not enough for the app's own check.
adb shell pm grant $P android.permission.READ_EXTERNAL_STORAGE >/dev/null 2>&1 || true
adb shell pm grant $P android.permission.READ_MEDIA_AUDIO >/dev/null 2>&1 || true
adb shell pm grant $P android.permission.POST_NOTIFICATIONS >/dev/null 2>&1 || true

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

# Prints the centre of the smallest node whose text or content description
# contains $1, ignoring anything above $2 percent of the screen.
tap_node() {
  dump_ui /tmp/ui.xml || return 1
  python3 - "$1" "${2:-0}" "$H" <<'PY'
import sys, re, xml.etree.ElementTree as ET
want = sys.argv[1].lower()
miny = float(sys.argv[2]) / 100.0 * float(sys.argv[3])
root = ET.parse('/tmp/ui.xml').getroot()
best = None
for n in root.iter('node'):
    text = ((n.get('text') or '') + ' ' + (n.get('content-desc') or '')).strip()
    if want not in text.lower():
        continue
    b = [int(v) for v in re.findall(r'\d+', n.get('bounds') or '')]
    if len(b) != 4:
        continue
    cy = (b[1] + b[3]) // 2
    if cy < miny:
        continue
    area = (b[2] - b[0]) * (b[3] - b[1])
    if best is None or area < best[0]:
        best = (area, (b[0] + b[2]) // 2, cy)
if best is None:
    sys.exit(1)
print(best[1], best[2])
PY
}

tap_text() {  # $1 = text, optional $2 = min y percentage
  local xy
  xy=$(tap_node "$1" "${2:-0}") || return 1
  adb shell input tap $xy
  return 0
}

# A track card is a large clickable node wrapping its title, and the title is
# also drawn as a label of its own inside it. Tapping the label does nothing:
# the click belongs to the card, so take the biggest clickable node carrying it.
tap_card() {  # $1 = title
  local xy
  dump_ui /tmp/ui.xml || return 1
  xy=$(python3 ci/card_xy.py "$1") || return 1
  [ -n "$xy" ] || return 1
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

position() {  # playback position in ms, or nothing
  adb shell dumpsys media_session 2>/dev/null | grep -o 'position=[0-9]*' | head -1 | cut -d= -f2
}

playing() {
  adb shell dumpsys media_session 2>/dev/null | grep -q "state=PLAYING\|state=3"
}

wait_playing() {  # $1 = title to tap if nothing is playing
  local i
  ensure_app
  for attempt in 1 2 3; do
    if ! playing; then
      tap_card "$1" >/dev/null 2>&1 || tap_text "$1" >/dev/null 2>&1 || true
      sleep 6
      playing || { tap_text "Library" >/dev/null 2>&1 && sleep 5 && tap_card "$1" >/dev/null 2>&1; }
    fi
    for i in $(seq 1 8); do
      sleep 3
      if playing; then log "  playing: $1"; return 0; fi
    done
  done
  log "  NOT PLAYING: $1"
  return 1
}

# Takes the shot with playback paused mid-line, so the wipe is where the
# singing was at that instant instead of wherever the capture happened to land.
shoot_mid_line() {  # $1 out, $2 line period ms, $3 low, $4 high
  local i p m
  for i in $(seq 1 45); do
    p=$(position)
    if [ -n "${p:-}" ]; then
      m=$((p % $2))
      if [ "$m" -ge "$3" ] && [ "$m" -le "$4" ]; then
        adb shell input keyevent 127 >/dev/null 2>&1  # pause
        sleep 1
        adb exec-out screencap -p > "$1"
        log "  $(basename "$1"): paused at ${p}ms, ${m}ms into the line"
        adb shell input keyevent 126 >/dev/null 2>&1  # play on
        sleep 1
        return 0
      fi
    fi
    sleep 1
  done
  adb exec-out screencap -p > "$1"
  log "  $(basename "$1"): COULD NOT REACH MID-LINE, shot at $(position)ms"
  return 1
}

# The disc sits with the translate disc; the menu it opens lists the five.
pick_theme() {  # $1 = theme label
  if ! tap_text "Lyric theme"; then
    log "  no lyric-theme disc on screen"
    return 1
  fi
  sleep 2
  if ! tap_text "$1"; then
    log "  the menu did not list $1"
    adb shell input keyevent 4 >/dev/null 2>&1
    return 1
  fi
  sleep 2
  log "  picked $1"
  return 0
}

# The app has to be in front before anything is tapped: three blind BACK presses
# walked out of the app on the first attempt, and every tap after that landed on
# the launcher. Only go back while a page this check opened is the one on screen.
ensure_app() {
  if ! adb shell dumpsys window 2>/dev/null | grep -q "mCurrentFocus.*com.bocchi.player"; then
    log "  app not in front, starting it"
    adb shell am start -n $P/com.bocchi.player.MainActivity >/dev/null 2>&1
    wait_for_app || true
    sleep 6
  fi
}

# Lyrics screen for the track whose title is $1, from wherever we are.
lyrics_of() {
  local i
  ensure_app
  for i in 1 2 3; do
    if dump_ui /tmp/ui_here.xml; then
      if grep -q "Lyric theme" /tmp/ui_here.xml || grep -q "Playing from" /tmp/ui_here.xml; then
        adb shell input keyevent 4 >/dev/null 2>&1
        sleep 3
        continue
      fi
    fi
    break
  done
  ensure_app
  if ! playing || ! dump_ui /tmp/ui_home.xml || ! grep -qF "$1" /tmp/ui_home.xml; then
    tap_text "Home" >/dev/null 2>&1 || true
    sleep 4
  fi
  wait_playing "$1" || return 1
  tap_text "$1" 70 >/dev/null 2>&1 || tap_text "$1" >/dev/null 2>&1 || true
  sleep 8
  tap_text "Lyrics" || return 1
  sleep 8
  # The discs sit over the foot of the words and are drawn only while the
  # panel's controls are showing. A tap on the words brings them back, so look
  # for the theme disc itself and tap the panel once if it is not there yet.
  if dump_ui /tmp/ui_lyrics.xml && ! grep -q "Lyric theme" /tmp/ui_lyrics.xml; then
    log "  lyrics panel up, discs not showing; tapping the words"
    adb shell input tap $((W / 2)) $((H * 55 / 100))
    sleep 4
  fi
  if dump_ui /tmp/ui_lyrics.xml; then
    if grep -q "Lyric theme" /tmp/ui_lyrics.xml; then
      return 0
    fi
    log "  on screen instead: $(python3 ci/ui_texts.py /tmp/ui_lyrics.xml | cut -c1-400)"
    return 1
  fi
  return 1
}

# ---- fixtures onto the device ---------------------------------------------

adb shell mkdir -p /sdcard/Music >/dev/null 2>&1 || true
for f in music/word.mp3 music/arabic.mp3 music/line.mp3; do
  if [ -f "$f" ]; then
    adb push "$f" /sdcard/Music/ >/dev/null 2>&1 && log "  pushed $(basename "$f")"
    adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE \
      -d "file:///sdcard/Music/$(basename "$f")" >/dev/null 2>&1 || true
  else
    log "  MISSING FIXTURE: $f"
  fi
done
adb shell content call --uri content://media/ --method scan_volume --arg external_primary >/dev/null 2>&1 || true
sleep 10

# ---- the welcome, without a human ------------------------------------------

# A signed release build cannot be seeded with run-as, but the google_apis
# emulator lets adbd be root: write the preference the skip button writes.
mark_onboarding_done() {
  adb shell am force-stop $P >/dev/null 2>&1 || true
  cat > /tmp/onboarding.xml <<'XML'
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <boolean name="onboarding_complete" value="true" />
</map>
XML
  adb push /tmp/onboarding.xml /data/local/tmp/onboarding.xml >/dev/null 2>&1 || return 1
  adb root >/dev/null 2>&1 && { adb wait-for-device; sleep 3; }
  adb shell "mkdir -p /data/data/$P/shared_prefs" >/dev/null 2>&1 || return 1
  adb shell "cat /data/local/tmp/onboarding.xml > /data/data/$P/shared_prefs/bocchi_settings.xml" >/dev/null 2>&1 || return 1
  ONB_UID=$(adb shell "stat -c %u /data/data/$P" | tr -d '\r')
  adb shell "chown -R $ONB_UID:$ONB_UID /data/data/$P/shared_prefs" >/dev/null 2>&1 || true
  adb shell "chmod 660 /data/data/$P/shared_prefs/bocchi_settings.xml" >/dev/null 2>&1 || true
  adb shell "cat /data/data/$P/shared_prefs/bocchi_settings.xml" 2>/dev/null | grep -q onboarding_complete
}

if mark_onboarding_done; then
  log "  onboarding: preference written"
else
  log "  onboarding: preference route failed, walking the welcome"
  adb shell am start -n $P/com.bocchi.player.MainActivity >/dev/null 2>&1
  sleep 15
  for i in 1 2 3; do
    if dump_ui /tmp/ui_onb.xml && grep -q "What should we call you" /tmp/ui_onb.xml; then
      adb shell input tap $((W / 2)) $((H * 78 / 100))
      sleep 1
      adb shell input text "Bocchi"
      sleep 1
      adb shell input keyevent 66
      sleep 4
    fi
    tap_text "Skip, use my own" >/dev/null 2>&1 && { log "  onboarding: skipped sign-in"; break; }
    sleep 3
  done
fi

adb logcat -c
adb shell am force-stop $P >/dev/null 2>&1 || true
adb shell am start -n $P/com.bocchi.player.MainActivity >/dev/null 2>&1
wait_for_app || true
sleep 10
adb exec-out screencap -p > shots/00_home.png

# The library card, if the app still wants the permission pressed.
if dump_ui /tmp/ui_perm.xml && grep -q "Allow access" /tmp/ui_perm.xml; then
  tap_text "Allow access" >/dev/null 2>&1 || true
  sleep 3
  for t in "Allow" "While using the app" "OK"; do
    tap_text "$t" >/dev/null 2>&1 && { log "  granted the music permission from the system dialog"; break; }
  done
  sleep 5
  adb exec-out screencap -p > shots/00b_after_permission.png
fi

# ---- the theme shots, with the preference written directly ------------------
#
# The disc is one control on one page; a check that can only reach a theme
# through it turns a missing control into five missing verdicts. The theme is a
# stored value, so write the store the app reads (bocchi_settings.xml,
# lyrics_style = the enum name) and relaunch. The disc is photographed on its
# own, below, and whether it is there is recorded rather than worked around.
set_theme() {  # $1 = enum name
  adb shell am force-stop $P >/dev/null 2>&1 || true
  cat > /tmp/prefs.xml <<XML
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <boolean name="onboarding_complete" value="true" />
    <string name="lyrics_style">$1</string>
</map>
XML
  adb push /tmp/prefs.xml /data/local/tmp/prefs.xml >/dev/null 2>&1 || return 1
  adb shell "cat /data/local/tmp/prefs.xml > /data/data/$P/shared_prefs/bocchi_settings.xml" >/dev/null 2>&1 || return 1
  local uid
  uid=$(adb shell "stat -c %u /data/data/$P" | tr -d '\r')
  adb shell "chown -R $uid:$uid /data/data/$P/shared_prefs" >/dev/null 2>&1 || true
  adb shell "chmod 660 /data/data/$P/shared_prefs/bocchi_settings.xml" >/dev/null 2>&1 || true
  return 0
}

# The disc, on its own: is it among the controls at all?
lyrics_of "Word Timing" || log "  could not reach the lyrics screen for Word Timing"
adb exec-out screencap -p > shots/01_lyrics_word.png
if tap_text "Lyric theme"; then
  sleep 3
  adb exec-out screencap -p > shots/02_theme_menu.png
  if dump_ui shots/ui_theme_menu.xml; then
    for t in Classic Neon Ember Ink Aurora; do
      if grep -q "text=\"$t\"" shots/ui_theme_menu.xml; then
        log "  menu lists: $t"
      else
        log "  menu MISSING: $t"
      fi
    done
  fi
  adb shell input keyevent 4 >/dev/null 2>&1
  sleep 2
else
  log "  DISC NOT FOUND: the controls were up and the theme disc was not among them"
fi

for theme in CLASSIC NEON EMBER INK AURORA; do
  lower=$(echo "$theme" | tr 'A-Z' 'a-z')
  set_theme "$theme" || { log "  could not write the $theme preference"; continue; }
  adb shell am start -n $P/com.bocchi.player.MainActivity >/dev/null 2>&1
  wait_for_app || true
  sleep 8
  if ! lyrics_of "Word Timing"; then
    log "  $theme: could not reach the lyrics panel"
    adb exec-out screencap -p > "shots/theme_${lower}_unreached.png"
    continue
  fi
  shoot_mid_line "shots/theme_${lower}.png" 8000 3000 5500
  adb shell am force-stop $P >/dev/null 2>&1 || true
  sleep 2
  set_theme "$theme"
  adb shell am start -n $P/com.bocchi.player.MainActivity >/dev/null 2>&1
  wait_for_app || true
  sleep 6
done

# ---- the Arabic line, and a file with no word timings ----------------------

if set_theme NEON; then
  adb shell am start -n $P/com.bocchi.player.MainActivity >/dev/null 2>&1
  wait_for_app || true
  sleep 8
fi
if lyrics_of "Arabic Line"; then
  shoot_mid_line shots/03_arabic_neon.png 30000 7000 22000
else
  log "  could not reach the lyrics screen for Arabic Line"
fi

if set_theme NEON; then
  adb shell am start -n $P/com.bocchi.player.MainActivity >/dev/null 2>&1
  wait_for_app || true
  sleep 8
fi
if lyrics_of "Line Timing"; then
  shoot_mid_line shots/04_line_bar_neon.png 8000 3000 5500
else
  log "  could not reach the lyrics screen for Line Timing"
fi

# ---- the record ------------------------------------------------------------

adb logcat -d > shots/logcat.txt
adb logcat -d | grep -E "EmbeddedLyrics" | tail -20 > shots/lyrics_source.txt || true
if grep -q 'FATAL EXCEPTION' shots/logcat.txt; then
  log "  FATAL EXCEPTION in logcat:"
  grep -A6 'FATAL EXCEPTION' shots/logcat.txt | head -20 | tee -a "$OUT"
else
  log "  no FATAL EXCEPTION in logcat"
fi
log "  shots taken:"
for f in shots/*.png; do log "    $f  $(stat -c %s "$f") bytes"; done
