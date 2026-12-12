#!/usr/bin/env python3
"""The stored clip, on the emulator: the app plays its own copy, and the rule shows it.

The rule here has only the app's own copy (no permission to any outside file), which is the state after a
pick under the new code: the original can be moved, renamed or deleted and the rule still works.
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
COPY = '/data/user/0/%s/files/clips/stored-clip.mp3' % PKG


def adb(*args, timeout=180):
    p = subprocess.run(['adb'] + list(args), capture_output=True, text=True, timeout=timeout)
    return p.stdout + p.stderr


def shell(cmd, timeout=180):
    return adb('shell', cmd, timeout=timeout)


def shot(name):
    os.makedirs(ART, exist_ok=True)
    path = os.path.join(ART, name)
    with open(path, 'wb') as f:
        subprocess.run(['adb', 'exec-out', 'screencap', '-p'], stdout=f, timeout=120)
    print('SHOT %s (%d bytes)' % (path, os.path.getsize(path) if os.path.exists(path) else 0))


def nodes():
    shell('uiautomator dump /sdcard/ui.xml > /dev/null 2>&1')
    xml = shell('cat /sdcard/ui.xml')
    i = xml.find('<?xml')
    if i < 0:
        return []
    import xml.etree.ElementTree as ET
    try:
        root = ET.fromstring(xml[i:])
    except Exception:
        return []
    out = []
    for n in root.iter('node'):
        m = re.match(r'\[(\d+),(\d+)\]\[(\d+),(\d+)\]', n.get('bounds', ''))
        if not m:
            continue
        x1, y1, x2, y2 = map(int, m.groups())
        out.append({'text': n.get('text', ''), 'center': ((x1 + x2) // 2, (y1 + y2) // 2)})
    return out


def tap_text(sub):
    hits = [n for n in nodes() if sub in n['text']]
    if not hits:
        print('COULD NOT FIND: ' + sub)
        return False
    x, y = hits[0]['center']
    shell('input tap %d %d' % (x, y))
    time.sleep(1.2)
    print('tapped: ' + sub)
    return True


def main():
    os.makedirs(ART, exist_ok=True)
    adb('uninstall', PKG)
    adb('install', '-r', '-t', APK)
    for perm in ['READ_PHONE_STATE', 'POST_NOTIFICATIONS', 'MODIFY_AUDIO_SETTINGS']:
        shell('pm grant %s android.permission.%s' % (PKG, perm))
    shell('am force-stop %s' % PKG)

    # the app's own copy, put there the way a pick would put it there
    adb('push', 'ci/clip.mp3', '/data/local/tmp/stored-clip.mp3')
    shell('run-as %s mkdir -p files/clips' % PKG)
    shell('run-as %s cp /data/local/tmp/stored-clip.mp3 files/clips/stored-clip.mp3' % PKG)
    print('copy in the app: ' + shell('run-as %s ls -l files/clips/stored-clip.mp3' % PKG).strip())

    rule = {
        "id": "clip-1", "enabled": True, "trigger": "charger_on", "pct": 10, "number": "",
        "minuteOfDay": 1439, "daily": True, "action": "sound", "target": "", "text": "",
        "title": "قاعدة المقطع", "subId": -1, "simName": "", "simCarrier": "",
        "clipUri": "", "clipPath": COPY, "clipName": "clip.mp3",
        "armed": True, "primed": False, "lastBattery": -1, "lastCharging": False, "seenCharging": False,
        "lastCallId": "", "firedDay": "", "lastFiredAt": 0, "retryAt": 0, "lastError": "",
    }
    xml = ("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n"
           '    <boolean name="watch_on" value="true" />\n'
           '    <string name="rules">' + json.dumps([rule], ensure_ascii=False) + "</string>\n</map>\n")
    with open('/tmp/clip-rules.xml', 'w', encoding='utf-8') as f:
        f.write(xml)
    adb('push', '/tmp/clip-rules.xml', '/data/local/tmp/clip-rules.xml')
    shell('run-as %s mkdir -p shared_prefs' % PKG)
    shell('run-as %s cp /data/local/tmp/clip-rules.xml shared_prefs/rules_v1.xml' % PKG)

    shell('dumpsys battery unplug')
    shell('am start -n %s/.MainActivity' % PKG)
    time.sleep(5)
    print('watcher: ' + shell('dumpsys activity services %s | grep -E "isForeground" | head -2' % PKG).strip())
    print('the card on screen: ' + ' | '.join(n['text'] for n in nodes() if n['text'])[:400])
    shot('clip-1-rule-card-with-stored-clip.png')

    # the form for that rule shows the stored copy by name, and lets him change it
    tap_text('تعديل')
    time.sleep(1.5)
    print('the form: ' + ' | '.join(n['text'] for n in nodes() if n['text'])[:400])
    shot('clip-2-form-shows-the-stored-copy.png')
    shell('input keyevent 4')
    time.sleep(0.8)

    # and it really plays from the copy: no outside file is referenced at all
    shell('logcat -c')
    shell('dumpsys battery set ac 1')
    time.sleep(6)
    log = shell('logcat -d -s AutomatorPick AutomatorClip AutomatorBatt')
    print(log)
    played = ('play: started' in log) or ('clip started' in log)
    print('PLAYED FROM THE STORED COPY: %s' % played)
    hist = shell('run-as %s cat shared_prefs/rules_v1.xml' % PKG)
    m = re.search(r'<string name="runs">(.*?)</string>', hist, re.S)
    if m:
        print('history: ' + m.group(1).replace('&quot;', '"'))
    return 0 if played else 1


if __name__ == '__main__':
    sys.exit(main())
