"""Opens the app on an emulator, walks to its map screens, and saves screenshots and logs."""
import os, re, subprocess, sys, time
import xml.etree.ElementTree as ET

PKG = "com.aditya.dash"
QUICK = "[quick]" in os.environ.get("COMMIT_MESSAGE", "")  # only up to the first trip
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

# The release build cannot be opened with run-as; this emulator image allows root instead.
print(adb("root").stdout.decode().strip()); time.sleep(5); adb("wait-for-device")
prefs = ("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>"
         f'<string name="api_key">{key}</string></map>')
D = f"/data/data/{PKG}"
owner = sh(f"stat -c %u {D}").strip()
sh(f"mkdir -p {D}/shared_prefs")
# A bike paired in 1.6.0: it moves this into its encrypted settings when first opened.
SSID = "RE_TEST_260101"
adb("shell", f"cat > {D}/shared_prefs/dash_config.xml", input=(
    "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>"
    f'<string name="ssid">{SSID}</string></map>').encode())
adb("shell", f"cat > {D}/shared_prefs/google_nav.xml", input=prefs.encode())
sh(f"chown -R {owner}:{owner} {D}/shared_prefs; chmod 771 {D}/shared_prefs; chmod 660 {D}/shared_prefs/*; restorecon -R {D}")
print("key saved:", "api_key" in sh(f"cat {D}/shared_prefs/google_nav.xml"))

failures = []
def check(name, ok):
    print("PASS" if ok else "FAIL", name)
    if not ok: failures.append(name)

def sees(*wanted, wait=30):
    """True once any of the phrases is on screen."""
    end = time.time() + wait
    while time.time() < end:
        clear_dialogs()
        if any(w.lower() in t.lower() for t in texts() for w in wanted): return True
        time.sleep(2)
    print("  on screen:", texts()[:40])
    return False

def internet(on):
    word = "enable" if on else "disable"
    sh(f"svc wifi {word}; svc data {word}"); time.sleep(15)

DEST = "geo:19.2183,72.9781"   # Thane, about 20 km from the emulator's position in Kalyan
def open_app(uri=None):
    sh(f"am force-stop {PKG}"); time.sleep(2)
    extra = f"-a android.intent.action.VIEW -d '{uri}'" if uri else ""
    sh(f"am start -W {extra} -n {PKG}/com.example.opendash.MainActivity"); time.sleep(12); clear_dialogs()

def start_trip():
    ok = False
    for _ in range(4):
        if tap("start navigation", tries=1): ok = True; break
        sh("input swipe 540 1900 540 1100 300"); time.sleep(1)
    time.sleep(6); clear_dialogs()
    return ok

sh("settings put global hide_error_dialogs 1")
time.sleep(60)  # let the fresh emulator settle
clear_dialogs()
sh(f"am start -W -n {PKG}/com.example.opendash.MainActivity"); time.sleep(20); clear_dialogs()
print("first opened:", texts()[:6]); tap("skip", "without", "local", "continue", tries=3)
tap("connect to dash", tries=3); time.sleep(8)
stored = sh(f"cat {D}/shared_prefs/dash_config.xml")
QUICK or check("1.6.0 encrypted the bike's WiFi", "keyset" in stored and SSID not in stored)
sh(f"am force-stop {PKG}")
out = adb("install", "-r", "app/build/outputs/apk/full/release/app-full-x86_64-release.apk")
print(out.stdout.decode().strip(), out.stderr.decode().strip())
check("1.7.0 installs over 1.6.0", b"Success" in out.stdout)
print(sh(f"dumpsys package {PKG} | grep versionName").strip())
check("Google key kept", key in sh(f"cat {D}/shared_prefs/google_nav.xml"))
sh("logcat -c")
sh(f"am start -W -n {PKG}/com.example.opendash.MainActivity")
time.sleep(20)
clear_dialogs()
shot("1-start"); print(texts()[:30])
check("opens straight on Home", sees("Saved destinations", "Start navigation"))
check("no sign-in", not any("sign in" in x.lower() or "google sign" in x.lower() for x in texts()))
label = sh("cmd package resolve-activity --brief " + PKG)
apk = sh(f"pm path {PKG}")
print("resolve:", label.strip()[-80:], apk.strip()[-60:])

OTA = "[ota]" in os.environ.get("COMMIT_MESSAGE", "")  # only the update button
for name, word in (("more", "Settings"),) if OTA else (("vehicles", "Vehicles"), ("expenses", "Expenses"), ("garage", "Garage"), ("more", "Settings")):
    tap(name, tries=3); check(f"{name} screen", sees(word, wait=10)); shot(f"2-{name}")

