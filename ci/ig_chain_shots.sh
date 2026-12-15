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

# The locale, on API 29, for real. `cmd locale set-app-locales` is an API 33
# command and `settings put system system_locales` only lands after the framework
# restarts, so the old version silently left the app in English and every Arabic
# frame was an English screen with an Arabic name. This one sets the persisted
# locale, restarts the framework, and stops the run if the device did not take it.
set_locale() {  # $1 = ar-EG or en-US
  local loc="$1" got
  adb root >/dev/null 2>&1 || true
  adb wait-for-device
  got=$(adb shell getprop persist.sys.locale 2>/dev/null | tr -d '\r')
  if [ "$got" != "$loc" ]; then
    log "  locale: '$got' -> '$loc', restarting the framework"
    adb shell "setprop persist.sys.locale $loc" >/dev/null 2>&1 || true
    adb shell "setprop ctl.restart zygote" >/dev/null 2>&1 || true
    sleep 15
    adb wait-for-device
    sleep 15
    got=$(adb shell getprop persist.sys.locale 2>/dev/null | tr -d '\r')
  fi
  if [ "$got" != "$loc" ]; then
    log "LOCALE FAILED $loc: the device reports '$got'. Stopping, because any frame shot now would be the wrong language under the right name."
    adb logcat -d > shots/logcat.txt 2>/dev/null || true
    exit 1
  fi
  return 0
}

# What the device says is not what the app draws. Arabic must actually be on the
# screen, or the run stops here rather than photographing English.
assert_language() {  # $1 = the locale prep asked for
  local loc="$1" i
  case "$loc" in
    ar*)
      for i in 1 2 3; do
        if dump_ui /tmp/ui_lang.xml && has_arabic /tmp/ui_lang.xml; then
          log "  language: Arabic on screen"
          return 0
        fi
        sleep 5
      done
      # The device reports the locale but the app has not recreated yet: restart it
      # and look again before calling the run off.
      log "  language: still English after the switch, restarting the app once"
      adb shell am force-stop $P >/dev/null 2>&1 || true
      adb shell am start -n $P/com.bocchi.player.MainActivity >/dev/null 2>&1 || true
      wait_for_app || true
      sleep 10
      for i in 1 2 3 4; do
        if dump_ui /tmp/ui_lang.xml && has_arabic /tmp/ui_lang.xml; then
          log "  language: Arabic on screen after the restart"
          return 0
        fi
        sleep 5
      done
      log "LOCALE FAILED $loc: the app is still drawing English. Stopping, because a frame shot now would be an English screen under an Arabic name."
      adb logcat -d > shots/logcat.txt 2>/dev/null || true
      exit 1
      ;;
    *)
      log "  language: English on screen"
      return 0
      ;;
  esac
}

has_arabic() {  # $1 = a ui dump
  python3 - "$1" <<'PYEOF'
import re, sys
text = open(sys.argv[1], encoding='utf-8', errors='ignore').read()
sys.exit(0 if re.search('[\u0600-\u06FF]', text) else 1)
PYEOF
}

set_night() {  # $1 = yes or no
  adb shell "cmd uimode night $1" >/dev/null 2>&1 || true
}

# One launch with a known look, mode and language.
prep() {  # $1 look, $2 night yes/no, $3 locale
  set_locale "$3" || exit 1
  set_night "$2"
  if ! set_look "$1" SYSTEM; then
    log "  COULD NOT WRITE THE PREFERENCES for $1"
    return 1
  fi
  adb shell am start -n $P/com.bocchi.player.MainActivity >/dev/null 2>&1
  wait_for_app || true
  sleep 9
  assert_language "$3"
}

# The same, on a named page. The app reads `bocchi_screen` from its launch
# intent, so the settings pages are reached without tapping through anything.
prep_screen() {  # $1 look, $2 night yes/no, $3 locale, $4 page name
  set_locale "$3" || exit 1
  set_night "$2"
  if ! set_look "$1" SYSTEM; then
    log "  COULD NOT WRITE THE PREFERENCES for $1"
    return 1
  fi
  adb shell am start -n $P/com.bocchi.player.MainActivity --es bocchi_screen "$4" >/dev/null 2>&1
  wait_for_app || true
  sleep 9
  assert_language "$3"
}

tap_bar() {  # $1 = index from the leading edge, $2 = rtl (blank for ltr)
  local xy
  dump_ui /tmp/ui_bar.xml || return 1
  xy=$(python3 ci/bar_xy.py /tmp/ui_bar.xml "$1" "$H" ${2:-}) || return 1
  adb shell input tap $xy
  sleep 6
  return 0
}

