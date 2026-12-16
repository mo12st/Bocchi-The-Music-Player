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
    if timeout 45 adb shell uiautomator dump /sdcard/ui_dump.xml 2>&1 | grep -qi "dumped to"; then
      if timeout 30 adb pull /sdcard/ui_dump.xml "$1" >/dev/null 2>&1 && [ -s "$1" ]; then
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
    if timeout 20 adb shell dumpsys window 2>/dev/null | grep -q "mCurrentFocus.*com.bocchi.player"; then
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

# The same preferences with the page's own source chosen as well. The Library tab
# draws the account's page only when the source is the account's; the default is
# the phone's own files, which is a different page.
set_look_source() {  # $1 = AppTheme, $2 = ThemeMode, $3 = home_source
  adb shell am force-stop $P >/dev/null 2>&1 || true
  cat > /tmp/prefs_source.xml <<XML
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <boolean name="onboarding_complete" value="true" />
    <string name="app_theme">$1</string>
    <string name="theme_mode">$2</string>
    <string name="home_source">$3</string>
</map>
XML
  adb push /tmp/prefs_source.xml /data/local/tmp/prefs_source.xml >/dev/null 2>&1 || return 1
  adb shell "mkdir -p /data/data/$P/shared_prefs" >/dev/null 2>&1 || true
  adb shell "cat /data/local/tmp/prefs_source.xml > /data/data/$P/shared_prefs/bocchi_settings.xml" >/dev/null 2>&1 || return 1
  local uid
  uid=$(adb shell "stat -c %u /data/data/$P" | tr -d '\r')
  adb shell "chown -R $uid:$uid /data/data/$P/shared_prefs" >/dev/null 2>&1 || true
  adb shell "chmod 660 /data/data/$P/shared_prefs/bocchi_settings.xml" >/dev/null 2>&1 || true
  adb shell "cat /data/data/$P/shared_prefs/bocchi_settings.xml" 2>/dev/null | grep -q home_source
}

# One launch with a known look, mode, language and source.
prep_source() {  # $1 look, $2 night yes/no, $3 locale, $4 home_source
  set_locale "$3" || exit 1
  set_night "$2"
  if ! set_look_source "$1" SYSTEM "$4"; then
    log "  COULD NOT WRITE THE PREFERENCES for $1 with source $4"
    return 1
  fi
  adb shell am start -n $P/com.bocchi.player.MainActivity >/dev/null 2>&1
  wait_for_app || true
  sleep 9
  assert_language "$3"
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

# The app's own language picker. The device locale switch on this emulator takes
# only on the first framework restart of a run and then stops, which failed four
# runs in a row; the picker calls setApplicationLocales and needs no restart at
# all, and it is the path his phone takes anyway. autoStoreLocales is declared in
# the manifest, so the choice survives the force-stops that follow.
set_app_language() {  # $1 = ar or en
  # The Settings page is a list of categories, so the language row is one page
  # down: Languages and translation, then App language, then the picker. The app
  # reads the launch screen once per process, so it is force-stopped first: an
  # `am start` on a running activity delivers onNewIntent and navigates nowhere.
  timeout 60 adb shell am force-stop $P >/dev/null 2>&1 || true
  sleep 3
  timeout 60 adb shell am start -n $P/com.bocchi.player.MainActivity --es bocchi_screen settings >/dev/null 2>&1
  wait_for_app || true
  sleep 8
  if ! dump_ui /tmp/ui_lang_cat.xml; then
    log "  language: no ui dump of the Settings page"
    return 1
  fi
  cp /tmp/ui_lang_cat.xml shots/lang_settings_categories.xml 2>/dev/null || true
  if ! tap_text "Languages and translation"; then
    log "  language: the Settings page shows no 'Languages and translation' category"
    return 1
  fi
  sleep 5
  if ! dump_ui /tmp/ui_lang_page.xml; then
    log "  language: no ui dump of the Languages page"
    return 1
  fi
  cp /tmp/ui_lang_page.xml shots/lang_page.xml 2>/dev/null || true
  if ! tap_text "App language"; then
    log "  language: the Languages page shows no 'App language' row"
    return 1
  fi
  sleep 5
  if ! dump_ui /tmp/ui_langlist.xml; then
    log "  language: no ui dump of the language picker"
    return 1
  fi
  cp /tmp/ui_langlist.xml shots/lang_dialog.xml 2>/dev/null || true
  if ! tap_text "$2"; then
    log "  language: the picker shows no '$2' row"
    adb exec-out screencap -p > shots/lang_dialog.png 2>/dev/null || true
    return 1
  fi
  sleep 14
  if [ "$1" = "ar" ] && dump_ui /tmp/ui_lang_after.xml && has_arabic /tmp/ui_lang_after.xml; then
    log "  language: the app's own picker put Arabic on screen"
    return 0
  fi
  if [ "$1" = "en" ] && dump_ui /tmp/ui_lang_after.xml && ! has_arabic /tmp/ui_lang_after.xml; then
    log "  language: the app's own picker put English on screen"
    return 0
  fi
  adb shell am force-stop $P >/dev/null 2>&1 || true
  adb shell am start -n $P/com.bocchi.player.MainActivity --es bocchi_screen settings >/dev/null 2>&1
  wait_for_app || true
  sleep 12
  if [ "$1" = "ar" ] && dump_ui /tmp/ui_lang_after.xml && has_arabic /tmp/ui_lang_after.xml; then
    log "  language: Arabic after the relaunch"
    return 0
  fi
  cp /tmp/ui_lang_after.xml shots/lang_after_failed.xml 2>/dev/null || true
  adb exec-out screencap -p > shots/lang_after_failed.png 2>/dev/null || true
  log "LANGUAGE FAILED: the app's own picker did not put Arabic on screen"
  return 1
}

set_night() {  # $1 = yes or no
  adb shell "cmd uimode night $1" >/dev/null 2>&1 || true
}

# True when the tab bar is on screen, in either language: its five destinations
# carry their labels as descriptions, and the Arabic ones are not the English
# words, which is how a Home dump passed for a player in the first run.
tab_bar_present() {  # $1 = a dump
  grep -qE 'content-desc="(Home|Search|Discover|Library|Profile|الرئيسية|بحث|اكتشف|المكتبة|الملف الشخصي)"' "$1"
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
# A history run needs more than one artist. The stories row is one circle per top
# artist from this device's Replay summary, and the three lyric fixtures all
# carry the same one, so a history run would photograph a single circle and prove
# nothing about the row's layout. make_music.sh writes eight tagged tracks across
# four artists, played below through the app's own player.
case "${SHOTS_ONLY:-}" in
history|local|final|scroll) MULTI_ARTIST=yes ;;
  *) MULTI_ARTIST=no ;;
esac
if [ "$MULTI_ARTIST" = "yes" ]; then
  if bash ci/make_music.sh >/dev/null 2>&1; then
    log "  built the eight-track fixture set"
  else
    log "  COULD NOT BUILD the eight-track fixture set"
  fi
fi
for f in music/word.mp3 music/arabic.mp3 music/line.mp3 \
         music/1.mp3 music/2.mp3 music/3.mp3 music/4.mp3 \
         music/5.mp3 music/6.mp3 music/7.mp3 music/8.mp3; do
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
# of the feature and read as the feature being absent. A run that is about the
# first-run row has to start with nothing played, so it skips this.
# The warm-up switches the locale to en, which costs the one framework restart
# this device takes: a later switch to Arabic then does not land, which killed
# both small-screen runs. Modes whose first frame is Arabic skip the warm-up.
case "${SHOTS_ONLY:-}" in
local|smallphone|setstress|profiles) WARM_UP=no ;;
  *) WARM_UP=yes ;;
esac
if [ "$WARM_UP" = "yes" ]; then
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
else
  log "  warm-up: skipped for this mode, so the first locale switch is the one that counts"
fi

# ---- SHOTS_ONLY=home: three frames, then stop ------------------------------
# For a build that only changed Home. Same helpers, same proofs, no other frames.

if [ "${SHOTS_ONLY:-}" = "home" ]; then
  prep INSTAGRAM yes en
  shot shots/70_home_instagram_dark_en.png "Your music, on your phone" "Home in the Instagram look, dark: his rebuilt feed"
  record home_instagram_dark

  prep INSTAGRAM no en
  shot shots/71_home_instagram_light_en.png "Your music, on your phone" "Home in the Instagram look, light"
  record home_instagram_light

  prep CYBERPUNK yes en
  shot shots/72_home_cyberpunk_dark_en.png "Your music, on your phone" "Home in Cyberpunk, dark: the same feed under his palette"
  record home_cyberpunk_dark

  log ""
  log "  SHOTS_ONLY=home: three frames taken, stopping here"
  exit 0
fi

# ---- SHOTS_ONLY=search65: the band, the cold page, and where a tile goes ------
# 0065 clears the bar's band off the chips, opens Search without the keyboard, and
# routes a tile to the Discover tab where its page is actually drawn. This run
# checks each of those as a fact rather than a look: the IME state, the chips'
# own bounds, the destination's content and the absence of the grid behind it, and
# the back path.

if [ "${SHOTS_ONLY:-}" = "search65" ]; then
  (
    prep INSTAGRAM yes ar-EG
    tap_desc "بحث"
    sleep 8
    shot shots/130_search65_dark_ar.png "@ARABIC@" "Search in Arabic, cold, under the Instagram look"
    record search65_dark_ar
  ) || log "  arabic: the locale switch did not take in this run, so Arabic is a gap"

  ime_state() { adb shell dumpsys input_method 2>/dev/null | grep -o 'mInputShown=[a-z]*' | head -1; }

  prep INSTAGRAM yes en
  tap_desc "Search"
  sleep 9
  log "  cold search: IME $(ime_state)"
  if dump_ui /tmp/ui_cold.xml; then
    python3 - /tmp/ui_cold.xml <<'PYBAND' >> "$OUT" 2>&1
import re, sys, xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
def box(n):
    v = [int(x) for x in re.findall(r"\d+", n.get("bounds") or "")]
    return v if len(v) == 4 and v[2] > v[0] and v[3] > v[1] else None
for n in root.iter("node"):
    t = (n.get("text") or "").strip()
    if t in ("YouTube", "Your device", "Spotify", "Addons"):
        b = box(n)
        if b:
            print("  chip %-12r y %4d..%-4d x %4d..%-4d" % (t, b[1], b[3], b[0], b[2]))
