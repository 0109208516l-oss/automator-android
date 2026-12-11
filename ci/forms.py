#!/usr/bin/env python3
"""Real screenshots of the rule form for different combinations of condition and action.

Nothing is mocked: this drives the installed app on the emulator with adb and takes an adb screencap at each
state, so the picture shows what he will actually see.
"""
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

ART = 'artifacts'
PKG = 'com.manhazem.automator'


def adb(*args, timeout=120):
    p = subprocess.run(['adb'] + list(args), capture_output=True, text=True, timeout=timeout)
    return p.stdout + p.stderr


def shell(cmd, timeout=120):
    return adb('shell', cmd, timeout=timeout)


def shot(name):
    os.makedirs(ART, exist_ok=True)
    path = os.path.join(ART, name)
    with open(path, 'wb') as f:
        subprocess.run(['adb', 'exec-out', 'screencap', '-p'], stdout=f, timeout=120)
    size = os.path.getsize(path) if os.path.exists(path) else 0
    print('SHOT %s (%d bytes)' % (path, size))
    return size > 1000


def screen_height():
    out = shell('wm size')
    m = re.search(r'(\d+)x(\d+)', out)
    return int(m.group(2)) if m else 2340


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
        out.append({'text': n.get('text', ''), 'desc': n.get('content-desc', ''),
                    'cls': n.get('class', ''), 'bounds': (x1, y1, x2, y2),
                    'center': ((x1 + x2) // 2, (y1 + y2) // 2)})
    return out


def tap_text(sub, label=None, index=0):
    hits = [n for n in nodes() if (sub in n['text'] or sub in n['desc'])]
    if len(hits) <= index:
        print('COULD NOT FIND: %s' % (label or sub))
        return False
    x, y = hits[index]['center']
    shell('input tap %d %d' % (x, y))
    time.sleep(0.9)
    print('tapped: %s' % (label or sub))
    return True


def scroll_form():
    """One swipe up inside the form so the next fields come into view."""
    h = screen_height()
    x = 540
    shell('input swipe %d %d %d %d 400' % (x, int(h * 0.70), x, int(h * 0.35)))
    time.sleep(0.8)


def choose_from_spinner(nth, label):
    """Opens the nth spinner on the form and picks the entry with this label, scrolling if needed."""
    h = screen_height()
    for attempt in range(6):
        spinners = [n for n in nodes() if n['cls'].endswith('Spinner')]
        if len(spinners) <= nth:
            scroll_form()
            continue
        x, y = spinners[nth]['center']
        if y > h - 120 or y < 120:
            scroll_form()
            continue
        shell('input tap %d %d' % (x, y))
        time.sleep(1.2)
        if tap_text(label, label='spinner entry «%s»' % label):
            time.sleep(0.8)
            return True
        shell('input keyevent 4')      # close the popup and try again from another position
        time.sleep(0.6)
        scroll_form()
    print('COULD NOT CHOOSE «%s» in spinner %d' % (label, nth))
    return False


def main():
    os.makedirs(ART, exist_ok=True)
    shell('am force-stop %s' % PKG)
    shell('am start -n %s/.MainActivity' % PKG)
    time.sleep(3.5)

    print('== form: a missed call that sends a message ==')
    tap_text('إضافة قاعدة', label='add rule')
    time.sleep(1.5)
    choose_from_spinner(0, 'مكالمة فايتة من رقم')
    choose_from_spinner(1, 'يبعت رسالة')
    shot('form-1-missed-call-sms.png')

    print('== form: the merged sound action, clip chosen ==')
    choose_from_spinner(1, 'يعمل صوت')
    tap_text('مقطع من تليفوني', label='clip choice')
    time.sleep(1.0)
    shot('form-2-sound-with-clip.png')

    print('== form: charger plugged, vibrate (nothing else on it) ==')
    choose_from_spinner(0, 'الشاحن يتوصل')
    choose_from_spinner(1, 'يهتز')
    time.sleep(0.6)
    shot('form-3-charger-vibrate.png')

    print('== form: battery back above 100 is refused ==')
    choose_from_spinner(0, 'البطارية ترجع فوق نسبة')
    choose_from_spinner(1, 'يهتز')
    fields = [n for n in nodes() if n['cls'].endswith('EditText')]
    if fields:
        x, y = fields[0]['center']
        shell('input tap %d %d' % (x, y))
        time.sleep(0.4)
        for _ in range(4):
            shell('input keyevent 67')
        shell('input text 100')
        shell('input keyevent 111')
        time.sleep(0.5)
    tap_text('احفظ', label='save the impossible rule')
    time.sleep(1.2)
    shot('form-4-impossible-rule.png')
    shell('input keyevent 4')
    time.sleep(0.5)
    shell('input keyevent 4')
    print('forms finished')
    return 0


if __name__ == '__main__':
    sys.exit(main())
