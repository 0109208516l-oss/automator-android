#!/usr/bin/env python3
"""His charger rule, on the emulator, with the plug driven by adb.

For each case: fresh install, one rule in the app's own storage, monitoring on, the watcher confirmed running
as a foreground service, the starting plug state set, then the real event (plug in, or pull the plug). What
the app did is read back from its own history line, its notification, and its log — including the line the
sound action writes when it starts the player, because the emulator has no speaker to hear.
"""
import json
import os
import re
import subprocess
import sys
import time

PKG = 'com.manhazem.automator'
ART = 'artifacts'
APK = 'app/build/outputs/apk/debug/app-debug.apk'
CLIP_IN_APP = '/data/user/0/%s/files/clip.mp3' % PKG

FAILS = []
LOG = []


def out(line=''):
    print(line)
    LOG.append(line)


def adb(*args, timeout=180):
    p = subprocess.run(['adb'] + list(args), capture_output=True, text=True, timeout=timeout)
    return p.stdout + p.stderr


def shell(cmd, timeout=180):
    return adb('shell', cmd, timeout=timeout)


def rule_json(trigger, action, clip_uri=''):
    return {
        "id": "case-1", "enabled": True, "trigger": trigger, "pct": 10, "number": "",
        "minuteOfDay": 1439, "daily": True, "action": action, "target": "", "text": "",
        "title": "case", "subId": -1, "simName": "", "simCarrier": "",
        "clipUri": clip_uri, "clipName": "clip.mp3" if clip_uri else "",
        "armed": True, "primed": False, "lastBattery": -1, "lastCharging": False, "seenCharging": False,
        "lastCallId": "", "firedDay": "", "lastFiredAt": 0, "retryAt": 0, "lastError": "",
    }


def prefs_xml(trigger, action, clip_uri=''):
    return ("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n"
            '    <boolean name="watch_on" value="true" />\n'
            '    <string name="rules">' + json.dumps([rule_json(trigger, action, clip_uri)], ensure_ascii=False)
            + "</string>\n</map>\n")


def history():
    xml = shell('run-as %s cat shared_prefs/rules_v1.xml' % PKG)
    m = re.search(r'<string name="runs">(.*?)</string>', xml, re.S)
    if not m:
        return []
    raw = (m.group(1).replace('&quot;', '"').replace('&amp;', '&')
           .replace('&lt;', '<').replace('&gt;', '>'))
    try:
        return json.loads(raw)
    except Exception:
        return []


def notifications():
    try:
        return int(shell("dumpsys notification --noredact | grep -c 'قاعدة اشتغلت'").strip().splitlines()[-1])
    except Exception:
        return -1


def install(trigger, action, clip_uri=''):
    adb('uninstall', PKG)
    adb('install', '-r', '-t', APK)
    for perm in ['CALL_PHONE', 'SEND_SMS', 'READ_CALL_LOG', 'READ_PHONE_STATE', 'POST_NOTIFICATIONS',
                 'MODIFY_AUDIO_SETTINGS']:
        shell('pm grant %s android.permission.%s' % (PKG, perm))
    shell('am force-stop %s' % PKG)
    if clip_uri:
        adb('push', 'ci/clip.mp3', '/data/local/tmp/clip.mp3')
        shell('run-as %s mkdir -p files' % PKG)
        shell('run-as %s cp /data/local/tmp/clip.mp3 files/clip.mp3' % PKG)
        out('clip in the app: ' + shell('run-as %s ls -l files/clip.mp3' % PKG).strip())
    with open('/tmp/charger-rules.xml', 'w', encoding='utf-8') as f:
        f.write(prefs_xml(trigger, action, clip_uri))
    adb('push', '/tmp/charger-rules.xml', '/data/local/tmp/charger-rules.xml')
    shell('run-as %s mkdir -p shared_prefs' % PKG)
    shell('run-as %s cp /data/local/tmp/charger-rules.xml shared_prefs/rules_v1.xml' % PKG)
    shell('am start -n %s/.MainActivity' % PKG)
    state = ''
    for _ in range(12):
        time.sleep(2)
        state = shell('dumpsys activity services %s | grep -E "WatchService|isForeground" | head -3' % PKG)
        if 'isForeground=true' in state:
            return True
    out('WATCHER NOT RUNNING: ' + state.strip())
    return False


def set_plug(plugged):
    if plugged:
        shell('dumpsys battery set ac 1')
        shell('dumpsys battery set status 2')
    else:
        shell('dumpsys battery unplug')
    time.sleep(4)


def case(name, trigger, action, start_plugged, event_plugged, clip_uri='', expect_fire=True):
    out()
    out('== %s ==' % name)
    out('   rule: %s -> %s%s' % (trigger, action, ' with a clip' if clip_uri else ' (built-in sound)'))
    if not install(trigger, action, clip_uri):
        FAILS.append(name + ': the watcher did not start')
        return
    out('   starting state: ' + ('plugged' if start_plugged else 'unplugged'))
    set_plug(start_plugged)
    out('   app saw: ' + shell('logcat -d -s AutomatorBatt | tail -2').strip().replace('\n', ' | '))
    before = len(history())
    notes_before = notifications()
    shell('logcat -c')
    out('   the real event: ' + ('plugging the charger in' if event_plugged else 'pulling the plug'))
    set_plug(event_plugged)
    time.sleep(6)
    after = len(history())
    notes_after = notifications()
    fired = after > before or notes_after > notes_before
    out('   history lines: %d -> %d, notifications saying a rule ran: %d -> %d' % (before, after, notes_before, notes_after))
    out('   app log:')
    for l in shell('logcat -d -s AutomatorBatt AutomatorClip AutomatorPick').splitlines():
        if l.strip():
            out('      ' + l.strip())
    latest = history()
    if latest:
        out('   app history says: ' + latest[0])
    verdict = 'FIRED' if fired else 'NOTHING HAPPENED'
    out('   -> ' + verdict + (' (expected)' if fired == expect_fire else ' (WRONG)'))
    if fired != expect_fire:
        FAILS.append(name + ': expected fire=%s, got %s' % (expect_fire, fired))


def main():
    os.makedirs(ART, exist_ok=True)
    out('device: %s SDK %s' % (shell('getprop ro.product.model').strip(), shell('getprop ro.build.version.sdk').strip()))
    out('audio devices: ' + ' '.join(
        l.strip() for l in shell('dumpsys audio | head -8').splitlines() if l.strip())[:400])

    case('1 charger in, built-in sound', 'charger_on', 'sound', start_plugged=False, event_plugged=True)
    case('2 charger in, his clip', 'charger_on', 'sound', start_plugged=False, event_plugged=True,
         clip_uri='file://' + CLIP_IN_APP)
    case('3 charger out, built-in sound', 'charger_off', 'sound', start_plugged=True, event_plugged=False)
    case('4 rule made while already plugged, nothing to do until it changes', 'charger_on', 'sound',
         start_plugged=True, event_plugged=True, expect_fire=False)

    out()
    if FAILS:
        out('FAILURES:')
        for f in FAILS:
            out('  ' + f)
    else:
        out('the charger rules behaved as promised')
    with open(os.path.join(ART, 'charger-cases.txt'), 'w', encoding='utf-8') as f:
        f.write('\n'.join(LOG) + '\n')
    return 1 if FAILS else 0


if __name__ == '__main__':
    sys.exit(main())
