#!/usr/bin/env python3
"""Old build vs new build, same emulator, same scenario, same window.

For each build: fresh install, grant the permissions, turn monitoring on, add one rule through the real
form (battery below 15% -> vibrate), reset the battery statistics, leave the phone alone for ten minutes
with the screen off, then read what the platform recorded for the package.

Two numbers are reported per build:
  * cpu seconds from /proc/<pid>/stat (utime+stime), which is exact, and
  * whatever `dumpsys batterystats` says for the package, which on an emulator is only a hint.
"""
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

PKG = 'com.manhazem.automator'
ART = 'artifacts'
WINDOW_SECONDS = 600
CLOCK_TICKS = 100.0        # Linux USER_HZ on Android


def adb(*args, timeout=300):
    p = subprocess.run(['adb'] + list(args), capture_output=True, text=True, timeout=timeout)
    return p.stdout + p.stderr


def shell(cmd, timeout=300):
    return adb('shell', cmd, timeout=timeout)


def save(name, text):
    os.makedirs(ART, exist_ok=True)
    path = os.path.join(ART, name)
    with open(path, 'w', encoding='utf-8') as f:
        f.write(text)
    print('saved %s (%d bytes)' % (path, len(text)))
    return path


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


def cpu_ticks():
    pid = shell('pidof %s' % PKG).strip().split()
    if not pid:
        return None
    stat = shell('cat /proc/%s/stat' % pid[0])
    try:
        fields = stat[stat.rindex(')') + 2:].split()
        return int(fields[11]) + int(fields[12])      # utime, stime
    except Exception:
        print('could not read /proc stat: %r' % stat[:200])
        return None


def prepare(apk):
    print('== fresh install of %s ==' % apk)
    print(adb('uninstall', PKG))
    print(adb('install', '-r', '-t', apk))
    for perm in ['CALL_PHONE', 'SEND_SMS', 'READ_CALL_LOG', 'READ_PHONE_STATE', 'POST_NOTIFICATIONS']:
        shell('pm grant %s android.permission.%s' % (PKG, perm))
    shell('am force-stop %s' % PKG)
    shell('am start -n %s/.MainActivity' % PKG)
    time.sleep(3.5)
    # one rule, through the real form: battery below 15% -> vibrate
    tap_text('إضافة قاعدة', label='add rule')
    time.sleep(1.5)
    fields = [n for n in nodes() if n['cls'].endswith('EditText')]
    print('form text fields found: %d' % len(fields))
    if len(fields) >= 2:
        x, y = fields[1]['center']
        shell('input tap %d %d' % (x, y))
        time.sleep(0.4)
        shell('input keyevent 123')                    # move to end
        for _ in range(3):
            shell('input keyevent 67')                 # clear the default
        shell('input text 15')
        shell('input keyevent 111')
        time.sleep(0.6)
    else:
        print('WARNING: the percent field was not found')
    tap_text('يتصل برقم', label='open the action list')
    time.sleep(1.2)
    tap_text('يهتز', label='choose vibrate')
    time.sleep(0.8)
    tap_text('احفظ', label='save the rule')
    time.sleep(2.0)
    started = tap_text('المراقبة', label='turn monitoring on')
    time.sleep(3.0)
    print(save('battery-%s-after-setup.txt' % TAG, '\n'.join(
        [n['text'] + ' | ' + n['desc'] for n in nodes()])))
    with open(os.path.join(ART, 'battery-%s-setup.png' % TAG), 'wb') as f:
        subprocess.run(['adb', 'exec-out', 'screencap', '-p'], stdout=f, timeout=120)
    return started


def measure(tag, apk):
    global TAG
    TAG = tag
    prepare(apk)
    print('== reset the statistics and leave it alone for %d minutes ==' % (WINDOW_SECONDS // 60))
    shell('dumpsys battery unplug')
    shell('dumpsys battery set level 100')
    shell('dumpsys batterystats --reset')
    time.sleep(3)
    before = cpu_ticks()
    print('cpu ticks before:', before)
    alarms_before = shell('dumpsys alarm | grep -c %s' % PKG).strip()
    shell('input keyevent 26')                          # screen off
    t0 = time.time()
    time.sleep(WINDOW_SECONDS)
    wall = time.time() - t0
    shell('input keyevent 26')                          # screen back on
    time.sleep(2)
    after = cpu_ticks()
    print('cpu ticks after:', after)
    if before is not None and after is not None:
        seconds = (after - before) / CLOCK_TICKS
        print('CPU over %d s wall: %.2f s  (%.2f%% of one core)' % (wall, seconds, 100.0 * seconds / wall))
    alarms_after = shell('dumpsys alarm | grep -c %s' % PKG).strip()
    print('alarm lines mentioning the package: before %s, after %s' % (alarms_before, alarms_after))
    save('battery-%s-batterystats.txt' % tag, shell('dumpsys batterystats %s' % PKG, timeout=300))
    save('battery-%s-batterystats-charged.txt' % tag, shell('dumpsys batterystats --charged %s' % PKG, timeout=300))
    charged = shell('dumpsys batterystats --charged %s' % PKG, timeout=300)
    for line in charged.splitlines():
        if 'Estimated power use' in line or 'mAh' in line or 'cpu=' in line:
            print(line.strip()[:200])
    save('battery-%s-alarm.txt' % tag, shell('dumpsys alarm | grep -A2 -B2 %s' % PKG))
    print('== end of %s ==' % tag)


def main():
    if len(sys.argv) < 3:
        print('usage: battery.py OLD.apk NEW.apk')
        return 2
    os.makedirs(ART, exist_ok=True)
    print(shell('getprop ro.product.model').strip(), 'SDK', shell('getprop ro.build.version.sdk').strip())
    measure('old', sys.argv[1])
    measure('new', sys.argv[2])
    return 0


if __name__ == '__main__':
    sys.exit(main())
