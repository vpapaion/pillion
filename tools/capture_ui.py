import pathlib, subprocess, time, xml.etree.ElementTree as ET, re
dest=pathlib.Path("screenshots")
dest.mkdir(exist_ok=True)
def adb(*args):
    return subprocess.check_output(["adb",*args])
def shell(*args):
    return adb("shell",*args)
def capture(name):
    time.sleep(2)
    raw=adb("exec-out","screencap","-p")
    assert raw.startswith(b"\x89PNG")
    (dest/(name+".png")).write_bytes(raw)
    print("Screen captured", name, len(raw), flush=True)
def ui():
    shell("uiautomator","dump","/sdcard/window.xml")
    data=shell("cat","/sdcard/window.xml")
    return ET.fromstring(data)
def tap(label, exact=True):
    for attempt in range(5):
        try:
            root=ui()
            for node in root.iter("node"):
                texts=(node.get("text",""), node.get("content-desc",""))
                if any((v==label if exact else label in v) for v in texts):
                    x1,y1,x2,y2=map(int,re.findall(r"\d+",node.get("bounds")))
                    shell("input","tap",str((x1+x2)//2),str((y1+y2)//2))
                    time.sleep(1.3)
                    return True
        except Exception as e:
            print(e,flush=True)
        time.sleep(1)
    return False
def must(label,exact=True):
    if not tap(label,exact):
        print("Visible nodes",[(x.get("text"),x.get("content-desc")) for x in ui().iter("node")],flush=True)
        raise RuntimeError("Missing "+label)
def back():
    shell("input","keyevent","4")
    time.sleep(1.5)
def swipe():
    shell("input","swipe","500","1450","500","650","500")
    time.sleep(1)
try:
    shell("wm","size","1080x1920")
    shell("wm","density","420")
    shell("cmd","uimode","night","yes")
    shell("input","keyevent","82")
    print(adb("install","-g","apk/Pillion-Zoom-Tracer7-Bilingual-0.4.2.apk").decode(),flush=True)
    shell("am","start","-n","app.pillion.tracer7zoom/app.pillion.MainActivity")
    time.sleep(6)
    if tap("Κατάλαβα") or tap("I understand"):
        pass
    if tap("Ελληνικά",False):
        time.sleep(1)
    capture("01-welcome")
    if tap("Παράλειψη") or tap("Skip"):
        capture("02-bike-selection")
        if not tap("Συμβατό με StreetCross",False):
            must("StreetCross-compatible",False)
    tap("Κατάλαβα")
    capture("03-home")
    must("Ρυθμίσεις")
    capture("04-settings")
    swipe()
    capture("05-quality-zoom")
    swipe()
    capture("06-navigation-settings")
    back()
    must("Κλήσεις και μηνύματα")
    capture("07-phone")
    back()
    must("Σχεδιασμός διαδρομής")
    capture("08-route-planner")
except Exception:
    capture("99-last-screen")
    raise
