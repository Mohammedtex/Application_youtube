#!/bin/bash
set -x
mkdir -p out
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell wm size > out/size.txt
read W H < <(adb shell wm size | grep -o '[0-9]*x[0-9]*' | tail -1 | tr 'x' ' ')
adb shell am start -n com.kidtv.safe/.MainActivity
sleep 8
adb exec-out screencap -p > out/1-setup.png
adb shell am force-stop com.kidtv.safe
E64=$(printf '%s' "<?xml version='1.0' encoding='utf-8' standalone='yes' ?><map><string name=\"secret\">a7028af05c112e28131c9c560c8874b1693d67c78c03fd85225c2d28d833526e</string></map>" | base64 -w0)
adb shell "echo $E64 | base64 -d | run-as com.kidtv.safe sh -c 'mkdir -p shared_prefs && cat > shared_prefs/kid.xml'"
adb shell am start -n com.kidtv.safe/.MainActivity
sleep 6
adb exec-out screencap -p > out/0a-vide.png
for xy in "242 165" "242 165" "242 248" "242 248" "190 207" "294 207"; do adb shell input tap $xy; sleep 0.6; done
sleep 2
adb exec-out screencap -p > out/0b-menu.png
tapText() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null
  adb shell cat /sdcard/ui.xml > /tmp/ui.xml
  B=$(python3 -c "
import re,sys
x=open('/tmp/ui.xml',encoding='utf-8').read()
m=re.search(r'text=\"'+re.escape(sys.argv[1])+r'\"[^>]*?bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]',x)
print((int(m.group(1))+int(m.group(3)))//2,(int(m.group(2))+int(m.group(4)))//2) if m else print('')
" "$1")
  echo "tap '$1' -> $B"
  [ -n "$B" ] && adb shell input tap $B
}
tapText "Modifier les chaînes ici"; sleep 2
adb shell input text "@SuperSimpleSongs"; sleep 1
adb shell input keyevent KEYCODE_BACK; sleep 1
adb exec-out screencap -p > out/0c-saisie.png
tapText "ENREGISTRER" || true; tapText "Enregistrer"; sleep 12
adb exec-out screencap -p > out/0d-resultat.png
tapText "Reprendre la lecture"; sleep 25
adb exec-out screencap -p > out/0e-grille.png
adb shell am force-stop com.kidtv.safe
SRC=$(printf 'Super Simple Songs\tC\tUCLsooMJoIpl_7ux2jvdPB-Q\nChaine 2\tC\tUCbCmjCuTUZos6Inko4u57UQ\n')
XML="<?xml version='1.0' encoding='utf-8' standalone='yes' ?><map><string name=\"secret\">a7028af05c112e28131c9c560c8874b1693d67c78c03fd85225c2d28d833526e</string><string name=\"sources\">$SRC</string></map>"
B64=$(printf '%s' "$XML" | base64 -w0)
adb shell "echo $B64 | base64 -d | run-as com.kidtv.safe sh -c 'mkdir -p shared_prefs && cat > shared_prefs/kid.xml'"
adb shell run-as com.kidtv.safe cat shared_prefs/kid.xml > out/prefs.txt
adb logcat -c
adb shell am start -n com.kidtv.safe/.MainActivity
sleep 30
adb exec-out screencap -p > out/2-grille.png
adb shell input tap 110 130
sleep 6
adb exec-out screencap -p > out/3a-lecture.png
sleep 12
adb exec-out screencap -p > out/3b-lecture.png
adb shell input tap 320 160
sleep 1
adb exec-out screencap -p > out/4-controles.png
adb shell input keyevent KEYCODE_BACK
sleep 3
adb shell input tap 608 30
sleep 2
adb exec-out screencap -p > out/5-cadenas.png
adb shell dumpsys package com.google.android.webview | grep -m1 versionName > out/webview.txt
adb logcat -d | grep -iE "chromium|console|kidtv|AndroidRuntime" | tail -150 > out/logcat.txt
true
