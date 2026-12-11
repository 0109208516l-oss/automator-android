#!/usr/bin/env python3
"""Drives the installed app on the running emulator with adb and captures real evidence at each step.

The scenario: install, launch, grant the permissions, start monitoring, add a rule through the real form
(battery reaches 10% -> play his own audio clip), push the battery down to 10%, and prove the rule fired
with a screen recording, screenshots and logcat lines from the media player.

Every step is best effort: a step that the emulator cannot do is recorded in NOT CAPTURED with the reason.
"""
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

ART = 'artifacts'
PKG = 'com.manhazem.automator'
DONE = []
SKIPPED = []
NOTE = []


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
    if size > 1000:
        print('SHOT %s (%d bytes)' % (path, size))
        DONE.append(path)
        return True
    print('SHOT FAILED ' + path)
    return False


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


def find(sub, cls=None, index=0):
    hits = [n for n in nodes() if (sub in n['text'] or sub in n['desc']) and (cls is None or n['cls'].endswith(cls))]
    return hits[index] if len(hits) > index else None


def tap_text(sub, label=None, cls=None, index=0):
    n = find(sub, cls=cls, index=index)
    if not n:
        print('COULD NOT FIND: %s' % (label or sub))
        return False
    x, y = n['center']
    shell('input tap %d %d' % (x, y))
    time.sleep(0.8)
    print('tapped: %s' % (label or sub))
    return True


def choose_spinner(nth, entry, label=None):
    """Opens the nth dropdown on the form and picks one entry from it."""
    spinners = [n for n in nodes() if n['cls'].endswith('Spinner')]
    if len(spinners) <= nth:
        print('COULD NOT FIND: %s (spinner %d)' % (label or entry, nth))
        return False
    x, y = spinners[nth]['center']
    shell('input tap %d %d' % (x, y))
    time.sleep(1.2)
    if tap_text(entry, label=label or entry):
        time.sleep(0.8)
        return True
    shell('input keyevent 4')
    return False


def start_app():
    shell('am start -n %s/.MainActivity' % PKG)
    time.sleep(3.0)


def battery_report():
    print('== battery as the platform reports it ==')
    print(shell('dumpsys battery'))
    print('set a 5000 mAh capacity:', shell('dumpsys battery set capacity 5000').strip() or '(no answer)')
    print('what the platform then reports for capacity:',
          shell('dumpsys battery | grep -i capacity').strip() or '(nothing: the emulator has no capacity field)')


def batterystats():
    print('== the app\'s own battery use, as the platform reports it ==')
    full = shell('dumpsys batterystats %s' % PKG, timeout=180)
    os.makedirs(ART, exist_ok=True)
    with open(os.path.join(ART, 'batterystats.txt'), 'w', encoding='utf-8') as f:
        f.write(full)
    keep = []
    grab = False
    for line in full.splitlines():
        if re.search(r'(Estimated power use|Uid u0a\d+|^\s+Uid \d+:|Wake lock|wakeup|CPU|Screen|Foreground)', line):
            keep.append(line)
    summary = '\n'.join(keep[:60])
    print(summary if summary else full[:1500])
    charged = shell('dumpsys batterystats --charged %s' % PKG, timeout=180)
    with open(os.path.join(ART, 'batterystats-charged.txt'), 'w', encoding='utf-8') as f:
        f.write(charged)
    for line in charged.splitlines():
        if 'Estimated power use' in line or 'Uid u0a' in line or 'mAh' in line:
            print(line)


