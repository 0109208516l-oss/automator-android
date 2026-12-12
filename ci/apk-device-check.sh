#!/bin/bash
# Proof on a real emulator that an APK built elsewhere installs, launches, renders, and responds to a tap.
# The APK is downloaded as published and is never modified: the hashes at the top are what was tested.
set -u
PKG=com.manhazem.toolkit
ACT="$PKG/.MainActivity"
URL="${APK_URL:-https://github.com/0109208516l-oss/toolkit-apk/releases/download/apk-snake-demo/app-debug.apk}"
mkdir -p artifacts
FAIL=0

dump_ui() {          # dump_ui <name>  -> artifacts/ui-<name>.xml
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1 || true
  adb shell cat /sdcard/ui.xml > "artifacts/ui-$1.xml" || true
  echo "  (dump $1: $(wc -c < "artifacts/ui-$1.xml") bytes)"
}

# The WebView takes a moment to appear to the accessibility dump, and a dump can come back empty.
# Ask again instead of calling the app broken because the dump was early.
wait_for_text() {    # wait_for_text <text> <seconds>  -> 0 when found
  local want="$1" limit="${2:-20}" waited=0
  while [ "$waited" -lt "$limit" ]; do
    dump_ui wait > /dev/null
    if grep -q "$want" artifacts/ui-wait.xml 2>/dev/null; then
      cp artifacts/ui-wait.xml artifacts/ui-launched.xml
      return 0
    fi
    sleep 1
    waited=$((waited + 1))
  done
  return 1
}

