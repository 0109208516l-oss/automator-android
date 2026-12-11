#!/usr/bin/env python3
"""Real screenshots of the rule form for different combinations of condition and action.

Nothing is mocked: this drives the installed app on the emulator with adb and takes an adb screencap at each
state. It survives a flaky emulator: if a system dialog (an ANR from the launcher, for example) is covering
the app, it closes it, brings the app back, and only takes the picture once the form is really on screen.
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
    m = re.search(r'(\d+)x(\d+)', shell('wm size'))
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
                    'cls': n.get('class', ''), 'center': ((x1 + x2) // 2, (y1 + y2) // 2)})
    return out


def texts():
    return ' '.join((n['text'] or '') + ' ' + (n['desc'] or '') for n in nodes())


def tap_text(sub, label=None, index=0):
    hits = [n for n in nodes() if sub in n['text'] or sub in n['desc']]
    if len(hits) <= index:
        print('COULD NOT FIND: %s' % (label or sub))
        return False
    x, y = hits[index]['center']
    shell('input tap %d %d' % (x, y))
    time.sleep(0.9)
    print('tapped: %s' % (label or sub))
    return True


def clear_system_dialogs():
    """An ANR dialog from the launcher steals every tap. Get rid of it before touching the app."""
    t = texts()
    if "isn't responding" in t or "Not responding" in t or 'Wait' in t:
        print('a system dialog is covering the screen, closing it')
        tap_text('Wait', label='wait on the system dialog')
        time.sleep(1.5)
        shell('am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS')
        time.sleep(1.0)
        return True
    return False


def ensure_app():
    for attempt in range(4):
        clear_system_dialogs()
        shell('am start -n %s/.MainActivity' % PKG)
        time.sleep(3.0)
        clear_system_dialogs()
        t = texts()
        if 'إضافة قاعدة' in t:
            return True
        print('the app is not on screen yet (attempt %d)' % (attempt + 1))
        shell('input keyevent 4')
        time.sleep(1.0)
    return False


def scroll_form(direction='up'):
    h = screen_height()
    x = 540
    if direction == 'up':
        shell('input swipe %d %d %d %d 400' % (x, int(h * 0.70), x, int(h * 0.35)))
    else:
        shell('input swipe %d %d %d %d 400' % (x, int(h * 0.35), x, int(h * 0.75)))
    time.sleep(0.8)


def form_is_open():
    return 'احفظ' in texts()


def open_form():
    for attempt in range(3):
        if not ensure_app():
            continue
        tap_text('إضافة قاعدة', label='add rule')
        time.sleep(1.5)
        if form_is_open():
            for _ in range(3):        # start from the top of the form
                scroll_form('down')
            return True
        clear_system_dialogs()
    return False


def choose_from_spinner(nth, label):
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
        shell('input keyevent 4')
        time.sleep(0.6)
        scroll_form()
    print('COULD NOT CHOOSE «%s» in spinner %d' % (label, nth))
    return False


def main():
    os.makedirs(ART, exist_ok=True)
    shell('settings put global window_animation_scale 0')
    shell('am force-stop %s' % PKG)

    print('== form: a missed call that sends a message ==')
    if not open_form():
        print('COULD NOT OPEN THE FORM AT ALL')
        return 1
    choose_from_spinner(0, 'مكالمة فايتة من رقم')
    choose_from_spinner(1, 'يبعت رسالة')
    shot('form-1-missed-call-sms.png')

    print('== form: the merged sound action, with the clip choice ==')
    choose_from_spinner(1, 'يعمل صوت')
    tap_text('مقطع من تليفوني', label='the clip choice')
    time.sleep(1.0)
    shot('form-2-sound-with-clip.png')

    print('== form: charger plugged, vibrate ==')
    choose_from_spinner(0, 'الشاحن يتوصل')
    choose_from_spinner(1, 'يهتز')
    time.sleep(0.6)
    shot('form-3-charger-vibrate.png')

    print('== a saved rule: «البطارية توصل ١٠٠٪ → يبعت رسالة» ==')
    if not form_is_open():
        open_form()
    choose_from_spinner(0, 'البطارية توصل نسبة')
    # the text fields, in order: name, percentage, target number, message
    fields = [n for n in nodes() if n['cls'].endswith('EditText')]
    if len(fields) >= 2:
        x, y = fields[1]['center']          # the percentage
        shell('input tap %d %d' % (x, y))
        time.sleep(0.4)
        for _ in range(4):
            shell('input keyevent 67')
        shell('input text 100')
        shell('input keyevent 111')
        time.sleep(0.8)
    shot('form-5-sentence-while-filling.png')
    choose_from_spinner(1, 'يبعت رسالة')
    fields = [n for n in nodes() if n['cls'].endswith('EditText')]
    if len(fields) >= 3:
        x, y = fields[2]['center']          # the number to send to
        shell('input tap %d %d' % (x, y))
        time.sleep(0.4)
        shell('input text 01001234567')
        shell('input keyevent 111')
        time.sleep(0.6)
    shot('form-6-sentence-with-the-number.png')
    tap_text('احفظ', label='save the «توصل 100» rule')
    time.sleep(2.5)
    shot('form-7-card-to-100.png')

    print('== form: a rule that can never work is refused ==')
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