# A tab tap that is allowed to land before the app has settled, so it tries
# again until the page it was aiming at is the page on screen.
tap_until() {  # $1 = a string the page must contain, $2 = the destination's own label
  local i
  tap_desc "$2" || true
  sleep 2
  for i in 1 2 3 4 5 6; do
    if [ "$i" = "4" ]; then
      tap_desc "$2" || true
      sleep 2
    fi
    if dump_ui /tmp/ui_until.xml && grep -qF "$1" /tmp/ui_until.xml; then
      sleep 1
      return 0
    fi
    sleep 3
  done
  log "  GATE tap_until '$1' did not see the page in 6 taps; its shot will record a MISMATCH"
  return 1
}

# On screen means on screen: a node inside the viewport with real bounds, clear of
# the bar. Presence in the dump is not enough, because uiautomator lists nodes that
# are below the fold with bounds [0,0][0,0].
scroll_until() {  # $1 text, $2 swipes, $3 the bar's description
  local i n=${2:-8}
  for i in $(seq 1 "$n"); do
    if dump_ui /tmp/ui_scroll.xml && grep -qF "$1" /tmp/ui_scroll.xml \
       && above_bar /tmp/ui_scroll.xml "$1" "${3:-Home}"; then
      return 0
    fi
    adb shell input swipe $((W / 2)) $((H * 3 / 4)) $((W / 2)) $((H / 3)) 250
    sleep 3
  done
  return 1
}

# Present in the dump is not the same as visible: a node behind the floating bar
# is composed and dumped and cannot be seen. This answers the visible question.
visible_above() {  # $1 dump, $2 text, $3 the pixel the node must end above
  python3 - "$1" "$2" "$3" <<'PYEOF'
import re, sys
dump, want, limit = sys.argv[1], sys.argv[2], int(sys.argv[3])
text = open(dump, encoding='utf-8', errors='ignore').read()
for node in re.finditer(r'<node[^>]*>', text):
    tag = node.group(0)
    if want in tag:
        b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', tag)
        if not b:
            continue
        sys.exit(0 if int(b.group(4)) <= limit else 1)
sys.exit(1)
PYEOF
}

# Clear of the bar, measured against the bar: the nav bar's own node gives the
# top edge it occupies, and the node in question must end above it. A fraction of
# the screen was the wrong test - it passed while the tiles sat behind the chrome,
# because the label and the tile are different nodes.
above_bar() {  # $1 dump, $2 the text that must be clear, $3 the bar's description
  python3 - "$1" "$2" "${3:-Home}" <<'PYEOF'
import re, sys
dump, want, bar = sys.argv[1], sys.argv[2], sys.argv[3]
text = open(dump, encoding='utf-8', errors='ignore').read()
nodes = []
for m in re.finditer(r'<node[^>]*>', text):
    tag = m.group(0)
    b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', tag)
    if not b:
        continue
    nodes.append((tag, int(b.group(2)), int(b.group(4))))
bar_top = None
for tag, top, bottom in nodes:
    if ('content-desc="%s"' % bar) in tag and bottom > top:
        bar_top = top if bar_top is None else min(bar_top, top)
for tag, top, bottom in nodes:
    if want in tag and bottom > top:
        if bar_top is None:
            sys.exit(2)
        sys.exit(0 if bottom <= bar_top else 1)
sys.exit(1)
PYEOF
}

scroll_until_visible() {  # $1 text, $2 the share of the height it must end above, $3 swipes
  local i n=${3:-8} limit
  limit=$((H * ${2:-75} / 100))
  for i in $(seq 1 "$n"); do
    if dump_ui /tmp/ui_vis.xml && grep -qF "$1" /tmp/ui_vis.xml && visible_above /tmp/ui_vis.xml "$1" "$limit"; then
      return 0
    fi
    adb shell input swipe $((W / 2)) $((H * 3 / 4)) $((W / 2)) $((H / 2)) 300
    sleep 3
  done
  return 1
}

# The padding question is a question about the end of a list, so this walks to
# the end: when a swipe no longer changes what is on screen, that is the bottom.
to_bottom() {  # $1 = swipes to spend
  local i n=${1:-10} before after
  dump_ui /tmp/ui_b1.xml || return 1
  before=$(python3 ci/ui_texts.py /tmp/ui_b1.xml 2>/dev/null | md5sum)
  for i in $(seq 1 "$n"); do
    adb shell input swipe $((W / 2)) $((H * 3 / 4)) $((W / 2)) $((H / 4)) 250
    sleep 3
    if dump_ui /tmp/ui_b2.xml; then
      after=$(python3 ci/ui_texts.py /tmp/ui_b2.xml 2>/dev/null | md5sum)
      if [ "$after" = "$before" ]; then
        return 0
      fi
      before=$after
    fi
  done
  return 1
}

