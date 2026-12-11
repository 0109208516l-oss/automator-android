#!/usr/bin/env python3
"""Drives the installed app on the running emulator with adb and takes real screenshots at each step.

Every step is best-effort: a step that cannot be driven on the emulator is recorded as skipped with the
reason, and the run carries on so the rest of the evidence still gets captured.
"""
import os
import re
import struct
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

ART = 'artifacts'
PKG = 'com.manhazem.automator'
DONE = []
SKIPPED = []


def adb(*args, timeout=90):
    p = subprocess.run(['adb'] + list(args), capture_output=True, text=True, timeout=timeout)
    return p.stdout + p.stderr


def shell(cmd, timeout=90):
    return adb('shell', cmd, timeout=timeout)


def shot(name):
    os.makedirs(ART, exist_ok=True)
    path = os.path.join(ART, name)
    with open(path, 'wb') as f:
        p = subprocess.run(['adb', 'exec-out', 'screencap', '-p'], stdout=f, timeout=120)
    ok = os.path.getsize(path) > 1000
    print(('SHOT %s (%d bytes)' % (path, os.path.getsize(path))) if ok else ('SHOT FAILED ' + path))
    if ok:
        DONE.append(path)
    return ok


def nodes():
    shell('uiautomator dump /sdcard/ui.xml > /dev/null 2>&1')
    xml = shell('cat /sdcard/ui.xml')
    start = xml.find('<?xml')
    if start < 0:
        return []
    try:
        root = ET.fromstring(xml[start:])
    except Exception:
        return []
    out = []
    for n in root.iter('node'):
        b = n.get('bounds', '')
        m = re.match(r'\[(\d+),(\d+)\]\[(\d+),(\d+)\]', b)
        if not m:
            continue
        x1, y1, x2, y2 = map(int, m.groups())
        out.append({
            'text': n.get('text', ''),
            'desc': n.get('content-desc', ''),
            'cls': n.get('class', ''),
            'center': ((x1 + x2) // 2, (y1 + y2) // 2),
            'bounds': (x1, y1, x2, y2),
        })
    return out


def find(sub, cls=None, index=0):
    hits = [n for n in nodes()
            if (sub in n['text'] or sub in n['desc']) and (cls is None or n['cls'].endswith(cls))]
    return hits[index] if len(hits) > index else None


def tap_node(n):
    x, y = n['center']
    shell('input tap %d %d' % (x, y))
    time.sleep(0.7)


def tap_text(sub, cls=None, label=None):
    n = find(sub, cls)
    if not n:
        print('COULD NOT FIND: %s' % (label or sub))
        return False
    tap_node(n)
    print('tapped: %s' % (label or sub))
    return True


def edits():
    return [n for n in nodes() if n['cls'].endswith('EditText')]


def type_into(n, text):
    tap_node(n)
    time.sleep(0.4)
    shell('input text %s' % text)
    time.sleep(0.5)


def hide_keyboard():
    # ESC closes the keyboard without closing the dialog; BACK would cancel the form
    shell('input keyevent 111')
    time.sleep(0.8)
    if not find('احفظ'):
        print('WARNING: the form closed while hiding the keyboard')


def start_app():
    shell('am start -n %s/.MainActivity' % PKG)
    time.sleep(3.0)


def write_wav(path):
    sr, secs = 8000, 2
    frames = b''.join(struct.pack('<h', int(6000 * __import__('math').sin(2 * 3.14159 * 440 * i / sr)))
                      for i in range(sr * secs))
    hdr = b'RIFF' + struct.pack('<I', 36 + len(frames)) + b'WAVEfmt ' + struct.pack('<IHHIIHH', 16, 1, 1, sr, sr * 2, 2, 16)
    hdr += b'data' + struct.pack('<I', len(frames))
    with open(path, 'wb') as f:
        f.write(hdr + frames)


def main():
    os.makedirs(ART, exist_ok=True)

    print('== device ==')
    print(shell('getprop ro.product.model').strip(), 'SDK', shell('getprop ro.build.version.sdk').strip())
    print(shell('dumpsys isub 2>&1 | grep -E "defaultSubId|simCount|number=" | head -5'))

    print('== install ==')
    print(adb('install', '-r', '-t', 'app/build/outputs/apk/debug/app-debug.apk'))
    shell('pm revoke %s android.permission.CALL_PHONE' % PKG)

    # a sound file for the clip step, in the phone's Downloads
    write_wav('/tmp/clip.wav')
    adb('push', '/tmp/clip.wav', '/sdcard/Download/clip.wav')
    shell('am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Download/clip.wav > /dev/null')

    print('== record the flow ==')
    rec = subprocess.Popen(['adb', 'shell', 'screenrecord', '--time-limit', '180', '--bit-rate', '4000000',
                            '/sdcard/flow.mp4'], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)

    # 1. freshly opened, nothing granted
    start_app()
    shot('10-app-fresh.png')

    # 2. the permission button after granting it
    shell('pm grant %s android.permission.CALL_PHONE' % PKG)
    shell('am force-stop %s' % PKG)
    start_app()
    shot('11-permission-granted.png')

    # 3. the rule form, filled with a battery rule
    tap_text('إضافة قاعدة', label='add rule')
    time.sleep(1.5)
    shot('12-form-open.png')
    fields = edits()
    if len(fields) >= 3:
        type_into(fields[2], '01001234567')      # name, percent, number to call
        hide_keyboard()
        shot('13-form-filled.png')
    else:
        SKIPPED.append('the rule form fields were not found (%d edit boxes)' % len(fields))
    if find('الشريحة'):
        shot('14-form-sim-choice.png')
    else:
        SKIPPED.append('the SIM choice is not shown: this emulator reports one SIM, so the app hides it by design')

    # 4. the rule in the list
    tap_text('احفظ', label='save')
    time.sleep(2.0)
    shot('15-rule-in-list.png')

    # 5. killed and reopened, rule still there
    shell('am force-stop %s' % PKG)
    start_app()
    shot('16-after-process-kill.png')

    # 6. the clip action with a file picked
    tap_text('إضافة قاعدة', label='add rule again')
    time.sleep(1.5)
    if tap_text('يتصل برقم', label='action picker'):
        time.sleep(1.2)
        if tap_text('يشغّل مقطع', label='the clip action'):
            time.sleep(1.0)
            shot('17-clip-action.png')
            if tap_text('اختار مقطع', label='pick a file'):
                time.sleep(3.0)
                shot('18-file-picker.png')
                picked = tap_text('clip.wav', label='the file in the picker')
                if not picked:
                    # the picker may open on "Recent": go through its menu to Downloads
                    if tap_text('Show roots', label='picker menu') or tap_text('', label='picker menu (desc)'):
                        time.sleep(1.2)
                        tap_text('Downloads', label='Downloads')
                        time.sleep(1.5)
                        picked = tap_text('clip.wav', label='the file in Downloads')
                time.sleep(2.5)
                shot('19-clip-chosen.png')
                if not picked:
                    SKIPPED.append('the system file picker was captured, but the file itself could not be tapped')
            tap_text('احفظ', label='save the clip rule')
            time.sleep(2.0)
            shot('20-clip-rule-in-list.png')
        else:
            SKIPPED.append('the clip action was not in the action list')

    # 7. monitoring on, and its notification
    tap_text('المراقبة', label='start monitoring')
    time.sleep(3.0)
    shot('21-monitoring-on.png')
    shell('cmd statusbar expand-notifications')
    time.sleep(1.5)
    shot('22-notification-shade.png')
    shell('cmd statusbar collapse')

    # 8. a time rule, one minute ahead, with the app in the background
    time_rule = False
    tap_text('إضافة قاعدة', label='add rule for the time trigger')
    time.sleep(1.5)
    if tap_text('البطارية توصل نسبة', label='trigger picker'):
        time.sleep(1.2)
        if tap_text('وقت معين', label='the time trigger'):
            time.sleep(1.0)
            shot('23-time-trigger.png')
            tap_text('الساعة', label='the time button')
            time.sleep(1.5)
            shot('24-time-picker.png')
            tap_text('OK', label='OK on the time picker') or tap_text('حسناً', label='OK on the time picker')
            time.sleep(1.0)
            tap_text('احفظ', label='save the time rule')
            time.sleep(1.5)
            time_rule = True
    if time_rule:
        # push the clock to one minute before the rule so it fires while the app is in the background
        adb('root')
        time.sleep(3)
        import datetime
        print('emulator clock before shift:', shell('date').strip())
        # the form's time picker opens on 07:00, so put the clock one minute before it
        target = datetime.datetime.now().replace(hour=6, minute=59, second=5, microsecond=0)
        shell('date %s' % target.strftime('%m%d%H%M%Y.%S'))
        time.sleep(1)
        print('emulator clock after shift:', shell('date').strip())
        shell('input keyevent 3')     # home: the app is now in the background
        shot('25-app-in-background.png')
        fired = False
        for i in range(12):
            time.sleep(10)
            if 'قاعدة اشتغلت' in shell('dumpsys notification --noredact'):
                fired = True
                break
        shell('cmd statusbar expand-notifications')
        time.sleep(1.5)
        shot('26-time-rule-fired.png' if fired else '26-time-rule-not-fired.png')
        shell('cmd statusbar collapse')
        print('TIME RULE FIRED IN THE BACKGROUND:', fired)
        if not fired:
            SKIPPED.append('the time rule did not fire within two minutes of the clock shift')
    else:
        SKIPPED.append('the time trigger could not be driven through the form on the emulator')

    time.sleep(1)
    rec.terminate()
    time.sleep(2)
    adb('pull', '/sdcard/flow.mp4', os.path.join(ART, 'flow.mp4'))
    if os.path.exists(os.path.join(ART, 'flow.mp4')):
        print('SHOT %s/flow.mp4 (%d bytes)' % (ART, os.path.getsize(os.path.join(ART, 'flow.mp4'))))

    print()
    print('CAPTURED:')
    for p in DONE:
        print('  ' + p)
    print('NOT CAPTURED:')
    for s in SKIPPED:
        print('  ' + s)
    return 0


if __name__ == '__main__':
    sys.exit(main())
