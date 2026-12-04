#!/bin/bash
set -x
mkdir -p shots
P=com.bocchi.player
adb wait-for-device
adb shell settings put global hide_error_dialogs 1 || true
adb shell input keyevent 82 || true
APK=$(ls app/build/outputs/apk/prod/debug/*x86_64*.apk | head -1)
adb install -r "$APK"
adb shell pm grant $P android.permission.READ_MEDIA_AUDIO || true
adb shell pm grant $P android.permission.POST_NOTIFICATIONS || true
adb shell mkdir -p /sdcard/Music
for f in music/*.mp3; do
  adb push "$f" /sdcard/Music/
  adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d "file:///sdcard/Music/$(basename $f)" >/dev/null
done
adb shell content call --uri content://media/ --method scan_volume --arg external_primary || true
sleep 10

# Screen geometry, so every tap below is a fraction of the device rather than a
# number that only fits one emulator image.
SIZE=$(adb shell wm size | tr -d '\r' | sed 's/.*: //')
W=${SIZE%x*}
H=${SIZE#*x}
echo "screen ${W}x${H}" > shots/screen.txt

# Taps a visible node by its text or content description. Prints nothing and
# fails when the node is not on screen, so the caller can fall back.
tap_node() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  adb pull /sdcard/ui.xml /tmp/ui.xml >/dev/null 2>&1 || return 1
  python3 - "$1" <<'PY'
import sys, re, xml.etree.ElementTree as ET
want = sys.argv[1].lower()
root = ET.parse('/tmp/ui.xml').getroot()
for n in root.iter('node'):
    text = (n.get('text') or '') + ' ' + (n.get('content-desc') or '')
    if want in text.lower():
        b = [int(v) for v in re.findall(r'\d+', n.get('bounds'))]
        print((b[0] + b[2]) // 2, (b[1] + b[3]) // 2)
        sys.exit(0)
sys.exit(1)
PY
}

tap_text() {  # $1 = text, $2 = screenshot to take right after (optional)
  local xy
  xy=$(tap_node "$1") || return 1
  adb shell input tap $xy
  return 0
}

adb shell am start -n $P/com.music.bitchord.MainActivity
sleep 25
adb exec-out screencap -p > shots/01_first_launch.png
adb shell uiautomator dump /sdcard/ui1.xml; adb pull /sdcard/ui1.xml shots/ui1.xml || true

# The welcome is two pages: a name, then the account page, which is skippable
# and has to be skipped here because nothing on this emulator is signed in.
tap_text "Your name" || adb shell input tap $((W / 2)) $((H * 76 / 100))
sleep 2
adb shell input text "Mostafa"
sleep 1
# The keyboard's own Done is what the field answers to; tapping "Next" under it
# was landing on the keyboard instead.
adb shell input keyevent 66
sleep 6
tap_text "Next" || true
sleep 4
adb exec-out screencap -p > shots/01b_welcome_connect.png
# The welcome's skip says "Skip, use my own files", and it is drawn after the
# name step, so one tap can land before it exists. Keep tapping until it is
# gone: a screen with no skip left is the only proof the welcome is behind us.
for i in $(seq 1 6); do
  if tap_text "Skip" >/dev/null 2>&1; then sleep 4; else break; fi
done
# Wait for Home itself rather than for a fixed number of seconds: the brand
# name only exists once the welcome is gone.
HOME_UP=0
# Home is proven by a library row, not by the wordmark: the welcome can carry
# the brand too, which is how a run once reported home_up=1 with the sign-in
# page on screen.
for i in $(seq 1 18); do
  if tap_node "Midnight Drive" >/dev/null 2>&1; then HOME_UP=1; break; fi
  if tap_node "Skip" >/dev/null 2>&1; then tap_text "Skip" >/dev/null 2>&1 || true; fi
  sleep 5
done
echo "home_up=$HOME_UP" > shots/home_reached.txt
sleep 8
adb exec-out screencap -p > shots/02_home.png
adb shell uiautomator dump /sdcard/ui2a.xml; adb pull /sdcard/ui2a.xml shots/ui2a.xml || true
tap_text "Midnight Drive" || adb shell input tap $((W * 3 / 10)) $((H * 55 / 100))
sleep 10
adb exec-out screencap -p > shots/03_after_tap.png
adb shell dumpsys media_session | grep -E "state=PlaybackState|description=" | head -5 > shots/playback.txt
adb shell uiautomator dump /sdcard/ui2.xml; adb pull /sdcard/ui2.xml shots/ui2.xml || true

# Now Playing: the mini player at the foot of the page.
adb shell input tap $((W / 2)) $((H * 94 / 100)); sleep 8
adb exec-out screencap -p > shots/05_now_playing.png
tap_text "Open lyrics"; sleep 8
adb exec-out screencap -p > shots/06_lyrics.png
adb shell uiautomator dump /sdcard/ui3.xml; adb pull /sdcard/ui3.xml shots/ui3.xml || true
# The translate disc, and what the service actually answered.
adb logcat -c
tap_text "Translate lyrics" || true
sleep 14
adb exec-out screencap -p > shots/07_translated.png
adb shell uiautomator dump /sdcard/ui4.xml; adb pull /sdcard/ui4.xml shots/ui_translated.xml || true
adb logcat -d | grep -iE "LyricsTranslation|OkHttp|HTTP" | tail -40 > shots/translation_log.txt || true

# The sound sheet, from the chip beside 8D in the middle of the player.
adb shell input keyevent 4
sleep 2
tap_text "Sound" || true
sleep 4
adb exec-out screencap -p > shots/08_sound_sheet.png
adb shell uiautomator dump /sdcard/ui5.xml; adb pull /sdcard/ui5.xml shots/ui_sound_sheet.xml || true
adb shell input keyevent 4
sleep 2

adb logcat -d -s AndroidRuntime:E > shots/crash.txt || true
adb shell "cmd locale set-app-locales $P --locales ar-EG" || adb shell "settings put system system_locales ar-EG" || true
adb shell am force-stop $P; adb shell am start -n $P/com.music.bitchord.MainActivity; sleep 25
adb exec-out screencap -p > shots/04_arabic_home.png

# ---------------------------------------------------------------------------
# Airplane mode: the whole app has to work with no connection at all.
# Launch, browse the local library, play, open Now Playing, open lyrics.
# ---------------------------------------------------------------------------
adb shell cmd connectivity airplane-mode enable || adb shell settings put global airplane_mode_on 1
adb shell svc wifi disable || true
adb shell svc data disable || true
sleep 6
adb shell settings get global airplane_mode_on | tr -d '\r' > shots/airplane_on.txt
# The ping has to fail; if it succeeds the device was never offline and the
# rest of this section proves nothing.
if adb shell ping -c 1 -W 3 8.8.8.8 > /tmp/ping.txt 2>&1; then
  echo "NETWORK STILL UP" > shots/airplane_network.txt
else
  echo "offline: ping failed" > shots/airplane_network.txt
fi
cat /tmp/ping.txt >> shots/airplane_network.txt || true

adb shell am force-stop $P
adb logcat -c
adb shell am start -n $P/com.music.bitchord.MainActivity
sleep 30
adb exec-out screencap -p > shots/10_airplane_launch.png
adb shell uiautomator dump /sdcard/ui10.xml; adb pull /sdcard/ui10.xml shots/ui_airplane_launch.xml || true
sleep 10
adb exec-out screencap -p > shots/11_airplane_home.png

# Play from the local shelf, and prove it: tap the row by its text, then wait
# for the session to report PLAYING. A tap that lands and a tap that misses
# look identical in a screenshot, so the state is the test.
: > shots/airplane_playback.txt
PLAYING=0
for attempt in 1 2 3; do
  tap_text "Afterglow" || tap_text "Midnight Drive" || adb shell input tap $((W * 3 / 10)) $((H * 55 / 100))
  for i in $(seq 1 6); do
    sleep 3
    adb shell dumpsys media_session | grep -E "state=PlaybackState" | head -3 >> shots/airplane_playback.txt
    if adb shell dumpsys media_session | grep -q "state=3\|state=PLAYING"; then PLAYING=1; break 2; fi
  done
done
echo "playing=$PLAYING" >> shots/airplane_playback.txt
sleep 3
adb exec-out screencap -p > shots/12_airplane_playing.png

# Now Playing, then lyrics.
adb shell input tap $((W / 2)) $((H * 94 / 100)); sleep 10
adb exec-out screencap -p > shots/13_airplane_now_playing.png
tap_text "Open lyrics"; sleep 10
adb exec-out screencap -p > shots/14_airplane_lyrics.png
adb shell uiautomator dump /sdcard/ui14.xml; adb pull /sdcard/ui14.xml shots/ui_airplane_lyrics.xml || true
# Translate with the network down: it must say so, not fail silently.
adb logcat -c
tap_text "Translate lyrics" || true
sleep 10
adb exec-out screencap -p > shots/15_airplane_translate.png
adb logcat -d | grep -iE "LyricsTranslation|UnknownHost|Unable to resolve" | tail -20 > shots/airplane_translation_log.txt || true

# A crash, or a network call that threw while there was no network, fails the run.
adb logcat -d -s AndroidRuntime:E > shots/airplane_crash.txt || true
adb logcat -d | grep -iE "UnknownHostException|ConnectException|SocketTimeout|No address associated|Unable to resolve host" | head -20 > shots/airplane_network_errors.txt || true
adb logcat -d | grep -iE "ANR in $P|FATAL EXCEPTION" | head -5 > shots/airplane_anr.txt || true
wc -c shots/airplane_crash.txt shots/airplane_network_errors.txt shots/airplane_anr.txt > shots/airplane_summary.txt
cat shots/airplane_playback.txt >> shots/airplane_summary.txt
ls -la shots
