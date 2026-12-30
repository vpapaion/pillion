"""A stand-in for the motorcycle's control unit, to test the whole Bluetooth sequence on an emulator.

Behaves like the real unit as far as it is documented: pairs, dials the phone over classic Bluetooth, sends its
ID and code there, and only then becomes reachable over Bluetooth LE.
"""
import asyncio, logging, os, pathlib, re, subprocess, sys, time, xml.etree.ElementTree as ET
from bumble import hci, rfcomm
from bumble.core import AdvertisingData, PhysicalTransport, UUID
from bumble.device import Device, DeviceConfiguration
from bumble.gatt import Characteristic, CharacteristicValue, Service
from bumble.keys import MemoryKeyStore
from bumble.pairing import PairingConfig, PairingDelegate
from bumble.transport import open_transport

APP = "app.pillion.tracer7zoom"
ID, CODE = "ABCDEF12345678", "XY1234"
NAME = "YCCU_" + ID
OUT = pathlib.Path("screenshots"); OUT.mkdir(exist_ok=True)
got, order = [], []

def adb(*a): return subprocess.run(["adb", *a], capture_output=True).stdout
def shell(*a): return adb("shell", *a)
def nodes():
    shell("uiautomator", "dump", "/sdcard/w.xml")
    try: return list(ET.fromstring(shell("cat", "/sdcard/w.xml")).iter("node"))
    except ET.ParseError: return []