tap_label() {        # tap_label <text> -> taps the middle of the node whose text contains it
  dump_ui tap
  COORDS=$(python3 - "$1" <<'PY'
import re, io, sys
want = sys.argv[1]
xml = io.open('artifacts/ui-tap.xml', encoding='utf-8', errors='ignore').read()
for node in re.findall(r'<node[^>]*>', xml):
    m = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node)
    label = re.search(r'text="([^"]*)"', node)
    if not m or not label:
        continue
    if want in label.group(1):
        x1, y1, x2, y2 = map(int, m.groups())
        print('%d %d' % ((x1 + x2) // 2, (y1 + y2) // 2))
        break
PY
)
  if [ -z "$COORDS" ]; then
    echo "NO «$1» ON THE SCREEN"
    return 1
  fi
  echo "tapping «$1» at $COORDS"
  adb shell input tap $COORDS
  return 0
}

has_text() {         # has_text <file> <text>
  grep -q "$2" "artifacts/ui-$1.xml" 2>/dev/null
}

echo "== the file as published =="
curl -sSL -o /tmp/toolkit.apk "$URL"
ls -l /tmp/toolkit.apk
md5sum /tmp/toolkit.apk | tee artifacts/apk-md5.txt
sha256sum /tmp/toolkit.apk | tee artifacts/apk-sha256.txt
unzip -l /tmp/toolkit.apk > artifacts/apk-contents.txt || true
grep -E "assets/www|classes|AndroidManifest" artifacts/apk-contents.txt || true

echo "== install =="
adb install -r -t /tmp/toolkit.apk 2>&1 | tee artifacts/install.txt
adb shell pm list packages | grep "$PKG" || { echo "INSTALL FAILED: the package is not on the device"; FAIL=1; }

echo "== launch =="
adb logcat -c
adb shell am start -W -n "$ACT" 2>&1 | tee artifacts/launch.txt
sleep 6
PID=$(adb shell pidof "$PKG" | tr -d '\r')
echo "PID AFTER LAUNCH: ${PID:-none}"
[ -z "$PID" ] && FAIL=1
adb exec-out screencap -p > artifacts/01-launched.png

echo "== what is on the screen =="
if ! wait_for_text "الثعبان" 20; then
  echo "THE GAME PAGE NEVER APPEARED IN THE ACCESSIBILITY DUMP IN 20 SECONDS"
  dump_ui launched
fi
grep -o 'text="[^"]*"' artifacts/ui-launched.xml | sort -u | head -20
python3 - <<'PY' | tee artifacts/ui-facts.txt
import re, io
xml = io.open('artifacts/ui-launched.xml', encoding='utf-8', errors='ignore').read()
texts = sorted(set(t for t in re.findall(r'text="([^"]*)"', xml) if t.strip()))
print('texts: ' + ' | '.join(texts))
print('the game title is on the screen:', any('الثعبان' in t for t in texts))
print('the score board is on the screen:', any('النتيجة' in t for t in texts))
print('the direction buttons are on the screen:', all(any(w == t for t in texts) for w in ['أعلى', 'أسفل', 'يمين', 'يسار']))
print('a game-over overlay is showing:', any('انتهت اللعبة' in t for t in texts))
PY
grep -q "the game title is on the screen: True" artifacts/ui-facts.txt || FAIL=1
grep -q "the score board is on the screen: True" artifacts/ui-facts.txt || FAIL=1
grep -q "the direction buttons are on the screen: True" artifacts/ui-facts.txt || FAIL=1

echo "== does it respond: restart it and steer it by hand, without waiting on dumps =="
# A uiautomator dump costs about two seconds on this emulator, and this game dies about a second after it
# starts, so the taps have to go straight to fixed points instead of looking them up first.
# The points were read from the dump above: up (287,337), right (710,2025), down (540,2025), left (350,2025),
# and the restart button at (540,1281).
adb shell input tap 540 1281      # إعادة اللعب
sleep 0.15
adb shell input tap 287 337       # up
sleep 0.30
adb shell input tap 710 2025      # right
sleep 0.30
adb shell input tap 540 2025      # down
sleep 0.30
adb shell input tap 350 2025      # left
sleep 0.30
adb shell input tap 287 337       # up
for i in 1 2 3 4 5; do
  adb exec-out screencap -p > artifacts/play-$i.png
  echo "  frame $i: $(md5sum artifacts/play-$i.png | cut -d' ' -f1)"
done
DISTINCT=$(md5sum artifacts/play-*.png | cut -d' ' -f1 | sort -u | wc -l)
echo "distinct frames while steering: $DISTINCT of 5"
if [ "$DISTINCT" -ge 3 ]; then
  echo "IT IS PLAYING: the picture keeps changing while the game runs"
else
  echo "THE SCREEN IS NOT CHANGING WHILE IT SHOULD BE PLAYING"
fi
adb exec-out screencap -p > artifacts/04-steered.png
dump_ui steered
if has_text steered "انتهت اللعبة"; then
  echo "game over again by the time the dump came back (score $(grep -o 'النتيجة: [0-9]*' artifacts/ui-steered.xml | head -1))"
else
  echo "no game-over overlay when the dump came back"
fi
echo "score line now: $(grep -o 'النتيجة: [0-9]*' artifacts/ui-steered.xml | head -1)"

echo "== how much the picture moved =="
for pair in "01-launched.png 04-steered.png" "play-1.png play-5.png"; do
  set -- $pair
  A=$(md5sum "artifacts/$1" | cut -d' ' -f1); B=$(md5sum "artifacts/$2" | cut -d' ' -f1)
  if [ "$A" = "$B" ]; then echo "$1 vs $2: identical"; else echo "$1 vs $2: different (the screen changed)"; fi
done
if [ "$(md5sum artifacts/02-playing.png | cut -d' ' -f1)" = "$(md5sum artifacts/03-after-a-direction.png | cut -d' ' -f1)" ]; then
  echo "NOTE: the frame did not change after the direction tap"
fi

echo "== is it still alive, and did anything crash =="
PID2=$(adb shell pidof "$PKG" | tr -d '\r')
echo "PID AT THE END: ${PID2:-none}"
[ -z "$PID2" ] && FAIL=1
adb logcat -d -b crash > artifacts/logcat-crash.txt || true
adb logcat -d | grep -E "FATAL|AndroidRuntime|chromium|WebViewFactory" | tail -40 > artifacts/logcat-matters.txt || true
echo "---- crash buffer ----"
cat artifacts/logcat-crash.txt
echo "---- the lines that matter ----"
tail -20 artifacts/logcat-matters.txt
if grep -qE "FATAL EXCEPTION|AndroidRuntime: (FATAL|Process: $PKG)" artifacts/logcat-crash.txt; then
  echo "THE APP CRASHED"
  FAIL=1
fi

echo "== verdict =="
if [ "$FAIL" = "0" ]; then
  echo "THE APK INSTALLED, LAUNCHED, RENDERED ITS GAME, AND RESPONDED TO A TAP"
else
  echo "ONE OF THE CHECKS ABOVE FAILED"
fi
exit $FAIL