def main():
    os.makedirs(ART, exist_ok=True)
    print('== device ==')
    print(shell('getprop ro.product.model').strip(), 'SDK', shell('getprop ro.build.version.sdk').strip())
    print(shell('dumpsys isub 2>&1 | grep -E "defaultSubId|simCount|number=" | head -5'))
    battery_report()

    print('== install and launch ==')
    print(adb('install', '-r', '-t', 'app/build/outputs/apk/debug/app-debug.apk'))
    shell('pm revoke %s android.permission.CALL_PHONE' % PKG)
    shell('am force-stop %s' % PKG)
    start_app()
    shot('01-app-fresh.png')

    print('== grant the permissions, then look again ==')
    for perm in ['CALL_PHONE', 'READ_CALL_LOG', 'READ_PHONE_STATE', 'POST_NOTIFICATIONS']:
        shell('pm grant %s android.permission.%s' % (PKG, perm))
    shell('am force-stop %s' % PKG)
    start_app()
    shot('02-permissions-granted.png')

    print('== the audio file the picker will offer ==')
    adb('push', 'ci/clip.mp3', '/sdcard/Download/clip.mp3')
    shell('am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Download/clip.mp3 > /dev/null')
    print(shell('ls -l /sdcard/Download/clip.mp3'))

    print('== start monitoring ==')
    tap_text('المراقبة', label='start monitoring')
    time.sleep(3)
    shot('03-monitoring-on.png')

    print('== add the rule through the real form ==')
    tap_text('إضافة قاعدة', label='add rule')
    time.sleep(1.5)
    shot('04-form-open.png')
    # condition stays «البطارية توصل نسبة» (the default); the action is «يعمل صوت» with a clip from the phone
    if not choose_spinner(1, 'يعمل صوت', label='action list'):
        SKIPPED.append('the action list did not open')
    time.sleep(1.0)
    if tap_text('مقطع من تليفوني', label='the clip choice'):
        time.sleep(0.8)
    shot('05-form-clip-action.png')
    if tap_text('اختار مقطع', label='open the system file picker'):
        time.sleep(3.0)
        shot('06-file-picker.png')
        picked = tap_text('clip.mp3', label='the pushed audio file')
        if not picked:
            if tap_text('Show roots', label='picker menu'):
                time.sleep(1.2)
                tap_text('Downloads', label='Downloads in the picker')
                time.sleep(1.5)
                picked = tap_text('clip.mp3', label='the audio file in Downloads')
        time.sleep(2.5)
        shot('07-clip-picked.png')
        if not picked:
            SKIPPED.append('the system picker was captured, but the file itself could not be tapped')
    else:
        SKIPPED.append('the clip picker button was not found')

    tap_text('احفظ', label='save the rule')
    time.sleep(2.0)
    shot('08-rule-in-list.png')

    print('== drive the battery down to 10% with the rule watching ==')
    shell('dumpsys battery unplug')
    shell('dumpsys battery set level 100')
    time.sleep(4)
    rec = subprocess.Popen(['adb', 'shell', 'screenrecord', '--time-limit', '120', '--bit-rate', '6000000',
                            '/sdcard/flow.mp4'], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    time.sleep(3)
    shell('dumpsys battery set level 10')
    print('battery level set to 10, waiting for the rule')
    fired = False
    for _ in range(18):
        time.sleep(5)
        if 'قاعدة اشتغلت' in shell('dumpsys notification --noredact'):
            fired = True
            break
    print('RULE FIRED:', fired)
    shot('09-battery-at-10.png')
    shell('cmd statusbar expand-notifications')
    time.sleep(1.5)
    shot('10-rule-fired-notification.png')
    shell('cmd statusbar collapse')
    time.sleep(1)
    start_app()
    shot('11-rule-card-shows-it-ran.png')
    time.sleep(2)
    rec.terminate()
    time.sleep(2)
    adb('pull', '/sdcard/flow.mp4', os.path.join(ART, 'flow.mp4'))
    if os.path.exists(os.path.join(ART, 'flow.mp4')):
        print('SHOT %s/flow.mp4 (%d bytes)' % (ART, os.path.getsize(os.path.join(ART, 'flow.mp4'))))
        DONE.append(os.path.join(ART, 'flow.mp4'))

    print('== what the media player did (logcat) ==')
    logcat = shell('logcat -d -v time -s AutomatorClip MediaPlayer MediaPlayerNative AudioTrack AudioFlinger')
    with open(os.path.join(ART, 'logcat-media.txt'), 'w', encoding='utf-8') as f:
        f.write(logcat)
    print('\n'.join(logcat.splitlines()[-40:]))
    if 'clip started' not in logcat:
        SKIPPED.append('the player never logged a start, so the clip did not play')

    print('== is there any audio device at all in CI? ==')
    audio = shell('dumpsys audio | head -25')
    print(audio)
    with open(os.path.join(ART, 'audio-devices.txt'), 'w', encoding='utf-8') as f:
        f.write(audio)
    NOTE.append('the emulator has no speaker: this run can show the player starting and finishing, not sound in a room')

    batterystats()

    print()
    print('CAPTURED:')
    for p in DONE:
        print('  ' + p)
    print('NOT CAPTURED:')
    for s in SKIPPED:
        print('  ' + s)
    print('NOTES:')
    for n in NOTE:
        print('  ' + n)
    return 0


if __name__ == '__main__':
    sys.exit(main())
