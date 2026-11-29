import re, subprocess, sys, time, os

ADB = os.path.join(os.environ['LOCALAPPDATA'], 'Android', 'Sdk', 'platform-tools', 'adb.exe')
XML = r"C:\Users\Admin\AppData\Local\Temp\ui_dump.xml"

def sh(*args, timeout=30):
    return subprocess.run([ADB] + list(args), capture_output=True, text=True, timeout=timeout)

def dump():
    for _ in range(5):
        r = sh('shell', 'uiautomator', 'dump', '/sdcard/ui.xml')
        if 'dumped' in (r.stdout + r.stderr):
            sh('pull', '/sdcard/ui.xml', XML)
            try:
                x = open(XML, encoding='utf-8').read()
                nodes = []
                for m in re.finditer(r'<node[^>]*>', x):
                    t = m.group(0)
                    def g(k):
                        mm = re.search(k + r'="([^"]*)"', t)
                        return mm.group(1) if mm else ''
                    b = re.findall(r'\d+', g('bounds'))
                    if len(b) == 4:
                        nodes.append({'text': g('text'), 'desc': g('content-desc'), 'cls': g('class'),
                                      'click': g('clickable') == 'true', 'box': tuple(map(int, b))})
                return nodes
            except FileNotFoundError:
                pass
        time.sleep(0.8)
    return []

def find(nodes, needle, exact=False):
    for n in nodes:
        hay = n['text'] + ' ' + n['desc']
        if (hay.strip() == needle) if exact else (needle.lower() in hay.lower()):
            return n
    return None

def tap(n):
    x1, y1, x2, y2 = n['box']
    sh('shell', 'input', 'tap', str((x1 + x2) // 2), str((y1 + y2) // 2))

def tapxy(x, y):
    sh('shell', 'input', 'tap', str(x), str(y))

def swipe_up():
    sh('shell', 'input', 'swipe', '1010', '2000', '1010', '600', '160')

def text(s):
    sh('shell', 'input', 'text', s)

def key(k):
    sh('shell', 'input', 'keyevent', str(k))

def shot(path):
    with open(path, 'wb') as f:
        p = subprocess.run([ADB, 'exec-out', 'screencap', '-p'], stdout=f, timeout=60)

def show(nodes, limit=40):
    for n in nodes[:limit]:
        if n['text'] or n['desc'] or n['cls'].endswith('EditText'):
            print(n['cls'].split('.')[-1], '|', n['text'][:60], '|', n['desc'][:30], '|', n['box'], '| clk', n['click'])
