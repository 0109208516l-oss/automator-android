#!/bin/bash
# Everything the emulator has to prove, in one script: the emulator action gives each line its own
# shell, so the multi-line work lives here instead of in the workflow.
set -u
mkdir -p artifacts

echo "== device =="
adb devices
adb shell getprop ro.build.version.sdk
adb shell getprop ro.product.model

echo "== what the emulator says about SIMs =="
adb shell dumpsys isub 2>&1 | grep -E "defaultSubId|ActiveSubInfoList|simCount|number=" | head -10 || true

echo "== battery: what the platform reports =="
adb shell dumpsys battery | grep -E "level|scale|capacity|voltage" || true
adb shell dumpsys battery set level 40 || true
adb shell dumpsys battery set capacity 5000 || true
adb shell dumpsys battery | grep -E "level|scale|capacity" || true

echo "== install =="
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
adb shell pm revoke com.manhazem.automator android.permission.CALL_PHONE || true
adb exec-out screencap -p > artifacts/01-installed.png || true

echo "== instrumented tests =="
./gradlew --no-daemon connectedDebugAndroidTest -Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true
TEST_RC=$?
echo "connectedDebugAndroidTest exit code: $TEST_RC"
adb exec-out screencap -p > artifacts/02-after-tests.png || true

echo "== what each test did =="
while IFS= read -r f; do
  echo "--- $f"
  grep -o '<testcase name="[^"]*" classname="[^"]*"' "$f" || true
  grep -o '<failure[^>]*message="[^"]*"' "$f" || true
  sed -n '/<system-out>/,/<\/system-out>/p' "$f" | head -200 || true
done < <(find app/build/outputs/androidTest-results -name '*.xml' 2>/dev/null)

echo "== what the app itself logged about his clip =="
adb logcat -d -s AutomatorPick AutomatorClip 2>&1 | tail -80 || true

echo "== the app still opens after a process kill (rule persistence itself is A3RuleCreatePersistTest) =="
adb shell am force-stop com.manhazem.automator
adb shell am start -n com.manhazem.automator/.MainActivity
sleep 5
adb exec-out screencap -p > artifacts/03-after-relaunch.png || true
adb shell uiautomator dump /sdcard/window.xml > /dev/null 2>&1 || true
adb shell cat /sdcard/window.xml > artifacts/window-after-relaunch.xml || true
if grep -q 'إضافة قاعدة' artifacts/window-after-relaunch.xml; then
  echo "THE APP OPENS AFTER A KILL: the add button is on the screen"
else
  echo "THE APP DID NOT COME BACK AFTER A KILL"
fi

exit $TEST_RC
