"""Walks through the app on an emulator and saves a picture of every screen."""
import pathlib, re, subprocess, time, xml.etree.ElementTree as ET

OUT = pathlib.Path("screenshots"); OUT.mkdir(exist_ok=True)
APP = "app.pillion.tracer7zoom"

def adb(*a): return subprocess.run(["adb", *a], capture_output=True).stdout
def shell(*a): return adb("shell", *a)

def nodes():
    shell("uiautomator", "dump", "/sdcard/w.xml")
    try: return list(ET.fromstring(shell("cat", "/sdcard/w.xml")).iter("node"))
    except ET.ParseError: return []

def shot(name):
    time.sleep(1.5)
    (OUT / (name + ".png")).write_bytes(adb("exec-out", "screencap", "-p"))
    print("saved", name, flush=True)

def tap(label, tries=4):
    for _ in range(tries):
        for n in nodes():
            if label in n.get("text", "") or label in n.get("content-desc", ""):
                x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds")))
                shell("input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2)); time.sleep(1.2)
                return True
        time.sleep(1)
    print("NOT FOUND", label, [n.get("text") for n in nodes() if n.get("text")], flush=True)
    return False

def down(): shell("input", "swipe", "500", "1700", "500", "600", "400"); time.sleep(1)
def back(): shell("input", "keyevent", "4"); time.sleep(1.2)

adb("root"); time.sleep(3); adb("wait-for-device")
shell("settings", "put", "secure", "disable_secure_windows", "1")  # emulator only, to see private screens
shell("settings", "put", "global", "hide_error_dialogs", "1")  # a slow launcher must not cover the app
shell("input", "keyevent", "82"); tap("Wait", 1)
APK = next(str(p) for p in pathlib.Path("apk").glob("*.apk"))
def permissions_walk():
    """A new user taps one button and answers what Android asks."""
    adb("install", APK); adb("logcat", "-c")
    shell("am", "start", "-W", "-n", APP + "/app.pillion.MainActivity"); time.sleep(5)
    shot("20-permissions")
    tap("Να επιτρέπονται όλες", 3)
    steps = 0
    for steps in range(1, 25):
        time.sleep(1.5)
        seen = {(n.get("text") or n.get("content-desc") or "").strip() for n in nodes()} - {""}
        if "Επιλογή" in seen or any("Παράλειψη" in t or "Skip" == t for t in seen): break
        print("STEP", steps, sorted(seen)[:9], flush=True)
        shot(f"21-step-{steps:02d}")
        for label in ("While using the app", "Allow", "Allow notification access", "Allow display over other apps", "Synodos"):
            if label in seen:
                tap(label, 1)
                if label in ("Allow notification access", "Allow display over other apps"):
                    time.sleep(1); shot(f"21-step-{steps:02d}-b"); tap("Allow", 1) if any((n.get("text") or "") == "Allow" for n in nodes()) else None
                    back()
                    if any("Synodos" == n.get("text") for n in nodes()) and not any("Άδειες" == n.get("text") for n in nodes()): back()
                break
        else: break
    shot("22-permissions-end")
    dump = shell("dumpsys", "package", APP).decode(errors="replace")
    for name in ("BLUETOOTH_CONNECT", "BLUETOOTH_SCAN", "ACCESS_FINE_LOCATION", "POST_NOTIFICATIONS", "ANSWER_PHONE_CALLS"):
        print("PERM", name, f"{name}: granted=true" in dump, flush=True)
    print("PERM listener", APP in shell("settings", "get", "secure", "enabled_notification_listeners").decode(), flush=True)
    print("PERM overlay", shell("appops", "get", APP, "SYSTEM_ALERT_WINDOW").decode().strip(), flush=True)
    print("PERM battery", APP in shell("dumpsys", "deviceidle", "whitelist").decode(), flush=True)
    adb("uninstall", APP)
permissions_walk()
print(adb("install", "-g", APK).decode())
adb("logcat", "-c")
shell("cmd", "uimode", "night", "yes")
shell("am", "start", "-W", "-n", APP + "/app.pillion.MainActivity"); time.sleep(5)
tap("Συνέχεια χωρίς αυτές"); shot("01-welcome")
tap("Παράλειψη"); tap("Συμβατό με StreetCross"); shot("02-notice")
tap("Κατάλαβα"); shot("03-home")
tap("Χάρτης και διαδρομή"); shot("04-home-map")
down(); tap("Βοήθεια", 2); down(); shot("05-home-bottom")
tap("Οθόνες μηχανής"); shot("06-bike")
tap("Έχω QR"); shot("06-bike-code")
tap("ID μηχανής"); shell("input", "text", "ABCDEF12345678"); tap("Κωδικός 6"); shell("input", "text", "ABC123"); back()
tap("Σύνδεση"); time.sleep(4); shot("07-bike-searching")
print("SERVICE", b"BikeLinkService" in shell("dumpsys", "activity", "services", APP), flush=True)
tap("Αποσύνδεση"); shot("07-bike-stopped"); back()
tap("Κλήσεις και μηνύματα"); shot("08-phone"); back()
tap("Προορισμός"); shot("09-route"); back()
tap("Ρυθμίσεις"); shot("10-settings"); down(); shot("11-settings"); down(); shot("12-settings"); down(); down(); down(); shot("13-settings-end"); back()
tap("Έναρξη"); time.sleep(4); shot("17-started")
shell("cmd", "uimode", "night", "no"); time.sleep(2); shot("14-home-light")
shell("settings", "put", "system", "font_scale", "1.5"); time.sleep(3); shot("15-home-large-text")
shell("settings", "put", "system", "font_scale", "1.0")
shell("settings", "put", "system", "accelerometer_rotation", "0"); shell("settings", "put", "system", "user_rotation", "1"); time.sleep(3); shot("16-home-landscape")
print(adb("logcat", "-d", "-s", "Pillion").decode(errors="replace")[-2500:], flush=True)
crash = adb("logcat", "-d", "-b", "crash").decode(errors="replace")
(OUT / "crash.txt").write_text(crash)
print("CRASH LOG:", crash[-4000:] or "empty", flush=True)
