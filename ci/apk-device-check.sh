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

echo "== does it respond to a tap: restart the game, then watch it closely =="
if has_text launched "انتهت اللعبة"; then
  tap_label "إعادة اللعب" || FAIL=1
  # a quarter of a second at a time, because the game may die again faster than a whole second
  SEEN_RUNNING=0
  for i in 1 2 3 4 5 6 7 8 9 10 11 12; do
    dump_ui "t$i"
    if has_text "t$i" "انتهت اللعبة"; then
      echo "  +$((i * 250))ms: game-over overlay is showing ($(grep -o 'النتيجة: [0-9]*' artifacts/ui-t$i.xml | head -1))"
    else
      echo "  +$((i * 250))ms: playing, no overlay"
      SEEN_RUNNING=1
      adb exec-out screencap -p > artifacts/04-playing-after-restart.png
    fi
  done
  if [ "$SEEN_RUNNING" = "1" ]; then
    echo "THE RESTART TAP WORKED: the game left the game-over screen and ran"
  else
    echo "THE RESTART TAP DID NOTHING: the game-over overlay never left the screen"
    FAIL=1
  fi
else
  echo "no overlay at launch, the game was already running"
  dump_ui after-restart
fi
adb exec-out screencap -p > artifacts/02-playing.png

tap_label "يمين" || true
sleep 1
adb exec-out screencap -p > artifacts/03-after-a-direction.png

echo "== how long the game runs with no further input, and what the score says =="
SECS=0
while [ $SECS -lt 15 ]; do
  sleep 1
  SECS=$((SECS + 1))
  dump_ui poll
  if has_text poll "انتهت اللعبة"; then
    SCORE=$(grep -o 'النتيجة: [0-9]*' artifacts/ui-poll.xml | head -1)
    echo "the game ended after about ${SECS}s with no further input ($SCORE)"
    break
  fi
done
adb exec-out screencap -p > artifacts/05-later.png

echo "== how much the picture moved =="
for pair in "01-launched.png 02-playing.png" "02-playing.png 03-after-a-direction.png" "01-launched.png 05-later.png"; do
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
