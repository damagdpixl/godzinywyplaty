import sys, time, subprocess
sys.path.insert(0, r"D:\Ai\projects\godzinywyplaty\.tmp")
import gwui as g

EMAIL = "e2e1780@godziny.test"
PW = "HasloTest123"
SHOT = r"D:\Ai\projects\godzinywyplaty\docs\screenshots"

def step(msg):
    print("==", msg, flush=True)

step("force-stop + start")
g.sh('shell', 'am', 'force-stop', 'pl.godzinywyplaty')
g.sh('shell', 'am', 'start', '-n', 'pl.godzinywyplaty/.MainActivity')
time.sleep(3)
n = g.dump()
if not g.find(n, 'Settings'):
    print("NOT HOME:"); g.show(n); sys.exit(1)

step("Settings tab")
g.tap(g.find(n, 'Settings')); time.sleep(1.5)

step("scroll to Manage account")
for i in range(8):
    n = g.dump()
    m = g.find(n, 'Manage account')
    if m:
        break
    g.swipe_up(); time.sleep(0.7)
else:
    print("NO MANAGE ACCOUNT:"); g.show(n); sys.exit(2)

step("open account")
g.tap(m); time.sleep(2.5)
n = g.dump()
if not g.find(n, 'Create account'):
    print("NOT ACCOUNT SCREEN:"); g.show(n); sys.exit(3)
g.shot(SHOT + r"\auth-1-signed-out.png")
print("signed-out screenshot saved")

eds = [x for x in n if x['cls'].endswith('EditText')]
step("fill email/password (%d edit texts)" % len(eds))
g.tap(eds[0]); time.sleep(0.6); g.text(EMAIL); time.sleep(0.5)
g.tap(eds[1]); time.sleep(0.6); g.text(PW); time.sleep(0.5)
g.key(111); time.sleep(0.8)
n = g.dump()
print("email field now:", [x['text'] for x in n if x['cls'].endswith('EditText')])

step("Create account")
g.tap(g.find(n, 'Create account')); time.sleep(4)
n = g.dump()
g.shot(SHOT + r"\auth-2-verification.png")
print("after register:")
g.show(n, 25)

log = open(r"C:\Users\Admin\AppData\Local\Temp\gw-server.log", encoding='utf-8', errors='ignore').read()
codes = [l for l in log.splitlines() if EMAIL in l and 'verify code' in l]
print("LOG LINES:", codes[-3:])
