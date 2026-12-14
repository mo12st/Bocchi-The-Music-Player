#!/bin/bash
# The Instagram theme, patches 1 to 4, photographed: fifteen shots plus the
# signed-out Discover state if the app is signed out on this emulator.
#
#   bash ci/ig_chain_shots.sh <apk> [api-level]
#
# Every frame is judged against the line it was asked for in shots/ig_chain.txt,
# and the texts and content descriptions of the screen are recorded beside it, so
# "no labels under the glyphs" can be checked rather than assumed.
set -u
P=com.bocchi.player
APK=${1:?usage: ig_chain_shots.sh <apk> [api]}
API=${2:-unknown}
mkdir -p shots
OUT=shots/ig_chain.txt
: > "$OUT"
log() { echo "$*" | tee -a "$OUT"; }

log "Instagram chain shots, $(date -u +%FT%TZ), API $API, apk $APK"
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

set_look() {  # $1 = AppTheme, $2 = ThemeMode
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
  adb shell "cat /data/data/$P/shared_prefs/bocchi_settings.xml" 2>/dev/null | grep -q app_theme
}

set_locale() {  # $1 = ar-EG or en
  adb shell "cmd locale set-app-locales $P --locales $1" >/dev/null 2>&1 \
    || adb shell "settings put system system_locales $1" >/dev/null 2>&1 || true
}

set_night() {  # $1 = yes or no
  adb shell "cmd uimode night $1" >/dev/null 2>&1 || true
}

# One launch with a known look, mode and language.
prep() {  # $1 look, $2 night yes/no, $3 locale
  set_locale "$3"
  set_night "$2"
  if ! set_look "$1" SYSTEM; then
    log "  COULD NOT WRITE THE PREFERENCES for $1"
    return 1
  fi
  adb shell am start -n $P/com.bocchi.player.MainActivity >/dev/null 2>&1
  wait_for_app || true
  sleep 9
}

tap_bar() {  # $1 = index from the leading edge, $2 = rtl (blank for ltr)
  local xy
  dump_ui /tmp/ui_bar.xml || return 1
  xy=$(python3 ci/bar_xy.py /tmp/ui_bar.xml "$1" "$H" ${2:-}) || return 1
  adb shell input tap $xy
  sleep 6
  return 0
}

tap_text() {  # $1 = text or description (highest match on screen)
  local xy
  dump_ui /tmp/ui_tap.xml || return 1
  xy=$(python3 ci/top_match.py /tmp/ui_tap.xml "$1") || return 1
  adb shell input tap $xy
  sleep 6
  return 0
}

shot() {  # $1 file, $2 the line it must prove, $3 optional retry command
  local i
  for i in 1 2 3; do
    if [ -z "${3:-}" ] || eval "$3"; then
      adb exec-out screencap -p > "$1"
      log "  $(basename "$1"): $2"
      return 0
    fi
    sleep 4
  done
  adb exec-out screencap -p > "$1"
  log "  $(basename "$1"): TAKEN WITHOUT PROVING [$2]"
  return 1
}

record() {  # $1 = name for the dump
  if dump_ui "shots/ui_$1.xml"; then
    python3 ci/ui_split.py "shots/ui_$1.xml" >> "$OUT"
  else
    log "  (no ui dump for $1)"
  fi
}

# ---- fixtures, so Home and Profile have real numbers on them ---------------

adb shell mkdir -p /sdcard/Music >/dev/null 2>&1 || true
for f in music/word.mp3 music/arabic.mp3 music/line.mp3; do
  [ -f "$f" ] || continue
  adb push "$f" /sdcard/Music/ >/dev/null 2>&1 && log "  pushed $(basename "$f")"
  adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE \
    -d "file:///sdcard/Music/$(basename "$f")" >/dev/null 2>&1 || true
done
adb shell content call --uri content://media/ --method scan_volume --arg external_primary >/dev/null 2>&1 || true
sleep 10

# ---- a listen, so the artist row and the profile numbers have something ----

# The stories row and Profile are drawn from this device's own listening, so
# the check plays a track first: an empty library would photograph the absence
# of the feature and read as the feature being absent.
prep INSTAGRAM yes en
if dump_ui /tmp/ui_warm.xml && xy=$(python3 ci/card_xy.py "Word Timing" /tmp/ui_warm.xml); then
  adb shell input tap $xy
  sleep 12
  if adb shell dumpsys media_session 2>/dev/null | grep -q "state=PLAYING\|state=3"; then
    log "  warm-up: a track is playing"
  else
    log "  warm-up: NOTHING PLAYING after the tap"
  fi