tap("app update, google maps key", tries=3)
check("update section", sees("Check for update"))
tap("check for update", tries=3)
found = sees("latest version", "New version", wait=40)
check("update check answers", found); shot("3-update"); print(texts()[:12])
if any("new version" in x.lower() for x in texts()):
    for n in nodes():
        if n["text"] == "Update":
            x1, y1, x2, y2 = map(int, re.findall(r"\d+", n["bounds"])); sh(f"input tap {(x1+x2)//2} {(y1+y2)//2}")
    # Android's page for "install unknown apps", or its installer.
    check("download reaches Android's install step",
          sees("Allow from this source", "Do you want to", "Update this app", "Install unknown apps", wait=120))
    shot("3-installer"); print(texts()[:12])
    sh(f"appops set {PKG} REQUEST_INSTALL_PACKAGES allow"); sh("input keyevent 4"); time.sleep(4)
    print("after coming back:", texts()[:6])
    if tap("install", tries=3):
        check("Android asks to install the update", sees("Do you want to", "Update this app", wait=30)); print(texts()[:8])
if OTA:
    print("===== RESULT:", "all passed" if not failures else "FAILED: " + "; ".join(failures)); sys.exit(1 if failures else 0)

print("--- Google terms in the smaller app"); open_app(); tap("more", tries=3); tap("app update, google maps key", tries=3)
for _ in range(14):
    if any("accept google terms" in x.lower() for x in texts()): break
    sh("input swipe 540 1500 540 700 400"); time.sleep(1)
tap("accept google terms", tries=2)
check("Google's own terms dialog opens", sees("Welcome to Google Maps navigation", "How navigation data is used", wait=60))
shot("3-terms"); print([n["text"][:40] for n in nodes() if n["clickable"] == "true" and n["text"]])
def tap_button(word):
    for n in nodes():
        if n["text"].strip().lower() == word.lower():
            x1, y1, x2, y2 = map(int, re.findall(r"\d+", n["bounds"])); sh(f"input tap {(x1+x2)//2} {(y1+y2)//2}")
            print("tapped button", word); time.sleep(3); return True
    print("no button", word); return False
tap_button("got it")
check("terms stay accepted", sees("Google Maps is ready", "Terms accepted", wait=20))

print("--- first trip, so that Android has a GPS position"); open_app(DEST); start_trip()
for _ in range(5):
    adb("emu", "geo", "fix", "73.1305", "19.2403"); time.sleep(2)
print("--- plan a trip online"); open_app(DEST)
shot("4-route-online"); print(texts()[:25])
check("online: road distance", sees(" km", wait=40) and not any("direct" in x for x in texts()))
start_trip(); time.sleep(15)
if any("choose a device" in x or "Searching" in x for x in texts()): tap_button("ok") or tap_button("cancel")
time.sleep(3)
print("Google's answer to the dummy key:", [x for x in texts() if "google" in x.lower()][:4])
shot("4-dash-online"); print(texts()[:25])
time.sleep(10)
print("saved routes:", sh(f"ls -l {D}/files/routes").strip())
check("route saved on the phone", ".json" in sh(f"ls {D}/files/routes"))

if not QUICK:
    print("--- same trip with no internet"); internet(False); open_app(DEST)
    check("offline: planning screen uses the saved route", sees("No internet · saved route"))
    shot("5-route-offline")
    start_trip(); check("bike's WiFi kept from 1.6.0", sees(SSID, wait=20))
    check("offline: dash screen says saved route", sees("Offline map with the saved route"))
    shot("5-dash-offline"); print(texts()[:25])

    print("--- a new place with no internet"); open_app("geo:18.5204,73.8567")
    check("offline, new place: straight-line distance", sees("direct"))
    shot("6-route-offline-new")
    start_trip(); check("offline, new place: direction and distance", sees("direction and distance only"))
    shot("6-dash-offline-new")

    print("--- internet returns"); internet(True)
    gone = False
    for _ in range(20):
        now = " ".join(texts())
        if now and "No internet" not in now: gone = True; break
        time.sleep(3)
    check("internet back: message goes by itself", gone)
    time.sleep(15)
    check("internet back: route fetched by itself", "18.5204_73.8567.json" in sh(f"ls {D}/files/routes"))
    shot("7-dash-internet-back"); print(texts()[:25])
    if tap("satellite", tries=2): time.sleep(8); shot("8-satellite")

check("app still running", bool(sh(f"pidof {PKG}").strip()))

log = sh(f"logcat -d -v time").replace(key, "<key>")
open(f"{OUT}/logcat.txt", "w").write(log)
pat = re.compile(r"Google Android Maps|Google Maps Android|Authorization|API.?key|GoogleNavEngine|PhoneMap|"
                 r"NavigationApi|FATAL|E/AndroidRuntime|Mbgl", re.I)
print("===== LOG", len(log.splitlines()), "lines")
for line in [l for l in log.splitlines() if pat.search(l) and "service_id=71" not in l and "cutoffSize" not in l][:120]:
    print(line[:300])

crashes = [l for l in log.splitlines() if "FATAL EXCEPTION" in l or f"Process: {PKG}" in l]
check("no crash", not any(PKG in l for l in crashes))
print("===== RESULT:", "all passed" if not failures else "FAILED: " + "; ".join(failures))
sys.exit(1 if failures else 0)
