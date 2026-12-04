import pathlib
import html
import json
import re
import shutil
import subprocess
import time
import xml.etree.ElementTree as ET

root = pathlib.Path.cwd()
adb = shutil.which('adb') or 'adb'
out = root / 'ontime-screenshots'
out.mkdir(exist_ok=True)

def run(*args):
    return subprocess.check_output([str(adb), *args], stderr=subprocess.STDOUT)

def node(label, attempts=12):
    for _ in range(attempts):
        try:
            location = '/data/local/tmp/layout.xml'
            run('shell', 'rm', '-f', location)
            result = run('shell', 'uiautomator', 'dump', location)
            if b'dumped to' not in result:
                print(result.decode(errors='replace').strip(), flush=True)
                continue
            raw = run('shell', 'cat', location)
            (root / 'layout.xml').write_bytes(raw)
            nodes = ET.fromstring(raw)
            for item in nodes.iter('node'):
                if label in (item.get('text'), item.get('content-desc')):
                    a, b, c, d = map(int, re.findall(r'\d+', item.get('bounds')))
                    if a < c and b < d:
                        return (a+c)//2, (b+d)//2
        except (subprocess.CalledProcessError, ET.ParseError) as error:
            print(str(error), flush=True)
        time.sleep(2)
    return None

def click(label):
    found = node(label)
    if not found:
        raise RuntimeError(f"No node {label!r}")
    x, y = found
    run('shell','input','tap', str(x), str(y))
    time.sleep(1)

def screenshot(name):
    (out / (name + '.png')).write_bytes(run('exec-out', 'screencap', '-p'))

def capture():
    run('shell', 'wm', 'size', '1080x2400')
    run('shell', 'wm', 'density', '420')
    try:
        run('shell', 'cmd', 'alarm', 'set-timezone', 'Asia/Kolkata')
    except subprocess.CalledProcessError:
        pass
    run('shell', 'input', 'keyevent', '224')
    run('shell', 'wm', 'dismiss-keyguard')
    run('shell', 'am', 'start', '-W', '-n', 'dev.ontime/.ui.MainActivity')
    time.sleep(5)
    screenshot('startup-check')
    welcome = node('Use on this device', attempts=3)
    if welcome:
        run('shell', 'input', 'tap', str(welcome[0]), str(welcome[1]))
        time.sleep(4)
    if not node('Home', attempts=3):
        raise RuntimeError('Dashboard navigation unavailable')
    screenshot('ON-TIME-Home')
    initial = node('Punch In with confirmation', attempts=2)
    if initial:
        run('shell', 'input', 'tap', str(initial[0]), str(initial[1]))
        time.sleep(2)
        click('Confirm')
        time.sleep(4)
        screenshot('ON-TIME-Punched-In')
    click('History')
    screenshot('ON-TIME-Calendar')
    click('Entries')
    screenshot('ON-TIME-Entries')
    click('Reports')
    screenshot('ON-TIME-Reports')
    click('Profile')
    screenshot('ON-TIME-Profile')
    for attempt in range(7):
        appearance = node('Appearance', attempts=1)
        if appearance:
            run('shell', 'input', 'tap', str(appearance[0]), str(appearance[1]))
            break
        run('shell', 'input', 'swipe', '540', '1700', '540', '1150', '400')
    else:
        raise RuntimeError('Appearance settings unavailable')
    click('Dark')
    click('Home')
    screenshot('ON-TIME-Home-Dark')
    run('shell', 'wm', 'size', '720x1280')
    run('shell', 'wm', 'density', '350')
    run('shell', 'settings', 'put', 'system', 'font_scale', '1.35')
    time.sleep(4)
    screenshot('ON-TIME-Compact-Large-Text')
    run('shell', 'wm', 'size', 'reset')
    run('shell', 'wm', 'density', 'reset')
    run('shell', 'settings', 'put', 'system', 'font_scale', '1.0')
    run('shell', 'wm', 'size', '1080x2400')
    run('shell', 'wm', 'density', '420')
    run('shell', 'am', 'force-stop', 'dev.ontime')
    apk = 'https://github.com/nandurpm/on-time/releases/download/v5.0.0/ON-TIME.apk'
    payload = dict(tag='v5.0.0', notes='Emulator policy fixture', apk=apk, name='ON-TIME.apk',
        checksum=apk + '.sha256', bytes=2630466, code=5100000, sha256='0' * 64)
    prefs = '<map><string name="required">' + html.escape(json.dumps(payload)) + '</string></map>'
    subprocess.run([str(adb), 'shell',
        "run-as dev.ontime sh -c 'mkdir -p shared_prefs; cat > shared_prefs/verified_update_policy.xml'"],
        input=prefs.encode(), check=True)
    run('shell', 'am', 'start', '-W', '-n', 'dev.ontime/.ui.MainActivity')
    if not node('Update required', attempts=3):
        raise RuntimeError('Required update fixture did not open')
    screenshot('ON-TIME-Required-Update')
    run('shell', 'input', 'keyevent', '4')
    if not node('Update required', attempts=3):
        raise RuntimeError('Required update screen closed after using Android Back')
    run('shell', 'am', 'force-stop', 'dev.ontime')
    run('shell', "run-as dev.ontime rm shared_prefs/verified_update_policy.xml")

if __name__ == '__main__':
    capture()
