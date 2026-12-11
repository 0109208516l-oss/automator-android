#!/usr/bin/env python3
"""Runs the rule engine on the emulator with real battery changes driven by adb.

For every case: fresh install, one rule in the app's own storage, monitoring on, the watcher confirmed
running as a foreground service, then the battery level is moved step by step with `dumpsys battery set
level`. After each step the app's own "what the rules did" history is read back, so what is reported is
what the app actually did, not what the engine should have done.

The expected column is the promise: «توصل نسبة X» fires at or below X once, «ترجع فوق نسبة X» fires at or
above X once, and the first reading a rule ever sees only records the state.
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

FAILS = []


def adb(*args, timeout=180):
    p = subprocess.run(['adb'] + list(args), capture_output=True, text=True, timeout=timeout)
    return p.stdout + p.stderr


def shell(cmd, timeout=180):
    return adb('shell', cmd, timeout=timeout)


def out(line=''):
    print(line)
    return line


def rule_json(trigger, pct):
    return {
        "id": "case-1", "enabled": True, "trigger": trigger, "pct": pct, "number": "",
        "minuteOfDay": 1439, "daily": True, "action": "vibrate", "target": "", "text": "",
        "title": "case", "subId": -1, "simName": "", "simCarrier": "", "clipUri": "", "clipName": "",
        "armed": True, "primed": False, "lastBattery": -1, "lastCharging": False, "seenCharging": False,
        "lastCallId": "", "firedDay": "", "lastFiredAt": 0, "retryAt": 0, "lastError": "",
    }


def prefs_xml(trigger, pct):
    return ("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n"
            '    <boolean name="watch_on" value="true" />\n'
            '    <string name="rules">' + json.dumps([rule_json(trigger, pct)], ensure_ascii=False) + "</string>\n</map>\n")


def install_case(trigger, pct, start_level=None):
    adb('uninstall', PKG)
    adb('install', '-r', '-t', APK)
    for perm in ['CALL_PHONE', 'SEND_SMS', 'READ_CALL_LOG', 'READ_PHONE_STATE', 'POST_NOTIFICATIONS']:
        shell('pm grant %s android.permission.%s' % (PKG, perm))
    shell('am force-stop %s' % PKG)
    with open('/tmp/case-rules.xml', 'w', encoding='utf-8') as f:
        f.write(prefs_xml(trigger, pct))
    adb('push', '/tmp/case-rules.xml', '/data/local/tmp/case-rules.xml')
    shell('run-as %s mkdir -p shared_prefs' % PKG)
    shell('run-as %s cp /data/local/tmp/case-rules.xml shared_prefs/rules_v1.xml' % PKG)
    if start_level is not None:
        shell('dumpsys battery unplug')
        shell('dumpsys battery set level %d' % start_level)
        time.sleep(2)
    shell('am start -n %s/.MainActivity' % PKG)
    state = ''
    for _ in range(12):                 # the service can take a few seconds to come up as foreground
        time.sleep(2)
        state = shell('dumpsys activity services %s | grep -E "WatchService|isForeground" | head -3' % PKG)
        if 'isForeground=true' in state:
            break
    if 'isForeground=true' not in state:
        out('WATCHER NOT RUNNING for %s %d: %s' % (trigger, pct, state.strip()))
        FAILS.append('watcher did not start for %s %d' % (trigger, pct))
        return False
    return True


def notifications():
    out_ = shell("dumpsys notification --noredact | grep -c 'قاعدة اشتغلت'")
    try:
        return int(out_.strip().splitlines()[-1])
    except Exception:
        return -1


def prefs_dump():
    return shell('run-as %s cat shared_prefs/rules_v1.xml' % PKG)


def runs():
    xml = shell('run-as %s cat shared_prefs/rules_v1.xml' % PKG)
    m = re.search(r'<string name="runs">(.*?)</string>', xml, re.S)
    if not m:
        return []
    raw = (m.group(1).replace('&quot;', '"').replace('&amp;', '&')
           .replace('&lt;', '<').replace('&gt;', '>'))
    try:
        return json.loads(raw)
    except Exception:
        out('could not parse the history: ' + raw[:200])
        return []


def set_level(level):
    shell('logcat -c')
    shell('dumpsys battery unplug')
    shell('dumpsys battery set level %d' % level)
    time.sleep(4)
    seen = shell('dumpsys battery | grep -E "level|scale"').strip().replace('\n', ' ')
    heard = shell('logcat -d -s AutomatorBatt | tail -6').strip()
    return seen, heard


def case(name, trigger, pct, levels, expected, start_level=None):
    out()
    out('== %s: %s %d, levels %s ==' % (name, trigger, pct, ' '.join(str(x) for x in levels)))
    if not install_case(trigger, pct, start_level):
        return
    got = []
    for level in levels:
        before = len(runs())
        notes_before = notifications()
        seen, heard = set_level(level)
        after = len(runs())
        notes_after = notifications()
        fired = after > before or notes_after > notes_before
        got.append('y' if fired else 'n')
        latest = runs()
        line = '   level %3d%% -> %s' % (level, 'FIRED' if fired else 'no')
        if fired and latest:
            line += '   app says: ' + latest[0]
        out(line)
        out('      platform says: ' + seen)
        out('      notifications saying a rule ran: %d -> %d, history lines: %d -> %d'
            % (notes_before, notes_after, before, after))
        for l in heard.splitlines():
            out('      app log: ' + l)
    actual = ''.join(got)
    verdict = 'OK' if actual == expected else 'MISMATCH'
    out('   expected %s, app did %s  -> %s' % (expected, actual, verdict))
    out('   stored state after the case:')
    for l in prefs_dump().splitlines():
        out('      ' + l)
    if actual != expected:
        FAILS.append('%s: expected %s, app did %s' % (name, expected, actual))


def main():
    os.makedirs(ART, exist_ok=True)
    log = []
    global out
    real_out = out

    def out(line=''):
        log.append(line)
        real_out(line)

    out('device: %s SDK %s' % (shell('getprop ro.product.model').strip(), shell('getprop ro.build.version.sdk').strip()))
    out('battery before the cases: ' + ' '.join(
        l.strip() for l in shell('dumpsys battery').splitlines() if 'level' in l or 'scale' in l))

    case('A below, established rule', 'battery_below', 20, [50, 21, 20, 19, 19, 25, 20], 'nnynnny', start_level=50)
    case('B above, established rule', 'battery_above', 80, [50, 79, 80, 81, 81, 70, 80], 'nnynnny', start_level=50)
    case('C his rule: above 100 while the phone is low', 'battery_above', 100, [38, 38, 50, 99, 100], 'nnnny', start_level=38)
    case('D first reading already under the line', 'battery_below', 50, [10, 10, 60, 10], 'nnny', start_level=10)

    out()
    if FAILS:
        out('FAILURES:')
        for f in FAILS:
            out('  ' + f)
    else:
        out('all cases behaved as promised')
    with open(os.path.join(ART, 'engine-cases.txt'), 'w', encoding='utf-8') as f:
        f.write('\n'.join(log) + '\n')
    return 1 if FAILS else 0


if __name__ == '__main__':
    sys.exit(main())
