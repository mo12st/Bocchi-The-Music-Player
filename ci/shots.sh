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
adb shell am start -n $P/com.music.bitchord.MainActivity
sleep 25
adb exec-out screencap -p > shots/01_first_launch.png
adb shell uiautomator dump /sdcard/ui1.xml; adb pull /sdcard/ui1.xml shots/ui1.xml || true
sleep 15
adb exec-out screencap -p > shots/02_home.png
# tap roughly on first row of Recently added
adb shell input tap 300 1100; sleep 8
adb exec-out screencap -p > shots/03_after_tap.png
adb shell dumpsys media_session | grep -E "state=PlaybackState|description=" | head -5 > shots/playback.txt
adb shell uiautomator dump /sdcard/ui2.xml; adb pull /sdcard/ui2.xml shots/ui2.xml || true
adb logcat -d -s AndroidRuntime:E > shots/crash.txt || true
adb shell "cmd locale set-app-locales $P --locales ar-EG" || adb shell "settings put system system_locales ar-EG" || true
adb shell am force-stop $P; adb shell am start -n $P/com.music.bitchord.MainActivity; sleep 25
adb exec-out screencap -p > shots/04_arabic_home.png
