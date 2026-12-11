#!/bin/bash
# What the system actually holds for the app while it watches: the exact alarm for the time rule and the
# five-minute safety read. Run on the emulator after the tests, with one stored rule and monitoring on.
set -u
PKG=com.manhazem.automator
mkdir -p artifacts

adb shell am force-stop $PKG || true
adb push ci/bench-rules.xml /data/local/tmp/rules_v1.xml || exit 1
adb shell run-as $PKG mkdir -p shared_prefs
adb shell run-as $PKG cp /data/local/tmp/rules_v1.xml shared_prefs/rules_v1.xml
echo "== stored state =="
adb shell run-as $PKG cat shared_prefs/rules_v1.xml

echo "== start the watcher by opening the app (the service is not exported, so adb cannot start it) =="
adb shell am start -n $PKG/.MainActivity
sleep 8
adb shell dumpsys activity services $PKG | grep -E "ServiceRecord|isForeground|app=" | head -5

echo "== alarms the system holds for the app =="
adb shell dumpsys alarm > artifacts/alarm-dump.txt 2>&1
wc -l artifacts/alarm-dump.txt
grep -i -B3 -A6 automator artifacts/alarm-dump.txt | head -60
echo "lines mentioning the package: $(grep -ci automator artifacts/alarm-dump.txt)"

echo "== the app's own cpu and wakeups for the package =="
adb shell dumpsys batterystats $PKG | grep -A3 "Proc $PKG" | head -6
