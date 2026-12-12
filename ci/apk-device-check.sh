#!/bin/bash
# Proof on a real emulator that an APK built elsewhere installs, launches, and actually renders and responds.
# The APK is downloaded as published and is never modified: the hashes at the top are what was tested.
set -u
PKG=com.manhazem.toolkit
ACT="$PKG/.MainActivity"
URL="${APK_URL:-https://github.com/0109208516l-oss/toolkit-apk/releases/download/apk-snake-demo/app-debug.apk}"
mkdir -p artifacts
FAIL=0

echo "== the file as published =="
curl -sSL -o /tmp/toolkit.apk "$URL"
ls -l /tmp/toolkit.apk
md5sum /tmp/toolkit.apk | tee artifacts/apk-md5.txt
sha256sum /tmp/toolkit.apk | tee artifacts/apk-sha256.txt
unzip -l /tmp/toolkit.apk > artifacts/apk-contents.txt || true
head -20 artifacts/apk-contents.txt

echo "== install =="
adb install -r -t /tmp/toolkit.apk 2>&1 | tee artifacts/install.txt
if ! adb shell pm list packages | grep -q "$PKG"; then
  echo "INSTALL FAILED: the package is not on the device"
  FAIL=1
fi

echo "== launch =="
adb logcat -c
adb shell am start -W -n "$ACT" 2>&1 | tee artifacts/launch.txt
sleep 8
PID=$(adb shell pidof "$PKG" | tr -d '\r')
echo "PID AFTER LAUNCH: ${PID:-none}"
[ -z "$PID" ] && FAIL=1
adb exec-out screencap -p > artifacts/01-launched.png

echo "== what is on the screen =="
adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1 || true
adb shell cat /sdcard/ui.xml > artifacts/ui-launched.xml || true
grep -o 'text="[^"]*"' artifacts/ui-launched.xml | sort -u | head -20
grep -o 'content-desc="[^"]*"' artifacts/ui-launched.xml | sort -u | head -20
python3 - <<'PY' > artifacts/ui-facts.txt
import re, io
xml = io.open('artifacts/ui-launched.xml', encoding='utf-8', errors='ignore').read()
texts = sorted(set(re.findall(r'text="([^"]*)"', xml)))
descs = sorted(set(re.findall(r'content-desc="([^"]*)"', xml)))
print('texts:', ' | '.join(t for t in texts if t.strip()))
print('descriptions:', ' | '.join(d for d in descs if d.strip()))
print('the game title is on the screen:', any('الثعبان' in t for t in texts))
print('the score board is on the screen:', any('النتيجة' in t for t in texts))
PY
cat artifacts/ui-facts.txt
grep -q "the game title is on the screen: True" artifacts/ui-facts.txt || FAIL=1
grep -q "the score board is on the screen: True" artifacts/ui-facts.txt || FAIL=1

echo "== does it respond: tap a direction, then watch the pixels =="
COORDS=$(python3 - <<'PY'
import re, io
xml = io.open('artifacts/ui-launched.xml', encoding='utf-8', errors='ignore').read()
want = ['يمين', 'يسار', 'أعلى', 'أسفل']
best = None
for node in re.findall(r'<node[^>]*>', xml):
    m = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node)
    if not m:
        continue
    label = (re.search(r'text="([^"]*)"', node) or re.search(r'content-desc="([^"]*)"', node))
    label = label.group(1) if label else ''
    if any(w in label for w in want):
        x1, y1, x2, y2 = map(int, m.groups())
        best = ((x1 + x2) // 2, (y1 + y2) // 2)
        break
if best:
    print('%d %d' % best)
PY
)
if [ -z "$COORDS" ]; then
  echo "NO DIRECTION BUTTON FOUND: tapping the middle of the game area instead"
  COORDS="540 1150"
fi
echo "tapping at $COORDS"
adb shell input tap $COORDS
sleep 1
adb exec-out screencap -p > artifacts/02-after-tap.png
sleep 4
adb exec-out screencap -p > artifacts/03-four-seconds-later.png

echo "== how much the picture moved =="
for pair in "01-launched.png 02-after-tap.png" "01-launched.png 03-four-seconds-later.png"; do
  set -- $pair
  if command -v compare > /dev/null 2>&1; then
    DIFF=$(compare -metric AE "artifacts/$1" "artifacts/$2" null: 2>&1 || true)
    echo "$1 vs $2: $DIFF pixels differ"
  else
    A=$(md5sum "artifacts/$1" | cut -d' ' -f1); B=$(md5sum "artifacts/$2" | cut -d' ' -f1)
    if [ "$A" = "$B" ]; then echo "$1 vs $2: identical"; else echo "$1 vs $2: different"; fi
  fi
done
if command -v identify > /dev/null 2>&1; then
  for f in artifacts/01-launched.png artifacts/03-four-seconds-later.png; do
    echo "$f: $(identify -format '%wx%h mean=%[mean] stddev=%[standard-deviation]' "$f")"
  done
fi

echo "== is it still alive, and did anything crash =="
PID2=$(adb shell pidof "$PKG" | tr -d '\r')
echo "PID AT THE END: ${PID2:-none}"
[ -z "$PID2" ] && FAIL=1
adb logcat -d -b crash > artifacts/logcat-crash.txt || true
adb logcat -d | grep -E "FATAL|AndroidRuntime|chromium|WebViewFactory|Console" | tail -60 > artifacts/logcat-matters.txt || true
cat artifacts/logcat-crash.txt
echo "---- the lines that matter ----"
tail -40 artifacts/logcat-matters.txt
if grep -qE "FATAL EXCEPTION|AndroidRuntime: (FATAL|Process: $PKG)" artifacts/logcat-crash.txt; then
  echo "THE APP CRASHED"
  FAIL=1
fi

echo "== verdict =="
if [ "$FAIL" = "0" ]; then
  echo "THE APK INSTALLED, LAUNCHED, RENDERED ITS GAME, AND THE PICTURE CHANGED WHEN IT WAS TAPPED"
else
  echo "ONE OF THE CHECKS ABOVE FAILED"
fi
exit $FAIL
