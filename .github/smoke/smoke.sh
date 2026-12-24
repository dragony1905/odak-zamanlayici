#!/bin/bash
# Emülatörde Odak Zamanlayıcı'yı kurar, ekranları açar, sayacı başlatır; ekran görüntüsü ve çökme kaydı toplar.
set -u
OUT=smoke-out; mkdir -p $OUT
adb root || true; sleep 4; adb wait-for-device
adb install -r -g app/build/outputs/apk/debug/app-debug.apk 2>&1 | tee $OUT/install.txt
adb logcat -c
P=com.dragony.odakzamanlayici
R=$P/.timer.OdakReceiver
shot() { sleep "$2"; adb exec-out screencap -p > $OUT/$1.png; }

for mode in no yes; do
  adb shell cmd uimode night $mode; sleep 2
  adb shell am start -W -n $P/.ui.MainActivity >> $OUT/steps.txt 2>&1
  shot main-$mode 6
  adb shell am broadcast -n $R -a com.dragony.odakzamanlayici.action.START >> $OUT/steps.txt 2>&1
  shot running-$mode 8
  adb shell input swipe 160 560 160 80 300; shot stats-$mode 3; adb shell input swipe 160 560 160 80 300; shot stats2-$mode 3
  adb shell am broadcast -n $R -a com.dragony.odakzamanlayici.action.PAUSE >> $OUT/steps.txt 2>&1
  adb shell am broadcast -n $R -a com.dragony.odakzamanlayici.action.RESET >> $OUT/steps.txt 2>&1
  adb shell am start -W -n $P/.ui.SettingsActivity >> $OUT/steps.txt 2>&1
  shot settings-$mode 5
  adb shell input swipe 160 560 160 80 300; shot settings2-$mode 3; adb shell input swipe 160 560 160 80 300; shot settings3-$mode 3
  adb shell am force-stop $P; sleep 2
done
# Custom preset (third segment) in dark mode
adb shell am start -W -n $P/.ui.MainActivity >> $OUT/steps.txt 2>&1; sleep 4
adb shell input tap 251 129; shot custom 3
adb shell input tap 68 129; sleep 1
adb shell am force-stop $P; sleep 1
# Notification shade with the running countdown
adb shell am start -W -n $P/.ui.MainActivity >> $OUT/steps.txt 2>&1; sleep 4
adb shell am broadcast -n $R -a com.dragony.odakzamanlayici.action.START >> $OUT/steps.txt 2>&1
sleep 3; adb shell cmd statusbar expand-notifications; shot notification 3
adb shell cmd statusbar collapse
# Skip twice: focus -> short break (running) -> focus
adb shell am broadcast -n $R -a com.dragony.odakzamanlayici.action.SKIP >> $OUT/steps.txt 2>&1
shot break 4
adb shell dumpsys activity activities | grep -E "topResumedActivity" | head -1 | tee -a $OUT/steps.txt
adb logcat -d -b crash > $OUT/crash.txt
adb logcat -d '*:E' > $OUT/errors.txt
adb logcat -d > $OUT/full.txt
echo "--- crash buffer ---"; head -150 $OUT/crash.txt
grep -iE "odak|AndroidRuntime|FATAL" $OUT/full.txt | head -80