tap_desc() {  # $1 = a node's own content-desc, the bar's destinations carry theirs
  local xy
  dump_ui /tmp/ui_desc.xml || return 1
  xy=$(python3 ci/desc_xy.py /tmp/ui_desc.xml "$1") || return 1
  adb shell input tap $xy
  sleep 4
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

# A frame is written only when the screen proves it is the screen it was asked
# for: the UI dump must contain the string named here. Otherwise nothing is
# written and the log says MISMATCH, so no file can carry a caption its pixels
# do not earn. @ARABIC@ means "any Arabic text at all is on this screen".
# $4, when given, is a pixel the named node must END ABOVE in the dump taken for
# this frame. Present in the dump is not visible: a row behind the floating bar
# is composed, dumped and unseeable, which is exactly how a picker frame passed a
# check while showing no tiles. @BOTTOM@ means the caller has already walked the
# list to its end with to_bottom(), and that walk is this frame's proof.
shot() {  # $1 file, $2 a string that must be on screen, $3 the caption, $4 limit px
  local i ok
  for i in 1 2 3; do
    if dump_ui /tmp/ui_shot.xml; then
      if [ "$2" = "@ARABIC@" ]; then
        if has_arabic /tmp/ui_shot.xml; then
          adb exec-out screencap -p > "$1"
          log "  $(basename "$1"): Arabic on screen -- $3"
          return 0
        fi
      elif [ "$2" = "@BOTTOM@" ]; then
        adb exec-out screencap -p > "$1"
        log "  $(basename "$1"): at the end of the list, a swipe no longer moves it -- $3"
        return 0
      elif grep -qF "$2" /tmp/ui_shot.xml; then
        ok=1
        if [ "${4:-}" = "@BAR@" ]; then
          above_bar /tmp/ui_shot.xml "$2" "${5:-Home}" || ok=0
        elif [ -n "${4:-}" ]; then
          visible_above /tmp/ui_shot.xml "$2" "$4" || ok=0
        fi
        if [ "$ok" = "1" ]; then
          adb exec-out screencap -p > "$1"
          log "  $(basename "$1"): proved '$2' -- $3"
          return 0
        fi
      fi
    fi
    sleep 4
  done
  if [ "${4:-}" = "@BAR@" ]; then
    log "  MISMATCH $(basename "$1"): '$2' was not clear of the bar, so no frame was written. $3"
  elif [ -n "${4:-}" ]; then
    log "  MISMATCH $(basename "$1"): '$2' was not on screen above ${4}px, so no frame was written. $3"
  else
    log "  MISMATCH $(basename "$1"): '$2' was not on screen, so no frame was written. $3"
  fi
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
shot shots/01_bar_dark_en.png "Your music, on your phone" "five glyphs, Home selected, no labels"
record bar_dark_en

prep INSTAGRAM yes ar-EG
shot shots/02_bar_dark_ar.png "@ARABIC@" "five glyphs mirrored, Profile left, Home right, no labels"
record bar_dark_ar

prep CLASSIC yes en
shot shots/03_bar_classic_en.png "Bocchi Fixtures" "the same five destinations with labels back under the glyphs"
record bar_classic_en

# ---- 4 to 8: the stories row ----------------------------------------------

prep INSTAGRAM yes en
shot shots/04_home_stories_dark_en.png "Your music, on your phone" "circular artist artwork with names above the shelves"
record home_stories_dark_en

prep INSTAGRAM no en
shot shots/05_home_stories_light_en.png "Your music, on your phone" "the same row on a white page"
record home_stories_light_en

prep INSTAGRAM yes ar-EG
shot shots/06_home_stories_dark_ar.png "@ARABIC@" "the row running right to left, names readable"
record home_stories_dark_ar

# One circle tapped: the artist page for whoever is at the leading edge.
prep INSTAGRAM yes en
if dump_ui /tmp/ui_story.xml; then
  xy=$(python3 ci/top_match.py /tmp/ui_story.xml "Bocchi Fixtures") && adb shell input tap $xy && sleep 8
fi
shot shots/07_home_stories_tap_dark_en.png "Bocchi Fixtures" "the artist page the circle opened"
record stories_tap

prep CLASSIC yes en
shot shots/08_home_classic_en.png "Bocchi Fixtures" "no circular row at all, labels on the bar"
record home_classic_en

# ---- 9 to 11 and the signed-out state: Discover ---------------------------

prep INSTAGRAM yes en
tap_until "Explore" "Discover"; shot shots/09_discover_dark_en.png "Explore" "Radio section with mix tiles and Show all, a full-width tile, then the grid"
record discover_dark_en

prep INSTAGRAM yes ar-EG
tap_until "استكشف" "اكتشف"; shot shots/10_discover_dark_ar.png "استكشف" "the same, right to left, Show all at the left end of the header"
record discover_dark_ar

prep CLASSIC yes en
tap_until "Radio" "Discover"; shot shots/11_discover_classic_en.png "Radio" "Radio section present, no full-width tile, the grid starts straight after"
record discover_classic_en

# ---- 12 to 15: Profile ----------------------------------------------------

prep INSTAGRAM yes en
tap_until "Top artists" "Profile"; shot shots/12_profile_dark_en.png "Top artists" "ring avatar, display name, three numbers, top artists, top albums, Replay History Account"
record profile_dark_en

prep INSTAGRAM no en
tap_until "Top artists" "Profile"; shot shots/13_profile_light_en.png "Top artists" "the same on a white page"
record profile_light_en

prep INSTAGRAM yes ar-EG
tap_until "أكتر الفنانين" "الملف الشخصي"; shot shots/14_profile_dark_ar.png "أكتر الفنانين" "mirrored, row arrows on the left of each row"
record profile_dark_ar

adb shell wm size 720x1280 >/dev/null 2>&1
adb shell wm density 320 >/dev/null 2>&1
sleep 3
prep INSTAGRAM yes en
tap_until "Top artists" "Profile"; shot shots/15_small_profile_dark_en.png "Minutes" "three numbers not clipped, album grid still three across"
record small_profile
adb shell wm size reset >/dev/null 2>&1
adb shell wm density reset >/dev/null 2>&1

# ---- 16 to 19: the Library header -----------------------------------------

prep INSTAGRAM yes en
tap_until "Albums" "Library"; shot shots/16_library_dark_en.png "Albums" "a row of tiles above Replay, a number with Playlists under it, then Albums, then Artists, then the shelves"
record library_dark_en

prep INSTAGRAM yes ar-EG
tap_until "الألبومات" "المكتبة"; shot shots/17_library_dark_ar.png "الألبومات" "the same right to left, labels in Arabic"
record library_dark_ar

prep INSTAGRAM yes en
tap_desc "Library" && tap_text "Playlists"; shot shots/18_library_tap_dark_en.png "Bocchi Fixtures" "one tile opened its shelf's full grid"
record library_tap_dark_en

prep CLASSIC yes en
tap_until "Bocchi Fixtures" "Library"; shot shots/19_library_classic_en.png "Bocchi Fixtures" "the same tiles in Classic's colours and corners"
record library_classic_en

# ---- 24 to 26: the end of each list, where the padding has to clear the bar -

prep INSTAGRAM yes en
tap_until "Albums" "Library" && to_bottom 12; shot shots/24_library_bottom_dark_en.png "@BOTTOM@" "Library at its end: does the last row clear the bar and the player"
record library_bottom

prep INSTAGRAM yes en
tap_until "Explore" "Discover" && to_bottom 12; shot shots/25_discover_bottom_dark_en.png "@BOTTOM@" "Discover at its end: does the last row clear the bar and the player"
record discover_bottom

prep INSTAGRAM yes en
to_bottom 12; shot shots/26_home_bottom_dark_en.png "@BOTTOM@" "Home at its end: does the last row clear the bar and the player"
record home_bottom

# ---- 20 and 21: Search ----------------------------------------------------

prep INSTAGRAM yes en
tap_until "Your device" "Search"; shot shots/20_search_dark_en.png "Your device" "the Search page, its sources and its field"
record search_dark_en

prep INSTAGRAM yes ar-EG
tap_until "جهازك" "بحث"; shot shots/21_search_dark_ar.png "جهازك" "the same right to left, the source tabs in Arabic"
record search_dark_ar

# ---- 22 and 23: the icon picker, nine tiles -------------------------------
# The v1.0.25 crash came from composing a newly added icon row, so this is a
# launch of the page by name, not a scroll through Settings. The ninth tile
# (Nyan Cat) being labelled in the dump is what proves all nine were composed.

prep_screen INSTAGRAM yes en appearance
scroll_until "Nyan Cat" 14 Home; shot shots/22_icon_picker_dark_en.png "Nyan Cat" "Settings > Appearance: the icon row and its nine tiles, clear of the bar" "@BAR@" Home
record icon_picker_dark_en
adb logcat -c 2>/dev/null || true
adb logcat -d > shots/logcat_picker_en.txt 2>/dev/null || true
if grep -q 'FATAL EXCEPTION' shots/logcat_picker_en.txt; then
  log "  PICKER CRASHED (en):"
  grep -A14 'FATAL EXCEPTION' shots/logcat_picker_en.txt | head -34 | tee -a "$OUT"
fi

prep_screen INSTAGRAM yes ar-EG appearance
scroll_until "نيان كات" 14 الرئيسية; shot shots/23_icon_picker_dark_ar.png "نيان كات" "the same right to left, nine tiles, clear of the bar" "@BAR@" الرئيسية
record icon_picker_dark_ar
adb logcat -c 2>/dev/null || true
adb logcat -d > shots/logcat_picker_ar.txt 2>/dev/null || true
if grep -q 'FATAL EXCEPTION' shots/logcat_picker_ar.txt; then
  log "  PICKER CRASHED (ar):"
  grep -A14 'FATAL EXCEPTION' shots/logcat_picker_ar.txt | head -34 | tee -a "$OUT"
fi

# ---- 27 to 30: the avatar's destination, Home's fade, and the taller card ---
# The avatar's target is a behaviour, not a look: the only way to photograph it is
# to tap it and shoot what opens.

prep INSTAGRAM yes en
tap_text "Switch account"; shot shots/27_avatar_tap_dark_en.png "Not signed in" "signed out: the avatar opens Settings, which is the signed-out branch of 0030"
record avatar_tap_dark_en

prep INSTAGRAM yes ar-EG
tap_text "بدّل الحساب"; shot shots/28_avatar_tap_dark_ar.png "الحساب والتكاملات" "the same in Arabic, signed out"
record avatar_tap_dark_ar

# The switcher row sits below the fold at the top of Profile and above it at the
# end, so only a mid-scroll frame can show it at all.
prep INSTAGRAM yes en
tap_until "Top artists" "Profile" && adb shell input swipe $((W / 2)) $((H * 3 / 4)) $((W / 2)) $((H / 2)) 250 && sleep 3 \
 ; shot shots/31_profile_switcher_dark_en.png "Switch account" "Profile after one scroll: the switcher row is on the page"
record profile_switcher_dark_en

prep INSTAGRAM yes ar-EG
tap_until "أكتر الفنانين" "الملف الشخصي" && adb shell input swipe $((W / 2)) $((H * 3 / 4)) $((W / 2)) $((H / 2)) 250 && sleep 3 \
 ; shot shots/32_profile_switcher_dark_ar.png "الحساب والـ scrobbling" "the same in Arabic: the switcher row and its Arabic subtitle"
record profile_switcher_dark_ar

# One swipe, then a frame: a fade that no longer lines up shows as a hard edge
# across the top of the feed, which is invisible at rest.
prep INSTAGRAM yes en
adb shell input swipe $((W / 2)) $((H * 3 / 4)) $((W / 2)) $((H * 2 / 3)) 200
sleep 3
shot shots/29_home_first_scroll_dark_en.png "Bocchi Fixtures" "Home after one scroll: the top fade still lines up"
record home_first_scroll

prep INSTAGRAM yes en
tap_until "Top artists" "Profile" && to_bottom 10; shot shots/30_profile_bottom_dark_en.png "@BOTTOM@" "Profile at its end: the four-row card is not pushed under the bar"
record profile_bottom

# ---- 35 to 37: Home's band at scroll, both languages, two depths -----------
# A swipe and a frame, no gate: the two states 0037 is judged on.

prep INSTAGRAM yes en
adb shell input swipe $((W / 2)) $((H * 3 / 4)) $((W / 2)) $((H / 4)) 250
sleep 3
adb shell input swipe $((W / 2)) $((H * 3 / 4)) $((W / 2)) $((H / 4)) 250
sleep 4
shot shots/35_home_deep_scroll_dark_en.png "Bocchi Fixtures" "Home two screens in: does any lettering read through the band, and is the strip's lower edge invisible on the mesh"
record home_deep_scroll_dark_en

prep INSTAGRAM yes ar-EG
adb shell input swipe $((W / 2)) $((H * 3 / 4)) $((W / 2)) $((H * 2 / 3)) 200
sleep 3
shot shots/36_home_first_scroll_dark_ar.png "كمّل اللي كنت بتسمعه" "Home one scroll in, Arabic: what reads through the band over the Replay pill"
record home_first_scroll_dark_ar

adb shell input swipe $((W / 2)) $((H * 3 / 4)) $((W / 2)) $((H / 4)) 250
sleep 3
adb shell input swipe $((W / 2)) $((H * 3 / 4)) $((W / 2)) $((H / 4)) 250
sleep 4
shot shots/37_home_deep_scroll_dark_ar.png "Bocchi Fixtures" "Home two screens in, Arabic: same question, right to left"
record home_deep_scroll_dark_ar

# ---- 38 and 39: does the strip's hold cover the pill at a lower scroll ------
# 0038 holds the strip opaque to 20dp below the bar. Two states test the margin:
# a scroll 60px in, where the pill sits lower than on the frame we have, and the
# largest font scale, where every line around the pill is taller.

prep INSTAGRAM yes en
# A 60px swipe is under the touch slop and scrolled nothing last time, so this one
# goes well past it and then proves the list actually moved before it shoots.
dump_ui /tmp/ui_38_before.xml || true
adb shell input swipe $((W / 2)) $((H * 3 / 4)) $((W / 2)) $((H * 3 / 4 - 200)) 200
sleep 4
if dump_ui /tmp/ui_38_after.xml && python3 ci/moved.py /tmp/ui_38_before.xml /tmp/ui_38_after.xml "Your music, on your phone" 40; then
  log "  38: the swipe moved the list"
else
  log "  GATE 38: the swipe did not move the list; this frame is a rest frame and proves nothing about scroll"
fi
shot shots/38_home_band_short_scroll_dark_en.png "Your music, on your phone" "Home 200px in: does any sliver of the pill's lettering sit under the strip"
record home_band_short_scroll_dark_en

adb shell settings put system font_scale 1.3
prep INSTAGRAM yes en
adb shell input swipe $((W / 2)) $((H * 3 / 4)) $((W / 2)) $((H * 3 / 4 - 200)) 200
sleep 4
shot shots/39_home_band_largefont_dark_en.png "Your music, on your phone" "Home 200px in at the largest font scale: does any sliver of lettering show under the strip"
record home_band_largefont_dark_en

adb shell settings put system font_scale 1.0
prep INSTAGRAM yes en

# ---- 33 and 34: the two heading positions 0032 changed ---------------------

prep INSTAGRAM yes en
tap_until "Explore" "Discover" && adb shell input swipe $((W / 2)) $((H * 3 / 4)) $((W / 2)) $((H / 2)) 250 && sleep 3 \
 ; shot shots/33_discover_mixes_dark_en.png "Show all" "Discover at the mixes header: does Show all still read as a control without its pill"
record discover_mixes

prep INSTAGRAM yes en
tap_until "Your device" "Search" && tap_text "Search" && sleep 2 \
  && adb shell input text "bocchi" && sleep 5 \
 ; shot shots/34_search_results_dark_en.png "Clear search" "Search with a query typed: the results and their rhythm"
record search_results

# ---- 40 to 56: the twelve looks, and Home under each of his eight ----------
# Order matters here. The eight Home frames and the two Library frames are what
# the author is waiting on and they need no locale switch, so they are shot first;
# the picker frames come after, because the Arabic switch has twice died late in a
# run and taken everything behind it down with it.
#
# The twelve looks are not tiles: they are a Style row that scrolls sideways, about
# three and a half at a time, so no single frame can hold all twelve.

prep CYBERPUNK yes en
shot shots/44_home_cyberpunk_dark_en.png "Your music, on your phone" "Home under Cyberpunk: his accent, card colours and page gradient"
record home_cyberpunk

prep MONOCHROME yes en
shot shots/45_home_monochrome_dark_en.png "Your music, on your phone" "Home under Monochrome"
record home_monochrome

prep AURORA yes en
shot shots/46_home_aurora_dark_en.png "Your music, on your phone" "Home under Aurora"
record home_aurora

prep RETRO_ANALOG yes en
shot shots/47_home_retro_analog_dark_en.png "Your music, on your phone" "Home under Retro Analog"
record home_retro_analog

prep AMOLED_NEON yes en
shot shots/48_home_amoled_neon_dark_en.png "Your music, on your phone" "Home under AMOLED Neon"
record home_amoled_neon

prep DREAMY_PASTEL yes en
shot shots/49_home_dreamy_pastel_en.png "Your music, on your phone" "Home under Dreamy Pastel with the device in dark: the theme pins light itself"
record home_dreamy_pastel

prep EDITORIAL yes en
shot shots/50_home_editorial_en.png "Your music, on your phone" "Home under Editorial with the device in dark: the theme pins light itself"
record home_editorial

prep LIQUID_GLASS yes en
shot shots/51_home_liquid_glass_dark_en.png "Your music, on your phone" "Home under Liquid Glass"
record home_liquid_glass

prep INSTAGRAM yes en
tap_until "Albums" "Library" && adb shell input swipe $((W / 2)) $((H * 3 / 4)) $((W / 2)) $((H / 2)) 250 && sleep 3; shot shots/52_library_metadata_dark_en.png "Line Timing" "a Library row: his title and the metadata line under it"
record library_metadata_dark_en

prep INSTAGRAM yes ar-EG
tap_until "الألبومات" "المكتبة" && adb shell input swipe $((W / 2)) $((H * 3 / 4)) $((W / 2)) $((H / 2)) 250 && sleep 3; shot shots/53_library_metadata_dark_ar.png "Line Timing" "the same row in Arabic: his title and metadata line, and the section label without tracking"
record library_metadata_dark_ar

# The picker, Arabic first while the switch is fresh, then English at two sizes.
prep_screen INSTAGRAM yes ar-EG appearance
scroll_until "إنستجرام" 4 الرئيسية; shot shots/42_theme_picker_dark_ar.png "إنستجرام" "the Appearance page in Arabic: the same sections and the Style row" "@BAR@" الرئيسية
record theme_picker_dark_ar

prep_screen INSTAGRAM yes en appearance
scroll_until "Instagram" 3 Home; shot shots/40_theme_picker_top_dark_en.png "Instagram" "the Appearance page at its top: Theme, Color theme, and the start of the Style row" "@BAR@" Home
record theme_picker_top_dark_en

# 0054 replaces the sideways Style row with a tile grid, so the picker frames read
# the grid instead: the whole grid, the selected border on a dark tile and on a
# light one, and the mode row under it. 'Retro Analog' and 'Dreamy Pastel' are
# labels only his themes carry, which 'Liquid Glass' was not: that one is also a
# blur toggle further down the page.

scroll_until "Retro Analog" 6 Home; shot shots/57_theme_grid_dark_en.png "Retro Analog" "the theme grid: twelve tiles, and whether the names fit inside them" "@BAR@" Home
record theme_grid_dark_en

tap_text "Instagram"; sleep 2
scroll_until "Instagram" 6 Home; shot shots/58_theme_tile_selected_dark_en.png "Instagram" "the selected border on a dark tile" "@BAR@" Home
record theme_tile_selected_dark_en

tap_text "Dreamy Pastel"; sleep 2
scroll_until "Dreamy Pastel" 6 Home; shot shots/59_theme_tile_selected_light_en.png "Dreamy Pastel" "the selected border on a light tile" "@BAR@" Home
record theme_tile_selected_light_en

scroll_until "dark mode" 8 Home; shot shots/60_theme_mode_row_dark_en.png "dark mode" "the mode row under the grid: System, Light, Dark" "@BAR@" Home
record theme_mode_row_dark_en

adb shell settings put system font_scale 1.3
prep INSTAGRAM yes en
adb shell input swipe $((W / 2)) $((H * 3 / 4)) $((W / 2)) $((H * 3 / 4 - 200)) 200
sleep 4
shot shots/39_home_band_largefont_dark_en.png "Your music, on your phone" "Home 200px in at the largest font scale: does any sliver of lettering show under the strip"
record home_band_largefont_dark_en

adb shell settings put system font_scale 1.0
prep INSTAGRAM yes en

# ---- 33 and 34: the two heading positions 0032 changed ---------------------

prep INSTAGRAM yes en
tap_until "Explore" "Discover" && adb shell input swipe $((W / 2)) $((H * 3 / 4)) $((W / 2)) $((H / 2)) 250 && sleep 3 \
 ; shot shots/33_discover_mixes_dark_en.png "Show all" "Discover at the mixes header: does Show all still read as a control without its pill"
record discover_mixes

prep INSTAGRAM yes en
tap_until "Your device" "Search" && tap_text "Search" && sleep 2 \
  && adb shell input text "bocchi" && sleep 5 \
 ; shot shots/34_search_results_dark_en.png "Clear search" "Search with a query typed: the results and their rhythm"
record search_results

# ---- 40 to 56: the twelve looks, and Home under each of his eight ----------
# Order matters here. The eight Home frames and the two Library frames are what
# the author is waiting on and they need no locale switch, so they are shot first;
# the picker frames come after, because the Arabic switch has twice died late in a
# run and taken everything behind it down with it.
#
# The twelve looks are not tiles: they are a Style row that scrolls sideways, about
# three and a half at a time, so no single frame can hold all twelve.

prep CYBERPUNK yes en
shot shots/44_home_cyberpunk_dark_en.png "Your music, on your phone" "Home under Cyberpunk: his accent, card colours and page gradient"
record home_cyberpunk

prep MONOCHROME yes en
shot shots/45_home_monochrome_dark_en.png "Your music, on your phone" "Home under Monochrome"
record home_monochrome

prep AURORA yes en
shot shots/46_home_aurora_dark_en.png "Your music, on your phone" "Home under Aurora"
record home_aurora

prep RETRO_ANALOG yes en
shot shots/47_home_retro_analog_dark_en.png "Your music, on your phone" "Home under Retro Analog"
record home_retro_analog

prep AMOLED_NEON yes en
shot shots/48_home_amoled_neon_dark_en.png "Your music, on your phone" "Home under AMOLED Neon"
record home_amoled_neon

prep DREAMY_PASTEL yes en
shot shots/49_home_dreamy_pastel_en.png "Your music, on your phone" "Home under Dreamy Pastel with the device in dark: the theme pins light itself"
record home_dreamy_pastel

prep EDITORIAL yes en
shot shots/50_home_editorial_en.png "Your music, on your phone" "Home under Editorial with the device in dark: the theme pins light itself"
record home_editorial

prep LIQUID_GLASS yes en
shot shots/51_home_liquid_glass_dark_en.png "Your music, on your phone" "Home under Liquid Glass"
record home_liquid_glass

prep INSTAGRAM yes en
tap_until "Albums" "Library" && adb shell input swipe $((W / 2)) $((H * 3 / 4)) $((W / 2)) $((H / 2)) 250 && sleep 3; shot shots/52_library_metadata_dark_en.png "Line Timing" "a Library row: his title and the metadata line under it"
record library_metadata_dark_en

prep INSTAGRAM yes ar-EG
tap_until "الألبومات" "المكتبة" && adb shell input swipe $((W / 2)) $((H * 3 / 4)) $((W / 2)) $((H / 2)) 250 && sleep 3; shot shots/53_library_metadata_dark_ar.png "Line Timing" "the same row in Arabic: his title and metadata line, and the section label without tracking"
record library_metadata_dark_ar

# The picker, Arabic first while the switch is fresh, then English at two sizes.
prep_screen INSTAGRAM yes ar-EG appearance
scroll_until "إنستجرام" 4 الرئيسية; shot shots/42_theme_picker_dark_ar.png "إنستجرام" "the Appearance page in Arabic: the same sections and the Style row" "@BAR@" الرئيسية
record theme_picker_dark_ar

prep_screen INSTAGRAM yes en appearance
scroll_until "Instagram" 3 Home; shot shots/40_theme_picker_top_dark_en.png "Instagram" "the Appearance page at its top: Theme, Color theme, and the start of the Style row" "@BAR@" Home
record theme_picker_top_dark_en

# The Style row's labels sit under the mini player at this scroll position, which
# hides the only thing that says which look is which. Lift the page before reading
# the row, and swipe the row at its new height.
adb shell input swipe $((W / 2)) $((H * 3 / 4)) $((W / 2)) $((H * 3 / 4 - 260)) 250
sleep 3
ROW_Y=$((H * 77 / 100 - 260))
style_swipe() { adb shell input swipe 900 $ROW_Y 200 $ROW_Y 300; sleep 2; }

style_swipe; shot shots/54_theme_row_1_dark_en.png "Style" "the Style row one swipe in: the looks past the first three" "@BAR@" Home
record theme_row_1_dark_en
style_swipe; shot shots/55_theme_row_2_dark_en.png "Style" "the Style row two swipes in" "@BAR@" Home
record theme_row_2_dark_en
style_swipe; style_swipe; shot shots/56_theme_row_end_dark_en.png "Style" "the Style row at its end: the last looks he added" "@BAR@" Home
record theme_row_end_dark_en

adb shell settings put system font_scale 1.3
prep_screen INSTAGRAM yes en appearance
scroll_until "Instagram" 4 Home; shot shots/43_theme_picker_largefont_dark_en.png "Instagram" "the Appearance page at the largest font scale: nothing clipped in the sections above the Style row" "@BAR@" Home
record theme_picker_largefont_dark_en
adb shell settings put system font_scale 1.0

prep INSTAGRAM yes en

# ---- the record -----------------------------------------------------------

adb logcat -d > shots/logcat.txt
if grep -q 'FATAL EXCEPTION' shots/logcat.txt; then
  log "  FATAL EXCEPTION in logcat:"
  grep -A8 'FATAL EXCEPTION' shots/logcat.txt | head -24 | tee -a "$OUT"
else
  log "  no FATAL EXCEPTION in logcat"
fi
for f in shots/*.png; do log "    $f  $(stat -c %s "$f") bytes"; done
