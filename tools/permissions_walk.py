"""Goes through the permissions page on an emulator as a new user would: one tap, then whatever Android asks."""
import pathlib, re, subprocess, sys, time, xml.etree.ElementTree as ET

OUT = pathlib.Path("screenshots"); OUT.mkdir(exist_ok=True)
APP = "app.pillion.tracer7zoom"
def adb(*a): return subprocess.run(["adb", *a], capture_output=True).stdout
def shell(*a): return adb("shell", *a).decode(errors="replace")
def nodes():
    shell("uiautomator", "dump", "/sdcard/w.xml")
    try: return list(ET.fromstring(adb("shell", "cat", "/sdcard/w.xml")).iter("node"))
    except ET.ParseError: return []
def label(n): return (n.get("text") or n.get("content-desc") or "").strip()
def press(n):
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds")))
    shell("input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2)); time.sleep(1.5)
def shot(name): time.sleep(1); (OUT / (name + ".png")).write_bytes(adb("exec-out", "screencap", "-p"))
def tap(*wanted):
    found = {label(n): n for n in nodes()}
    for w in wanted:
        if w in found: press(found[w]); return w
    return None

adb("root"); time.sleep(3); adb("wait-for-device")
shell("settings", "put", "global", "hide_error_dialogs", "1"); shell("input", "keyevent", "82")
print(adb("install", next(str(p) for p in pathlib.Path("apk").glob("*.apk"))).decode())
for _ in range(10):  # a slow machine: let Android's own home screen settle first
    if not tap("Wait"): break
    time.sleep(5)
shell("am", "start", "-W", "-n", APP + "/app.pillion.MainActivity"); time.sleep(5)
shot("20-permissions")
ours, visits = 1, []
tap("Να επιτρέπονται όλες")
for step in range(1, 20):
    time.sleep(1.5)
    seen = [label(n) for n in nodes() if label(n)]
    if any("isn't responding" in t and "Synodos" not in t for t in seen): tap("Wait"); continue
    print("STEP", step, seen[:8], flush=True)
    if any("Παράλειψη" in t for t in seen): break  # the page closed by itself: all done
    shot(f"21-step-{step:02d}")
    if "Άδειες" in seen: ours += 1; break  # came back with something still missing
    visits.append(seen[0])
    if tap("While using the app", "Allow"): continue
    switch = tap("Allow notification access", "Allow display over other apps")
    if switch:
        time.sleep(1); tap("Allow"); shot(f"21-step-{step:02d}-on")
        shell("input", "keyevent", "4"); time.sleep(1.5)
        if "other apps" in switch: shell("input", "keyevent", "4")  # this one sits behind a list of apps
        continue
    if tap("Synodos"): continue
    break
shot("22-permissions-end")
dump = shell("dumpsys", "package", APP)
state = {name: f"{name}: granted=true" in dump for name in ("BLUETOOTH_CONNECT", "BLUETOOTH_SCAN", "ACCESS_FINE_LOCATION", "POST_NOTIFICATIONS", "ANSWER_PHONE_CALLS")}
state["notification reading"] = APP in shell("settings", "get", "secure", "enabled_notification_listeners")
state["display over apps"] = "allow" in shell("appops", "get", APP, "SYSTEM_ALERT_WINDOW")
state["battery"] = APP in shell("dumpsys", "deviceidle", "whitelist")
state["closed by itself"] = any("Παράλειψη" in label(n) for n in nodes())
print("CRASH LOG:", adb("logcat", "-d", "-b", "crash").decode(errors="replace")[-2500:] or "empty")
for name, ok in state.items(): print("CHECK", "ok  " if ok else "FAIL", name, flush=True)
sys.exit(0 if all(state.values()) else 1)