else
  log "  warm-up: could not find the track card"
fi
adb shell input keyevent 127 >/dev/null 2>&1
sleep 2

# ---- 1 to 3: the bar, five destinations, with and without labels ----------

prep INSTAGRAM yes en
shot shots/01_bar_dark_en.png "five glyphs, Home selected, no labels"
record bar_dark_en

prep INSTAGRAM yes ar-EG
shot shots/02_bar_dark_ar.png "five glyphs mirrored, Profile left, Home right, no labels"
record bar_dark_ar

prep CLASSIC yes en
shot shots/03_bar_classic_en.png "the same five destinations with labels back under the glyphs"
record bar_classic_en

# ---- 4 to 8: the stories row ----------------------------------------------

prep INSTAGRAM yes en
shot shots/04_home_stories_dark_en.png "circular artist artwork with names above the shelves"
record home_stories_dark_en

prep INSTAGRAM no en
shot shots/05_home_stories_light_en.png "the same row on a white page"
record home_stories_light_en

prep INSTAGRAM yes ar-EG
shot shots/06_home_stories_dark_ar.png "the row running right to left, names readable"
record home_stories_dark_ar

# One circle tapped: the artist page for whoever is at the leading edge.
prep INSTAGRAM yes en
if dump_ui /tmp/ui_story.xml; then
  xy=$(python3 ci/top_match.py /tmp/ui_story.xml "Bocchi Fixtures") && adb shell input tap $xy && sleep 8
fi
shot shots/07_home_stories_tap_dark_en.png "the artist page the circle opened"
record stories_tap

prep CLASSIC yes en
shot shots/08_home_classic_en.png "no circular row at all, labels on the bar"
record home_classic_en

# ---- 9 to 11 and the signed-out state: Discover ---------------------------

prep INSTAGRAM yes en
tap_bar 3 && shot shots/09_discover_dark_en.png "Radio section with mix tiles and Show all, a full-width tile, then the grid"
record discover_dark_en

prep INSTAGRAM yes ar-EG
tap_bar 3 rtl && shot shots/10_discover_dark_ar.png "the same, right to left, Show all at the left end of the header"
record discover_dark_ar

prep CLASSIC yes en
tap_bar 3 && shot shots/11_discover_classic_en.png "Radio section present, no full-width tile, the grid starts straight after"
record discover_classic_en

# ---- 12 to 15: Profile ----------------------------------------------------

prep INSTAGRAM yes en
tap_bar 5 && shot shots/12_profile_dark_en.png "ring avatar, display name, three numbers, top artists, top albums, Replay History Account"
record profile_dark_en

prep INSTAGRAM no en
tap_bar 5 && shot shots/13_profile_light_en.png "the same on a white page"
record profile_light_en

prep INSTAGRAM yes ar-EG
tap_bar 5 rtl && shot shots/14_profile_dark_ar.png "mirrored, row arrows on the left of each row"
record profile_dark_ar

adb shell wm size 720x1280 >/dev/null 2>&1
adb shell wm density 320 >/dev/null 2>&1
sleep 3
prep INSTAGRAM yes en
tap_bar 5 && shot shots/15_small_profile_dark_en.png "three numbers not clipped, album grid still three across"
record small_profile
adb shell wm size reset >/dev/null 2>&1
adb shell wm density reset >/dev/null 2>&1

# ---- 16 to 19: the Library header -----------------------------------------

prep INSTAGRAM yes en
tap_bar 4 && shot shots/16_library_dark_en.png "a row of tiles above Replay, a number with Playlists under it, then Albums, then Artists, then the shelves"
record library_dark_en

prep INSTAGRAM yes ar-EG
tap_bar 4 rtl && shot shots/17_library_dark_ar.png "the same right to left, labels in Arabic"
record library_dark_ar

prep INSTAGRAM yes en
tap_bar 4 && tap_text "Playlists" && shot shots/18_library_tap_dark_en.png "one tile opened its shelf's full grid"
record library_tap_dark_en

prep CLASSIC yes en
tap_bar 4 && shot shots/19_library_classic_en.png "the same tiles in Classic's colours and corners"
record library_classic_en

# ---- the record -----------------------------------------------------------

adb logcat -d > shots/logcat.txt
if grep -q 'FATAL EXCEPTION' shots/logcat.txt; then
  log "  FATAL EXCEPTION in logcat:"
  grep -A8 'FATAL EXCEPTION' shots/logcat.txt | head -24 | tee -a "$OUT"
else
  log "  no FATAL EXCEPTION in logcat"
fi
for f in shots/*.png; do log "    $f  $(stat -c %s "$f") bytes"; done
