"""Opens the app on an emulator, walks to its map screens, and saves screenshots and logs."""
import os, re, subprocess, sys, time
import xml.etree.ElementTree as ET

PKG = "com.aditya.dash"
OUT = "emulator-out"
os.makedirs(OUT, exist_ok=True)
key = os.environ.get("MAPS_KEY", "")
real = bool(key)
key = key or "AIzaDummyKeyForEmulatorTestOnly00000000"
print("Using", "the real key from the repository secret" if real else "a dummy key")

def adb(*a, **k):
    return subprocess.run(["adb", *a], capture_output=True, timeout=120, **k)

def sh(cmd):
    return adb("shell", cmd).stdout.decode(errors="replace")

def clear_dialogs():
    for _ in range(5):
        found = nodes()
        if not any("isn't responding" in n["text"] for n in found):
            return
        for n in found:
            if n["text"] == "Wait":
                x1, y1, x2, y2 = map(int, re.findall(r"\d+", n["bounds"]))
                sh(f"input tap {(x1 + x2) // 2} {(y1 + y2) // 2}")
        time.sleep(5)

def shot(name):
    with open(f"{OUT}/{name}.png", "wb") as f:
        f.write(adb("exec-out", "screencap", "-p").stdout)
    print("screenshot", name)

def nodes():
    sh("uiautomator dump /sdcard/ui.xml")
    try:
        return [n.attrib for n in ET.fromstring(sh("cat /sdcard/ui.xml")).iter("node")]
    except ET.ParseError:
        return []

def texts():  # what a person would read on screen
    return [n["text"] or n["content-desc"] for n in nodes() if n["text"] or n["content-desc"]]

def tap(*wanted, tries=6):
    for _ in range(tries):
        clear_dialogs()
        for n in nodes():
            label = (n["text"] or n["content-desc"]).lower()
            if any(w.lower() in label for w in wanted):
                x1, y1, x2, y2 = map(int, re.findall(r"\d+", n["bounds"]))
                sh(f"input tap {(x1 + x2) // 2} {(y1 + y2) // 2}")
                print("tapped", label[:60])
                time.sleep(3)
                return True
        time.sleep(2)
    print("NOT FOUND", wanted, "| on screen:", texts()[:40])
    return False

for p in ("ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION", "READ_CALL_LOG", "CALL_PHONE",
          "READ_PHONE_STATE", "RECORD_AUDIO", "ANSWER_PHONE_CALLS"):
    sh(f"pm grant {PKG} android.permission.{p}")
adb("emu", "geo", "fix", "73.1305", "19.2403")

prefs = ("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>"
         f'<string name="api_key">{key}</string></map>')
adb("shell", f"run-as {PKG} sh -c 'mkdir -p shared_prefs && cat > shared_prefs/google_nav.xml'",
    input=prefs.encode())
print("key saved:", "api_key" in sh(f"run-as {PKG} cat shared_prefs/google_nav.xml"))

sh("settings put global hide_error_dialogs 1")
time.sleep(60)  # let the fresh emulator settle
clear_dialogs()
sh("logcat -c")
sh(f"am start -W -n {PKG}/com.example.opendash.MainActivity")
time.sleep(20)
clear_dialogs()
shot("1-start"); print(texts()[:30])
tap("skip", "without", "local", "continue", tries=3)
time.sleep(4)
shot("2-home"); print(texts()[:40])

tap("connect to dash", tries=4)
time.sleep(40)
clear_dialogs()
shot("3-dash-view"); print(texts()[:40])
if tap("satellite", tries=2):
    time.sleep(10); shot("4-satellite")
sh("input keyevent 4"); time.sleep(3)

if tap("more", tries=3):
    tap("google maps key", tries=3)
    for _ in range(12):
        if any("accept google terms" in t.lower() for t in texts()):
            break
        sh("input swipe 540 1500 540 700 400"); time.sleep(1)
    shot("5-settings"); print(texts()[:40])
    if tap("accept google terms", tries=2):
        time.sleep(8); shot("6-terms"); print(texts()[:40])
        tap("got it", "accept", "agree", "ok", tries=2)
        time.sleep(4); shot("7-after-terms"); print(texts()[:40])
        sh("input keyevent 4"); time.sleep(3)
        tap("more", tries=2); tap("google maps key", tries=3)
        for _ in range(12):
            if any("google terms" in t.lower() or "google maps is ready" in t.lower() for t in texts()):
                break
            sh("input swipe 540 1500 540 700 400"); time.sleep(1)
        shot("8-settings-again"); print(texts()[:40])

log = sh(f"logcat -d -v time").replace(key, "<key>")
open(f"{OUT}/logcat.txt", "w").write(log)
pat = re.compile(r"Google Android Maps|Google Maps Android|Authorization|API.?key|GoogleNavEngine|PhoneMap|"
                 r"NavigationApi|FATAL|E/AndroidRuntime|Mbgl", re.I)
print("===== LOG", len(log.splitlines()), "lines")
for line in [l for l in log.splitlines() if pat.search(l) and "service_id=71" not in l and "cutoffSize" not in l][:120]:
    print(line[:300])