def texts(): return [n.get("text") or n.get("content-desc") for n in nodes() if n.get("text") or n.get("content-desc")]
def shot(name): (OUT / (name + ".png")).write_bytes(adb("exec-out", "screencap", "-p"))
def tap(label, tries=6, exact=False):
    for _ in range(tries):
        found = nodes()
        if any("isn't responding" in n.get("text", "") and "Synodos" not in n.get("text", "") for n in found):
            wait = next((n for n in found if n.get("text") == "Wait"), None)  # the emulator's own home screen, not ours
            if wait is not None:
                x1, y1, x2, y2 = map(int, re.findall(r"\d+", wait.get("bounds")))
                shell("input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2)); time.sleep(3); found = nodes()
        for n in found:
            text = n.get("text") or n.get("content-desc") or ""
            if (text.lower() == label.lower()) if exact else (label.lower() in text.lower()):
                x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds")))
                shell("input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2)); time.sleep(1.2)
                return True
        time.sleep(1)
    print("NOT FOUND", label, texts(), flush=True)
    return False
def note(what):
    order.append(what); print(f"BIKE {time.strftime('%H:%M:%S')} {what}", flush=True)

class Bike:
    def __init__(self, device):
        self.d, self.phone, self.size, self.buf, self.session, self.accepted = device, None, 0, b"", 0, False
        P, W = Characteristic.Properties, Characteristic.Permissions
        def notify(u, props=P.NOTIFY, read=None):
            return Characteristic(u, props, W.READABLE, CharacteristicValue(read=read or (lambda c: b"")))
        def write(u, f): return Characteristic(u, P.WRITE, W.WRITEABLE, CharacteristicValue(write=f))
        self.main = notify("9C810D26-B605-4306-8C1C-755A1BA3066C")
        self.status = notify("75AB2788-87F6-4F61-BA9C-6F85A12600D1", P.NOTIFY | P.READ, lambda c: bytes([1, self.session]) if self.session else bytes([0, 0]))
        device.add_service(Service("AFA2CDF4-ECCF-46A7-A5EA-9DA428C0157A", [
            self.main, self.status,
            write("B606C7F9-E5A1-4E75-B313-2A920054A8EB", lambda c, v: self.message(v)),
            write("56851826-A090-4F6A-A5DF-D1776520F74A", self.begin),
            write("E998AEAB-EA8F-4063-83AA-2017C1A44484", self.piece),
            notify("77808451-E42F-4F6B-83ED-3AB44AA3D16A"), notify("347456EE-A588-4DD5-BD98-62BE3672E27A"),
            notify("E974B9A1-FA31-43C6-91AE-09931F3F6EF1"), notify("AB8D233A-CC58-4932-B397-A3751911E021"),
            notify("56DC2D58-CBE1-4BA9-A104-E9B8EB4DA95C", P.INDICATE)]))

    def tell(self, characteristic, value): asyncio.ensure_future(self.d.notify_subscribers(characteristic, value))
    def begin(self, _, v):
        self.session, self.size, self.buf = v[0], int.from_bytes(v[1:4], "big"), b""
        self.tell(self.status, bytes([1, self.session]))
    def piece(self, _, v):
        assert v[0] == self.session and int.from_bytes(v[1:4], "big") == len(self.buf), "piece out of order"
        self.buf += v[4:]
        if len(self.buf) >= self.size:
            whole, self.session = self.buf, 0
            self.tell(self.status, bytes([0, 0])); self.message(whole)
    def message(self, v):
        command = int.from_bytes(v[:2], "big")
        got.append((command, bytes(v)))
        if command == 0x0101:
            self.accepted = bytes(v[2:]) == (ID + CODE).encode()
            note(f"authentication {'accepted' if self.accepted else 'REFUSED'}")
            self.tell(self.main, bytes([1, 2, int(self.accepted)]))
        elif command == 0x0002 and self.accepted:
            note("identified")
            for reply in ("0001030101", "000B", "0009", "0129", "0132", "013501"): self.tell(self.main, bytes.fromhex(reply))
        elif command == 0x012F: note("notification " + v[5:].decode(errors="replace"))
        elif command == 0x0116: note(f"music data, {len(v)} bytes")

    async def dial(self):
        """Switched on: classic link first, Bluetooth LE only after it."""
        while True:
            try:
                link = self.d.find_connection_by_bd_addr(self.phone, transport=PhysicalTransport.BR_EDR)
                if link is None:
                    link = await self.d.connect(self.phone, transport=PhysicalTransport.BR_EDR, timeout=10)
                if not link.is_encrypted:
                    # If the phone closes the link meanwhile, redial like a real unit instead of waiting for ever.
                    await asyncio.wait_for(link.authenticate(), 10); await asyncio.wait_for(link.encrypt(), 10)
                channel = await asyncio.wait_for(rfcomm.find_rfcomm_channel_with_uuid(link, UUID("00008911-0000-1000-8000-00805F9B34FB")), 10)
                if channel is not None: break
                print("BIKE phone is not listening yet", flush=True)
            except Exception as e: print("BIKE dial failed:", type(e).__name__, e, flush=True)
            await asyncio.sleep(3)
        self.mux = await rfcomm.Client(link).start()
        self.dlc = await self.mux.open_dlc(channel)
        note("dialled in")
        # As seen on a 2026 Tracer 7 GT: it dials in and says nothing until it is asked.
        def asked(data):
            if bytes(data) != bytes.fromhex("01000000020139" "04"): return print("BIKE classic data", bytes(data).hex(), flush=True)
            note("asked for its details")
            content = bytes.fromhex("013A") + (ID + CODE).encode()
            self.dlc.write(b"\x01" + len(content).to_bytes(4, "big") + content + b"\x04")
        self.dlc.sink = asked
        await asyncio.sleep(1)
        await self.advertise()

    async def advertise(self):
        await self.d.start_advertising(own_address_type=hci.OwnAddressType.PUBLIC, auto_restart=False,
            advertising_data=bytes(AdvertisingData([(AdvertisingData.FLAGS, bytes([0x02])), (AdvertisingData.COMPLETE_LOCAL_NAME, NAME.encode())])))
        note("reachable over LE")

async def main():
    logging.basicConfig(level=os.environ.get("BUMBLE", "WARNING"))
    run = asyncio.to_thread
    adb("root"); time.sleep(3); adb("wait-for-device")
    shell("settings", "put", "secure", "disable_secure_windows", "1"); shell("settings", "put", "global", "hide_error_dialogs", "1")
    shell("input", "keyevent", "82")
    print(adb("install", "-g", next(str(p) for p in pathlib.Path("apk").glob("*.apk"))).decode(), flush=True)
    shell("cmd", "location", "set-location-enabled", "false")
    print("LOCATION", shell("cmd", "location", "is-location-enabled").decode().strip(), flush=True)
    shell("svc", "bluetooth", "enable"); adb("logcat", "-c")
    async with await open_transport("android-netsim:name=bike") as (source, sink):
        device = Device.from_config_with_hci(DeviceConfiguration(name=NAME, classic_enabled=True, le_enabled=True,
            class_of_device=0x200408, classic_smp_enabled=False), source, sink)
        device.keystore = MemoryKeyStore()
        device.pairing_config_factory = lambda c: PairingConfig(delegate=PairingDelegate(PairingDelegate.DISPLAY_OUTPUT_AND_YES_NO_INPUT))
        device.sdp_service_records = {0x10001: rfcomm.make_service_sdp_records(0x10001, 5, UUID("00007220-0000-1000-8000-00805F9B34FB"))}
        bike = Bike(device)
        def connected(c):
            print("BIKE connection", c.transport, c.peer_address, flush=True)
            if c.transport == PhysicalTransport.BR_EDR: bike.phone = c.peer_address
            else: note("LE connected")
        device.on("connection", connected)
        await device.power_on()
        await device.set_discoverable(True); await device.set_connectable(True)
        print("BIKE is", NAME, device.public_address, flush=True)

        # Pair as a rider would, in Android's own settings.
        shell("am", "start", "-W", "-a", "android.settings.BLUETOOTH_SETTINGS"); await asyncio.sleep(3)
        await run(tap, "Pair new device"); await asyncio.sleep(6)
        shot("30-pairing-list")
        await run(tap, NAME, 15); await asyncio.sleep(4)
        shot("31-pairing"); print(await run(texts), flush=True)
        await run(tap, "Pair", 6, True); await asyncio.sleep(6)
        print("BONDED", NAME in shell("dumpsys", "bluetooth_manager").decode(errors="replace"), bike.phone, flush=True)
        shell("input", "keyevent", "3")

        shell("am", "start", "-W", "-n", APP + "/app.pillion.MainActivity"); await asyncio.sleep(4)
        shell("am", "start", "-W", "-n", APP + "/app.pillion.android.bike.BikeLinkActivity"); await asyncio.sleep(3)
        shot("32-found"); await run(tap, "Σύνδεση", 4, True); await asyncio.sleep(4)
        shot("33-waiting")
        dialling = asyncio.ensure_future(bike.dial())
        end = time.time() + 90
        while time.time() < end and not any(c == 0x012F for c, _ in got): await asyncio.sleep(1)
        await asyncio.sleep(3); shot("34-connected"); seen = await run(texts); print(seen, flush=True)
        for _ in range(3):
            if await run(tap, "Αντιγραφή διάγνωσης", 1): break
            shell("input", "swipe", "500", "1800", "500", "900", "300"); await asyncio.sleep(1)
        shell("input", "swipe", "500", "1800", "500", "900", "300"); await asyncio.sleep(1)
        copied = await run(texts); shot("34-copied")

        # Next ride: phone locked, the bike goes away and comes back.
        first = len(got)
        shell("input", "keyevent", "223"); await asyncio.sleep(3)
        for c in list(device.connections.values()):
            try: await c.disconnect()
            except Exception as e: print("BIKE disconnect:", e, flush=True)
        note("switched off")
        try: await device.stop_advertising()
        except Exception as e: print("BIKE stop advertising:", e, flush=True)  # already stopped by the connection
        await asyncio.sleep(15)
        dialling = asyncio.ensure_future(bike.dial())
        end = time.time() + 90
        while time.time() < end and not any(c == 0x012F for c, _ in got[first:]): await asyncio.sleep(1)
        shell("input", "keyevent", "224"); shell("input", "keyevent", "82"); await asyncio.sleep(3); shot("35-reconnected")

        print(adb("logcat", "-d", "-s", "Pillion").decode(errors="replace")[-7000:], flush=True)
        print("CRASH LOG:", adb("logcat", "-d", "-b", "crash").decode(errors="replace")[-3000:] or "empty", flush=True)
        print("BIKE RECEIVED", [hex(c) for c, _ in got], flush=True)
        checks = {
            "code received and accepted": any("accepted" in o for o in order),
            "message shown on the bike": any(c == 0x012F for c, _ in got[:first]),
            "phone screen says connected": any("Συνδεδεμένη" in t for t in seen),
            "diagnosis copied": any("Αντιγράφηκε" in t for t in copied),
            "greek language and clock answered": {0x000C, 0x000A} <= {c for c, _ in got},
            "reconnected with the phone locked": any(c == 0x012F for c, _ in got[first:]),
        }
        for name, ok in checks.items(): print("CHECK", "ok  " if ok else "FAIL", name, flush=True)
        sys.stdout.flush(); os._exit(0 if all(checks.values()) else 1)

asyncio.run(main())