PYBAND
  fi
  shot shots/131_search65_cold_dark_en.png "Spotify" "Search cold in the Instagram look, dark: no keyboard, chips and grid"
  record search65_cold_dark

  prep INSTAGRAM no en
  tap_desc "Search"
  sleep 9
  log "  cold search light: IME $(ime_state)"
  shot shots/132_search65_cold_light_en.png "Spotify" "the same cold Search page on a white page"
  record search65_cold_light

  prep INSTAGRAM yes en
  tap_desc "Search"
  sleep 9
  tapped=no
  if tap_text "Chill"; then
    tapped=yes
    sleep 12
  fi
  if [ "$tapped" = yes ] && dump_ui /tmp/ui_dest.xml; then
    dest=$(python3 - /tmp/ui_dest.xml <<'PYDEST'
import re, sys, xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
texts = [(n.get("text") or "").strip() for n in root.iter("node")]
texts = [t for t in texts if t]
joined = " | ".join(texts)
others = [t for t in ("Gaming", "Sleep", "Workout", "Romance", "Sad", "Focus") if t in texts]
has_title = "Chill" in texts
empty = any(k in joined.lower() for k in ("nothing", "no results", "couldn't", "offline", "error", "try again"))
print("destination title 'Chill' on screen: %s" % has_title)
print("other grid labels still on screen: %s" % (others or "none"))
print("explicit empty/error wording on screen: %s" % empty)
print("texts: %s" % joined[:400])
sys.exit(0 if has_title and len(others) <= 1 else 1)
PYDEST
)
    echo "$dest" | tee -a "$OUT"
    if printf '%s' "$dest" | grep -q "title 'Chill' on screen: True" && printf '%s' "$dest" | grep -q "other grid labels still on screen: none"; then
      adb exec-out screencap -p > shots/133_search65_tile_destination_en.png
      log "  133_search65_tile_destination_en.png: the tile opened a page titled Chill with the grid gone"
      record search65_tile_destination
    else
      log "  MISMATCH 133: the tap did not leave the grid for a titled page, so no frame was written"
      dump_ui shots/ui_search65_dest_failed.xml || true
    fi
  else
    log "  MISMATCH 133: could not tap a labelled tile, so no frame was written"
  fi

  adb shell input keyevent 4 >/dev/null 2>&1
  sleep 6
  if dump_ui /tmp/ui_back.xml; then
    back=$(python3 - /tmp/ui_back.xml <<'PYBACK'
import sys, xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
texts = [(n.get("text") or "").strip() for n in root.iter("node")]
grid = [t for t in ("Chill", "Gaming", "Sleep", "Workout", "Focus", "Party") if t in texts]
print("grid labels after back: %s" % (grid or "none"))
sys.exit(0 if len(grid) >= 3 else 1)
PYBACK
)
    echo "$back" | tee -a "$OUT"
    if printf '%s' "$back" | grep -q "grid labels after back: \["; then
      adb exec-out screencap -p > shots/134_search65_back_to_grid_en.png
      log "  134_search65_back_to_grid_en.png: back returned to Search's grid"
      record search65_back
    else
      log "  MISMATCH 134: back did not return to the grid"
      dump_ui shots/ui_search65_back_failed.xml || true
    fi
  fi

  prep INSTAGRAM yes en
  tap_desc "Search"
  sleep 9
  focused=no
  if dump_ui /tmp/ui_field65.xml; then
    xy=$(python3 - /tmp/ui_field65.xml <<'PYFIELD65'
import re, sys, xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
def box(n):
    v = [int(x) for x in re.findall(r"\d+", n.get("bounds") or "")]
    return v if len(v) == 4 and v[2] > v[0] and v[3] > v[1] else None
for n in root.iter("node"):
    if "EditText" in (n.get("class") or ""):
        b = box(n)
        if b:
            print((b[0] + b[2]) // 2, (b[1] + b[3]) // 2)
            sys.exit(0)
sys.exit(1)
PYFIELD65
) || true
    if [ -n "${xy:-}" ]; then
      adb shell input tap $xy
      sleep 5
      log "  field focus: IME $(ime_state)"
      adb exec-out screencap -p > shots/135_search65_field_focused_en.png
      log "  135_search65_field_focused_en.png: the field focused on a deliberate tap"
      record search65_field_focused
      focused=yes
    fi
  fi
  if [ "$focused" = yes ]; then
    if tap_text "Your device"; then
      sleep 6
      if dump_ui /tmp/ui_dev65.xml && grep -q "Your device" /tmp/ui_dev65.xml; then
        adb shell input text "line"
        sleep 2
        adb shell input keyevent 66
        sleep 12
        shot shots/136_search65_device_results_en.png "line" "Device chosen and a query typed into the focused field"
        record search65_device_results
      fi
    else
      log "  device: could not tap the chip"
    fi
  fi

  prep CYBERPUNK yes en
  tap_desc "Search"
  sleep 9
  shot shots/137_search65_cyberpunk_en.png "Search" "Search under Cyberpunk keeps the app's own page"
  record search65_cyberpunk

  log ""
  log "  SHOTS_ONLY=search65: stopping here"
  exit 0
fi

# ---- SHOTS_ONLY=origin66: where a mood page came from is where back goes -----
# 0066 records which tab opened the mood page. A tile on Search has to come back
# to Search, a card on Discover has to come back to Discover, and a playlist
# opened from inside the mood has to come back to the mood before it comes back
# to the tab the session started on. Each of those is read off the page that is
# actually on screen - Search's field and chips, Discover's Explore wording, the
# mood's playlist rows - rather than off a title, and no frame is written for a
# page the dump does not prove.

if [ "${SHOTS_ONLY:-}" = "origin66" ]; then
  ime_state() { adb shell dumpsys input_method 2>/dev/null | grep -o 'mInputShown=[a-z]*' | head -1; }

  gate() {  # $1 dump, $2 the page it must be, $3 frame, $4 caption
    local out
    if out=$(python3 ci/mood_origin.py "$1" "$2" 2>&1); then
      echo "$out" | tee -a "$OUT"
      adb exec-out screencap -p > "$3"
      log "  $(basename "$3"): $4"
      return 0
    fi
    echo "$out" | tee -a "$OUT"
    log "  MISMATCH $(basename "$3"): the screen was not $2, so no frame was written"
    return 1
  }

  # ---- A: a tile on Search comes back to Search ----------------------------
  prep INSTAGRAM yes en
  tap_desc "Search"
  sleep 9
  log "  A cold Search: IME $(ime_state)"
  shot shots/140_origin66_cold_search_en.png "Spotify" "cold Search under the Instagram look, no keyboard"
  record origin66_cold_search

  if tap_text "Chill"; then
    sleep 12
    if dump_ui /tmp/ui_o66_a1.xml; then
      gate /tmp/ui_o66_a1.xml mood shots/141_origin66_mood_from_search_en.png "a tile tapped on Search opened the Chill page" \
        && MOOD_FROM_SEARCH=yes
      record origin66_mood_from_search
    fi
  else
    log "  MISMATCH: could not tap the Chill tile on Search"
  fi

  if [ "${MOOD_FROM_SEARCH:-no}" = yes ]; then
    adb shell input keyevent 4 >/dev/null 2>&1
    sleep 7
    log "  A back from the mood: IME $(ime_state)"
    if dump_ui /tmp/ui_o66_a2.xml; then
      gate /tmp/ui_o66_a2.xml search shots/142_origin66_back_to_search_en.png "back from a tile opened on Search landed on Search"
      record origin66_back_to_search
    fi
  fi

  # ---- B: a card on Discover comes back to Discover -----------------------
  prep INSTAGRAM yes en
  tap_desc "Discover"
  sleep 9
  if dump_ui /tmp/ui_o66_b0.xml; then
    gate /tmp/ui_o66_b0.xml discover shots/143_origin66_discover_en.png "the Discover page itself, before any tap"
    record origin66_discover
  fi
  if tap_text "Chill"; then
    sleep 12
    if dump_ui /tmp/ui_o66_b1.xml; then
      gate /tmp/ui_o66_b1.xml mood shots/144_origin66_mood_from_discover_en.png "a card tapped on Discover opened the Chill page" \
        && MOOD_FROM_DISCOVER=yes
      record origin66_mood_from_discover
    fi
  else
    log "  MISMATCH: could not tap the Chill card on Discover"
  fi
  if [ "${MOOD_FROM_DISCOVER:-no}" = yes ]; then
    adb shell input keyevent 4 >/dev/null 2>&1
    sleep 7
    log "  B back from the mood: IME $(ime_state)"
    if dump_ui /tmp/ui_o66_b2.xml; then
      gate /tmp/ui_o66_b2.xml discover shots/145_origin66_back_to_discover_en.png "back from a card opened on Discover landed on Discover"
      record origin66_back_to_discover
    fi
  fi

  # ---- C: a playlist inside the mood, then back twice ---------------------
  # The big card at the top of a mood page carries the mood's own artwork and its
  # first playlist's name over it, so a tap there lands on the header and changes
  # nothing. The rows below it are the playlists, and the run takes the first row
  # it can find that is not that header.
  prep INSTAGRAM yes en
  tap_desc "Search"
  sleep 9
  if tap_text "Chill"; then
    sleep 12
    if dump_ui /tmp/ui_o66_c1.xml && python3 ci/mood_origin.py /tmp/ui_o66_c1.xml mood >/dev/null 2>&1; then
      for row in "Cafecito & Chill" "Uncut Bollywood" "Pop Gold" "Zen Meditation"; do
        [ "${NESTED:-no}" = yes ] && break
        if tap_text "$row"; then
          sleep 12
          if dump_ui /tmp/ui_o66_c2.xml; then
            if python3 ci/mood_origin.py /tmp/ui_o66_c2.xml notmood >/dev/null 2>&1; then
              gate /tmp/ui_o66_c2.xml notmood shots/146_origin66_playlist_detail_en.png "the playlist row '$row' opened its own page over the mood" \
                && NESTED=yes
              record origin66_playlist_detail
            else
              log "  nested: tapping '$row' left the mood page up, so the next row is tried"
            fi
          fi
        fi
      done
      [ "${NESTED:-no}" = yes ] || log "  nested: none of the four playlist rows opened a page, so the nested path is a gap"
    else
      log "  nested: the mood page did not open with playlist rows in this run, so the nested path is a gap"
    fi
  else
    log "  nested: could not open the mood page from Search"
  fi
  if [ "${NESTED:-no}" = yes ]; then
    adb shell input keyevent 4 >/dev/null 2>&1
    sleep 7
    if dump_ui /tmp/ui_o66_c3.xml; then
      gate /tmp/ui_o66_c3.xml mood shots/147_origin66_back_to_mood_en.png "back from the playlist returned to the mood page"
      record origin66_back_to_mood
    fi
    adb shell input keyevent 4 >/dev/null 2>&1
    sleep 7
    log "  C back from the mood: IME $(ime_state)"
    if dump_ui /tmp/ui_o66_c4.xml; then
      gate /tmp/ui_o66_c4.xml search shots/148_origin66_nested_back_to_search_en.png "back from the mood returned to Search, where the session started"
      record origin66_nested_back_to_search
    fi
  fi

  # ---- D: local results still answer on this build ------------------------
  prep INSTAGRAM yes en
  tap_desc "Search"
  sleep 9
  if dump_ui /tmp/ui_o66_d0.xml; then
    xy=$(python3 - /tmp/ui_o66_d0.xml <<'PYFIELD66'
import re, sys, xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
def box(n):
    v = [int(x) for x in re.findall(r"\d+", n.get("bounds") or "")]
    return v if len(v) == 4 and v[2] > v[0] and v[3] > v[1] else None
for n in root.iter("node"):
    if "EditText" in (n.get("class") or ""):
        b = box(n)
        if b:
            print((b[0] + b[2]) // 2, (b[1] + b[3]) // 2)
            sys.exit(0)
sys.exit(1)
PYFIELD66
) || true
    if [ -n "${xy:-}" ]; then
      adb shell input tap $xy
      sleep 5
      log "  D field focus: IME $(ime_state)"
    fi
  fi
  if tap_text "Your device"; then
    sleep 6
    adb shell input text "line"
    sleep 2
    adb shell input keyevent 66
    sleep 12
    shot shots/149_origin66_device_results_en.png "Line Timing" "a Device query still returns the phone's own tracks"
    record origin66_device_results
  else
    log "  MISMATCH 149: could not select the Device chip"
  fi

  log ""
  log "  SHOTS_ONLY=origin66: stopping here"
  exit 0
fi

gate_lib() {  # $1 dump, $2 frame, $3 caption, then library_page.py flags
  local dump=$1 frame=$2 caption=$3 out
  shift 3
  if out=$(python3 ci/library_page.py "$dump" "$@" 2>&1); then
    echo "$out" | tee -a "$OUT"
    adb exec-out screencap -p > "$frame"
    log "  $(basename "$frame"): $caption"
    return 0
  fi
  echo "$out" | tee -a "$OUT"
  log "  MISMATCH $(basename "$frame"): the page did not meet [$*], so no frame was written"
  return 1
}

# A light frame that is not light is not a light frame. The label on a frame is a
# claim like any other, and the mean luma of the page is what settles it: the dark
# look measures in the sixties, so anything under this is the wrong page wearing
# the word "light".
LIGHT_LUMA_MIN=140

luma_of() {  # a fresh capture's mean luma over the content band, as one integer
  adb exec-out screencap > /tmp/luma.raw 2>/dev/null || return 1
  python3 ci/screencap_stats.py /tmp/luma.raw
}

gate_light() {  # $1 dump, $2 frame, $3 caption, then library_page.py flags
  local dump=$1 frame=$2 caption=$3 out luma
  shift 3
  if ! out=$(python3 ci/library_page.py "$dump" "$@" 2>&1); then
    echo "$out" | tee -a "$OUT"
    log "  MISMATCH $(basename "$frame"): the page did not meet [$*], so no frame was written"
    return 1
  fi
  echo "$out" | tee -a "$OUT"
  luma=$(luma_of || true)
  if [ -z "$luma" ] || [ "$luma" -lt "$LIGHT_LUMA_MIN" ]; then
    log "  MISMATCH $(basename "$frame"): the page met [$*] but its mean luma is ${luma:-unreadable}, under $LIGHT_LUMA_MIN, so it is not a light page and no frame was written"
    return 1
  fi
  adb exec-out screencap -p > "$frame"
  log "  $(basename "$frame"): $caption (mean luma $luma)"
  return 0
}

# Two captures two seconds apart, both kept, and the difference counted. A pair
# where only one capture survives cannot prove stillness, and "something moved"
# without a count and a rectangle is a sentence nobody can check.
motion_pair() {  # $1 what is being watched, $2 first frame to keep, $3 second frame to keep
  local what=$1 first=$2 second=$3 verdict
  adb exec-out screencap > /tmp/mp1.raw || return 1
  sleep 2
  adb exec-out screencap > /tmp/mp2.raw || return 1
  adb exec-out screencap -p > "$first"
  adb exec-out screencap -p > "$second"
  if verdict=$(python3 ci/screencap_diff.py /tmp/mp1.raw /tmp/mp2.raw 2>&1); then
    log "  $what: $verdict"
    return 0
  fi
  log "  MISMATCH $what: $verdict"
  return 1
}

# The header's magnifier carries the same description as the Search tab, so it
# is found by position: the one in the header, not the one in the bar.
header_search_xy() {  # $1 dump
  python3 - "$1" <<'PYHDR'
import re, sys, xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
for n in root.iter("node"):
  if (n.get("content-desc") or "").strip() != "Search":
      continue
  v = [int(x) for x in re.findall(r"\d+", n.get("bounds") or "")]
  # The header's magnifier, not the Search tab: the tab bar's copy sits near
  # y 2190 and the header's copy sits below the app band, wherever the inset puts
  # it. A rule that demanded the old broken height found nothing once the header
  # was fixed, which is what stopped frame 209 from being taken.
  if len(v) == 4 and v[2] > v[0] and 200 < (v[1] + v[3]) // 2 < 520:
      print((v[0] + v[2]) // 2, (v[1] + v[3]) // 2)
      sys.exit(0)
sys.exit(1)
PYHDR
}

text_xy() {  # $1 dump, $2 exact text
  python3 - "$1" "$2" <<'PYTXT'
import re, sys, xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
for n in root.iter("node"):
  if (n.get("text") or "").strip() == sys.argv[2]:
      v = [int(x) for x in re.findall(r"\d+", n.get("bounds") or "")]
      if len(v) == 4 and v[2] > v[0] and v[3] > v[1]:
          print((v[0] + v[2]) // 2, (v[1] + v[3]) // 2)
          sys.exit(0)
sys.exit(1)
PYTXT
}

texts_count() { sed -n 's/.*texts: \([0-9]*\).*/\1/p' <<<"$1"; }

# ---- SHOTS_ONLY=library68: the Library page's filter, grid and artist covers --
# 0068 gives the Library page a filter over the chosen shelf's own rows, a
# list/grid switch on the same items, and portrait covers on the Artists shelf.
# Every frame here is gated on the page's own evidence: the layout toggle's own
# description says which view is up, the filter field and the no-matches sentence
# say what the filter did, and the row that is tapped has to come back to the same
# shelf. A frame is written only when its gate holds.

if [ "${SHOTS_ONLY:-}" = "library68" ]; then
  # ---- A: dark, list view ------------------------------------------------
  prep_source INSTAGRAM yes en youtube
  tap_desc "Library"
  sleep 10
  FIRST_ROW=""
  if dump_ui /tmp/ui_lib_list.xml; then
    gate_lib /tmp/ui_lib_list.xml shots/150_library68_dark_list_en.png "Library in the Instagram look, dark, list view" --list --chips 2
    record library68_dark_list
    FIRST_ROW=$(python3 ci/library_page.py /tmp/ui_lib_list.xml --pick-row || true)
    log "  first row: '${FIRST_ROW}'"
  fi

  # ---- B: the same shelf as a grid ---------------------------------------
  if tap_desc "Switch to grid view"; then
    sleep 7
    if dump_ui /tmp/ui_lib_grid.xml; then
      gate_lib /tmp/ui_lib_grid.xml shots/151_library68_dark_grid_en.png "the same shelf switched to grid view" --grid --chips 2
      record library68_dark_grid
    fi
  else
    log "  MISMATCH 151: the header had no grid toggle"
  fi

  # ---- C: the filter, narrowing the rows ---------------------------------
  tap_desc "Switch to list view"
  sleep 6
  if dump_ui /tmp/ui_lib_pre.xml; then
    PRE=$(python3 ci/library_page.py /tmp/ui_lib_pre.xml | sed -n 's/.*texts: \([0-9]*\).*/\1/p')
    QUERY=$(python3 ci/library_page.py /tmp/ui_lib_pre.xml --pick-query || true)
    log "  filter: unfiltered texts $PRE, query '${QUERY}'"
    if xy=$(header_search_xy /tmp/ui_lib_pre.xml); then
      adb shell input tap $xy
      sleep 5
      if [ -n "${QUERY:-}" ]; then
        adb shell input text "$QUERY"
        sleep 7
        if dump_ui /tmp/ui_lib_filt.xml; then
          POST=$(python3 ci/library_page.py /tmp/ui_lib_filt.xml | sed -n 's/.*texts: \([0-9]*\).*/\1/p')
          if gate_lib /tmp/ui_lib_filt.xml shots/152_library68_filter_en.png "the filter open with a query over the shelf's own rows" --filter; then
            record library68_filter
          fi
          log "  filter: filtered texts $POST (was $PRE)"
          if [ "${POST:-0}" -lt "${PRE:-0}" ]; then
            log "  filter: the rows were narrowed by the query"
          else
            log "  filter: the query did not reduce what is on screen"
          fi
        fi
      fi
      # ---- D: a query nothing matches ------------------------------------
      if tap_desc "Clear"; then sleep 4; fi
      if xy=$(header_search_xy /tmp/ui_lib_filt.xml 2>/dev/null || header_search_xy /tmp/ui_lib_pre.xml); then
        adb shell input tap $xy
        sleep 5
        adb shell input text "zzzz"
        sleep 7
        if dump_ui /tmp/ui_lib_none.xml; then
          gate_lib /tmp/ui_lib_none.xml shots/153_library68_no_matches_en.png "a query that matches nothing, in the page's own words" --no-matches --filter
          record library68_no_matches
        fi
        if tap_desc "Clear"; then sleep 4; fi
      fi
    else
      log "  MISMATCH 152: could not find the header's magnifier"
    fi
  fi

  # ---- E: a row opens what it opened before, and Back comes back ---------
  prep_source INSTAGRAM yes en youtube
  tap_desc "Library"
  sleep 10
  if dump_ui /tmp/ui_lib_rows.xml; then
    ROW=$(python3 ci/library_page.py /tmp/ui_lib_rows.xml --pick-row || true)
    log "  row tap: '$ROW'"
    if [ -n "$ROW" ] && xy=$(text_xy /tmp/ui_lib_rows.xml "$ROW"); then
      adb shell input tap $xy
      sleep 12
      if dump_ui /tmp/ui_lib_dest.xml; then
        if python3 ci/library_page.py /tmp/ui_lib_dest.xml | grep -q "chips: none"; then
          adb exec-out screencap -p > shots/154_library68_row_destination_en.png
          log "  154_library68_row_destination_en.png: the row opened its own page"
          python3 ci/library_page.py /tmp/ui_lib_dest.xml | tee -a "$OUT"
          record library68_row_destination
        else
          log "  MISMATCH 154: tapping the row left the Library page up"
        fi
      fi
      adb shell input keyevent 4 >/dev/null 2>&1
      sleep 8
      if dump_ui /tmp/ui_lib_back.xml; then
        gate_lib /tmp/ui_lib_back.xml shots/155_library68_back_to_library_en.png "back from the opened row, the same shelf still chosen" --chips 2 --text "$ROW"
        record library68_back_to_library
      fi

      # ---- F: the long press still opens the same menu -------------------
      if xy=$(text_xy /tmp/ui_lib_rows.xml "$ROW"); then
        set -- $xy
        adb shell input swipe "$1" "$2" "$1" "$2" 1400
        sleep 8
        if dump_ui /tmp/ui_lib_menu.xml; then
          if python3 - /tmp/ui_lib_menu.xml <<'PYMENU' | tee -a "$OUT"
import sys, xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
texts = [(n.get("text") or "").strip() for n in root.iter("node")]
texts = [t for t in texts if t]
joined = " | ".join(texts)
menu = [w for w in ("Play next", "Add to queue", "Add to playlist", "Go to", "Start radio", "Download", "Share", "Delete") if w.lower() in joined.lower()]
print("  menu items seen: %s" % (menu or "none"))
print("  menu texts: %s" % joined[:300])
sys.exit(0 if len(menu) >= 2 else 1)
PYMENU
          then
            adb exec-out screencap -p > shots/156_library68_long_press_en.png
            log "  156_library68_long_press_en.png: the long press opened a menu"
            record library68_long_press
          else
            log "  MISMATCH 156: the long press opened no menu with recognizable items"
          fi
        fi
        adb shell input keyevent 4 >/dev/null 2>&1
        sleep 4
      fi
    fi
  fi

  # ---- G: the Artists shelf draws portraits ------------------------------
  prep_source INSTAGRAM yes en youtube
  tap_desc "Library"
  sleep 10
  if tap_text "Artists"; then
    sleep 9
    if dump_ui /tmp/ui_lib_artists.xml; then
      gate_lib /tmp/ui_lib_artists.xml shots/157_library68_artists_en.png "the Artists chip chosen, its rows as portraits" --chip Artists
      record library68_artists
    fi
  else
    log "  MISMATCH 157: no Artists chip on the page"
  fi

  # ---- H: the light look -------------------------------------------------
  prep_source INSTAGRAM no en youtube
  tap_desc "Library"
  sleep 10
  if dump_ui /tmp/ui_lib_light.xml; then
    gate_lib /tmp/ui_lib_light.xml shots/158_library68_light_en.png "the same page on a white page" --chips 2
    record library68_light
  fi

  # ---- I: Arabic, right to left -----------------------------------------
  (
    prep_source INSTAGRAM yes ar-EG youtube
    tap_desc "المكتبة"
    sleep 10
    shot shots/159_library68_dark_ar.png "@ARABIC@" "the Library page in Arabic, right to left"
    record library68_dark_ar
  ) || log "  arabic: the locale switch did not take in this run, so Arabic is a gap"

  # ---- J: large text ----------------------------------------------------
  adb shell settings put system font_scale 1.3 >/dev/null 2>&1 || true
  prep_source INSTAGRAM yes en youtube
  tap_desc "Library"
  sleep 11
  if dump_ui /tmp/ui_lib_big.xml; then
    gate_lib /tmp/ui_lib_big.xml shots/160_library68_large_text_en.png "the page at font scale 1.3" --chips 2
    record library68_large_text
  fi
  adb shell settings put system font_scale 1.0 >/dev/null 2>&1 || true

  log ""
  log "  SHOTS_ONLY=library68: stopping here"
  exit 0
fi

# ---- SHOTS_ONLY=library71: the device's own Library under the look -----------
# 0070 brings the page the Library tab actually opens - the phone's own music -
# under the same look, and 0071 marks the playing track on its rows and covers.
# Every frame is gated on the page's own evidence: the layout toggle's own
# description, the filter field, the no-matches sentence, the sort control's own
# label, the app's "Now playing" description over the cover.

if [ "${SHOTS_ONLY:-}" = "library71" ]; then

  # ---- A: dark, list view ------------------------------------------------
  prep_source INSTAGRAM yes en local
  tap_desc "Library"
  sleep 10
  FIRST_ROW=""
  if dump_ui /tmp/ui_l71_list.xml; then
    gate_lib /tmp/ui_l71_list.xml shots/170_library71_dark_list_en.png "the device's Library under the look, dark, list view" --list
    record library71_dark_list
    FIRST_ROW=$(python3 ci/library_page.py /tmp/ui_l71_list.xml --pick-row || true)
    log "  first row: '${FIRST_ROW}'"
  fi

  # ---- B: the same rows as a grid ----------------------------------------
  if tap_desc "Switch to grid view"; then
    sleep 8
    if dump_ui /tmp/ui_l71_grid.xml; then
      gate_lib /tmp/ui_l71_grid.xml shots/171_library71_dark_grid_en.png "the same shelf as covers" --grid
      record library71_dark_grid
    fi
    tap_desc "Switch to list view"
    sleep 6
  else
    log "  MISMATCH 171: the header had no grid toggle"
  fi

  # ---- C: the filter, narrowed by a word from a real row -----------------
  if dump_ui /tmp/ui_l71_pre.xml; then
    PRE=$(python3 ci/library_page.py /tmp/ui_l71_pre.xml | sed -n 's/.*texts: \([0-9]*\).*/\1/p')
    QUERY=$(printf '%s' "${FIRST_ROW}" | awk '{print $1}')
    log "  filter: unfiltered texts $PRE, query '${QUERY}' from the row '${FIRST_ROW}'"
    if xy=$(header_search_xy /tmp/ui_l71_pre.xml); then
      adb shell input tap $xy
      sleep 5
      if [ -n "${QUERY:-}" ]; then
        adb shell input text "$QUERY"
        sleep 8
        if dump_ui /tmp/ui_l71_filt.xml; then
          POST=$(python3 ci/library_page.py /tmp/ui_l71_filt.xml | sed -n 's/.*texts: \([0-9]*\).*/\1/p')
          gate_lib /tmp/ui_l71_filt.xml shots/172_library71_filter_en.png "the filter narrowed by a word from a real row" --filter
          record library71_filter
          log "  filter: texts $PRE -> $POST"
          if [ "${POST:-0}" -lt "${PRE:-0}" ]; then
            log "  filter: the rows were narrowed"
          else
            log "  filter: the query did not reduce what is on screen"
          fi
        fi
      fi
      if tap_desc "Clear"; then sleep 5; fi
      if xy=$(header_search_xy /tmp/ui_l71_pre.xml); then
        adb shell input tap $xy
        sleep 5
        adb shell input text "zzzz"
        sleep 8
        if dump_ui /tmp/ui_l71_none.xml; then
          gate_lib /tmp/ui_l71_none.xml shots/173_library71_no_matches_en.png "a query that matches nothing, in the page's own words" --no-matches
          record library71_no_matches
        fi
        if tap_desc "Clear"; then sleep 5; fi
      fi
    else
      log "  MISMATCH 172: could not find the header's magnifier"
    fi
  fi

  # ---- D: the sort control, Z to A ---------------------------------------
  if tap_text "A - Z"; then
    sleep 6
    if ! tap_text "Alphabetical (Z to A)"; then
      tap_text "Z - A" || true
    fi
    sleep 8
    if dump_ui /tmp/ui_l71_sort.xml; then
      if python3 - /tmp/ui_l71_sort.xml "$FIRST_ROW" <<'PYSORT' | tee -a "$OUT"
import sys, xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
texts = [(n.get("text") or "").strip() for n in root.iter("node")]
texts = [t for t in texts if t]
desc = "Z - A" in texts
letters = [t for t in texts if len(t) == 1 and t.isalpha()]
print("  sort: control reads Z - A: %s" % desc)
print("  sort: strip letters on screen: %s" % (letters or "none"))
print("  sort: texts: %s" % " | ".join(texts)[:260])
sys.exit(0 if desc and len(letters) >= 2 else 1)
PYSORT
      then
        adb exec-out screencap -p > shots/174_library71_sort_za_en.png
        log "  174_library71_sort_za_en.png: sorted Z to A, with the alphabet strip on the page"
        record library71_sort_za
      else
        log "  MISMATCH 174: the sort did not change to Z - A with a strip"
      fi
    fi
  else
    log "  MISMATCH 174: no sort control on the page"
  fi

  # ---- E: the Artists chip, its covers as portraits ----------------------
  if tap_text "Artists"; then
    sleep 9
    if dump_ui /tmp/ui_l71_artists.xml; then
      gate_lib /tmp/ui_l71_artists.xml shots/175_library71_artists_en.png "the Artists chip chosen, its covers as portraits" --chip Artists
      record library71_artists
    fi
  else
    log "  MISMATCH 175: no Artists chip on the page"
  fi

  # ---- F: the playing track marked, in list and in grid ------------------
  prep_source INSTAGRAM yes en local
  tap_desc "Library"
  sleep 10
  if dump_ui /tmp/ui_l71_play.xml; then
    SONG=$(python3 ci/library_page.py /tmp/ui_l71_play.xml --pick-row || true)
    log "  playing: tapping the row '${SONG}'"
    if [ -n "$SONG" ] && xy=$(text_xy /tmp/ui_l71_play.xml "$SONG"); then
      adb shell input tap $xy
      sleep 14
      if dump_ui /tmp/ui_l71_playing.xml && grep -q 'content-desc="Now playing"' /tmp/ui_l71_playing.xml; then
        adb exec-out screencap -p > shots/176_library71_playing_list_en.png
        log "  176_library71_playing_list_en.png: the playing track marked on its row"
        record library71_playing_list
      else
        log "  MISMATCH 176: no 'Now playing' marker after tapping a row"
      fi
      if tap_desc "Switch to grid view"; then
        sleep 9
        if dump_ui /tmp/ui_l71_playing_grid.xml && grep -q 'content-desc="Now playing"' /tmp/ui_l71_playing_grid.xml; then
          adb exec-out screencap -p > shots/177_library71_playing_grid_en.png
          log "  177_library71_playing_grid_en.png: the same mark on the cover in grid view"
          record library71_playing_grid
        else
          log "  MISMATCH 177: no 'Now playing' marker in grid view"
        fi
        tap_desc "Switch to list view"
        sleep 6
      fi
      # nothing playing: the mark goes with the playback
      adb shell input keyevent 127 >/dev/null 2>&1
      sleep 5
      if dump_ui /tmp/ui_l71_paused.xml; then
        if grep -q 'content-desc="Now playing"' /tmp/ui_l71_paused.xml; then
          log "  MISMATCH 178: the marker is still there with playback paused"
        else
          adb exec-out screencap -p > shots/178_library71_not_playing_en.png
          log "  178_library71_not_playing_en.png: paused, and no row claims to be playing"
          record library71_not_playing
        fi
      fi
    fi
  fi

  # ---- G: a row opens its page, and Back comes back with the shelf ------
  prep_source INSTAGRAM yes en local
  tap_desc "Library"
  sleep 10
  if dump_ui /tmp/ui_l71_rows.xml; then
    TARGET=$(python3 - /tmp/ui_l71_rows.xml <<'PYALBUM'
import sys, xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
texts = [(n.get("text") or "").strip() for n in root.iter("node")]
texts = [t for t in texts if t]
# an album or artist card in the device page's own sections
for want in ("Lyric Themes", "Bocchi Fixtures"):
    if want in texts:
        print(want)
        sys.exit(0)
sys.exit(1)
PYALBUM
)
    log "  row tap: '${TARGET:-none}'"
    if [ -n "${TARGET:-}" ] && xy=$(text_xy /tmp/ui_l71_rows.xml "$TARGET"); then
      adb shell input tap $xy
      sleep 13
      if dump_ui /tmp/ui_l71_dest.xml; then
        if python3 ci/library_page.py /tmp/ui_l71_dest.xml | grep -q "chips: none"; then
          adb exec-out screencap -p > shots/179_library71_row_destination_en.png
          log "  179_library71_row_destination_en.png: the row opened its own page"
          python3 ci/library_page.py /tmp/ui_l71_dest.xml | tee -a "$OUT"
          record library71_row_destination
        else
          log "  MISMATCH 179: the tap left the Library page up"
        fi
      fi
      adb shell input keyevent 4 >/dev/null 2>&1
      sleep 9
      if dump_ui /tmp/ui_l71_back.xml; then
        gate_lib /tmp/ui_l71_back.xml shots/180_library71_back_to_library_en.png "back from the opened row, the same shelf still chosen" --text "$TARGET"
        record library71_back_to_library
      fi
    fi
  fi

  # ---- H: the long press still opens its menu ---------------------------
  if dump_ui /tmp/ui_l71_press.xml; then
    PRESS=$(python3 ci/library_page.py /tmp/ui_l71_press.xml --pick-row || true)
    if [ -n "$PRESS" ] && xy=$(text_xy /tmp/ui_l71_press.xml "$PRESS"); then
      set -- $xy
      adb shell input swipe "$1" "$2" "$1" "$2" 1400
      sleep 9
      if dump_ui /tmp/ui_l71_menu.xml; then
        if python3 - /tmp/ui_l71_menu.xml <<'PYMENU71' | tee -a "$OUT"
import sys, xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
texts = [(n.get("text") or "").strip() for n in root.iter("node")]
texts = [t for t in texts if t]
joined = " | ".join(texts)
menu = [w for w in ("Play next", "Add to queue", "Add to playlist", "Go to", "Start radio", "Share", "Delete", "Edit tags") if w.lower() in joined.lower()]
print("  menu items seen: %s" % (menu or "none"))
print("  menu texts: %s" % joined[:300])
sys.exit(0 if len(menu) >= 2 else 1)
PYMENU71
        then
          adb exec-out screencap -p > shots/181_library71_long_press_en.png
          log "  181_library71_long_press_en.png: the long press opened the row's menu"
          record library71_long_press
        else
          log "  MISMATCH 181: the long press opened no menu with recognizable items"
        fi
      fi
      adb shell input keyevent 4 >/dev/null 2>&1
      sleep 4
    fi
  fi

  # ---- I: the light look ------------------------------------------------
  prep_source INSTAGRAM no en local
  tap_desc "Library"
  sleep 10
  if dump_ui /tmp/ui_l71_light.xml; then
    gate_lib /tmp/ui_l71_light.xml shots/182_library71_light_en.png "the same page on a white page" --list
    record library71_light
  fi

  # ---- J: Arabic, right to left ----------------------------------------
  (
    prep_source INSTAGRAM yes ar-EG local
    tap_desc "المكتبة"
    sleep 10
    shot shots/183_library71_dark_ar.png "@ARABIC@" "the Library page in Arabic, right to left"
    record library71_dark_ar
  ) || log "  arabic: the locale switch did not take in this run, so Arabic is a gap"

  # ---- K: large text ---------------------------------------------------
  adb shell settings put system font_scale 1.3 >/dev/null 2>&1 || true
  prep_source INSTAGRAM yes en local
  tap_desc "Library"
  sleep 11
  if dump_ui /tmp/ui_l71_big.xml; then
    gate_lib /tmp/ui_l71_big.xml shots/184_library71_large_text_en.png "the page at font scale 1.3" --list
    record library71_large_text
  fi
  adb shell settings put system font_scale 1.0 >/dev/null 2>&1 || true

  # ---- L: a phone with no music at all ---------------------------------
  adb shell rm -f /sdcard/Music/*.mp3 >/dev/null 2>&1 || true
  adb shell content call --uri content://media/ --method scan_volume --arg external_primary >/dev/null 2>&1 || true
  sleep 6
  prep_source INSTAGRAM yes en local
  tap_desc "Library"
  sleep 11
  if dump_ui /tmp/ui_l71_empty.xml; then
    adb exec-out screencap -p > shots/185_library71_no_music_en.png
    log "  185_library71_no_music_en.png: the page with the phone's music gone"
    python3 ci/library_page.py /tmp/ui_l71_empty.xml | tee -a "$OUT"
    record library71_no_music
  fi

  log ""
  log "  SHOTS_ONLY=library71: stopping here"
  exit 0
fi

# ---- SHOTS_ONLY=vinyl72: the record behind the cover -------------------------
# 0072 puts a disc behind the artwork on the now-playing screen and in the mini
# player. The disc is drawn, not described, so these frames are for the eye; what
# the run can prove on its own is that the screen moves while a track plays and
# stops when it is paused, and where the mini player's own title sits.
#
# A song row plays, an album row opens the album - the first attempt at this
# photographed the album page eight times for that reason - so the page is put on
# the Songs shelf first, and the player is opened from the mini player's copy of
# the title in the bottom strip.

if [ "${SHOTS_ONLY:-}" = "vinyl72" ]; then
  # The mini player's title is the bar's own text: its bounds say where the bar
  # sits, which is how "the bar did not change height" is checked.
  bar_title_xy() {  # $1 dump, $2 the song's title -> "x y" of its bottom-strip copy
    python3 - "$1" "$2" <<'PYBAR'
import re, sys, xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
want = sys.argv[2]
for n in root.iter("node"):
    if (n.get("text") or "").strip() != want:
        continue
    v = [int(x) for x in re.findall(r"\d+", n.get("bounds") or "")]
    if len(v) == 4 and v[3] > v[1] and v[1] > 1900:
        print("  bar title %r y %d..%d" % (want[:30], v[1], v[3]), file=sys.stderr)
        print((v[0] + v[2]) // 2, (v[1] + v[3]) // 2)
        sys.exit(0)
sys.exit(1)
PYBAR
  }

  # A song row plays and an album row opens the album, so the run goes through the
  # album page: its numbered rows are tracks, and one tap starts one.

  play_and_open() {  # $1 look, $2 night, $3 locale, $4 the Library tab's label
    # Every step says which one gave up. A bare "return 1" is why 196 and 197 were
    # missing with nothing in the log to say why: the tab tap failed silently
    # after the locale switch and the frames simply did not exist.
    prep_source "$1" "$2" "$3" local
    if ! tap_desc "$4"; then
      # The previous frame can leave the app on the player, which has no tab bar:
      # Back out of whatever is on screen before deciding the tab is missing.
      log "  the '${4}' tab was not on screen straight after the look was set, so Back is pressed twice and it is retried"
      adb shell input keyevent 4 >/dev/null 2>&1
      sleep 3
      adb shell input keyevent 4 >/dev/null 2>&1
      sleep 6
      tap_desc "$4" || { log "  step: the '${4}' tab is not on screen even after Back"; return 1; }
    fi
    sleep 10
    dump_ui /tmp/ui_v_lib.xml || { log "  step: no dump of the Library page"; return 1; }
    local album song xy
    if [ -n "${5:-}" ]; then
      album="$5"
    else
      album=$(python3 ci/library_page.py /tmp/ui_v_lib.xml --pick-row || true)
    fi
    log "  opening '${album}'"
    xy=$(text_xy /tmp/ui_v_lib.xml "$album") || { log "  step: no album row to open"; return 1; }
    adb shell input tap $xy
    sleep 13
    dump_ui /tmp/ui_v_album.xml || { log "  step: no dump of the album page"; return 1; }
    song=$(python3 ci/library_page.py /tmp/ui_v_album.xml --pick-song || true)
    log "  playing '${song}'"
    xy=$(text_xy /tmp/ui_v_album.xml "$song") || { log "  step: no song row on the album page"; return 1; }
    adb shell input tap $xy
    sleep 16
    dump_ui /tmp/ui_v_mini.xml || { log "  step: no dump of the mini player"; return 1; }
    xy=$(bar_title_xy /tmp/ui_v_mini.xml "$song" 2>>"$OUT") || {
      # the bar's title can be truncated or re-cased: tap the bar itself, just
      # above the tab bar, and let the next dump say whether the player is up
      log "  the bar did not show '${song}' by name, so the bar is tapped where it sits"
      xy="$((W / 2)) 1935"
    }
    adb shell input tap $xy
    sleep 10
    dump_ui /tmp/ui_v_player.xml || { log "  step: no dump after tapping the bar"; return 1; }
    if grep -q 'content-desc="Library"' /tmp/ui_v_player.xml; then
      log "  the tab bar is still on screen, so this is not the player"
      return 1
    fi
    return 0
  }


# The record behind the sleeve is drawn in near-black, so whether it exists is a
# count of ink, not an opinion about a picture. vinyl_pixels.py takes a raw
# capture and the dump that says where the sleeve's rectangle is; a frame whose
# own gate fails is deleted rather than kept, and says MISMATCH.
vinyl_check() {  # $1 dump, $2 what, $3 "no-art" when the cover must be a placeholder
  local dump=$1 what=$2 mode=${3:-} out
  adb exec-out screencap > /tmp/vinyl.raw || return 1
  if out=$(python3 ci/vinyl_pixels.py /tmp/vinyl.raw "$dump" ${mode:+--no-art} 2>&1); then
    echo "$out" | tee -a "$OUT"
    log "  $what: the record shows behind the sleeve"
    return 0
  fi
  echo "$out" | tee -a "$OUT"
  log "  MISMATCH $what: the record does not show behind the sleeve"
  return 1
}

vinyl_frame() {  # $1 dump, $2 frame, $3 caption, $4 "no-art" when the cover must be a placeholder
  local dump=$1 frame=$2 caption=$3 mode=${4:-} out
  adb exec-out screencap -p > "$frame"
  adb exec-out screencap > /tmp/vinyl.raw || { rm -f "$frame"; return 1; }
  if out=$(python3 ci/vinyl_pixels.py /tmp/vinyl.raw "$dump" ${mode:+--no-art} 2>&1); then
    echo "$out" | tee -a "$OUT"
    log "  $(basename "$frame"): $caption"
    return 0
  fi
  echo "$out" | tee -a "$OUT"
  rm -f "$frame"
  log "  MISMATCH $(basename "$frame"): the record does not show, so the frame was deleted rather than kept"
  return 1
}

  # ---- A: playing, dark, the disc behind the cover ----------------------
  if play_and_open INSTAGRAM yes en "Library"; then
    dump_ui /tmp/ui_v190.xml || true
    vinyl_frame /tmp/ui_v190.xml shots/190_vinyl72_player_playing_en.png "the now-playing screen with a track playing, the record behind the sleeve" || true
    record vinyl72_player_playing
    motion_pair "playing" /tmp/vq1.png /tmp/vq2.png || true

    # ---- B: paused, the disc stopped ----------------------------------
    adb shell input keyevent 127 >/dev/null 2>&1
    sleep 4
    # Both captures are kept: 191 is the paused screen, 191b is the same screen
    # two seconds later, and the pair is what says whether the record turned.
    if motion_pair "paused" shots/191_vinyl72_player_paused_en.png shots/191b_vinyl72_player_paused_t2_en.png; then
      log "  191_vinyl72_player_paused_en.png: the same screen paused, and 191b two seconds later is identical, so nothing turned"
    else
      log "  191_vinyl72_player_paused_en.png: the same screen paused; 191b is the capture two seconds later that shows what still moved"
    fi
    if dump_ui /tmp/ui_v191.xml; then
      vinyl_check /tmp/ui_v191.xml "191_vinyl72_player_paused_en.png" || true
      record vinyl72_player_paused
    fi

    # ---- C: a track change, the disc still behind the cover ------------
    adb shell input keyevent 87 >/dev/null 2>&1
    sleep 13
    dump_ui /tmp/ui_v192.xml || true
    vinyl_frame /tmp/ui_v192.xml shots/192_vinyl72_player_next_track_en.png "after a track change, the record still behind the sleeve" || true
    record vinyl72_player_next_track

    # ---- D: the mini player with the disc ------------------------------
    adb shell input keyevent 4 >/dev/null 2>&1
    sleep 8
    adb exec-out screencap -p > shots/193_vinyl72_mini_player_en.png
    log "  193_vinyl72_mini_player_en.png: the mini player at the bottom with the disc"
    record vinyl72_mini_player

    # ---- D2: the bar on the Library page itself -------------------------
    # The same page is photographed on the build before this patch, so the bar's
    # own outer rectangle and its cover's rectangle are compared like for like
    # rather than across two different pages.
    adb shell input keyevent 4 >/dev/null 2>&1
    sleep 7
    tap_desc "Library"
    sleep 9
    dump_ui /tmp/ui_v_bar_page.xml || true
    adb exec-out screencap -p > shots/199_vinyl72_bar_on_library_en.png
    log "  199_vinyl72_bar_on_library_en.png: the bar on the Library page, for the rectangle comparison"
    record vinyl72_bar_on_library
  else
    log "  MISMATCH 190: could not start a song and open the player"
  fi

  # ---- E: light ------------------------------------------------------
  if play_and_open INSTAGRAM no en "Library"; then
    LUMA=$(luma_of || true)
    if [ -z "$LUMA" ] || [ "$LUMA" -lt "$LIGHT_LUMA_MIN" ]; then
      log "  MISMATCH 194: the light look did not take - the page's mean luma is ${LUMA:-unreadable}, under $LIGHT_LUMA_MIN - so no frame was written"
    else
      dump_ui /tmp/ui_v194.xml || true
      vinyl_frame /tmp/ui_v194.xml shots/194_vinyl72_player_light_en.png "the player on a white page (mean luma $LUMA)" || true
      record vinyl72_player_light
    fi
  else
    log "  MISSING 194: the player did not open in the light look"
  fi

  # ---- F: Arabic, right to left -------------------------------------
  if play_and_open INSTAGRAM yes ar-EG "المكتبة"; then
    dump_ui /tmp/ui_v195.xml || true
    vinyl_frame /tmp/ui_v195.xml shots/195_vinyl72_player_ar.png "the player in Arabic, right to left, the record on the other edge" || true
    record vinyl72_player_ar
  else
    log "  MISSING 195: the player did not open in Arabic"
  fi

  # ---- G: large text -------------------------------------------------
  # The scale is read when the app builds its views, so the app is stopped first:
  # am start alone brings the running app forward at the old scale, which is how
  # 196 was written at the ordinary text size under a caption that said otherwise.
  # The frame is gated on the title's own height, 86px at the ordinary size.
  adb shell settings put system font_scale 1.3 >/dev/null 2>&1 || true
  adb shell am force-stop $P >/dev/null 2>&1 || true
  if play_and_open INSTAGRAM yes en "Library"; then
    dump_ui /tmp/ui_v196.xml || true
    TITLE_H=$(python3 - /tmp/ui_v196.xml <<'PYTH'
import re, sys, xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
best = 0
for n in root.iter("node"):
    v = [int(x) for x in re.findall(r"\d+", n.get("bounds") or "")]
    if len(v) == 4 and 800 < v[1] < 1000 and (n.get("text") or "").strip():
        best = max(best, v[3] - v[1])
print(best)
PYTH
)
    log "  large text: the player's title is ${TITLE_H:-unknown}px high (86 at the ordinary size)"
    if [ "${TITLE_H:-0}" -gt 100 ]; then
      vinyl_frame /tmp/ui_v196.xml shots/196_vinyl72_player_large_text_en.png "the player at font scale 1.3, the record behind the sleeve" || true
      record vinyl72_player_large_text
    else
      log "  MISMATCH 196: the font scale did not take - the title is ${TITLE_H:-unknown}px high, the ordinary size - so no frame was written"
    fi
  else
    log "  MISSING 196: the player did not open at font scale 1.3, so the large-text frame does not exist"
  fi
  adb shell settings put system font_scale 1.0 >/dev/null 2>&1 || true

  # ---- H: a track with no artwork, so the record stands alone ----------
  # The fixture's own audio with its artwork stream dropped, in an album of its
  # own. The run used to replay the artwork track and caption it as a track with
  # no cover, which is what 197 said while showing the same cover as 190.
  if ffmpeg -y -i music/line.mp3 -map 0:a -c copy -metadata title="No Art" -metadata album="No Art Album" music/noart.mp3 >/dev/null 2>&1; then
    adb push music/noart.mp3 /sdcard/Music/ >/dev/null 2>&1 || true
    adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d "file:///sdcard/Music/noart.mp3" >/dev/null 2>&1 || true
    adb shell content call --uri content://media/ --method scan_volume --arg external_primary >/dev/null 2>&1 || true
    sleep 10
  else
    log "  COULD NOT BUILD the coverless track"
  fi
  if play_and_open INSTAGRAM yes en "Library" "No Art Album"; then
    dump_ui /tmp/ui_v197.xml || true
    vinyl_frame /tmp/ui_v197.xml shots/197_vinyl72_player_no_art_en.png "a track with no artwork, the record on its own" no-art || true
    record vinyl72_player_no_art
  else
    log "  MISSING 197: the player did not open for a track with no artwork, so that frame does not exist"
  fi

  log ""
  log "  SHOTS_ONLY=vinyl72: stopping here"
  exit 0
fi

# ---- SHOTS_ONLY=library73: the Library frames 0073 unblocks ------------------
# Only what the header defect withheld: the grid, the alphabet strip with the
# Songs shelf chosen, the playing mark in both views and then paused, the light
# look, the filter open with the field's own top edge measured, and the page with
# the phone's music gone. Each frame is gated, and the header frame measures where
# the page's own title sits, because "the inset is applied" is a question about a
# pixel, not about a description.

if [ "${SHOTS_ONLY:-}" = "library73" ]; then
  header_top() {  # $1 dump -> the page title's top edge
    python3 - "$1" <<'PYTOP'
import re, sys, xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
for n in root.iter("node"):
    if (n.get("text") or "").strip() == "Library":
        v = [int(x) for x in re.findall(r"\d+", n.get("bounds") or "")]
        if len(v) == 4 and v[3] > v[1]:
            print(v[1])
            sys.exit(0)
sys.exit(1)
PYTOP
  }

  # ---- A: the header below the band, on the Songs shelf ----------------
  prep_source INSTAGRAM yes en local
  tap_desc "Library"
  sleep 10
  if dump_ui /tmp/ui_l73_list.xml; then
    TOP=$(header_top /tmp/ui_l73_list.xml || true)
    log "  header: the page title's top edge is at ${TOP:-unknown}px"
    gate_lib /tmp/ui_l73_list.xml shots/200_library73_dark_list_en.png "Library in list view with its header below the app's band" --list
    record library73_dark_list
  fi
  if tap_text "Songs"; then
    sleep 8
    if dump_ui /tmp/ui_l73_songs.xml; then
      gate_lib /tmp/ui_l73_songs.xml shots/201_library73_songs_en.png "the Songs shelf chosen, its rows" --chip Songs
      record library73_songs
    fi
  else
    log "  MISMATCH 201: no Songs chip"
  fi

  # ---- B: the grid, with the toggle now reachable ----------------------
  if tap_desc "Switch to grid view"; then
    sleep 9
    if dump_ui /tmp/ui_l73_grid.xml; then
      gate_lib /tmp/ui_l73_grid.xml shots/202_library73_dark_grid_en.png "the Songs shelf as covers" --grid
      record library73_dark_grid
    fi
    tap_desc "Switch to list view"
    sleep 6
  else
    log "  MISMATCH 202: the grid toggle is still not reachable"
  fi

  # ---- C: the alphabet strip, with a songs shelf and Z to A ------------
  # The strip is the songs shelf's, so the shelf is chosen first: sorting an
  # albums shelf and calling the result "the strip" is how 203 was written with
  # no strip on the page. And the gate below tests the python's own status, not
  # tee's, which is how a failing gate wrote a frame anyway.
  tap_text "Songs" || log "  MISMATCH 203: no Songs chip to choose before sorting"
  sleep 8
  if tap_text "A - Z"; then
    sleep 6
    if ! tap_text "Alphabetical (Z to A)"; then tap_text "Z - A" || true; fi
    sleep 8
    if dump_ui /tmp/ui_l73_sort.xml; then
      python3 - /tmp/ui_l73_sort.xml > /tmp/sort73.txt 2>&1 <<'PYSORT73'
import sys, xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
texts = [(n.get("text") or "").strip() for n in root.iter("node")]
texts = [t for t in texts if t]
letters = [t for t in texts if len(t) == 1 and t.isalpha()]
print("  sort: control reads Z - A: %s" % ("Z - A" in texts))
print("  sort: strip letters: %s" % (letters or "none"))
print("  sort: rows now: %s" % " | ".join(t for t in texts if len(t) > 3)[:200])
sys.exit(0 if "Z - A" in texts and len(letters) >= 2 else 1)
PYSORT73
      SORT_RC=$?
      cat /tmp/sort73.txt | tee -a "$OUT"
      if [ "$SORT_RC" = "0" ]; then
        adb exec-out screencap -p > shots/203_library73_sort_strip_en.png
        log "  203_library73_sort_strip_en.png: Z to A with the alphabet strip on the page"
        record library73_sort_strip
      else
        log "  MISMATCH 203: no strip letters with a songs shelf sorted Z to A"
      fi
    fi
  fi

  # ---- D: the playing mark, in list then in grid ----------------------
  # A Library row is an album, and an album page's rows are the numbered tracks,
  # so the song is started from the album and the Library is returned to before
  # the mark is looked for. Asking the Library dump for a track row is what left
  # 204, 205 and 206 unwritten.
  if dump_ui /tmp/ui_l73_rows.xml; then
    ALBUM=$(python3 ci/library_page.py /tmp/ui_l73_rows.xml --pick-row || true)
    log "  playing: opening the album '${ALBUM}'"
    if [ -n "$ALBUM" ] && xy=$(text_xy /tmp/ui_l73_rows.xml "$ALBUM"); then
      adb shell input tap $xy
      sleep 13
      dump_ui /tmp/ui_l73_album.xml || true
    fi
    SONG=$(python3 ci/library_page.py /tmp/ui_l73_album.xml --pick-song 2>/dev/null || true)
    if [ -n "$SONG" ] && xy=$(text_xy /tmp/ui_l73_album.xml "$SONG" 2>/dev/null); then
      log "  playing: tapping the song '${SONG}'"
      adb shell input tap $xy
      sleep 15
      adb shell input keyevent 4 >/dev/null 2>&1
      sleep 9
      if dump_ui /tmp/ui_l73_playing.xml && grep -q 'content-desc="Now playing"' /tmp/ui_l73_playing.xml; then
        adb exec-out screencap -p > shots/204_library73_playing_list_en.png
        log "  204_library73_playing_list_en.png: the playing track marked on its row"
        record library73_playing_list
      else
        log "  MISMATCH 204: no 'Now playing' marker on the list"
      fi
      if tap_desc "Switch to grid view"; then
        sleep 10
        if dump_ui /tmp/ui_l73_playing_grid.xml && grep -q 'content-desc="Now playing"' /tmp/ui_l73_playing_grid.xml; then
          adb exec-out screencap -p > shots/205_library73_playing_grid_en.png
          log "  205_library73_playing_grid_en.png: the mark on the cover in grid view"
          record library73_playing_grid
        else
          log "  MISMATCH 205: no 'Now playing' marker in grid view"
        fi
        tap_desc "Switch to list view"
        sleep 6
      fi
      adb shell input keyevent 127 >/dev/null 2>&1
      sleep 5
      if dump_ui /tmp/ui_l73_paused.xml; then
        if grep -q 'content-desc="Now playing"' /tmp/ui_l73_paused.xml; then
          log "  paused: the marker is still there"
        else
          adb exec-out screencap -p > shots/206_library73_paused_en.png
          log "  206_library73_paused_en.png: paused, no row claims to be playing"
          record library73_paused
        fi
      fi
    else
      log "  MISSING 204: no song row on the album page, so the playing mark is unphotographed"
    fi
  fi

  # ---- E: the light look ---------------------------------------------
  prep_source INSTAGRAM no en local
  tap_desc "Library"
  sleep 10
  if dump_ui /tmp/ui_l73_light.xml; then
    gate_light /tmp/ui_l73_light.xml shots/207_library73_light_en.png "the same page on a white page" --list
    record library73_light
  fi

  # ---- E2: the filter open, where the field was cut by the status bar ---
  prep_source INSTAGRAM yes en local
  tap_desc "Library"
  sleep 10
  if dump_ui /tmp/ui_l73_field0.xml && xy=$(header_search_xy /tmp/ui_l73_field0.xml); then
    adb shell input tap $xy
    sleep 6
    adb shell input text "Line"
    sleep 7
    if dump_ui /tmp/ui_l73_field.xml; then
      FIELD_TOP=$(python3 - /tmp/ui_l73_field.xml <<'PYFIELD73'
import re, sys, xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
for n in root.iter("node"):
    if "EditText" in (n.get("class") or ""):
        v = [int(x) for x in re.findall(r"\d+", n.get("bounds") or "")]
        if len(v) == 4 and v[3] > v[1]:
            print(v[1])
            sys.exit(0)
sys.exit(1)
PYFIELD73
)
      log "  filter field: its top edge is at ${FIELD_TOP:-unknown}px"
      gate_lib /tmp/ui_l73_field.xml shots/209_library73_filter_open_en.png "the filter open, its field clear of the status bar" --filter
      record library73_filter_open
    fi
  else
    log "  MISMATCH 209: could not open the filter"
  fi

  # ---- F: a phone with no music --------------------------------------
  adb shell rm -f /sdcard/Music/*.mp3 >/dev/null 2>&1 || true
  adb shell content delete --uri content://media/external/audio/media --where "\"_data like '/sdcard/Music/%'\"" >/dev/null 2>&1 || true
  adb shell content call --uri content://media/ --method scan_volume --arg external_primary >/dev/null 2>&1 || true
  sleep 8
  prep_source INSTAGRAM yes en local
  tap_desc "Library"
  sleep 12
  if dump_ui /tmp/ui_l73_empty.xml; then
    python3 ci/library_page.py /tmp/ui_l73_empty.xml | tee -a "$OUT"
    if grep -qE 'text="[^"]*(Albums|Artists|Songs)"' /tmp/ui_l73_empty.xml; then
      log "  MISMATCH 208: the page still lists the shelf chips and its rows, so the phone's music is not gone and no frame was written"
    else
      adb exec-out screencap -p > shots/208_library73_no_music_en.png
      log "  208_library73_no_music_en.png: the page with the phone's music gone"
      record library73_no_music
    fi
  fi

  log ""
  log "  SHOTS_ONLY=library73: stopping here"
  exit 0
fi

# ---- SHOTS_ONLY=playing_mark: one frame of the Library's playing row ---------
# The playing mark was the one thing the Library re-shoots could not settle: the
# dumps taken after playing a track carried no 'Now playing' node at all, which is
# either the mark not being drawn or the row not exposing that description. This
# takes one frame of the Songs shelf in list view with a track playing, and prints
# every text and description the page carries, so the frame and the dump answer
# the same question together.

if [ "${SHOTS_ONLY:-}" = "playing_mark" ]; then
  prep_source INSTAGRAM yes en local
  tap_desc "Library"
  sleep 10
  if dump_ui /tmp/ui_pm_lib.xml; then
    ALBUM=$(python3 ci/library_page.py /tmp/ui_pm_lib.xml --pick-row || true)
    log "  playing: opening the album '${ALBUM}'"
    if [ -n "$ALBUM" ] && xy=$(text_xy /tmp/ui_pm_lib.xml "$ALBUM"); then
      adb shell input tap $xy
      sleep 13
      dump_ui /tmp/ui_pm_album.xml || true
    fi
    SONG=$(python3 ci/library_page.py /tmp/ui_pm_album.xml --pick-song 2>/dev/null || true)
    log "  playing: tapping the song '${SONG}'"
    if [ -n "$SONG" ] && xy=$(text_xy /tmp/ui_pm_album.xml "$SONG" 2>/dev/null); then
      adb shell input tap $xy
      sleep 16
    else
      log "  MISMATCH 210: no song row on the album page, so nothing is playing"
    fi
    adb shell input keyevent 4 >/dev/null 2>&1
    sleep 9
    # The chip tap's exit status says a tap landed, not that the shelf changed:
    # the run that reported the mark was on the Albums shelf with no mark to see.
    SHELF=""
    for attempt in 1 2; do
      if xy=$(text_xy /tmp/ui_pm_lib.xml "Songs" 2>/dev/null); then
        adb shell input tap $xy
      fi
      sleep 10
      dump_ui /tmp/ui_pm_mark.xml || continue
      SHELF=$(python3 ci/library_page.py /tmp/ui_pm_mark.xml | sed -n "s/^  chips: \['\([A-Za-z]*\)'.*/\1/p")
      log "  shelf: the first chip reads '${SHELF:-unknown}'"
      [ "$SHELF" = "Songs" ] && break
      dump_ui /tmp/ui_pm_lib.xml || true
    done
    if [ "$SHELF" != "Songs" ]; then
      log "  MISMATCH 210: the Songs shelf never came up, so the playing row is not on the page"
    fi
    if [ "$SHELF" = "Songs" ] && [ -f /tmp/ui_pm_mark.xml ]; then
      python3 - /tmp/ui_pm_mark.xml "${SONG:-}" <<'PYPM' | tee -a "$OUT"
import re, sys, xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
song = sys.argv[2] if len(sys.argv) > 2 else ""
nodes = list(root.iter("node"))
def b(n):
    v = [int(x) for x in re.findall(r"\d+", n.get("bounds") or "")]
    return tuple(v) if len(v) == 4 else None
rows = []
for n in nodes:
    if song and song in (n.get("text") or ""):
        rows.append(((n.get("text") or "").strip(), (n.get("content-desc") or "").strip(), b(n)))
print("  mark: the playing song's own nodes: %s" % (rows or "none"))
descs = sorted({(n.get("content-desc") or "").strip() for n in nodes} - {""})
print("  mark: any description mentioning playing: %s" % [d for d in descs if "playing" in d.lower()])
print("  mark: every description on the page: %s" % descs)
PYPM
      adb exec-out screencap -p > shots/210_library73_playing_row_en.png
      log "  210_library73_playing_row_en.png: the Songs shelf in list view with a track playing"
      record playing_mark
    fi
  fi
  log ""
  log "  SHOTS_ONLY=playing_mark: stopping here"
  exit 0
fi


# ---- SHOTS_ONLY=lookgate: the old app on CLASSIC, his on INSTAGRAM ----------
# His spec says the app stays as it was unless he chooses the look. These frames
# are the evidence for that: the same build on both looks, photographing the bar,
# Home, Library and the Settings page, with the bar's own tabs counted from the
# dump rather than described.

if [ "${SHOTS_ONLY:-}" = "lookgate" ]; then
  for LOOK in CLASSIC INSTAGRAM; do
    prep_source "$LOOK" yes en local
    dump_ui /tmp/ui_lg_home.xml || true
    adb exec-out screencap -p > "shots/220_lookgate_home_${LOOK}.png"
    log "  220_lookgate_home_${LOOK}.png: Home on ${LOOK}"
    python3 - /tmp/ui_lg_home.xml <<'PYLG' | tee -a "$OUT"
import re, sys, xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
tabs = []
for n in root.iter("node"):
    d = (n.get("content-desc") or "").strip()
    v = [int(x) for x in re.findall(r"\d+", n.get("bounds") or "")]
    if d and len(v) == 4 and v[1] > 2050 and (v[3] - v[1]) < 200:
        tabs.append(d)
print("  bar: %d tabs on screen: %s" % (len(tabs), tabs))
PYLG
    record "lookgate_home_${LOOK}"
    tap_desc "Library" || true
    sleep 10
    dump_ui /tmp/ui_lg_lib.xml || true
    adb exec-out screencap -p > "shots/221_lookgate_library_${LOOK}.png"
    log "  221_lookgate_library_${LOOK}.png: Library on ${LOOK}"
    record "lookgate_library_${LOOK}"
    prep_screen "$LOOK" yes en settings
    sleep 3
    dump_ui /tmp/ui_lg_set.xml || true
    adb exec-out screencap -p > "shots/222_lookgate_settings_${LOOK}.png"
    log "  222_lookgate_settings_${LOOK}.png: the Settings page on ${LOOK}"
    record "lookgate_settings_${LOOK}"
  done
  log ""
  log "  SHOTS_ONLY=lookgate: stopping here"
  exit 0
fi


# ---- SHOTS_ONLY=setstress: the Settings page where it is most likely to break --
# Arabic first, because the locale switch only takes early in a run; then large
# text, then the end of the list - where the last row has to clear the floating
# bar - and a section page opened from it.

if [ "${SHOTS_ONLY:-}" = "setstress" ]; then
  if prep_screen CLASSIC yes ar-EG settings; then
    sleep 4
    dump_ui /tmp/ui_ss_ar.xml || true
    adb exec-out screencap -p > shots/231_setstress_settings_ar.png
    log "  231_setstress_settings_ar.png: Settings in Arabic"
    record setstress_ar
  else
    log "  MISSING 231: Settings did not open in Arabic"
  fi
  adb shell settings put system font_scale 1.3 >/dev/null 2>&1 || true
  adb shell am force-stop $P >/dev/null 2>&1 || true
  if prep_screen CLASSIC yes en settings; then
    sleep 4
    dump_ui /tmp/ui_ss_large.xml || true
    adb exec-out screencap -p > shots/230_setstress_large_text_en.png
    log "  230_setstress_large_text_en.png: Settings at font scale 1.3"
    record setstress_large
    for i in 1 2 3 4 5 6; do
      adb shell input swipe $((W / 2)) $((H * 3 / 4)) $((W / 2)) $((H / 4)) 200 >/dev/null 2>&1
      sleep 1
    done
    sleep 2
    dump_ui /tmp/ui_ss_end.xml || true
    adb exec-out screencap -p > shots/233_setstress_bottom_en.png
    log "  233_setstress_bottom_en.png: the end of the Settings list at font scale 1.3"
    record setstress_bottom
    python3 - /tmp/ui_ss_end.xml <<'PYEND' | tee -a "$OUT"
import re, sys, xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
bar_top = None
rows = []
for n in root.iter("node"):
    v = [int(x) for x in re.findall(r"\d+", n.get("bounds") or "")]
    if len(v) != 4:
        continue
    d = (n.get("content-desc") or "").strip()
    t = (n.get("text") or "").strip()
    if d in ("Home", "Discover", "Radio", "Library") and v[1] > 1900:
        bar_top = v[1] if bar_top is None else min(bar_top, v[1])
    if t:
        rows.append((t, v))
print("  bottom: the bar's own top edge is at %s" % bar_top)
last = max(rows, key=lambda r: r[1][3]) if rows else None
if last and bar_top is not None:
    print("  bottom: the lowest text is %r ending at y %d, %d px %s the bar"
          % (last[0][:30], last[1][3], abs(bar_top - last[1][3]),
             "above" if last[1][3] <= bar_top else "BELOW"))
PYEND
  else
    log "  MISSING 230: Settings did not open at font scale 1.3"
  fi
  adb shell settings put system font_scale 1.0 >/dev/null 2>&1 || true
  adb shell am force-stop $P >/dev/null 2>&1 || true
  if prep_screen CLASSIC yes en appearance; then
    sleep 4
    dump_ui /tmp/ui_ss_app.xml || true
    adb exec-out screencap -p > shots/232_setstress_appearance_en.png
    log "  232_setstress_appearance_en.png: the Appearance page"
    record setstress_appearance
  else
    log "  MISSING 232: Appearance did not open"
  fi
  log ""
  log "  SHOTS_ONLY=setstress: stopping here"
  exit 0
fi


# ---- SHOTS_ONLY=smallphone: the worst case, on a short screen -----------------
# A 1080x1920 window at 420dpi with the system font at 1.3, in Arabic: the three
# things that make a row need more room than it was given, at once. The Settings
# list, the end of it, and the Appearance page.

if [ "${SHOTS_ONLY:-}" = "smallphone" ]; then
  adb shell wm size 1080x1920 >/dev/null 2>&1 || true
  adb shell wm density 420 >/dev/null 2>&1 || true
  adb shell settings put system font_scale 1.3 >/dev/null 2>&1 || true
  adb shell am force-stop $P >/dev/null 2>&1 || true
  sleep 4
  if prep_screen CLASSIC yes ar-EG settings; then
    sleep 5
    dump_ui /tmp/ui_sp_settings.xml || true
    adb exec-out screencap -p > shots/240_smallphone_settings_ar.png
    log "  240_smallphone_settings_ar.png: Settings, 1080x1920 at 420dpi, font 1.3, Arabic"
    record smallphone_settings
    for i in 1 2 3 4 5 6; do
      adb shell input swipe 540 1400 540 400 200 >/dev/null 2>&1
      sleep 1
    done
    sleep 2
    dump_ui /tmp/ui_sp_end.xml || true
    adb exec-out screencap -p > shots/241_smallphone_settings_end_ar.png
    log "  241_smallphone_settings_end_ar.png: the end of that list"
    record smallphone_settings_end
  else
    log "  MISSING 240: Settings did not open on the small screen"
  fi
  if prep_screen CLASSIC yes ar-EG appearance; then
    sleep 5
    dump_ui /tmp/ui_sp_app.xml || true
    adb exec-out screencap -p > shots/242_smallphone_appearance_ar.png
    log "  242_smallphone_appearance_ar.png: the Appearance page on the same screen"
    record smallphone_appearance
  else
    log "  MISSING 242: Appearance did not open on the small screen"
  fi
  adb shell wm size reset >/dev/null 2>&1 || true
  adb shell wm density reset >/dev/null 2>&1 || true
  adb shell settings put system font_scale 1.0 >/dev/null 2>&1 || true
  log ""
  log "  SHOTS_ONLY=smallphone: stopping here"
  exit 0
fi

# ---- SHOTS_ONLY=profiles: Settings and Appearance at 1.3 in Arabic, three screens
# A short screen, a small phone and the tall one, each at font scale 1.3 with the
# device in Arabic: the three ways a fixed-height row runs out of room. Arabic is
# set once at the start, because the locale switch takes only the first time this
# device restarts its framework in a run.

if [ "${SHOTS_ONLY:-}" = "profiles" ]; then
  # One profile per run: changing wm size and density mid-run restarted the
  # framework under a live adb session, and a three-profile run hung for forty
  # minutes on an adb call that never returned. PROFILE picks which screen this
  # run is, and every adb call carries a timeout so a dead device fails the
  # frame instead of hanging the job.
  case "${PROFILE:-short}" in
    short) SPEC="1080x1920 420 short" ;;
    small) SPEC="720x1600 320 small" ;;
    tall)  SPEC="1080x2400 420 tall" ;;
    *) log "  unknown PROFILE '${PROFILE:-}'"; exit 1 ;;
  esac
  set -- $SPEC
  SIZE_P=$1; DENS=$2; TAG=$3
  W=${SIZE_P%x*}; H=${SIZE_P#*x}
  log "  profile $TAG: ${SIZE_P} at ${DENS}dpi, font 1.3, Arabic"
  # The language picker is driven at the emulator's own geometry first: at 1.3 on
  # a short screen the Settings categories shift under the floating bar and the
  # tap aimed at "Languages and translation" opened Radio instead. The app keeps
  # its language across a wm change, so the profile geometry comes after it.
  set_night yes
  if ! set_look CLASSIC SYSTEM; then
    log "  COULD NOT WRITE THE PREFERENCES for CLASSIC"
    exit 1
  fi
  timeout 60 adb shell am start -n $P/com.bocchi.player.MainActivity --es bocchi_screen settings >/dev/null 2>&1
  wait_for_app || true
  sleep 9
  set_app_language ar "Arabic (Egyptian)" || { log "  stopping: no Arabic, so no Arabic frames"; exit 1; }
  timeout 60 adb shell wm size "$SIZE_P" >/dev/null 2>&1 || log "  wm size did not take"
  timeout 60 adb shell wm density "$DENS" >/dev/null 2>&1 || log "  wm density did not take"
  timeout 60 adb shell settings put system font_scale 1.3 >/dev/null 2>&1 || log "  font scale did not take"
  sleep 10
  log "  language settled; taking the frames"
  timeout 60 adb shell am force-stop $P >/dev/null 2>&1 || true
  sleep 3
  timeout 60 adb shell am start -n $P/com.bocchi.player.MainActivity --es bocchi_screen settings >/dev/null 2>&1
  wait_for_app || true
  sleep 10
  dump_ui "/tmp/ui_pf_${TAG}_settings.xml" || log "  no dump of the Settings page on $TAG"
  cp "/tmp/ui_pf_${TAG}_settings.xml" "shots/${TAG}_settings_ar.xml" 2>/dev/null || true
  timeout 60 adb exec-out screencap -p > "shots/${TAG}_settings_ar.png" || log "  screencap failed on $TAG"
  log "  ${TAG}_settings_ar.png: Settings on $SIZE_P at ${DENS}dpi, font 1.3, Arabic"
  record "profile_${TAG}_settings"
  for i in 1 2 3 4 5 6 7; do
    timeout 60 adb shell input swipe $((W / 2)) $((H * 4 / 5)) $((W / 2)) $((H / 4)) 200 >/dev/null 2>&1 || true
    sleep 1
  done
  sleep 2
  dump_ui "/tmp/ui_pf_${TAG}_end.xml" || log "  no dump of the end of the list on $TAG"
  cp "/tmp/ui_pf_${TAG}_end.xml" "shots/${TAG}_settings_end_ar.xml" 2>/dev/null || true
  timeout 60 adb exec-out screencap -p > "shots/${TAG}_settings_end_ar.png" || log "  screencap failed at the end on $TAG"
  log "  ${TAG}_settings_end_ar.png: the end of that list on $SIZE_P"
  record "profile_${TAG}_settings_end"
  timeout 60 adb shell am force-stop $P >/dev/null 2>&1 || true
  sleep 3
  timeout 60 adb shell am start -n $P/com.bocchi.player.MainActivity --es bocchi_screen appearance >/dev/null 2>&1
  wait_for_app || true
  sleep 10
  dump_ui "/tmp/ui_pf_${TAG}_app.xml" || log "  no dump of the Appearance page on $TAG"
  cp "/tmp/ui_pf_${TAG}_app.xml" "shots/${TAG}_appearance_ar.xml" 2>/dev/null || true
  timeout 60 adb exec-out screencap -p > "shots/${TAG}_appearance_ar.png" || log "  screencap failed on Appearance on $TAG"
  log "  ${TAG}_appearance_ar.png: the Appearance page on $SIZE_P"
  record "profile_${TAG}_appearance"
  timeout 60 adb shell wm size reset >/dev/null 2>&1 || true
  timeout 60 adb shell wm density reset >/dev/null 2>&1 || true
  timeout 60 adb shell settings put system font_scale 1.0 >/dev/null 2>&1 || true
  log ""
  log "  SHOTS_ONLY=profiles PROFILE=$TAG: stopping here"
  exit 0
fi

# ---- SHOTS_ONLY=profileset: the Profile page and the way into Settings --------
# One screen profile and one language per run (PROFILE=short|small|tall,
# LANG=ar|en), the look he actually runs (LOOK, default INSTAGRAM), font scale
# 1.3, in dark and then light. Per mode: the Profile page, the Settings page
# reached by the top bar's account button from Profile (the entry point, not a
# deep link), the end of that Settings list, and the Appearance page. It also
# taps each Profile row in dark mode and records whether the screen changed, so
# a control that does nothing shows up as a row that did nothing.

if [ "${SHOTS_ONLY:-}" = "profileset" ]; then
  case "${PROFILE:-short}" in
    short) SPEC="1080x1920 420 short" ;;
    small) SPEC="720x1600 320 small" ;;
    tall)  SPEC="1080x2400 420 tall" ;;
    *) log "  unknown PROFILE '${PROFILE:-}'"; exit 1 ;;
  esac
  set -- $SPEC
  SIZE_P=$1; DENS=$2; TAG=$3
  W=${SIZE_P%x*}; H=${SIZE_P#*x}
  LANGX=${APPLANG:-ar}
  LOOKX=${LOOK:-INSTAGRAM}
  if [ "$LANGX" = "ar" ]; then
    PROFILE_DESC="الملف الشخصي"; ACCOUNT_DESC="بدّل الحساب"
    SETTINGS_MARK="الإعدادات"
    ROW1="بدّل الحساب"; ROW2="الريكاب"; ROW3="السجل"; ROW4="الحساب والـ scrobbling"
    PICKER_ROW="Arabic (Egyptian)"
  else
    PROFILE_DESC="Profile"; ACCOUNT_DESC="Switch account"
    SETTINGS_MARK="Settings"
    ROW1="Switch account"; ROW2="Replay"; ROW3="History"; ROW4="Account & scrobbling"
    PICKER_ROW="English"
  fi
  log "  profile $TAG, language $LANGX, look $LOOKX: ${SIZE_P} at ${DENS}dpi, font 1.3"
  set_night yes
  if ! set_look "$LOOKX" SYSTEM; then
    log "  COULD NOT WRITE THE PREFERENCES for $LOOKX"
    exit 1
  fi
  timeout 60 adb shell am start -n $P/com.bocchi.player.MainActivity >/dev/null 2>&1
  wait_for_app || true
  sleep 9
  set_app_language "$LANGX" "$PICKER_ROW" || { log "  stopping: the language did not take"; exit 1; }
  timeout 60 adb shell wm size "$SIZE_P" >/dev/null 2>&1 || log "  wm size did not take"
  timeout 60 adb shell wm density "$DENS" >/dev/null 2>&1 || log "  wm density did not take"
  timeout 60 adb shell settings put system font_scale 1.3 >/dev/null 2>&1 || log "  font scale did not take"
  sleep 10

  for MODE in dark light; do
    if [ "$MODE" = "dark" ]; then set_night yes; else set_night no; fi
    BASE="${TAG}_${LANGX}_${MODE}"
    log "  --- $BASE"
    timeout 60 adb shell am force-stop $P >/dev/null 2>&1 || true
    sleep 3
    timeout 60 adb shell am start -n $P/com.bocchi.player.MainActivity >/dev/null 2>&1
    wait_for_app || true
    sleep 10
    if tap_desc "$PROFILE_DESC"; then
      sleep 5
      dump_ui "/tmp/ui_${BASE}_profile.xml" || log "  no dump of the Profile page"
      cp "/tmp/ui_${BASE}_profile.xml" "shots/${BASE}_profile.xml" 2>/dev/null || true
      timeout 60 adb exec-out screencap -p > "shots/${BASE}_profile.png"
      log "  ${BASE}_profile.png: the Profile page on $SIZE_P"
      record "${BASE}_profile"
      # every row on the page: does tapping it change the screen?
      if [ "$MODE" = "dark" ]; then
        before=$(python3 ci/ui_texts.py "/tmp/ui_${BASE}_profile.xml" 2>/dev/null | md5sum)
        # Signed out there is no switch-account row; the top bar carries that.
        for r in "$ROW2" "$ROW3" "$ROW4"; do
          if tap_text "$r"; then
            sleep 4
            if dump_ui /tmp/ui_rowtap.xml; then
              after=$(python3 ci/ui_texts.py /tmp/ui_rowtap.xml 2>/dev/null | md5sum)
              if [ "$after" = "$before" ]; then
                log "  ROW DID NOTHING: '$r' left the screen unchanged"
              else
                log "  row '$r' opened something"
              fi
            fi
            adb shell input keyevent 4 >/dev/null 2>&1
            sleep 3
          else
            log "  ROW NOT FOUND on the Profile page: '$r'"
          fi
        done
        # back on the Profile page after the taps
        dump_ui "/tmp/ui_${BASE}_profile2.xml" || true
      fi
      # the entry point: the top bar's account button, from the Profile page
      if tap_desc "$ACCOUNT_DESC"; then
        sleep 6
        dump_ui "/tmp/ui_${BASE}_entry.xml" || true
        # The search field's hint is not in the dump (uiautomator reports its
        # description), so the proof is the Settings page's own title, which the
        # Profile page does not carry.
        if grep -qF "text=\"$SETTINGS_MARK\"" "/tmp/ui_${BASE}_entry.xml" 2>/dev/null; then
          log "  ENTRY OK: the account button on Profile opened Settings"
          cp "/tmp/ui_${BASE}_entry.xml" "shots/${BASE}_settings_from_profile.xml" 2>/dev/null || true
          timeout 60 adb exec-out screencap -p > "shots/${BASE}_settings_from_profile.png"
          record "${BASE}_settings_from_profile"
          for i in 1 2 3 4 5 6 7; do
            timeout 60 adb shell input swipe $((W / 2)) $((H * 4 / 5)) $((W / 2)) $((H / 4)) 200 >/dev/null 2>&1 || true
            sleep 1
          done
          sleep 2
          dump_ui "/tmp/ui_${BASE}_end.xml" || true
          cp "/tmp/ui_${BASE}_end.xml" "shots/${BASE}_settings_end.xml" 2>/dev/null || true
          timeout 60 adb exec-out screencap -p > "shots/${BASE}_settings_end.png"
          log "  ${BASE}_settings_end.png: the end of the Settings list on $SIZE_P"
          record "${BASE}_settings_end"
        else
          log "  ENTRY FAILED: the account button on Profile did not open Settings"
          cp "/tmp/ui_${BASE}_entry.xml" "shots/${BASE}_entry_failed.xml" 2>/dev/null || true
          timeout 60 adb exec-out screencap -p > "shots/${BASE}_entry_failed.png" 2>/dev/null || true
        fi
      else
        log "  ENTRY NOT FOUND: no account button on the Profile page"
      fi
    else
      log "  PROFILE NOT REACHED on $SIZE_P"
    fi
    timeout 60 adb shell am force-stop $P >/dev/null 2>&1 || true
    sleep 3
    timeout 60 adb shell am start -n $P/com.bocchi.player.MainActivity --es bocchi_screen appearance >/dev/null 2>&1
    wait_for_app || true
    sleep 10
    dump_ui "/tmp/ui_${BASE}_appearance.xml" || log "  no dump of the Appearance page"
    cp "/tmp/ui_${BASE}_appearance.xml" "shots/${BASE}_appearance.xml" 2>/dev/null || true
    timeout 60 adb exec-out screencap -p > "shots/${BASE}_appearance.png"
    log "  ${BASE}_appearance.png: the Appearance page on $SIZE_P"
    record "${BASE}_appearance"
  done
  set_night yes
  timeout 60 adb shell wm size reset >/dev/null 2>&1 || true
  timeout 60 adb shell wm density reset >/dev/null 2>&1 || true
  timeout 60 adb shell settings put system font_scale 1.0 >/dev/null 2>&1 || true
  log ""
  log "  SHOTS_ONLY=profileset PROFILE=$TAG LANG=$LANGX: stopping here"
  exit 0
fi

# ---- SHOTS_ONLY=coverage: the three states nothing has photographed ----------
# One state per launch, its own waits, and a gate per frame so no file can carry a
# caption its pixels do not earn:
#   210  the playing mark on the Library's Songs shelf, with the dump's own words
#   196  the player at font scale 1.3, gated on the title's measured height
#   197  a genuinely coverless track, gated on the file carrying no picture and the
#        player's sleeve drawing no artwork node

if [ "${SHOTS_ONLY:-}" = "coverage" ]; then
  # ---- 210: the playing mark ----
  prep_source INSTAGRAM yes en local
  tap_desc "Library"
  sleep 10
  SONG=""
  if dump_ui /tmp/ui_cv_lib.xml; then
    ALBUM=$(python3 ci/library_page.py /tmp/ui_cv_lib.xml --pick-row || true)
    if [ -n "$ALBUM" ] && xy=$(text_xy /tmp/ui_cv_lib.xml "$ALBUM"); then
      adb shell input tap $xy
      sleep 13
      dump_ui /tmp/ui_cv_album.xml || true
    fi
    SONG=$(python3 ci/library_page.py /tmp/ui_cv_album.xml --pick-song 2>/dev/null || true)
    if [ -n "$SONG" ] && xy=$(text_xy /tmp/ui_cv_album.xml "$SONG" 2>/dev/null); then
      log "  playing: tapping the song '$SONG'"
      adb shell input tap $xy
      sleep 16
    else
      log "  MISMATCH 210: no song row on the album page"
    fi
    adb shell input keyevent 4 >/dev/null 2>&1
    sleep 9
    SHELF=""
    for attempt in 1 2; do
      if xy=$(text_xy /tmp/ui_cv_lib.xml "Songs" 2>/dev/null); then
        adb shell input tap $xy
      fi
      sleep 10
      dump_ui /tmp/ui_cv_mark.xml || continue
      SHELF=$(python3 ci/library_page.py /tmp/ui_cv_mark.xml | sed -n "s/^  chips: \['\([A-Za-z]*\)'.*/\1/p")
      [ "$SHELF" = "Songs" ] && break
      dump_ui /tmp/ui_cv_lib.xml || true
    done
    if [ "$SHELF" = "Songs" ]; then
      python3 - /tmp/ui_cv_mark.xml "${SONG:-}" <<'PYCV' | tee -a "$OUT"
import re, sys, xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
song = sys.argv[2] if len(sys.argv) > 2 else ""
nodes = list(root.iter("node"))
def b(n):
    v = [int(x) for x in re.findall(r"\d+", n.get("bounds") or "")]
    return tuple(v) if len(v) == 4 else None
rows = [( (n.get("text") or "").strip(), (n.get("content-desc") or "").strip(), b(n))
        for n in nodes if song and song in (n.get("text") or "")]
print("  mark: the playing song's nodes: %s" % (rows or "none"))
descs = sorted({(n.get("content-desc") or "").strip() for n in nodes} - {""})
print("  mark: descriptions mentioning playing: %s" % [d for d in descs if "playing" in d.lower()])
print("  mark: every description on the page: %s" % descs)
PYCV
      adb exec-out screencap -p > shots/210_coverage_playing_row_en.png
      log "  210_coverage_playing_row_en.png: the Songs shelf with a track playing (song '${SONG:-?}')"
      record coverage_playing_row
    else
      log "  MISMATCH 210: the Songs shelf never came up"
    fi
  fi

  # ---- 196: the player at font scale 1.3 ----
  adb shell settings put system font_scale 1.3 >/dev/null 2>&1 || true
  prep INSTAGRAM yes en
  adb shell input swipe $((W / 2)) $((H * 3 / 4)) $((W / 2)) $((H * 3 / 4 - 200)) 200 >/dev/null 2>&1 || true
  sleep 3
  if dump_ui /tmp/ui_cv_home.xml && xy=$(python3 ci/card_xy.py "Word Timing" /tmp/ui_cv_home.xml); then
    adb shell input tap $xy
    sleep 14
  else
    log "  MISMATCH 196: no track card on Home at 1.3"
  fi
  # the bar opens the full player; if the tab bar is gone the player is already up
  if dump_ui /tmp/ui_cv_play.xml; then
    if grep -q 'content-desc="Library"' /tmp/ui_cv_play.xml; then
      adb shell input tap $((W / 2)) $((H * 80 / 100))
      sleep 10
    else
      log "  player: the player is already on screen"
    fi
  fi
  if dump_ui /tmp/ui_cv_player.xml; then
    python3 - /tmp/ui_cv_player.xml <<'PYCV' | tee -a "$OUT"
import re, sys, xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
nodes = list(root.iter("node"))
def h(n):
    v = [int(x) for x in re.findall(r"\d+", n.get("bounds") or "")]
    return (v[3] - v[1]) if len(v) == 4 else 0
texts = [(n.get("text") or "").strip() for n in nodes]
tall = sorted(((h(n), (n.get("text") or "").strip()) for n in nodes if (n.get("text") or "").strip()), reverse=True)[:6]
print("  player: the tallest text nodes and their heights: %s" % tall)
print("  player: every text on the page: %s" % [t for t in texts if t])
PYCV
    adb exec-out screencap -p > shots/196_coverage_player_font13_en.png
    log "  196_coverage_player_font13_en.png: the player at font scale 1.3"
    record coverage_player_13
  else
    log "  MISMATCH 196: no dump of the player"
  fi
  adb shell settings put system font_scale 1.0 >/dev/null 2>&1 || true

  # ---- 197: a track with no artwork at all ----
  adb shell input keyevent 127 >/dev/null 2>&1 || true
  COVERLESS=no
  if command -v ffmpeg >/dev/null 2>&1 && [ -f music/word.mp3 ]; then
    if ffmpeg -y -i music/word.mp3 -map 0:a -c copy -map_metadata -1 -fflags +bitexact \
         -flags:a +bitexact music/plain.mp3 >/dev/null 2>&1; then
      if ffprobe -v error -show_streams -show_format music/plain.mp3 2>/dev/null | grep -qiE "attached_pic|codec_type=video"; then
        log "  197: the stripped file still carries a picture, so it is not coverless"
      else
        COVERLESS=yes
        adb push music/plain.mp3 /sdcard/Music/plain.mp3 >/dev/null 2>&1 || true
        adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE \
          -d "file:///sdcard/Music/plain.mp3" >/dev/null 2>&1 || true
        adb shell content call --uri content://media/ --method scan_volume --arg external_primary >/dev/null 2>&1 || true
        sleep 8
        log "  197: built a coverless file, plain.mp3, with no attached picture"
      fi
    fi
  fi
  if [ "$COVERLESS" = "yes" ]; then
    prep_source INSTAGRAM yes en local
    tap_desc "Library"
    sleep 10
    if dump_ui /tmp/ui_cv_cl.xml; then
      if xy=$(text_xy /tmp/ui_cv_cl.xml "Songs" 2>/dev/null); then adb shell input tap $xy; sleep 10; fi
      dump_ui /tmp/ui_cv_cl_songs.xml || true
      if grep -qF "Plain Timing" /tmp/ui_cv_cl_songs.xml || grep -qF "plain" /tmp/ui_cv_cl_songs.xml; then
        log "  197: the coverless track is on the Songs shelf"
      fi
      python3 - /tmp/ui_cv_cl_songs.xml <<'PYCV' | tee -a "$OUT"
import re, sys, xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
for n in root.iter("node"):
    t = (n.get("text") or "")
    if "lain" in t:
        print("  197: the row for the coverless track: text=%r desc=%r bounds=%s"
              % (t, (n.get("content-desc") or ""), n.get("bounds")))
PYCV
      if xy=$(text_xy /tmp/ui_cv_cl_songs.xml "Plain Timing" 2>/dev/null || text_xy /tmp/ui_cv_cl_songs.xml "plain" 2>/dev/null); then
        adb shell input tap $xy
        sleep 14
        if dump_ui /tmp/ui_cv_cl_player.xml; then
          if grep -q 'content-desc="Library"' /tmp/ui_cv_cl_player.xml; then
            adb shell input tap $((W / 2)) $((H * 80 / 100))
            sleep 10
          fi
          dump_ui /tmp/ui_cv_cl_player2.xml || true
          adb exec-out screencap -p > shots/197_coverage_coverless_player_en.png
          log "  197_coverage_coverless_player_en.png: the player for a track whose file carries no picture"
          record coverage_coverless
        fi
      else
        log "  MISMATCH 197: the coverless track is not on the Songs shelf"
      fi
    fi
  else
    log "  MISMATCH 197: could not build a coverless file on the runner"
  fi
  log ""
  log "  SHOTS_ONLY=coverage: stopping here"
  exit 0
fi

# ---- SHOTS_ONLY=playerfit: the player at 1.0 and at 1.3, and a coverless file --
# One screen profile and one language per run (PROFILE, APPLANG). Three states,
# each its own launch, each gated: the player at font scale 1.3 with a lyric line
# on screen, the same at 1.0, and the player for a track whose file never had
# artwork at all (synthesised here with lavfi, so it cannot carry a picture).

if [ "${SHOTS_ONLY:-}" = "playerfit" ]; then
  case "${PROFILE:-tall}" in
    short) SPEC="1080x1920 420 short" ;;
    small) SPEC="720x1600 320 small" ;;
    tall)  SPEC="1080x2400 420 tall" ;;
    *) log "  unknown PROFILE"; exit 1 ;;
  esac
  set -- $SPEC
  SIZE_P=$1; DENS=$2; TAG=$3
  W=${SIZE_P%x*}; H=${SIZE_P#*x}
  LANGX=${APPLANG:-en}
  if [ "$LANGX" = "ar" ]; then PICKER_ROW="Arabic (Egyptian)"; else PICKER_ROW="English"; fi
  log "  playerfit $TAG $LANGX: ${SIZE_P} at ${DENS}dpi"

  # a track that carries lyrics, so the strip has a line to draw
  play_with_lyrics() {
    local try sng alb xy
    for try in 1 2 3; do
      adb shell am force-stop $P >/dev/null 2>&1 || true
      sleep 2
      adb shell am start -n $P/com.bocchi.player.MainActivity >/dev/null 2>&1
      wait_for_app || true
      sleep 9
      # Library -> an album -> its first song: the route the coverage run proved,
      # and it does not depend on a Home card being on screen at 1.3.
      tap_desc "Library" || true
      sleep 10
      sng=""
      if dump_ui /tmp/ui_pf_lib.xml; then
        alb=$(python3 ci/library_page.py /tmp/ui_pf_lib.xml --pick-row || true)
        if [ -n "$alb" ] && xy=$(text_xy /tmp/ui_pf_lib.xml "$alb" 2>/dev/null); then
          adb shell input tap $xy
          sleep 13
          dump_ui /tmp/ui_pf_album.xml || true
          sng=$(python3 ci/library_page.py /tmp/ui_pf_album.xml --pick-song 2>/dev/null || true)
          if [ -n "$sng" ] && xy=$(text_xy /tmp/ui_pf_album.xml "$sng" 2>/dev/null); then
            adb shell input tap $xy
            sleep 16
          fi
        fi
      fi
      dump_ui /tmp/ui_pf_after_play.xml || continue
      if ! tab_bar_present /tmp/ui_pf_after_play.xml; then
        return 0   # the player is already up
      fi
      # The mini bar sits just above the tab bar, so its own row says where it
      # is. A flat 80% of the screen height lands in empty space on all three
      # profiles, which is why the player sometimes never came up at all.
      xy=$(python3 ci/mini_bar_xy.py /tmp/ui_pf_after_play.xml "$W" "$H" "${sng:-}" "$try" 2>>"$OUT") || xy=""
      if [ -z "$xy" ]; then
        log "  attempt $try: the mini bar's row was not on the page"
        continue
      fi
      log "  attempt $try: the mini bar is tapped at $xy"
      adb shell input tap $xy
      sleep 11
      dump_ui /tmp/ui_pf_player.xml || continue
      if ! tab_bar_present /tmp/ui_pf_player.xml; then
        return 0
      fi
      log "  attempt $try: the tab bar is still on screen after the bar tap"
    done
    return 1
  }

  # ---- 1.3 ----
  set_night yes
  set_look INSTAGRAM SYSTEM || { log "  COULD NOT WRITE THE PREFERENCES"; exit 1; }
  adb shell am start -n $P/com.bocchi.player.MainActivity >/dev/null 2>&1
  wait_for_app || true
  sleep 9
  set_app_language "$LANGX" "$PICKER_ROW" || { log "  stopping: the language did not take"; exit 1; }
  adb shell wm size "$SIZE_P" >/dev/null 2>&1 || true
  adb shell wm density "$DENS" >/dev/null 2>&1 || true
  adb shell settings put system font_scale 1.3 >/dev/null 2>&1 || true
  sleep 8
  if play_with_lyrics; then
    if tab_bar_present /tmp/ui_pf_player.xml; then
      log "  MISMATCH player13: the bar is still on screen, so this is not the player"
    else
      python3 - /tmp/ui_pf_player.xml <<'PYFIT' | tee -a "$OUT"
import re, sys, xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
def h(n):
    v = [int(x) for x in re.findall(r"\d+", n.get("bounds") or "")]
    return (v[3] - v[1]) if len(v) == 4 else 0
for n in root.iter("node"):
    t = (n.get("text") or "").strip()
    if t:
        print("  fit13: %-46r h=%3dpx %s" % (t[:46], h(n), n.get("bounds")))
PYFIT
      adb exec-out screencap -p > "shots/player_${TAG}_${LANGX}_13.png"
      log "  player_${TAG}_${LANGX}_13.png: the player at font scale 1.3"
      record "player_${TAG}_${LANGX}_13"
    fi
  else
    log "  MISMATCH player13: could not get the player up at 1.3"
  fi

  # ---- 1.0 ----
  adb shell settings put system font_scale 1.0 >/dev/null 2>&1 || true
  sleep 5
  if play_with_lyrics; then
    if tab_bar_present /tmp/ui_pf_player.xml; then
      log "  MISMATCH player10: the bar is still on screen"
    else
      python3 - /tmp/ui_pf_player.xml <<'PYFIT' | tee -a "$OUT"
import re, sys, xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
def h(n):
    v = [int(x) for x in re.findall(r"\d+", n.get("bounds") or "")]
    return (v[3] - v[1]) if len(v) == 4 else 0
for n in root.iter("node"):
    t = (n.get("text") or "").strip()
    if t:
        print("  fit10: %-46r h=%3dpx %s" % (t[:46], h(n), n.get("bounds")))
PYFIT
      adb exec-out screencap -p > "shots/player_${TAG}_${LANGX}_10.png"
      log "  player_${TAG}_${LANGX}_10.png: the player at font scale 1.0"
      record "player_${TAG}_${LANGX}_10"
    fi
  else
    log "  MISMATCH player10: could not get the player up at 1.0"
  fi

  # ---- a file that never had artwork ----
  COVERLESS=no
  if command -v ffmpeg >/dev/null 2>&1; then
    if ffmpeg -y -f lavfi -i "sine=frequency=440:duration=30" -ac 2 -ar 44100 \
         -metadata title="Plain Timing" -metadata artist="No Artwork" \
         -id3v2_version 3 music/plain.mp3 >/dev/null 2>&1; then
      if ffprobe -v error -show_streams music/plain.mp3 2>/dev/null | grep -qiE "attached_pic|codec_type=video"; then
        log "  coverless: the synthesised file reports a picture, which cannot be right"
      else
        COVERLESS=yes
        log "  coverless: synthesised plain.mp3 from a sine, 30s, no picture stream"
        adb push music/plain.mp3 /sdcard/Music/plain.mp3 >/dev/null 2>&1 || true
        adb shell content call --uri content://media/ --method scan_volume --arg external_primary >/dev/null 2>&1 || true
        sleep 8
      fi
    fi
  fi
  if [ "$COVERLESS" = "yes" ]; then
    adb shell settings put system font_scale 1.0 >/dev/null 2>&1 || true
    prep_source INSTAGRAM yes en local
    tap_desc "Library"
    sleep 10
    if dump_ui /tmp/ui_pf_cl.xml; then
      if xy=$(text_xy /tmp/ui_pf_cl.xml "Songs" 2>/dev/null); then adb shell input tap $xy; sleep 10; fi
      dump_ui /tmp/ui_pf_cl_songs.xml || true
      python3 - /tmp/ui_pf_cl_songs.xml <<'PYFIT' | tee -a "$OUT"
import re, sys, xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
found = False
for n in root.iter("node"):
    t = (n.get("text") or "")
    if "Plain" in t or "No Artwork" in t:
        found = True
        print("  coverless row: text=%r desc=%r bounds=%s" % (t, (n.get("content-desc") or ""), n.get("bounds")))
print("  coverless row on the Songs shelf: %s" % ("yes" if found else "no"))
PYFIT
      if xy=$(text_xy /tmp/ui_pf_cl_songs.xml "Plain Timing" 2>/dev/null); then
        adb shell input tap $xy
        sleep 14
        dump_ui /tmp/ui_pf_cl_play.xml || true
        if tab_bar_present /tmp/ui_pf_cl_play.xml 2>/dev/null; then
          adb shell input tap $((W / 2)) $((H * 80 / 100))
          sleep 10
          dump_ui /tmp/ui_pf_cl_player.xml || true
        else
          cp /tmp/ui_pf_cl_play.xml /tmp/ui_pf_cl_player.xml 2>/dev/null || true
        fi
        adb exec-out screencap -p > "shots/coverless_${TAG}_${LANGX}.png"
        log "  coverless_${TAG}_${LANGX}.png: the player for a file with no artwork in it"
        record "coverless_${TAG}_${LANGX}"
      else
        log "  MISMATCH coverless: the synthesised track is not on the Songs shelf"
      fi
    fi
  fi

  adb shell wm size reset >/dev/null 2>&1 || true
  adb shell wm density reset >/dev/null 2>&1 || true
  adb shell settings put system font_scale 1.0 >/dev/null 2>&1 || true
  log ""
  log "  SHOTS_ONLY=playerfit PROFILE=$TAG LANG=$LANGX: stopping here"
  exit 0
fi

# ---- SHOTS_ONLY=search: his empty Search page, and a search that really runs ---
# 0064 gives Search his field, his chips and his tile grid, and gives Home's post
# byline room to grow. This run photographs the byline at the default size and at
# font scale 1.3, then Search in Arabic, dark and light, types a real query, taps
# a tile, switches source with the logcat open, checks Cyberpunk still has the
# original Search, and finally takes the network away to see what Search does
# when the mood request cannot answer.

if [ "${SHOTS_ONLY:-}" = "search" ]; then
  # --- Arabic first, on the emulator before anything else has touched it ----
  # The locale switch stops taking once a run has restarted the framework a few
  # times, so Arabic is the first thing this run does. It runs in a subshell: a
  # failed locale switch stops that attempt, not the rest of the checks.
  (
    prep INSTAGRAM yes ar-EG
    tap_desc "بحث"
    sleep 8
    shot shots/120_search_dark_ar.png "@ARABIC@" "Search in Arabic under the Instagram look"
    record search_dark_ar
  ) || log "  arabic: the locale switch did not take in this run, so Arabic is a gap, not a frame"

  # --- Home's byline, the accessibility half of 0064 -----------------------
  prep INSTAGRAM yes en
  shot shots/110_home_byline_default_en.png "Local" "Home's post byline at the default text size"
  record home_byline_default

  adb shell settings put system font_scale 1.3 >/dev/null 2>&1
  prep INSTAGRAM yes en
  sleep 3
  shot shots/111_home_byline_large_font_en.png "Local" "Home's post byline at font scale 1.3: two lines, neither cut"
  record home_byline_large_font
  adb shell settings put system font_scale 1.0 >/dev/null 2>&1

  # --- Search dark, and the empty page's own parts ------------------------
  prep INSTAGRAM yes en
  tap_desc "Search"
  sleep 8
  shot shots/121_search_dark_en.png "Spotify" "Search under Instagram, dark: his field, his source chips and the tile grid"
  record search_dark_en

  prep INSTAGRAM no en
  tap_desc "Search"
  sleep 8
  shot shots/122_search_light_en.png "Spotify" "the same empty Search page on a white page"
  record search_light_en

  # --- One real mood tile -------------------------------------------------
  prep INSTAGRAM yes en
  tap_desc "Search"
  sleep 8
  tile=no
  if dump_ui /tmp/ui_tile.xml; then
    before=$(python3 ci/ui_texts.py /tmp/ui_tile.xml 2>/dev/null | md5sum)
    xy=$(python3 - /tmp/ui_tile.xml <<'PY'
import re, sys, xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
def box(n):
    v = [int(x) for x in re.findall(r"\d+", n.get("bounds") or "")]
    return v if len(v) == 4 and v[2] > v[0] and v[3] > v[1] else None
# The tile grid sits under the field and the chips: take the topmost clickable
# node that starts below 600px and is at least 200px on a side.
best = None
for n in root.iter("node"):
    if n.get("clickable") != "true":
        continue
    b = box(n)
    if not b or b[1] < 600:
        continue
    if (b[2] - b[0]) < 200 or (b[3] - b[1]) < 200:
        continue
    if best is None or b[1] < best[1]:
        best = b
if best is None:
    sys.exit(1)
print((best[0] + best[2]) // 2, (best[1] + best[3]) // 2)
PY
) || true
    if [ -n "${xy:-}" ]; then
      adb shell input tap $xy
      sleep 10
      if dump_ui /tmp/ui_tile_after.xml; then
        after=$(python3 ci/ui_texts.py /tmp/ui_tile_after.xml 2>/dev/null | md5sum)
        if [ "$before" != "$after" ]; then
          adb exec-out screencap -p > shots/123_search_tile_destination_en.png
          log "  123_search_tile_destination_en.png: a tile opened its own page, the screen changed from the grid"
          record search_tile_destination
          tile=yes
        fi
      fi
    fi
  fi
  if [ "$tile" = no ]; then
    log "  MISMATCH 123: no tile tap changed the screen, so no frame was written"
    dump_ui shots/ui_search_tile_failed.xml || true
  fi

  # --- Device, chosen by its own label, then a fresh query typed into it ---
  # The chip is picked by the name it shows, not by position, and the selection
  # is confirmed before anything is typed: the chip row disables the selected
  # chip, so a selected one is the only one that is not clickable.
  prep INSTAGRAM yes en
  tap_desc "Search"
  sleep 8
  device=no
  if tap_text "Your device"; then
    sleep 8
    if dump_ui /tmp/ui_device.xml; then
      sel=$(python3 - /tmp/ui_device.xml <<'PYDEV'
import re, sys, xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
for n in root.iter("node"):
    if (n.get("text") or "").strip() == "Your device":
        print("selected" if n.get("clickable") == "false" else "not-selected")
        sys.exit(0)
print("missing")
PYDEV
)
      log "  device chip: $sel (the row disables whichever chip is selected)"
      if [ "$sel" = "selected" ]; then device=yes; fi
    fi
  else
    log "  device chip: no chip carrying the label 'Your device' on the page"
  fi

  if [ "$device" = yes ]; then
    # What the page does with nothing typed: its own log window, before the query.
    adb logcat -c >/dev/null 2>&1 || true
    sleep 6
    adb logcat -d > shots/logcat_device_idle.txt 2>/dev/null || true
    log "  device idle window (nothing typed): $(grep -ci 'http' shots/logcat_device_idle.txt 2>/dev/null || true) lines with http, $(grep -c 'line' shots/logcat_device_idle.txt 2>/dev/null || true) lines mentioning 'line'"
    grep -i 'http' shots/logcat_device_idle.txt 2>/dev/null | head -3 | tee -a "$OUT" || true

    typed=no
    if dump_ui /tmp/ui_field.xml; then
      xy=$(python3 - /tmp/ui_field.xml <<'PYFIELD'
import re, sys, xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
def box(n):
    v = [int(x) for x in re.findall(r"\d+", n.get("bounds") or "")]
    return v if len(v) == 4 and v[2] > v[0] and v[3] > v[1] else None
for n in root.iter("node"):
    if "EditText" in (n.get("class") or ""):
        b = box(n)
        if b:
            print((b[0] + b[2]) // 2, (b[1] + b[3]) // 2)
            sys.exit(0)
sys.exit(1)
PYFIELD
) || true
      if [ -n "${xy:-}" ]; then
        adb shell input tap $xy
        sleep 3
        # A clean window that holds the typed query and nothing from before it.
        adb logcat -c >/dev/null 2>&1 || true
        adb shell input text "line"
        sleep 2
        adb shell input keyevent 66
        sleep 12
        adb logcat -d > shots/logcat_device_typed.txt 2>/dev/null || true
        log "  device typed window ('line' into the Device source): $(grep -ci 'http' shots/logcat_device_typed.txt 2>/dev/null || true) lines with http, $(grep -c 'line' shots/logcat_device_typed.txt 2>/dev/null || true) lines mentioning 'line'"
        grep -i 'http' shots/logcat_device_typed.txt 2>/dev/null | head -3 | tee -a "$OUT" || true
        typed=yes
      fi
    fi
    if [ "$typed" = yes ]; then
      shot shots/124_search_typed_device_en.png "line" "a fresh query typed after the Device chip was chosen by its own label"
      record search_typed_device
    else
      log "  MISMATCH 124: could not type into the field, so no typed frame was written"
      dump_ui shots/ui_search_field_failed.xml || true
    fi
  else
    log "  MISMATCH 124: Device was not confirmed selected, so nothing was typed and no frame was written"
    dump_ui shots/ui_search_device_failed.xml || true
  fi

  # --- The original Search, on a look that does not ask for his -----------
  prep CYBERPUNK yes en
  tap_desc "Search"
  sleep 8
  shot shots/126_search_cyberpunk_en.png "Search" "Search under Cyberpunk keeps the app's own page"
  record search_cyberpunk

  # --- And with the network taken away ------------------------------------
  adb shell svc wifi disable >/dev/null 2>&1 || true
  adb shell svc data disable >/dev/null 2>&1 || true
  sleep 5
  prep INSTAGRAM yes en
  tap_desc "Search"
  sleep 10
  if dump_ui /tmp/ui_offline.xml; then
    adb exec-out screencap -p > shots/127_search_offline_en.png
    log "  127_search_offline_en.png: Search with no network, written whatever it shows so the state is on record"
    record search_offline
  else
    log "  offline: the screen could not be dumped at all"
    adb logcat -d > shots/logcat_offline.txt 2>/dev/null || true
  fi
  adb shell svc wifi enable >/dev/null 2>&1 || true
  adb shell svc data enable >/dev/null 2>&1 || true

  log ""
  log "  SHOTS_ONLY=search: the byline, his Search page and a real query, stopping here"
  exit 0
fi

# ---- SHOTS_ONLY=mark: the wordmark, the record's inset, and the marks that ---
# ---- must not change --------------------------------------------------------
# 0061 anchors the record on its own edge, 0062 gives Home his wordmark and 0063
# centres it on the bar and ships the font's licence. This run photographs the
# mark in dark, light, Arabic and at a large font scale, photographs the two tabs
# and the other look that must keep the app's own mark, and leaves the numbers to
# be measured on the frames. Arabic goes first because that switch stops taking
# once the emulator has been up a while.

if [ "${SHOTS_ONLY:-}" = "mark" ]; then
  prep INSTAGRAM yes ar-EG
  shot shots/100_home_mark_dark_ar.png "@ARABIC@" "Home in Arabic under the Instagram look: the mark, the source switch and the avatar"
  record home_mark_dark_ar

  prep INSTAGRAM yes en
  shot shots/101_home_mark_dark_en.png "Local" "Home in the Instagram look, dark: his wordmark on the bar"
  record home_mark_dark_en

  prep INSTAGRAM no en
  shot shots/102_home_mark_light_en.png "Local" "the same mark on a white page"
  record home_mark_light_en

  # A large font scale, for the wordmark against the avatar.
  adb shell settings put system font_scale 1.3 >/dev/null 2>&1
  prep INSTAGRAM yes en
  sleep 3
  shot shots/103_home_mark_large_font_en.png "Local" "Home at font scale 1.3: the mark against the avatar"
  record home_mark_large_font
  adb shell settings put system font_scale 1.0 >/dev/null 2>&1

  # The two tabs that must keep the app's own mark.
  prep INSTAGRAM yes en
  tap_until "Top artists" "Profile"
  shot shots/104_profile_mark_dark_en.png "Top artists" "Profile under Instagram keeps the app's own mark"
  record profile_mark_dark_en

  prep INSTAGRAM yes en
  tap_until "Albums" "Library"
  shot shots/105_library_mark_dark_en.png "Albums" "Library under Instagram keeps the app's own mark"
  record library_mark_dark_en

  # And the other look that draws the post, which must keep the app's mark too.
  prep CYBERPUNK yes en
  shot shots/106_home_cyberpunk_mark_en.png "Local" "Home under Cyberpunk keeps the app's own mark and the record's inset"
  record home_cyberpunk_mark

  log ""
  log "  SHOTS_ONLY=mark: the mark, the inset and the tabs that must not change, stopping here"
  exit 0
fi

# ---- SHOTS_ONLY=scroll: the two entries below the post, clear and tappable ---
# 0059 moved Continue listening and the Replay pill under the post. On the first
# screen the mini player covers the first and the nav bar covers the second, so
# this run scrolls once and asks two questions: are they clear of the chrome
# there, and do their own controls still work from where they now sit.

if [ "${SHOTS_ONLY:-}" = "scroll" ]; then
  prep INSTAGRAM yes en
  if dump_ui /tmp/ui_scroll_play.xml && xy=$(python3 ci/desc_xy.py /tmp/ui_scroll_play.xml "Play"); then
    adb shell input tap $xy
    sleep 12
    log "  scroll: started a track so the mini player is up"
  else
    log "  scroll: could not find the post's play control"
  fi
  # Continue listening and the Replay pill only exist on a Home that has some
  # listening behind it, so this plays the same three tracks the populated run
  # does before it scrolls.
  for t in "Midnight Drive" "Cairo Nights" "Static Bloom"; do
    if scroll_until "$t" 6 Home && tap_text "$t"; then
      sleep 12
      log "  scroll: played $t"
    else
      log "  scroll: could not reach or tap $t"
    fi
  done
  sleep 4
  # Bring the app to the front rather than pressing back until it looks right:
  # the previous run pressed back twice while Home was already showing, walked
  # out to the launcher, and then swiped the app drawer. am start keeps the
  # playback the mini player exists for, which force-stop would not.
  # A relaunch, not just a bring-to-front: Continue listening and the Replay pill
  # are built when Home loads its state, so in the session that did the playing
  # neither exists yet. The populated run had both after this same relaunch, and
  # the mini player survives it.
  prep INSTAGRAM yes en
  sleep 6
  # Tapping the shelf rows leaves the list scrolled past the post, so go back to
  # the top first and then make one measured swipe: the question is what one
  # scroll below the post shows, not what the bottom of the list shows.
  for i in $(seq 1 10); do
    if dump_ui /tmp/ui_scroll_top.xml && grep -qF "Local" /tmp/ui_scroll_top.xml; then
      log "  scroll: back at the top of Home"
      break
    fi
    adb shell input swipe $((W / 2)) $((H / 4)) $((W / 2)) $((H * 3 / 4)) 250
    sleep 2
  done
  adb shell input swipe $((W / 2)) $((H * 2 / 3)) $((W / 2)) $((H * 2 / 5)) 300
  sleep 4

  clear=no
  for i in 1 2 3; do
    if dump_ui /tmp/ui_scroll_shot.xml \
       && python3 ci/above_chrome.py /tmp/ui_scroll_shot.xml "Continue listening" "Open your Replay" >> "$OUT" 2>&1; then
      adb exec-out screencap -p > shots/96_below_post_clear_en.png
      log "  96_below_post_clear_en.png: Continue listening and the Replay pill both clear of the chrome after one scroll"
      clear=yes
      break
    fi
    sleep 4
  done
  if [ "$clear" = no ]; then
    log "  MISMATCH 96: they do not clear the chrome after one scroll"
    dump_ui shots/ui_below_post_not_clear.xml || true
  fi
  record below_post_scroll

  # The banner's own play control, from where it now sits.
  if dump_ui /tmp/ui_banner_tap.xml; then
    xy=$(python3 - /tmp/ui_banner_tap.xml <<'PY'
import re, sys, xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
def box(n):
    v = [int(x) for x in re.findall(r"\d+", n.get("bounds") or "")]
    return v if len(v) == 4 and v[2] > v[0] and v[3] > v[1] else None
heading = None
for n in root.iter("node"):
    if "Continue listening" in (n.get("text") or ""):
        b = box(n)
        if b and (heading is None or b[1] < heading):
            heading = b[1]
plays = [b for n in root.iter("node") if "Play" in (n.get("content-desc") or "") for b in [box(n)] if b]
plays = [b for b in plays if heading is not None and b[1] > heading]
if not plays:
    sys.exit(1)
b = min(plays, key=lambda x: x[1])
print((b[0] + b[2]) // 2, (b[1] + b[3]) // 2)
PY
) || true
    if [ -n "${xy:-}" ]; then
      adb shell input tap $xy
      sleep 8
      if adb shell dumpsys media_session 2>/dev/null | grep -q "state=PLAYING\|state=3"; then
        log "  banner: its play control is reachable where it now sits and playback is running"
      else
        log "  banner: tapped its play control and nothing is playing"
      fi
    else
      log "  banner: could not find a play control below the heading"
    fi
  fi

  # The Replay pill's tap, from where it now sits.
  if dump_ui /tmp/ui_replay_tap.xml && xy=$(python3 ci/desc_xy.py /tmp/ui_replay_tap.xml "Open your Replay"); then
    adb shell input tap $xy
    sleep 8
    if dump_ui /tmp/ui_replay_page.xml && grep -qi "replay" /tmp/ui_replay_page.xml; then
      adb exec-out screencap -p > shots/97_replay_pill_opened_en.png
      log "  97_replay_pill_opened_en.png: the Replay pill's tap opened its page from below the post"
      record replay_pill_opened
    else
      log "  MISMATCH 97: the Replay pill's tap did not open a Replay page"
      dump_ui shots/ui_replay_failed.xml || true
    fi
  else
    log "  replay: could not find the pill to tap"
  fi

  log ""
  log "  SHOTS_ONLY=scroll: stopping here"
  exit 0
fi

# ---- SHOTS_ONLY=final: the whole Home check on one build --------------------
# Three questions, in the order they must be asked, on one device in one run:
# a cold Local launch with tagged tracks and nothing played (the fallback row),
# where a circle goes when it is tapped, and a populated Home whose circles and
# post sit above Continue listening and the Replay pill with a mini player up.
# Cold comes first on purpose: once a track has played, the cold state is gone.

if [ "${SHOTS_ONLY:-}" = "final" ]; then
  ARTISTS="Nova Lane,The Quiet Sea,Layla Rahman,Kite Runner,Bocchi Fixtures"

  circles_shot() {  # $1 = file, $2 = caption
    local i
    for i in 1 2 3; do
      if dump_ui /tmp/ui_final.xml; then
        if python3 ci/stories_above_post.py /tmp/ui_final.xml "$ARTISTS" >> "$OUT" 2>&1 \
           && grep -qF "Local" /tmp/ui_final.xml; then
          adb exec-out screencap -p > "$1"
          log "  $(basename "$1"): circles above the post, Local in force -- $2"
          return 0
        fi
      fi
      sleep 6
    done
    log "  MISMATCH $(basename "$1"): no circle above the post, so no frame was written. $2"
    return 1
  }

  post_shot() {  # $1 = file, $2 = caption: the post itself, for the frame's edge
    local i
    for i in 1 2 3; do
      if dump_ui /tmp/ui_final_post.xml; then
        if grep -qF "Local" /tmp/ui_final_post.xml && grep -qF 'content-desc="Play"' /tmp/ui_final_post.xml; then
          adb exec-out screencap -p > "$1"
          log "  $(basename "$1"): Local in force and the post's own play control on screen -- $2"
          return 0
        fi
      fi
      sleep 6
    done
    log "  MISMATCH $(basename "$1"): no post on screen, so no frame was written. $2"
    return 1
  }

  order_shot() {  # $1 = file, $2 = caption: the first screen's order, measured
    local i
    for i in 1 2 3; do
      if dump_ui /tmp/ui_final_order.xml; then
        if python3 ci/home_order.py /tmp/ui_final_order.xml "$ARTISTS" >> "$OUT" 2>&1; then
          adb exec-out screencap -p > "$1"
          log "  $(basename "$1"): circles and post above Continue listening and the Replay pill -- $2"
          return 0
        fi
      fi
      sleep 6
    done
    log "  MISMATCH $(basename "$1"): the first screen is not in his order, so no frame was written. $2"
    return 1
  }

  # 1. A cold Local launch: tagged tracks on the device, nothing played, the
  # Library never opened.
  prep INSTAGRAM yes en
  sleep 6
  circles_shot shots/90_cold_local_dark_en.png "a cold Local Home in the Instagram look, dark"
  record cold_local_dark

  prep INSTAGRAM no en
  sleep 6
  circles_shot shots/91_cold_local_light_en.png "the same cold Home on a white page"
  record cold_local_light

  # 2. Cyberpunk keeps its own order, so its frame is for the frame's edge and
  # the record's inset, not for the circles it does not draw.
  prep CYBERPUNK yes en
  sleep 6
  post_shot shots/92_cyberpunk_post_dark_en.png "the post under his palette, for the disc's inset from the frame's edge"
  record cyberpunk_post

  # 3. One circle tapped: the page it opens must be that artist's collection.
  prep INSTAGRAM yes en
  sleep 6
  tapped=no
  if dump_ui /tmp/ui_final_tap.xml && xy=$(python3 ci/top_match.py /tmp/ui_final_tap.xml "Kite Runner"); then
    adb shell input tap $xy
    tapped=yes
    sleep 10
  else
    log "  circles: could not find the Kite Runner circle to tap"
  fi
  if [ "$tapped" = "yes" ]; then
    for i in 1 2 3 4; do
      if dump_ui /tmp/ui_final_artist.xml && grep -qF "Kite Runner" /tmp/ui_final_artist.xml \
         && grep -qF "Static Bloom" /tmp/ui_final_artist.xml \
         && grep -qF "Afterglow" /tmp/ui_final_artist.xml; then
        adb exec-out screencap -p > shots/93_circle_destination_en.png
        log "  93_circle_destination_en.png: the circle opened Kite Runner's collection, with both of that artist's tracks on it"
        record circle_destination
        break
      fi
      sleep 5
    done
    if [ ! -s shots/93_circle_destination_en.png ]; then
      log "  MISMATCH 93_circle_destination_en.png: the tap did not land on Kite Runner's collection, so no frame was written"
      dump_ui shots/ui_final_artist_failed.xml || true
    fi
  fi

  # 4. A populated Home: real plays first, then the first screen's order.
  prep INSTAGRAM yes en
  if dump_ui /tmp/ui_final_play.xml && xy=$(python3 ci/desc_xy.py /tmp/ui_final_play.xml "Play"); then
    adb shell input tap $xy
    sleep 12
    if adb shell dumpsys media_session 2>/dev/null | grep -q "state=PLAYING\|state=3"; then
      log "  populated: the feed post is playing"
    else
      log "  populated: NOTHING PLAYING from the feed post"
    fi
  else
    log "  populated: could not find the feed post's play control"
  fi
  for i in 1 2; do
    if dump_ui /tmp/ui_final_home.xml && grep -qF "Local" /tmp/ui_final_home.xml; then
      break
    fi
    adb shell input keyevent 4 >/dev/null 2>&1
    sleep 3
  done
  for t in "Midnight Drive" "Cairo Nights" "Static Bloom"; do
    if scroll_until "$t" 6 Home && tap_text "$t"; then
      sleep 12
      log "  populated: played $t"
    else
      log "  populated: could not reach or tap $t"
    fi
  done
  sleep 4

  prep INSTAGRAM yes en
  sleep 6
  order_shot shots/94_populated_order_dark_en.png "a populated Instagram Home: circles and post above Continue listening and the Replay pill, mini player up"
  record populated_order_dark

  prep INSTAGRAM no en
  sleep 6
  order_shot shots/95_populated_order_light_en.png "the same populated Home on a white page"
  record populated_order_light

  log ""
  log "  SHOTS_ONLY=final: cold circles, the circle's destination and the populated order, stopping here"
  exit 0
fi

# ---- SHOTS_ONLY=local: the first-run circles, and where one of them goes ----
# Nothing is played in this run. The circles here come from the device's own
# tagged artists, which is the source a first run falls back to, so this run
# answers whether that fallback draws and whether a circle opens the collection
# its own card opens.

if [ "${SHOTS_ONLY:-}" = "local" ]; then
  ARTISTS="Nova Lane,The Quiet Sea,Layla Rahman,Kite Runner,Bocchi Fixtures"

  local_shot() {  # $1 = file, $2 = caption
    local i
    for i in 1 2 3; do
      if dump_ui /tmp/ui_local_shot.xml; then
        if python3 ci/stories_above_post.py /tmp/ui_local_shot.xml "$ARTISTS" >> "$OUT" 2>&1 \
           && grep -qF "Local" /tmp/ui_local_shot.xml; then
          adb exec-out screencap -p > "$1"
          log "  $(basename "$1"): an artist name measured above the post, Local in force -- $2"
          return 0
        fi
      fi
      sleep 6
    done
    log "  MISMATCH $(basename "$1"): no artist name above the post, so no frame was written. $2"
    return 1
  }

  prep INSTAGRAM yes en
  sleep 6
  local_shot shots/80_home_local_stories_dark_en.png "Home on Local with tagged fixtures and nothing played, Instagram dark"
  record home_local_stories_dark

  prep INSTAGRAM no en
  sleep 6
  local_shot shots/81_home_local_stories_light_en.png "the same first-run row on a white page"
  record home_local_stories_light

  prep CYBERPUNK yes en
  sleep 6
  # Cyberpunk does not enable the stories row in its look, so this frame is not
  # gated on circles: it is here for the record's margin and the frame's edge.
  # What it must prove is that Home drew at all, on Local, with the post on it.
  cyberpunk_shot() {  # $1 = file, $2 = caption
    local i
    for i in 1 2 3; do
      if dump_ui /tmp/ui_cp_shot.xml; then
        if grep -qF "Local" /tmp/ui_cp_shot.xml && grep -qF 'content-desc="Play"' /tmp/ui_cp_shot.xml; then
          adb exec-out screencap -p > "$1"
          log "  $(basename "$1"): Local in force and the post's own play control on screen -- $2"
          return 0
        fi
      fi
      sleep 6
    done
    log "  MISMATCH $(basename "$1"): no post on screen under Cyberpunk, so no frame was written. $2"
    return 1
  }
  cyberpunk_shot shots/82_home_cyberpunk_stories_dark_en.png "the record's margin and the frame's edge under his palette"
  record home_cyberpunk_stories_dark

  # One circle tapped: the page its own source opens must be the local artist's
  # collection, which holds that artist's tracks and nobody else's.
  prep INSTAGRAM yes en
  sleep 6
  tapped=no
  if dump_ui /tmp/ui_local_tap.xml && xy=$(python3 ci/top_match.py /tmp/ui_local_tap.xml "Kite Runner"); then
    adb shell input tap $xy
    tapped=yes
    sleep 10
  else
    log "  circles: could not find the Kite Runner circle to tap"
  fi
  if [ "$tapped" = "yes" ]; then
    for i in 1 2 3 4; do
      if dump_ui /tmp/ui_artist_page.xml && grep -qF "Kite Runner" /tmp/ui_artist_page.xml \
         && grep -qF "Static Bloom" /tmp/ui_artist_page.xml \
         && grep -qF "Afterglow" /tmp/ui_artist_page.xml; then
        adb exec-out screencap -p > shots/83_home_artist_circle_destination_en.png
        log "  83_home_artist_circle_destination_en.png: the circle opened Kite Runner's local collection, with both of that artist's tracks on it"
        record artist_circle_destination
        break
      fi
      sleep 5
    done
    if [ ! -s shots/83_home_artist_circle_destination_en.png ]; then
      log "  MISMATCH 83_home_artist_circle_destination_en.png: the tap did not land on Kite Runner's collection, so no frame was written"
      dump_ui shots/ui_artist_page_failed.xml || true
    fi
  fi

  log ""
  log "  SHOTS_ONLY=local: first-run circles and the destination of one, stopping here"
  exit 0
fi

# ---- SHOTS_ONLY=localafterlib: does the fallback need the Library visited? ---
# 0058's first-run row reads the device's artists out of the Library page state,
# and that state starts empty. This run visits the Library tab first and comes
# back to Home, so the answer separates "the row is broken" from "the row needs
# the Library to have loaded".

if [ "${SHOTS_ONLY:-}" = "localafterlib" ]; then
  ARTISTS="Nova Lane,The Quiet Sea,Layla Rahman,Kite Runner,Bocchi Fixtures"
  prep INSTAGRAM yes en
  sleep 6
  if tap_desc "Library"; then
    log "  probe: opened the Library tab"
  else
    log "  probe: could not find the Library destination"
  fi
  sleep 12
  if dump_ui /tmp/ui_lib_probe.xml; then
    python3 ci/ui_texts.py /tmp/ui_lib_probe.xml 2>/dev/null | head -3 | tee -a "$OUT"
  fi
  if tap_desc "Home"; then
    log "  probe: back on Home"
  else
    log "  probe: could not find the Home destination"
  fi
  sleep 8
  for i in 1 2 3; do
    if dump_ui /tmp/ui_probe_shot.xml && python3 ci/stories_above_post.py /tmp/ui_probe_shot.xml "$ARTISTS" >> "$OUT" 2>&1; then
      adb exec-out screencap -p > shots/84_home_after_library_dark_en.png
      log "  84_home_after_library_dark_en.png: the circles, after the Library tab was opened once"
      record home_after_library
      break
    fi
    sleep 6
  done
  if [ ! -s shots/84_home_after_library_dark_en.png ]; then
    log "  MISMATCH 84: still no circles above the post after visiting the Library"
    record home_after_library_failed
  fi
  log ""
  log "  SHOTS_ONLY=localafterlib: stopping here"
  exit 0
fi

# ---- SHOTS_ONLY=history: the circles, and the end of the list ---------------
# Two questions the three-frame run could not answer: does the artist row the
# mockup opens with actually draw, and does the end of Home's list clear the
# floating bar. The first needs real listening, because the row is built from
# this device's own Replay summary and not from anything a script can seed; the
# second needs the list walked to its end and measured against the bar's pixels.

if [ "${SHOTS_ONLY:-}" = "history" ]; then
  ARTISTS="Nova Lane,The Quiet Sea,Layla Rahman,Kite Runner,Bocchi Fixtures"

  # A real listen, through the app's own player: the feed post first, then three
  # shelf rows by different artists. Each one is left playing long enough for the
  # stats sampler to record it.
  prep INSTAGRAM yes en
  if dump_ui /tmp/ui_hist.xml && xy=$(python3 ci/desc_xy.py /tmp/ui_hist.xml "Play"); then
    adb shell input tap $xy
    sleep 12
    if adb shell dumpsys media_session 2>/dev/null | grep -q "state=PLAYING\|state=3"; then
      log "  history: the feed post is playing"
    else
      log "  history: NOTHING PLAYING from the feed post"
    fi
  else
    log "  history: could not find the feed post's play control"
  fi
  # Playing from the post can open the now-playing sheet, and a shelf row cannot
  # be reached through it: go back to Home before the shelf taps below.
  for i in 1 2; do
    if dump_ui /tmp/ui_home_back.xml && grep -qF "Your music, on your phone" /tmp/ui_home_back.xml; then
      break
    fi
    adb shell input keyevent 4 >/dev/null 2>&1
    sleep 3
  done
  for t in "Midnight Drive" "Cairo Nights" "Static Bloom"; do
    if scroll_until "$t" 6 Home && tap_text "$t"; then
      sleep 12
      if adb shell dumpsys media_session 2>/dev/null | grep -q "state=PLAYING\|state=3"; then
        log "  history: playing after tapping $t"
      else
        log "  history: nothing playing after tapping $t"
      fi
    else
      log "  history: could not reach or tap $t"
    fi
  done
  adb shell input keyevent 127 >/dev/null 2>&1
  sleep 3

  # A frame is written only when an artist's own name is measured above the post.
  history_shot() {  # $1 = file, $2 = caption
    local i
    for i in 1 2 3; do
      if dump_ui /tmp/ui_hist_shot.xml; then
        if python3 ci/stories_above_post.py /tmp/ui_hist_shot.xml "$ARTISTS" >> "$OUT" 2>&1; then
          adb exec-out screencap -p > "$1"
          log "  $(basename "$1"): an artist name measured above the post -- $2"
          return 0
        fi
      fi
      sleep 6
    done
    log "  MISMATCH $(basename "$1"): no artist name above the post, so no frame was written. $2"
    return 1
  }

  prep INSTAGRAM yes en
  sleep 4
  history_shot shots/73_home_stories_dark_en.png "Home in the Instagram look, dark, with the circles his mockup opens on"
  record home_stories_history_dark

  prep INSTAGRAM no en
  sleep 4
  history_shot shots/74_home_stories_light_en.png "the same circles on a white page"
  record home_stories_history_light

  # The end of the list, measured against the bar's own top edge.
  prep INSTAGRAM yes en
  sleep 4
  if to_bottom 12; then
    log "  history: walked Home to the end of its list"
  else
    log "  history: could not walk Home to the end of its list"
  fi
  if dump_ui /tmp/ui_end.xml; then
    if python3 ci/bar_clearance.py /tmp/ui_end.xml | tee -a "$OUT"; then
      adb exec-out screencap -p > shots/75_home_bottom_en.png
      log "  75_home_bottom_en.png: the last row of Home clears the floating bar -- at the end of the list"
    else
      adb exec-out screencap -p > shots/76_home_bottom_behind_bar_en.png
      log "  76_home_bottom_behind_bar_en.png: the last row of Home does NOT clear the bar -- at the end of the list"
    fi
  else
    log "  (no ui dump at the end of the list)"
  fi
  record home_bottom

  log ""
  log "  SHOTS_ONLY=history: circles and the end of the list, stopping here"
  exit 0
fi

# ---- 42 first: the Arabic Appearance page, while the emulator is fresh -----
# The device-locale switch stops taking after 40-odd frames of emulator work, and
# this page is the one Arabic frame that has never been captured, so it is the
# first thing the run does. Everything after it runs in English.

prep_screen INSTAGRAM yes ar-EG appearance
scroll_until "إنستجرام" 5 الرئيسية; shot shots/42_theme_picker_dark_ar.png "إنستجرام" "the Appearance page in Arabic" "@BAR@" الرئيسية
record theme_picker_dark_ar

prep INSTAGRAM yes en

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

# ---- 33 to 60: the twelve looks, his eight on Home, and the two headings ----
# Order is deliberate: everything that needs no locale switch runs first, and the
# two Arabic frames run last, because the Arabic switch has died late in three
# runs in a row and takes whatever is behind it down with it.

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

# 0054's Appearance page: the top, the tile grid, the selected border on a dark
# tile and on a light one, then the mode row under the grid. 'Retro Analog' and
# 'Dreamy Pastel' are labels only his themes carry; 'Liquid Glass' was not.
prep_screen INSTAGRAM yes en appearance
scroll_until "Instagram" 3 Home; shot shots/40_theme_picker_top_dark_en.png "Instagram" "the Appearance page at its top" "@BAR@" Home
record theme_picker_top_dark_en

scroll_until "Retro Analog" 8 Home; shot shots/57_theme_grid_dark_en.png "Retro Analog" "the theme grid: twelve tiles, and whether the names fit inside them" "@BAR@" Home
record theme_grid_dark_en

tap_text "Instagram"; sleep 2
scroll_until "Instagram" 8 Home; shot shots/58_theme_tile_selected_dark_en.png "Instagram" "the selected border on a dark tile" "@BAR@" Home
record theme_tile_selected_dark_en

tap_text "Dreamy Pastel"; sleep 2
scroll_until "Dreamy Pastel" 8 Home; shot shots/59_theme_tile_selected_light_en.png "Dreamy Pastel" "the selected border on a light tile" "@BAR@" Home
record theme_tile_selected_light_en

scroll_until "dark mode" 10 Home; shot shots/60_theme_mode_row_dark_en.png "dark mode" "the mode row under the grid: System, Light, Dark" "@BAR@" Home
record theme_mode_row_dark_en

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

# ---- 43: the Appearance page at the largest font scale ---------------------

adb shell settings put system font_scale 1.3
prep_screen INSTAGRAM yes en appearance
scroll_until "Instagram" 5 Home; shot shots/43_theme_picker_largefont_dark_en.png "Instagram" "the Appearance page at the largest font scale: nothing clipped" "@BAR@" Home
record theme_picker_largefont_dark_en
adb shell settings put system font_scale 1.0

# ---- the two Arabic frames, last, so their failure costs nothing -----------

prep INSTAGRAM yes ar-EG
tap_until "الألبومات" "المكتبة" && adb shell input swipe $((W / 2)) $((H * 3 / 4)) $((W / 2)) $((H / 2)) 250 && sleep 3; shot shots/53_library_metadata_dark_ar.png "Line Timing" "the same row in Arabic: his title and metadata line, and the section label without tracking"
record library_metadata_dark_ar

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
