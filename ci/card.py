#!/usr/bin/env python3
"""The sentence he reads: the rule card, and the same sentence at the top of the form while he fills it.

The card is written straight into the app's own storage so the picture is deterministic; the form is driven
through the real UI, and every tap is checked before the next one.
"""
import json
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

PKG = 'com.manhazem.automator'
ART = 'artifacts'
APK = 'app/build/outputs/apk/debug/app-debug.apk'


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
        out.append({'text': n.get('text', ''), 'cls': n.get('class', ''),
                    'bounds': (x1, y1, x2, y2), 'center': ((x1 + x2) // 2, (y1 + y2) // 2)})
    return out


def texts():
    return ' | '.join(n['text'] for n in nodes() if n['text'])


def tap_text(sub, must=True):
    hits = [n for n in nodes() if sub in n['text']]
    if not hits:
        print('COULD NOT FIND: ' + sub)
        return False
    x, y = hits[0]['center']
    shell('input tap %d %d' % (x, y))
    time.sleep(1.0)
    print('tapped: ' + sub)
    return True


def form_open():
    return 'احفظ' in texts()


def open_form():
    for _ in range(3):
        if not tap_text('إضافة قاعدة'):
            shell('am start -n %s/.MainActivity' % PKG)
            time.sleep(2)
            continue
        time.sleep(1.2)
        if form_open():
            return True
    return False


def spinner_pick(nth, entry):
    for _ in range(4):
        sp = [n for n in nodes() if n['cls'].endswith('Spinner')]
        if len(sp) <= nth:
            time.sleep(1)
            continue
        x, y = sp[nth]['center']
        shell('input tap %d %d' % (x, y))
        time.sleep(1.1)
        if tap_text(entry):
            return True
        shell('input keyevent 4')
        time.sleep(0.6)
    return False


def type_into(index, value):
    fields = [n for n in nodes() if n['cls'].endswith('EditText')]
    if len(fields) <= index:
        print('NO FIELD %d (found %d)' % (index, len(fields)))
        return False
    x, y = fields[index]['center']
    shell('input tap %d %d' % (x, y))
    time.sleep(0.5)
    for _ in range(6):
        shell('input keyevent 67')
    shell('input text %s' % value)
    shell('input keyevent 111')
    time.sleep(0.8)
    return True


def main():
    os.makedirs(ART, exist_ok=True)
    adb('uninstall', PKG)
    adb('install', '-r', '-t', APK)
    for perm in ['READ_PHONE_STATE', 'SEND_SMS', 'POST_NOTIFICATIONS']:
        shell('pm grant %s android.permission.%s' % (PKG, perm))
    shell('am force-stop %s' % PKG)

    rule = {
        "id": "shown-1", "enabled": True, "trigger": "battery_below", "pct": 100, "number": "",
        "minuteOfDay": 1439, "daily": True, "action": "sms", "target": "01001234567", "text": "وصلت ١٠٠٪",
        "title": "", "subId": -1, "simName": "", "simCarrier": "", "clipUri": "", "clipPath": "", "clipName": "",
        "armed": True, "primed": False, "lastBattery": -1, "lastCharging": False, "seenCharging": False,
        "lastCallId": "", "firedDay": "", "lastFiredAt": 0, "retryAt": 0, "lastError": "",
    }
    xml = ("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n"
           '    <boolean name="watch_on" value="true" />\n'
           '    <string name="rules">' + json.dumps([rule], ensure_ascii=False) + "</string>\n</map>\n")
    with open('/tmp/shown-rules.xml', 'w', encoding='utf-8') as f:
        f.write(xml)
    adb('push', '/tmp/shown-rules.xml', '/data/local/tmp/shown-rules.xml')
    shell('run-as %s mkdir -p shared_prefs' % PKG)
    shell('run-as %s cp /data/local/tmp/shown-rules.xml shared_prefs/rules_v1.xml' % PKG)
    shell('am start -n %s/.MainActivity' % PKG)
    time.sleep(4)
    print('the card: ' + texts()[:300])
    shot('card-to-100.png')

    print('== the same sentence in the form ==')
    if not open_form():
        print('COULD NOT OPEN THE FORM')
        return 1
    spinner_pick(0, 'البطارية توصل نسبة')
    if not type_into(1, '100'):
        print('could not type the percentage')
    print('sentence so far: ' + texts()[:300])
    if not spinner_pick(1, 'يبعت رسالة'):
        print('could not choose the message action')
    if not type_into(2, '01001234567'):
        print('could not type the number')
    time.sleep(0.8)
    print('form now: ' + texts()[:400])
    shot('form-with-sentence.png')
    return 0


if __name__ == '__main__':
    sys.exit(main())
