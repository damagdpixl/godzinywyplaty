import sys, time, subprocess, re
sys.path.insert(0, r"D:\Ai\projects\godzinywyplaty\.tmp")
import gwui as g

EMAIL = "e2e1780@godziny.test"
PW = "HasloTest123"
SHOT = r"D:\Ai\projects\godzinywyplaty\docs\screenshots"
LOG = r"C:\Users\Admin\AppData\Local\Temp\gw-server.log"

def focus():
    r = g.sh('shell', 'dumpsys', 'window')
    m = re.search(r'mCurrentFocus=Window\{\S+ u0 ([\w.]+)/', r.stdout)
    return m.group(1) if m else ''

def ensure():
    for _ in range(4):
        if focus() == 'pl.godzinywyplaty':
            return True
        g.sh('shell', 'pm', 'enable', 'pl.godzinywyplaty')
        g.sh('shell', 'am', 'start', '-n', 'pl.godzinywyplaty/.MainActivity')
        time.sleep(2.5)
    return focus() == 'pl.godzinywyplaty'

def tap_text(nodes, needle, wait=1.2):
    n = g.find(nodes, needle)
    if not n:
        print("MISSING:", needle); g.show(nodes); sys.exit(10)
    g.tap(n); time.sleep(wait)

def code_from_log():
    for _ in range(12):
        txt = open(LOG, encoding='utf-8', errors='ignore').read()
        hits = re.findall(r'verify code for ' + re.escape(EMAIL) + r': (\d{6})', txt)
        if hits:
            return hits[-1]
        time.sleep(1)
    return None

print("focus:", focus(), flush=True)
assert ensure(), "cannot focus app"
n = g.dump()
print("screen:", [x['text'] for x in n if x['text']][:4], flush=True)

if not g.find(n, 'Settings'):
    print("NOT HOME"); g.show(n); sys.exit(1)
tap_text(n, 'Settings', 1.5)

for i in range(8):
    n = g.dump()
    m = g.find(n, 'Manage account')
    if m:
        break
    g.swipe_up(); time.sleep(0.6)
else:
    print("NO MANAGE ACCOUNT"); g.show(n); sys.exit(2)

ensure(); tap_text(n, 'Manage account', 2.5)
n = g.dump()
if not g.find(n, 'Create account'):
    print("NOT ACCOUNT"); g.show(n); sys.exit(3)
g.shot(SHOT + r"\auth-1-signed-out.png")

eds = [x for x in n if x['cls'].endswith('EditText')]
print("edit texts:", len(eds))
g.tap(eds[0]); time.sleep(0.7); g.text(EMAIL); time.sleep(0.5)
g.tap(eds[1]); time.sleep(0.7); g.text(PW); time.sleep(0.5)
g.key(111); time.sleep(1)
n = g.dump()
print("fields:", [x['text'] for x in n if x['cls'].endswith('EditText')])

ensure(); tap_text(n, 'Create account', 4)
n = g.dump()
g.shot(SHOT + r"\auth-2-verification.png")
print("after register:", [x['text'][:50] for x in n if x['text']][:8])

code = code_from_log()
print("CODE:", code)
if not code:
    g.show(n, 30); sys.exit(4)

eds = [x for x in n if x['cls'].endswith('EditText')]
g.tap(eds[0]); time.sleep(0.7); g.text(code); time.sleep(0.5)
g.key(111); time.sleep(1)
n = g.dump()
print("code field:", [x['text'] for x in n if x['cls'].endswith('EditText')])
ensure(); tap_text(n, 'Confirm', 4)
n = g.dump()
g.shot(SHOT + r"\auth-2b-verified.png")
print("after confirm:", [x['text'][:50] for x in n if x['text']][:10])
g.show(n, 25)
