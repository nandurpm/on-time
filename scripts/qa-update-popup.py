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

def check_release():
    url = 'https://github.com/nandurpm/on-time/releases/download/v4.0.1/ON-TIME.apk.sha256'
    expected = b'b36181b696ebb501887fc4b5c94f22274d7c045092b5e69caa98f06567763f76'
    actual = subprocess.check_output(['curl', '-fsSL', '--max-time', '35', url]).split()[0]
    if actual != expected:
        raise RuntimeError('Published checksum does not match the signed candidate')

    run('shell', 'input', 'keyevent', '224')
    run('shell', 'wm', 'dismiss-keyguard')
    run('shell', 'am', 'start', '-W', '-n', 'dev.ontime/.ui.MainActivity')
    width, height = map(int, re.findall(r'(\d+)x(\d+)', run('shell', 'wm', 'size').decode())[-1])
    for attempt in range(7):
        entry = node('Use on this device', attempts=2)
        if entry:
            run('shell', 'input', 'tap', str(entry[0]), str(entry[1]))
            time.sleep(4)
            break
        if node('Home', attempts=1):
            break
        run('shell', 'input', 'swipe', str(width // 2), str(height * 4 // 5),
            str(width // 2), str(height // 3), '400')
        time.sleep(2)
    else:
        screenshot('ON-TIME-v3.1.0-Startup-Diagnostics')
        raise RuntimeError('Could not reach the v3.1.0 dashboard')
    if not node('ON TIME update available'):
        raise RuntimeError('v3.1.0 did not show the v4.0.1 update popup')
    if not node('Version 4.0.1 is ready to download.', attempts=3):
        raise RuntimeError('Update popup showed an unexpected version')
    screenshot('ON-TIME-v4.0.1-Update-Popup')
    print('The v3.1.0 popup advertised v4.0.1.', flush=True)
    click('Later')
    click('Download update')
    if not node('Install update', attempts=12):
        screenshot('ON-TIME-v4.0.1-Download-Diagnostics')
        dump = root / 'layout.xml'
        if dump.exists():
            print('Visible UI after download:', [x.get('text') for x in ET.parse(dump).iter('node') if x.get('text')], flush=True)
        raise RuntimeError('v3.1.0 did not offer the Install update action after the tap')
    print('v3.1.0 detected v4.0.1, showed the popup, downloaded the release and offered installation.')
    screenshot('ON-TIME-v4.0.1-Verified-Update')

if __name__ == '__main__':
    check_release()
