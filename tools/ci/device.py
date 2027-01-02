#!/usr/bin/env python3
"""Puts the finished app through its paces on a simulated phone.

    device.py <app.apk> <folder for results> [reads|lives|tells|reports]

Without the last word it does all three parts. It installs the app as its owner would, refuses it everything, allows it
everything, switches it off from inside and outside, compares its log of reads with Android's own record, takes
permissions away again one by one, lets the battery run low, goes for a walk, kills the app, updates it, fills a backup
folder, restarts the phone, and has a life that nobody lived told on the timeline. After each step it looks into the
ledger with tools/ledger.py, the reader that knows nothing of the app. The numbers in brackets are those of the
requirements list.

"reports" is no part of the check and runs only by its name: it fetches what Android itself reports about accesses,
fingers and faces, for tests of those who read such reports.
"""
import base64
import json
import os
import pty
import re
import shutil
import sqlite3
import struct
import subprocess
import sys
import time
import traceback
import zlib
from collections import Counter
from datetime import datetime, timedelta, timezone
from pathlib import Path
from xml.etree import ElementTree

TOOLS = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(TOOLS))
sys.path.insert(0, str(Path(__file__).resolve().parent))
import ledger  # noqa: E402
import rights  # noqa: E402

APP = "app.aniki"
WRITER = "app.aniki.invented"
GUNA = "app.guna.tracker"
MATE, NEIGHBOUR = f"{APP}.companion", f"{APP}.neighbour"
READER = f"{APP}.reader"
MESSAGES = TOOLS.parent / "core/src/test/resources/messages.txt"
APK, OUT = sys.argv[1], Path(sys.argv[2])
EXPORTS = "/sdcard/Download/Samsung Health"
ROUND = f"am broadcast --user 0 -n {APP}/app.aniki.record.RoundsReceiver"
OUT.mkdir(parents=True, exist_ok=True)
results = []
notes = []
pictures = 0


def adb(*args, check=False, wait=120) -> str:
    done = subprocess.run(["adb", *args], capture_output=True, timeout=wait)
    text = (done.stdout + done.stderr).decode("utf-8", "replace")
    if check and done.returncode:
        raise RuntimeError(f"adb {' '.join(args)}: {text.strip()}")
    return text


def sh(command: str, wait=120) -> str:
    return adb("shell", command, wait=wait).strip()


def expect(what: str, good: bool, detail="") -> bool:
    results.append((what, bool(good), str(detail)))
    print("ok  " if good else "FAIL", what, "" if good else f"-- {detail}", flush=True)
    return bool(good)


def until(test, seconds: int, step=2.0):
    end = time.time() + seconds
    while True:
        value = test()
        if value or time.time() > end:
            return value
        time.sleep(step)


def picture(name: str) -> None:
    global pictures
    pictures += 1
    with open(OUT / f"{pictures:02}-{name}.png", "wb") as f:
        subprocess.run(["adb", "exec-out", "screencap", "-p"], stdout=f, timeout=60)


def pid() -> str:
    return sh(f"pidof {APP}")


def recording() -> bool:
    return "isForeground=true" in sh(f"dumpsys activity services {APP}")


def clock() -> int:
    """The device's own time, in the ledger's milliseconds."""
    return int(sh("date +%s")) * 1000


def script(*order) -> str:
    """The install script as the owner uses it, on this phone and without its questions. Returns what it says."""
    shutil.copy(APK, TOOLS / "aniki-phone.apk")
    done = subprocess.run(
        ["bash", str(TOOLS / "install.sh"), *order], capture_output=True, text=True, timeout=600,
        env={**os.environ, "ANIKI_DEVICE": adb("get-serialno").strip(), "ANIKI_YES": "1"},
    )
    said = done.stdout + done.stderr
    print(said, flush=True)
    return said if done.returncode == 0 else f"FAILED {said}"


def root() -> None:
    adb("root")
    time.sleep(3)
    adb("wait-for-device", wait=60)
    if sh("id -u") != "0":
        raise RuntimeError("this simulated phone gives no root")


def end() -> None:
    sh(f"kill -9 {pid()}")


def awake() -> None:
    sh("input keyevent KEYCODE_WAKEUP")
    sh("wm dismiss-keyguard")


def launch(wait=4) -> None:
    """Brings the app to the front, and closes whatever it had opened on top of itself."""
    awake()
    sh(f"am start -W --activity-clear-top -n {APP}/.MainActivity")
    time.sleep(wait)


def rest() -> None:
    """Puts the phone down."""
    sh("input keyevent KEYCODE_HOME")
    sh("input keyevent KEYCODE_SLEEP")
    time.sleep(3)


def look(wait=4) -> None:
    """A round, as the alarm would start it. What waits in memory is in the ledger afterwards."""
    sh(ROUND)
    time.sleep(wait)


def book() -> Path:
    """The ledger as it is on the device now, write-ahead file included."""
    copy = OUT / "ledger"
    copy.mkdir(exist_ok=True)
    for old in copy.glob("ledger.db*"):
        old.unlink()
    for name in ("ledger.db", "ledger.db-wal", "ledger.db-shm"):
        adb("pull", f"/data/data/{APP}/databases/{name}", str(copy / name))
    return copy / "ledger.db"


def query(sql: str, *args) -> list:
    path = book()
    if not path.exists():
        return []
    db = sqlite3.connect(path)
    try:
        return db.execute(sql, args).fetchall()
    finally:
        db.close()


def events(stream: str) -> list:
    path = book()
    if not path.exists():
        return []
    db = sqlite3.connect(path)
    rows = db.execute("SELECT r.t0, r.enc, r.body FROM record r JOIN stream s ON s.id = r.stream WHERE s.name = ? ORDER BY r.id", (stream,)).fetchall()
    db.close()
    return [ledger.unpack(enc, body, t0) for t0, enc, body in rows]


def last(stream: str) -> dict:
    return (events(stream) or [{}])[-1]


def reads(source=None) -> list:
    """The log of reads: door, from, to, looked at, kept."""
    where, args = ("WHERE source = ?", (source,)) if source else ("", ())
    return query(f"SELECT door, t0, t1, seen, kept FROM read {where} ORDER BY id", *args)


def standing() -> dict:
    """The last thing the ledger says about each source."""
    return {e["source"]: e for e in events("recorder.source")}


def states(names: dict) -> dict:
    out = {}
    for source, e in names.items():
        out.setdefault(e["state"], []).append(source)
    return {k: sorted(v) for k, v in out.items()}


def failing() -> dict:
    return {s: e.get("detail") for s, e in standing().items() if e["state"] == "failing"}


def lives() -> list:
    return query("SELECT l.id, l.started, l.alive, l.reason, l.ended FROM life l JOIN device d ON d.id = l.device ORDER BY l.id")


def records() -> int:
    rows = query("SELECT count(*) FROM record")
    return rows[0][0] if rows else 0


def crashes() -> str:
    log = adb("logcat", "-d", "-b", "crash")
    return "\n".join(line for line in log.splitlines() if line.strip() and "beginning of" not in line) if APP in log else ""


# What Android itself says about the app


def worked() -> float:
    """Seconds of processor time so far."""
    fields = sh(f"cat /proc/{pid()}/stat").rsplit(")", 1)[-1].split()
    return (int(fields[11]) + int(fields[12])) / 100


def held() -> list:
    """What the app keeps the phone awake for."""
    return [line.strip() for line in sh("dumpsys power").splitlines() if "'aniki:" in line]


def noticed(number: int) -> bool:
    """Whether this notice of its is showing. Android also lists those that are gone, in another form."""
    return any("NotificationRecord(" in line and f"|{APP}|{number}|" in line for line in sh("dumpsys notification").splitlines())


def sensors() -> list:
    """The sensors it listens to."""
    uid = re.search(rf"package:{re.escape(APP)} uid:(\d+)", sh(f"pm list packages -U {APP}"))[1]
    found, ours = [], False
    for line in sh("dumpsys sensorservice").splitlines():
        if "WakeLockRefCount" in line:
            ours = f"uid {uid} " in line
        elif ours and "status:" in line:
            found.append(line.split(" 0x")[0].strip())
        else:
            ours = False
    return found


def alarms() -> list:
    """Minutes until its alarms ring."""
    found, ours = [], 0
    for line in sh("dumpsys alarm").splitlines():
        if "tag=" in line:
            ours = 6 if f"{APP}/" in line and "RoundsReceiver" in line else 0
        elif ours:
            ours -= 1
            when = re.search(r"\bwhenElapsed=([+-]?)(?:(\d+)d)?(?:(\d+)h)?(?:(\d+)m(?!s))?(?:(\d+)s)?", line)
            if when:
                days, hours, minutes, seconds = (int(n or 0) for n in when.groups()[1:])
                found.append((-1 if when[1] == "-" else 1) * (days * 1440 + hours * 60 + minutes + seconds / 60))
                ours = 0
    return found


def asking() -> list:
    """
    The positions it asks for. Those of others that it only overhears don't count, and neither does what the provider
    itself was last told: Android 12 leaves that standing for a while after nobody asks any more.
    """
    text = sh("dumpsys location")
    begin = max(text.find("Location Providers:"), text.find("Active Records by Provider"), 0)
    ends = [i for word in ("Historical", "Event Log") if (i := text.find(word, begin)) > 0]
    lines = [line.strip() for line in text[begin:min(ends, default=len(text))].splitlines()]
    return [line for line in lines if APP in line and "request[" in line.lower() and "passive" not in line.lower() and not line.startswith("service:")]


def asked_through() -> dict:
    """The providers that Android's own record shows Aniki asking a position through, with its lines."""
    text = sh("dumpsys location")
    begin = max(text.find("Location Providers:"), text.find("Active Records by Provider"), 0)
    ends = [i for word in ("Historical", "Event Log") if (i := text.find(word, begin)) > 0]
    found, provider = {}, None
    for line in text[begin:min(ends, default=len(text))].splitlines():
        line = line.strip()
        head = re.match(r"(?:provider:\s*)?(gps|fused|network|passive)\b", line, re.I)
        if head and "request[" not in line.lower():
            provider = head[1].lower()
        elif provider and APP in line and "request[" in line.lower():
            found.setdefault(provider, []).append(line)
    return found


def accesses(app=APP) -> list:
    """Android's own record of what the app has used: the name of the access, and when it was last."""
    now, found = clock(), []
    for name, ago in re.findall(r"([A-Z_]+): \w+; time=\+?(\S+) ago", sh(f"appops get {app}")):
        units = {"d": 86_400_000, "h": 3_600_000, "m": 60_000, "s": 1000, "ms": 1}
        found.append((name, now - sum(int(n) * units[u] for n, u in re.findall(r"(\d+)(ms|[dhms])", ago))))
    return found


def pretend_places() -> None:
    """Lets the simulated phone be told where it is."""
    for who in ("0", "2000", "com.android.shell"):
        sh(f"appops set {who} android:mock_location allow")
    for provider in ("network", "fused"):
        print(provider, [sh(f"cmd location providers {order}") for order in (f"add-test-provider {provider}", f"set-test-provider-enabled {provider} true")], flush=True)


def place(latitude: float, longitude: float) -> None:
    """Carries the phone to an invented place, as the network's service would tell it, which is the only one that Aniki asks."""
    sh(f"cmd location providers set-test-provider-location network --location {latitude},{longitude} --accuracy 20")


# The screen, by the words on it


def nodes() -> list:
    sh("uiautomator dump /sdcard/ui.xml", wait=60)
    text = sh("cat /sdcard/ui.xml")
    start = text.find("<?xml")
    if start < 0:
        return []
    try:
        return list(ElementTree.fromstring(text[start:].encode()).iter("node"))
    except ElementTree.ParseError:
        return []


def find(words: str):
    return next((n for n in nodes() if is_it(n, words)), None)


def shows(words: str) -> bool:
    return any(words in (n.get("text") or "") for n in nodes())


def switch(words: str):
    """The switch that goes by [words], wherever on the page it is."""
    def it(node) -> bool:
        return node.get("content-desc") == words and node.get("checkable") == "true"

    return next(filter(it, nodes()), None) if seek(it) else None


def flip(words: str) -> bool:
    node = switch(words)
    if node is None:
        return False
    sh("input tap {} {}".format(*centre(node)))
    time.sleep(2)
    return True


def show(what: str) -> bool:
    """Opens a tab, or one of the pages that the recorder's tab leads to."""
    if what in ("Now", "Timeline", "Portrait", "Findings"):
        return tap(what)
    if not tap("Recorder"):
        return False
    # The version that is out still has a tab for each of them. There the first look is all there is, and the names are the same.
    if what == "Recorder":
        return tap("Overview", 1) or True
    top()
    return seek(lambda n: is_it(n, what)) and tap(what, 3)


def page(where: str, *words) -> bool:
    """Opens a tab or a page of the recorder's, and from there one thing after the other."""
    if not show(where):
        return False
    top()
    return all(seek(lambda n: is_it(n, name)) and tap(name, 3) for name in words)


def read_all() -> bool:
    """Has everything read at once. The version that is out has the button on the recorder's tab, this one above what was read."""
    show("Recorder")
    top()
    return tap("Read everything now", 1) or show("What was read") and tap("Read everything now")


def is_it(node, words: str) -> bool:
    return any(s.strip().lower() == words.lower() for s in (node.get("text") or "", node.get("content-desc") or ""))


def says(words: str):
    return lambda node: words in (node.get("text") or "")


def top() -> None:
    """Back to where a page begins, however long it is."""
    w, h = size()
    for _ in range(5):
        sh(f"input swipe {w // 2} {h * 3 // 10} {w // 2} {h * 17 // 20} 90")
        time.sleep(0.4)
    time.sleep(1)


def seek(wanted) -> bool:
    """Goes down a page until something on it is [wanted]. Not too fast, or a short line would pass by between two looks."""
    w, h = size()
    before, still = None, 0
    for _ in range(40):
        now = nodes()
        if any(map(wanted, now)):
            return True
        words = [n.get("text") for n in now]
        still = still + 1 if words == before else 0
        if still == 2:
            return False  # the end of the page, and nothing more has come
        before = words
        sh(f"input swipe {w // 2} {h * 7 // 10} {w // 2} {h * 3 // 10} 900")
        time.sleep(0.8)
    return False


def centre(node):
    x0, y0, x1, y1 = map(int, re.findall(r"-?\d+", node.get("bounds")))
    return (x0 + x1) // 2, (y0 + y1) // 2


def tap(words: str, wait=20) -> bool:
    node = until(lambda: find(words), wait)
    if node is None:
        return False
    x, y = centre(node)
    sh(f"input tap {x} {y}")
    time.sleep(2)
    return True


def size():
    return tuple(map(int, re.findall(r"\d+", sh("wm size").splitlines()[-1])))


def scroll(times=1) -> None:
    """Down, or up again when [times] is negative."""
    w, h = size()
    low, high = (h * 3 // 4, h // 4) if times > 0 else (h // 4, h * 3 // 4)
    for _ in range(abs(times)):
        sh(f"input swipe {w // 2} {low} {w // 2} {high} 300")
        time.sleep(1)


# The steps


def install() -> None:
    notes.append(f"Android {sh('getprop ro.build.version.release')} (API {sh('getprop ro.build.version.sdk')}), {sh('getprop ro.product.model')}")
    adb("install", "-r", APK, check=True, wait=300)
    held_rights = rights.strangers(rights.listed(Path(__file__).resolve().parent / "rights.tsv"), rights.on_phone(sh("pm list permissions -f")))
    expect("The phone's list of rights holds no stranger (Q8)", not held_rights, ", ".join(held_rights))
    root()
    sh("settings put global package_verifier_enable 0")
    adb("logcat", "-c", "-b", "all")
    # Laid down early: what has changed within the last minutes may still be on its way, and is read again.
    export(1, range(4, 1, -1))


def over_the_last() -> None:
    """The version that is out comes first, with a ledger of its own, and this one is installed over it, as its owner will (Q2)."""
    old = Path(APK).with_name("aniki-released.apk")
    if not old.exists():
        return notes.append("There is no released version to begin with")
    adb("uninstall", APP)
    adb("install", str(old), check=True, wait=300)
    launch(10)
    for right in ("ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION", "ACCESS_BACKGROUND_LOCATION", "ACTIVITY_RECOGNITION", "READ_CALENDAR", "READ_CALL_LOG", "POST_NOTIFICATIONS"):
        sh(f"pm grant {APP} android.permission.{right}")
    sh(f"appops set {APP} GET_USAGE_STATS allow")
    launch(3)
    until(recording, 60)
    read_now(15)
    before, runs, version = ledger.contents(book()), len(lives()), sh(f"dumpsys package {APP} | grep versionName")
    adb("install", "-r", APK, check=True, wait=300)
    came = back(runs, 240)
    time.sleep(10)
    after = ledger.contents(book())
    lost = [k for k, v in before.items() if after.get(k) != v]
    notes.append(f"Over {version.strip()}: {len(before)} entries before, {len(after)} after")
    expect("Installed over the version that is out, it goes on by itself with the same ledger (Q2)", came and len(before) > 20 and not lost and len(after) > len(before), f"back: {came}, {len(before)} before, {len(after)} after, lost: {lost[:3]}")
    read_now(15)
    expect("What that version recorded, this one can show (Q2)", show("What was read") and not failing() and not crashes(), f"{failing()} {crashes()[:1500]}")


def nothing_allowed() -> None:
    launch(12)
    expect("It opens and records with nothing allowed (G3)", until(recording, 40), sh(f"dumpsys activity services {APP}")[:600])
    picture("nothing-allowed")
    expect("No crash with nothing allowed (G3)", not crashes(), crashes()[:1500])
    until(lambda: len(standing()) > 5, 40)
    now = standing()
    notes.append(f"Nothing allowed: {states(now)}")
    expect("No source breaks with nothing allowed (G3)", not failing(), failing())
    waiting = [s for s, e in now.items() if e["state"] == "waiting"]
    expect("What needs a yes waits for it (G3)", len(waiting) >= 5, states(now))


def everything_allowed() -> None:
    said = script()
    expect("The installer does its part (Q4)", not said.startswith("FAILED"), said[-600:])
    known = rights.on_phone(sh("pm list permissions -f"))
    package = sh(f"dumpsys package {APP}")
    for right in ("READ_CONTACTS", "READ_CELL_BROADCASTS"):
        if f"android.permission.{right}" in known:
            expect(f"The script gives {right} over the cable (Q4)", re.search(rf"{right}: granted=true", package), package[-1200:])
    if "android.permission.MANAGE_EXTERNAL_STORAGE" in known:
        ops = sh(f"appops get {APP}")
        allowed = re.search(r"MANAGE_EXTERNAL_STORAGE:\s*allow", ops) or re.search(r"MANAGE_EXTERNAL_STORAGE:\s*allow", sh(f"appops get --uid {APP} MANAGE_EXTERNAL_STORAGE"))
        expect("The script gives access to the list of files over the cable (Q4)", allowed, ops[-1200:])
    for kind in ("SLEEP", "HEART_RATE", "STEPS", "WEIGHT", "HEALTH_DATA_HISTORY", "HEALTH_DATA_IN_BACKGROUND"):
        sh(f"pm grant {APP} android.permission.health.READ_{kind}")
    sh("cmd location set-location-enabled true")
    sh("svc wifi enable")
    pretend_places()
    place(51.4779, 0.0)
    launch(8)
    sh("input keyevent KEYCODE_SLEEP")
    time.sleep(3)
    launch(3)
    spared = sh(f"appops get {APP} AUTO_REVOKE_PERMISSIONS_IF_UNUSED")
    asked = [n.get("text") for n in nodes() if "when you don't open it" in (n.get("text") or "")]
    expect("Android won't stop it for not being opened (R17)", "ignore" in spared and not asked, f"{spared} {asked}")
    # The light of Android 12's simulator is only felt when it changes.
    for lux in ("140", "20"):
        adb("emu", "sensor", "set", "light", lux)
        time.sleep(2)
    expect("There is a button for a round at once", read_all())
    time.sleep(20)
    launch(15)
    now = standing()
    notes.append(f"Everything allowed: {states(now)}")
    for s, e in now.items():
        if e["state"] in ("missing", "failing", "waiting"):
            notes.append(f"  {s}: {e['state']}, {e.get('detail') or e.get('need')}")
    expect("No source breaks with everything allowed", not failing(), failing())
    waiting = {s: e.get("need") for s, e in now.items() if e["state"] == "waiting"}
    # For photos and sound recordings the app asks by itself. The script leaves them alone, because they reach back so far.
    expect("Nothing waits but for the folder of the export, the photos and the recordings", waiting == {"export": "export", "photos": "photos", "recordings": "recordings"}, waiting)
    expect("No crash with everything allowed", not crashes(), crashes()[:1500])
    picture("everything-allowed")
    scroll(2)
    picture("further-down")
    show("What was read")
    time.sleep(3)
    picture("reads")
    show("Sources")
    picture("sources")
    scroll(2)
    picture("sources-further-down")
    show("Backup")
    time.sleep(3)
    picture("backup")
    show("Checks and tests")
    time.sleep(5)
    picture("checks")
    scroll(2)
    picture("checks-further-down")

    def located() -> bool:
        if events("phone.location"):
            return True
        # Older simulated phones may take minutes to find out where they are.
        read_all()
        time.sleep(5)
        return len(events("phone.location")) > 0

    expect("The ledger has phone.location", until(located, 300, 15), sh("dumpsys location")[:3000])
    for stream in ("phone.apps", "phone.screen", "phone.battery", "phone.network", "phone.installed", "phone.sensors", "phone.device", "phone.light"):
        expect(f"The ledger has {stream}", len(events(stream)) > 0)
    # A phone that has just begun has no stretch that is over, so there may be nothing in the ledger yet.
    for source in ("app_totals", "screen_totals", "app_data"):
        troubles = query("SELECT trouble FROM read WHERE source = ?", source)
        expect(f"Reading {source} is logged and makes no trouble", bool(troubles) and not any(t for t, in troubles), troubles[-3:])


def refused_by_the_ledger() -> None:
    """The database itself guards its entries, whoever asks (L2)."""
    path = book()
    db = sqlite3.connect(path)
    for change in ("UPDATE record SET t0 = 0", "DELETE FROM record", "UPDATE read SET seen = 0 WHERE seen > 0", "DELETE FROM read"):
        try:
            db.execute(change)
            expect(f"The ledger refuses: {change} (L2)", False, "it did not")
        except sqlite3.IntegrityError:
            expect(f"The ledger refuses: {change} (L2)", True)
    db.rollback()
    db.close()


def switched_off() -> None:
    """One source is switched off and on again (R4)."""
    launch(3)
    page("Sources")
    for state, words in (("off", "off"), ("working", "on again")):
        got = flip("Screen") and until(lambda: standing().get("screen", {}).get("state") == state, 30)
        expect(f"A switch turns one source {words} (R4)", got and not failing(), standing().get("screen"))
        if state == "off":
            before = reads("screen")
            sh("input keyevent KEYCODE_SLEEP")
            time.sleep(2)
            awake()
            look()
            expect("What is off is not read (T3)", reads("screen") == before, reads("screen")[-2:])


# What Android calls an access, and the doors that stand behind it.
PLACE = {"location", "connection", "cells", "wifi_stays"}
BEHIND = {
    "COARSE_LOCATION": PLACE, "FINE_LOCATION": PLACE, "MONITOR_LOCATION": PLACE, "MONITOR_HIGH_POWER_LOCATION": PLACE, "GPS": PLACE, "WIFI_SCAN": PLACE, "NEIGHBORING_CELLS": PLACE, "READ_CELL_INFO": PLACE,
    # Up to Android 12 one right stands for pictures, films and sound, and whoever asks for the first is noted for all three.
    "READ_EXTERNAL_STORAGE": {"photos", "recordings"}, "READ_MEDIA_AUDIO": {"photos", "recordings"},
    "READ_MEDIA_IMAGES": {"photos"}, "READ_MEDIA_VIDEO": {"photos"}, "ACCESS_MEDIA_LOCATION": {"photos"}, "READ_MEDIA_VISUAL_USER_SELECTED": {"photos"},
    # Once all files may be read, Android notes that in place of the pictures.
    "MANAGE_EXTERNAL_STORAGE": {"photos"},
    "READ_CALENDAR": {"calendar"}, "READ_CALL_LOG": {"call_list"}, "READ_CONTACTS": {"contacts"}, "GET_USAGE_STATS": {"usage_log", "usage_totals", "screen_totals", "data_use", "app_storage", "battery_diary"},
    "ACTIVITY_RECOGNITION": {"step_counter"}, "BLUETOOTH_CONNECT": {"bluetooth", "paired_devices"}, "READ_SMS": {"text_messages"}, "ACCESS_NOTIFICATIONS": {"notifications", "players"}, "RECEIVE_SENSITIVE_NOTIFICATIONS": {"notifications", "players"},
}
# Accesses that read nothing about anyone.
ITS_OWN = {
    "WAKE_LOCK", "POST_NOTIFICATION", "START_FOREGROUND", "RUN_IN_BACKGROUND", "RUN_ANY_IN_BACKGROUND", "SCHEDULE_EXACT_ALARM", "FOREGROUND_SERVICE_SPECIAL_USE",
    "USE_BIOMETRIC", "TOAST_WINDOW", "VIBRATE", "TURN_SCREEN_ON", "WRITE_CLIPBOARD",
    # Noted although no code of Aniki's opens a file with it yet. A source that does belongs under BEHIND.
    "MANAGE_EXTERNAL_STORAGE",
}


def nothing_goes_unlogged() -> None:
    """Android keeps its own record of accesses. The log of reads has to know of each of them (T1)."""
    launch(3)
    read_all()
    time.sleep(15)
    # Android's record first, or it could hold an access that is newer than the log.
    noted = accesses() + accesses(MATE)
    look(8)
    log = reads()
    seen, unknown, missed = [], [], []
    for name, at in noted:
        if name in ITS_OWN:
            continue
        # From Android 16 on, each kind of health record is an access of its own.
        behind = BEHIND.get(name) or ({"health_connect"} if name.startswith("READ_") else None)
        if behind is None:
            unknown.append(name)
        elif any(door in behind and t0 - 5_000 <= at <= t1 + 5_000 for door, t0, t1, _, _ in log):
            seen.append(name)
        else:
            missed.append((name, at, [(d, a, b) for d, a, b, _, _ in log if d in behind][-3:]))
    notes.append(f"Accesses by Android's record that the log of reads knows of: {', '.join(seen)}")
    expect("Android's record holds no access that the log of reads lacks (T1)", len(seen) >= 3 and not missed, missed or seen)
    expect("Nor one that nobody has thought of (T2)", not unknown, unknown)
    rows = query("SELECT s.name, count(*) FROM record r JOIN stream s ON s.id = r.stream WHERE r.read IS NULL AND s.name NOT LIKE 'recorder.%' AND s.name NOT LIKE 'said.%' GROUP BY s.name")
    expect("Every entry knows the read that brought it (T7)", not rows, rows)
    wrong = query("SELECT r.id, s.name, d.source FROM record r JOIN stream s ON s.id = r.stream JOIN read d ON d.id = r.read WHERE r.id < d.first OR r.id > d.last")
    expect("And the read knows its entries (T7)", not wrong, wrong[:5])


def pages() -> None:
    """From a read to what it brought, and from there back to the source (T6, T7)."""
    launch(3)
    got = page("Sources", "Settings you change")
    expect("A source has a page of its own (T6)", got and until(lambda: shows("Where it reads"), 10))
    picture("source-page")
    expect("It says what becomes of what it reads (T8)", seek(says("What rests on it")))
    picture("source-page-uses")
    expect("It shows what was read last (T6)", seek(says("What it read last")))
    expect("And what that brought (T6)", seek(says("What that brought")))
    opened = seek(lambda n: is_it(n, "The phone's settings"))
    picture("source-page-further-down")
    opened = opened and tap("The phone's settings", 5)
    expect("An entry opens (T7)", opened and until(lambda: shows("Where it came from") or (scroll(1), shows("Where it came from"))[1], 10))
    picture("entry-page")
    scroll(1)
    expect("It names its door (T7)", shows("Android's settings for screen"))
    sh("input keyevent KEYCODE_BACK")
    sh("input keyevent KEYCODE_BACK")
    time.sleep(2)
    show("What was read")
    time.sleep(2)
    picture("reads-later")
    looked = seek(lambda n: is_it(n, "Calendar")) and tap("Calendar", 5)
    expect("A read opens to what it brought (T7)", looked and until(lambda: shows("What it brought"), 10))
    picture("read-page")
    show("Checks and tests")
    time.sleep(3)
    report = seek(lambda n: is_it(n, "The test report")) and tap("The test report", 10)
    expect("The report is shown before it can be shared (G9)", report and until(lambda: shows("Aniki test report") and shows("Share it"), 10))
    picture("report-page")
    expect("No crash on any page", not crashes(), crashes()[:1500])


def one_left_out() -> None:
    """A calendar is left out, the others go on (T5)."""
    number = re.search(r"_id=(\d+)", sh("content query --uri content://com.android.calendar/calendars --projection _id"))

    def plan(title: str) -> bool:
        t = clock()
        sh(f"content insert --uri content://com.android.calendar/events --bind calendar_id:i:{number[1] if number else 1} --bind title:s:{title}"
           f" --bind dtstart:l:{t + 3_600_000} --bind dtend:l:{t + 7_200_000} --bind eventTimezone:s:UTC")
        launch(3)
        read_all()
        time.sleep(5)
        return any(title in str(e) for e in events("phone.calendar"))

    launch(3)
    chosen = page("Sources", "Calendar", "Choose")
    picture("leave-out-a-calendar")
    expect("A calendar can be left out (T5)", chosen and flip("Test"), [n.get("text") for n in nodes()][:20])
    expect("Then nothing of it is kept (T5)", not plan("Secret"))
    expect("The ledger says that something is left out, and not what (T5)", standing().get("calendar", {}).get("left_out") == 1, standing().get("calendar"))
    launch(3)
    page("Sources", "Calendar", "Choose")
    expect("Taken in again, it is read as before (T5)", flip("Test") and plan("Recital"))


def switched_from_outside() -> None:
    """Over the cable, and from the quick settings (T3)."""
    listed = script("sources")
    expect("The computer lists the sources (T3)", "on   light: Light" in listed, listed[-800:])
    script("off", "light")
    expect("It switches one off (T3)", until(lambda: standing().get("light", {}).get("state") == "off", 20), standing().get("light"))
    before = reads("light")
    look(6)
    expect("Which is then not read (T3)", reads("light") == before)
    expect("The list says so (T3)", "off  light: Light" in script("sources"))
    script("on", "light")
    expect("And on again (T3)", until(lambda: standing().get("light", {}).get("state") == "working", 20), standing().get("light"))
    tile = f"{APP}/{APP}.record.PauseTile"
    sh(f"cmd statusbar add-tile {tile}")
    time.sleep(4)
    sh("cmd statusbar expand-settings")
    time.sleep(3)
    picture("quick-settings")
    sh(f"cmd statusbar click-tile {tile}")
    stopped = until(lambda: not recording(), 20)
    expect("One tap in the quick settings pauses everything (T3)", stopped, sh("cmd statusbar help")[:200])
    look()
    log, record = reads(), accesses()
    sh("input keyevent KEYCODE_SLEEP")
    time.sleep(2)
    awake()
    look()
    fresh = [(name, at) for name, at in accesses() if name not in ITS_OWN and at > max([a for n, a in record if n == name], default=0) + 3_000]
    expect("Paused, nothing is read, by Android's own record too (T3)", reads() == log and not fresh, f"{len(log)}, {len(reads())}, {fresh}")
    expect("A quiet notice says that it is paused (T3)", until(lambda: noticed(3), 10))
    sh("cmd statusbar expand-settings")
    time.sleep(3)
    sh(f"cmd statusbar click-tile {tile}")
    expect("Another tap, and it goes on (T3)", until(recording, 30))
    expect("Then the notice is gone (T3)", until(lambda: not noticed(3), 10))
    # The other tile marks a moment (Y1). The second time there is a word to choose from.
    mark = f"{APP}/{APP}.record.MarkTile"
    sh(f"cmd statusbar add-tile {mark}")
    time.sleep(4)
    sh("cmd statusbar expand-settings")
    time.sleep(3)
    sh(f"cmd statusbar click-tile {mark}")
    expect("One tap in the quick settings marks a moment (Y1)", until(lambda: len(events("said.mark")) == 1, 15), events("said.mark"))
    sh("cmd statusbar collapse")


def androids_diary() -> None:
    """What Android noted while the app was down is read afterwards (R16)."""
    other = "com.android.settings"
    # Unplugged with a full battery, Android begins a new diary. The screen gives it something to tell.
    sh("dumpsys battery unplug")
    time.sleep(3)
    rest()
    time.sleep(3)
    launch(3)
    read_all()
    until(lambda: last("phone.diary"), 40)
    first = last("phone.diary")
    notes.append(f"Android's diary, the first time: {str(first)[:700]}")
    expect("Android's diary is read (R16)", first.get("rows") and "screen" in str(first), f"{standing().get('diary')} {str(first)[:300]}")
    expect("It is kept without what else it holds (R16)", not re.search(r"job=|wake_lock|wifi_|tmpwhitelist", str(first)), str(first)[:300])
    # The app is ended for good, as only its owner can, and the phone is used.
    sh(f"am force-stop {APP}")
    down = clock()
    time.sleep(5)
    sh("am start -a android.settings.SETTINGS")
    time.sleep(6)
    sh("input keyevent KEYCODE_HOME")
    time.sleep(3)
    sh("input keyevent KEYCODE_SLEEP")
    time.sleep(5)
    awake()
    up = clock()
    launch(6)
    read_all()
    until(lambda: len(events("phone.diary")) > 1, 40)
    rows = query("SELECT r.t0, r.enc, r.body FROM record r JOIN stream s ON s.id = r.stream WHERE s.name = 'phone.diary' ORDER BY r.id")
    told = [(t0 + row[0], row[2]) for t0, enc, body in rows for row in ledger.unpack(enc, body, t0).get("rows", [])]
    during = [said for t, said in told if down - 1_000 <= t <= up + 1_000]
    expect("It tells of the time when the app was down (R16)", any(other in s for s in during) and any("-screen" in s for s in during), during)
    times = [(t, said) for t, said in told]
    expect("Nothing of it is stored twice (R9)", len(times) == len(set(times)), len(times) - len(set(times)))
    took = [e.get("took", {}).get(APP) for e in events("phone.diary")]
    notes.append(f"What Aniki took by Android's own count, in mAh: {took}")
    sh("dumpsys battery reset")


def imports() -> None:
    """What other apps keep is read once, and again when it changes (R8, R9)."""
    t = clock()
    owner = "account_name=test&account_type=LOCAL"
    sh(f"content insert --uri 'content://com.android.calendar/calendars?caller_is_syncadapter=true&{owner}' --bind account_name:s:test --bind account_type:s:LOCAL"
       " --bind name:s:Test --bind calendar_displayName:s:Test --bind calendar_color:i:255 --bind calendar_access_level:i:700 --bind ownerAccount:s:test --bind visible:i:1 --bind sync_events:i:1")
    number = re.search(r"_id=(\d+)", sh("content query --uri content://com.android.calendar/calendars --projection _id"))
    sh(f"content insert --uri content://com.android.calendar/events --bind calendar_id:i:{number[1] if number else 1} --bind title:s:Rehearsal"
       f" --bind dtstart:l:{t + 3_600_000} --bind dtend:l:{t + 7_200_000} --bind eventTimezone:s:UTC")
    sh(f"content insert --uri content://call_log/calls --bind number:s:5550100 --bind type:i:1 --bind date:l:{t - 600_000} --bind duration:l:61 --bind new:i:0")
    sh("am start -W -n com.android.settings/.Settings")
    time.sleep(3)
    launch(14)  # the last seconds of the log of app use are left for the next time
    show("What was read")

    def read(words: str) -> list:
        tap("Read everything now")
        time.sleep(5)
        return [e for e in events("phone.calendar") if words in str(e)]

    read("Rehearsal")
    plans = read("Rehearsal")
    expect("A plan read twice is stored once (R9)", len(plans) == 1, plans)
    sh("content update --uri content://com.android.calendar/events --bind title:s:Rehearsal2 --where \"title='Rehearsal'\"")
    plans = read("Rehearsal")
    expect("A plan that changes is stored again, and the first version stays (R9)", len(plans) == 2 and len(read("Rehearsal2")) == 1, plans)
    calls = [e for e in events("phone.calls") if "5550100" in str(e)]
    expect("A call is stored once, with its length (R9)", len(calls) == 1 and calls[0].get("seconds") == 61, calls)
    expect("App use comes from the phone's own log (R8)", "com.android.settings" in str(events("phone.apps")))


def health() -> None:
    """An invented night comes in by way of Health Connect (H1)."""
    if standing().get("health", {}).get("state") == "missing":
        notes.append("This simulated phone has no Health Connect, so nothing could come in through it")
        return
    adb("install", "-r", str(Path(APK).with_name("invented.apk")), check=True)
    for kind in ("SLEEP", "HEART_RATE", "STEPS", "WEIGHT"):
        sh(f"pm grant {WRITER} android.permission.health.WRITE_{kind}")

    def write(more="") -> str:
        sh(f"am start -W -n {WRITER}/.Writer {more}")
        time.sleep(5)
        said = adb("logcat", "-d", "-s", "Invented:I").splitlines()[-1]
        launch(3)
        read_all()
        time.sleep(12)
        return said

    said = write()
    night, weights = last("health.sleep"), events("health.weight")
    expect("A night comes in with its stages (H1)", len(night.get("stages", [])) == 5 and night.get("app") == WRITER, f"{said}: {night}")
    expect("Its heartbeats too (H1)", len(last("health.heart_rate").get("samples", [])) == 45, f"{said}: {str(last('health.heart_rate'))[:300]}")
    said = write("--ez later true")
    expect("Read twice, it is stored once (R9)", len(events("health.sleep")) == 1, events("health.sleep"))
    expect("A weight that was corrected is stored beside the first (R9)", len(weights) == 1 and len(events("health.weight")) == 2, f"{said}: {events('health.weight')}")
    expect("What was added later comes in (H1)", len(events("health.steps")) == 2, events("health.steps"))
    picture("health-came-in")


def from_guna() -> None:
    """What is entered in Guna arrives on the charger, once, with its versions and withdrawals (V1). A stand-in plays Guna."""
    def order(method: str, arg="") -> None:
        sh(f"content call --uri content://{GUNA}.handover --method {method}" + (f" --arg {arg}" if arg else ""))

    def ask() -> None:
        launch(3)
        read_all()
        time.sleep(8)

    def entries() -> list:
        return query("SELECT s.name, r.key FROM record r JOIN stream s ON s.id = r.stream WHERE s.name LIKE 'guna.%' ORDER BY r.id")

    said = standing().get("guna", {})
    expect("Without Guna it says so and goes on (V1)", said.get("state") == "missing" and "isn't on this phone" in said.get("detail", ""), said)
    adb("install", "-r", str(Path(APK).with_name("guna.apk")), check=True)
    order("fill", "1100")
    ask()
    opened = page("Sources", "Guna")
    expect("While Guna's door is shut, the page of the source says what to do", opened and shows("Let Aniki read my entries"), [n.get("text") for n in nodes()][:12])
    picture("guna-shut")
    expect("And nothing came in", not entries() and "guna" not in failing(), f"{len(entries())}, {failing()}")
    order("open")
    ask()
    came = entries()
    expect("Opened, everything comes over (V1)", until(lambda: len(entries()) == 1100, 40), f"{len(came)}")
    expect("Each kind has a stream of its own", {s for s, _ in entries()} == {"guna.food", "guna.mood_moment", "guna.medicine_dose", "guna.note"})
    page("Sources", "Guna")
    picture("guna-open")
    order("change")
    ask()
    expect("A correction and a withdrawal come as versions of their own (V1)", until(lambda: len(entries()) == 1102, 40), len(entries()))
    expect("The withdrawal says so", any(e.get("withdrawn") for e in events("guna.mood_moment")))
    order("restore")
    before = len(reads("guna"))
    ask()
    until(lambda: len(reads("guna")) > before + 2, 40)
    expect("After a restore in Guna nothing is stored twice (V1)", len(entries()) == 1102, len(entries()))
    adb("uninstall", GUNA)
    look()
    expect("When Guna is taken away, what came stays (V1)", len(entries()) == 1102 and standing().get("guna", {}).get("state") == "missing", standing().get("guna"))


def neighbour(method: str, order=None) -> None:
    """Has the app that plays all the others of a phone do something."""
    arg = "" if order is None else order if isinstance(order, str) else json.dumps(order)
    sh(f"content call --uri content://{NEIGHBOUR} --method {method}" + (f" --arg {base64.b64encode(arg.encode()).decode()}" if arg else ""), wait=300)


def hears() -> bool:
    """Whether Android has the companion's listener bound."""
    return f"{MATE}/.Ears" in sh(f"dumpsys activity services {MATE}")


def read_now(wait=8) -> None:
    launch(3)
    read_all()
    time.sleep(wait)


def with_the_companion() -> None:
    """The installer brings the companion along (R14)."""
    said = {s: standing().get(s, {}).get("state") for s in ("notices", "playing", "texts")}
    expect("Without the companion its sources say that it is missing, and the rest goes on (R14)", set(said.values()) == {"missing"} and not failing(), said)
    shutil.copy(Path(APK).with_name("aniki-companion.apk"), TOOLS / "aniki-companion.apk")
    told = script()
    given = until(lambda: MATE in sh("settings get secure enabled_notification_listeners") and re.search(r"READ_SMS: granted=true", sh(f"dumpsys package {MATE}")), 30)
    expect("The installer brings the companion along, and gives it its two rights (R14)", not told.startswith("FAILED") and given, told[-600:])
    with_the_reader()
    adb("install", "-r", str(Path(APK).with_name("neighbour.apk")), check=True)
    sh(f"pm grant {NEIGHBOUR} android.permission.POST_NOTIFICATIONS")
    read_now()
    works = {s: standing().get(s, {}).get("state") for s in said}
    expect("Then its sources work, and Android has it listen", set(works.values()) == {"working"} and until(hears, 30), f"{works} {sh(f'dumpsys activity services {MATE}')[:400]}")


def with_the_reader() -> None:
    """The installer brings the reader along and gives it its rights, but doesn't switch it on (Q4, Q7)."""
    expect("Without the reader's file the installer brought none", READER not in sh("pm list packages"), sh("pm list packages | grep aniki"))
    shutil.copy(Path(APK).with_name("aniki-reader.apk"), TOOLS / "aniki-reader.apk")
    told = script()
    package = sh(f"dumpsys package {READER}")
    # An older Android has fewer of these, and gives the first without asking.
    wanted = ["WRITE_SECURE_SETTINGS"] + (["POST_NOTIFICATIONS"] if int(sh("getprop ro.build.version.sdk")) >= 33 else [])
    lacks = [right for right in wanted if not re.search(rf"{right}: granted=true", package)]
    expect("The installer brings the reader along, and gives it its rights (Q4)", not told.startswith("FAILED") and not lacks and "Text on the screen" in told, f"{lacks} {told[-600:]}")
    expect("It runs without battery limits, and isn't stopped for not being opened (R17)", READER in sh("dumpsys deviceidle whitelist") and "ignore" in sh(f"appops get {READER} AUTO_REVOKE_PERMISSIONS_IF_UNUSED"), sh(f"appops get {READER}"))
    if int(sh("getprop ro.build.version.sdk")) >= 33:
        mode = sh(f"appops get {READER} ACCESS_RESTRICTED_SETTINGS")
        expect("Its switch in Android's settings can be used (Q4)", "allow" in mode, mode)
    on = sh("settings get secure enabled_accessibility_services")
    expect("The installer doesn't switch the reader on (Q7)", READER not in on, on)


def notices(stream="phone.notices") -> list:
    return [e for e in events(stream) if e.get("app", NEIGHBOUR) == NEIGHBOUR]


def from_the_companion() -> None:
    """Notifications, what plays, and text messages (R11, R13, R14)."""
    with_the_companion()
    at = clock()
    neighbour("post", {"id": 1, "title": "Robin", "text": "The minutes of the meeting", "kind": "email"})
    # Opened while it is alone. Several of one app lie in a bundle, which every version unfolds in its own way.
    awake()
    sh("cmd statusbar expand-notifications")
    time.sleep(3)
    opened = tap("The minutes of the meeting", 15)
    time.sleep(2)
    sh("cmd statusbar collapse")
    neighbour("post", {"id": 2, "title": "Reading circle", "text": "See you there", "kind": "msg", "chat": "Reading circle", "lines": [
        {"who": "Sam", "text": "Are you coming?", "at": at + 1}, {"text": "Yes", "at": at + 2}, {"who": "Robin", "text": "See you there", "at": at + 3}]})
    for n in range(8):
        neighbour("post", {"id": 3, "title": "Timer", "text": f"{8 - n} minutes left", "lasting": True})
    awake()
    sh("cmd statusbar expand-notifications")
    time.sleep(3)
    picture("notifications")
    sh("cmd statusbar collapse")
    neighbour("cancel", "2")
    neighbour("play", {"on": True, "title": "First tune", "by": "The Examples", "at": 0})
    time.sleep(4)
    neighbour("play", {"on": False, "title": "First tune", "by": "The Examples", "at": 4_000})
    time.sleep(4)
    neighbour("leave")
    time.sleep(4)
    read_now()
    said, words = notices(), {e["of"]: e for e in events("phone.notice_words")}
    letter = next((e for e in said if e.get("kind") == "email"), {})
    expect("A notification is kept with who wrote and through which app (R11)", letter.get("from") == "Robin" and letter.get("app") == NEIGHBOUR and letter.get("loud") is True, said[:3])
    expect("Its words stand apart from that", words.get(letter.get("id"), {}).get("text") == "The minutes of the meeting" and "minutes" not in str(said), words.get(letter.get("id")))
    chat = [(e.get("from"), e.get("own"), words.get(e["id"], {}).get("text")) for e in said if e.get("chat") == "Reading circle"]
    expect("A conversation comes message by message, and the owner's own is marked (R11)", chat == [("Sam", None, "Are you coming?"), (None, True, "Yes"), ("Robin", None, "See you there")], chat)
    timer = [e for e in said if words.get(e["id"], {}).get("title") == "Timer"]
    expect("What changes all the time is kept now and then", len(timer) == 1, timer)
    gone = {e["id"].split("|")[2]: e.get("how") for e in notices("phone.notices_gone")}
    expect("How each went away is kept as well (R11)", opened and gone.get("1") == "opened" and gone.get("2") == "app", f"{opened} {gone}")
    plays = [(e.get("state"), e.get("title"), e.get("by")) for e in events("phone.playing") if e.get("app") == NEIGHBOUR]
    expect("What plays is kept when it begins and when it stops (R11)", plays[:2] == [("playing", "First tune", "The Examples"), ("paused", "First tune", "The Examples")] and plays[-1][0] == "stopped", plays)
    # Before that there are the looks at the screen when it was connected, which heard nothing of this.
    log = [r for r in reads("notices") if r[2] >= at]
    expect("The log says how much was heard, and from when to when (T1)", log and all(a <= b for _, a, b, *_ in log) and sum(r[3] for r in log) >= 12 and at - 60_000 < log[0][1] < clock(), log[-3:])
    page("Sources", "Notifications")
    picture("notifications-source")

    # While the recorder is down, the companion goes on.
    sh(f"am force-stop {APP}")
    neighbour("post", {"id": 6, "title": "Robin", "text": "Written while Aniki was down", "kind": "msg"})
    time.sleep(3)
    read_now()
    expect("What came while the recorder was down is there afterwards", "Written while Aniki was down" in str(events("phone.notice_words")), events("phone.notice_words")[-2:])
    without_secrets()
    held_back()
    left_alone()


def reader_taken_away() -> None:
    adb("uninstall", READER)
    read_now()
    states_now = {s: standing().get(s, {}).get("state") for s in ("notices", "playing", "texts")}
    expect("Without the reader, Aniki and the companion go on as they were (Q7)", set(states_now.values()) == {"working"} and until(hears, 30) and recording() and not failing(), f"{states_now} {failing()}")


def companion_taken_away() -> None:
    adb("uninstall", MATE)
    look()
    states_now = {s: standing().get(s, {}).get("state") for s in ("notices", "playing", "texts")}
    expect("Taken away, it leaves the recorder as it was, and what came stays (R14)", set(states_now.values()) == {"missing"} and recording() and not failing() and notices(), f"{states_now} {failing()}")


def lay_texts(texts: list) -> int:
    """
    Puts text messages into the phone, and counts those that are there. Some versions let only the messages app write
    there, and Android's own tool stumbles over a colon. But the simulated phone opens its store to its owner.
    """
    def there() -> int:
        return len(re.findall(r"^Row:", sh("content query --uri content://sms --projection _id"), re.M))

    before, now = there(), clock()
    rows = ((5550200 + i, now - (len(texts) - i) * 60_000, 1 + i % 2, text.replace("'", "''")) for i, text in enumerate(texts))
    file = OUT / "texts.sql"
    file.write_text("".join(f"INSERT INTO sms(address, date, type, read, seen, body) VALUES('{number}', {at}, {way}, 1, 1, '{text}');\n" for number, at, way, text in rows), "utf-8")
    adb("push", str(file), "/data/local/tmp/texts.sql", check=True)
    file.unlink()
    said = sh("sqlite3 /data/user/0/com.android.providers.telephony/databases/mmssms.db < /data/local/tmp/texts.sql 2>&1")
    if said:
        notes.append(f"The store of the text messages said: {said[:300]}")
    return there() - before


def timeline() -> None:
    """A life that nobody lived takes the place of the ledger, and has to be told (S3, S12, T8). Nothing else works after this."""
    launch(5)
    sh(f"am force-stop {APP}")
    home = f"/data/data/{APP}/databases"
    adb("push", str(Path(APK).with_name("invented-ledger.db")), "/data/local/tmp/life.db", check=True, wait=120)
    # Poured into the file that is there, it keeps its owner and everything else that lets the app in.
    sh(f"rm -f {home}/ledger.db-wal {home}/ledger.db-shm {home}/made.db* {home}/alone-made.db*; cat /data/local/tmp/life.db > {home}/ledger.db; rm /data/local/tmp/life.db")
    launch(5)
    began = time.time()
    tap("Timeline")
    told = until(lambda: shows("Hour by hour"), 240, 1)
    notes.append(f"The first day of a hundred was told after {time.time() - began:.0f} s")
    # Until the older weeks are worked out as well, the page is made anew all the time.
    time.sleep(30)
    two_days_back()
    words = [n.get("text") for n in nodes()]
    expect("A day is told in lanes (S3)", told and {"Sleep", "Places", "Moving", "People", "Phone", "Heart"} <= set(words), words[:40])
    picture("timeline-day")
    along_the_day()
    by_swipe()
    two_days_back()
    day = head()
    expect("A sleep is in it", seek(lambda n: is_it(n, "Asleep")))
    picture("timeline-hours")
    opened = tap("Asleep", 3)
    expect("It opens down to what it rests on (T8)", opened and until(lambda: shows("What it rests on") and shows("How sure"), 10), [n.get("text") for n in nodes()][:20])
    picture("timeline-sleep")
    sh("input keyevent KEYCODE_BACK")
    time.sleep(1)
    expect("Back from a page, the timeline is still on the same day (S17)", until(lambda: head() == day, 10), f"{day} {head()}")
    top()
    opened = seek(lambda n: is_it(n, "Home")) and tap("Home", 3) and tap("Home, all stays", 5)
    expect("A place has a page (S12)", opened and until(lambda: shows("The last stays") and shows("Usually"), 10), [n.get("text") for n in nodes()][:20])
    picture("timeline-place")
    seek(says("Apps you used there"))
    picture("timeline-place-with-whom")
    to_timeline()
    find_somebody()
    to_timeline()
    for name in ("Week", "Month", "Year"):
        wide = tap(name, 5) and until(lambda: shows("On average"), 20)
        time.sleep(1)
        expect(f"A {name.lower()} is told in strips (S3)", wide, [n.get("text") for n in nodes()][:20])
        picture(f"timeline-{name.lower()}")
    tap("Month", 5)
    time.sleep(2)
    w, h = size()
    # The strips lie under the head of the page. Tap the middle of them, where they are.
    strip = next((n for n in nodes() if (n.get("content-desc") or "").startswith("On average")), None)
    x, y = centre(strip) if strip is not None else (w // 2, h // 2)
    sh(f"input tap {x} {y}")
    expect("A strip opens its day (S3)", until(lambda: shows("Hour by hour") or shows("Places"), 15), [n.get("text") for n in nodes()][:20])
    to_timeline()
    marked = tap("Mark this moment", 5) and until(lambda: shows("Marked"), 10) and fill(0, "coffee") and tap("Keep", 5)
    expect("A moment is marked, and gets a word (Y1)", marked and until(lambda: (last("said.mark") or {}).get("word") == "coffee", 10), last("said.mark"))
    picture("a-mark")
    to_timeline()
    add_files()
    two_versions()
    moments()
    to_timeline()
    sh("cmd uimode night yes")
    time.sleep(3)
    picture("timeline-dark")
    tap("Month", 5)
    time.sleep(2)
    picture("timeline-dark-month")
    sh("cmd uimode night no")
    sh(f"am force-stop {APP}")
    launch(8)
    expect("It opens with what is being recorded now (S5)", until(lambda: shows("Recording"), 20), [n.get("text") for n in nodes()][:12])
    first = until(lambda: shows("The rest of today") and shows("Tomorrow") and shows("Next week"), 20)
    expect("The first screenful holds the rest of today, tomorrow and next week (S13)", first, [n.get("text") for n in nodes()][:30])
    expect("And says whether anything is unusual (S5)", seek(says("Against your usual days")), [n.get("text") for n in nodes()][:20])
    picture("now-figures")
    portrait()
    findings()
    calm()
    expect("No crash in the timeline", not crashes(), crashes()[:2500])


# Pages that are looked at one by one: the picture's name, the tab, the texts to tap, and a text that must then be there.
CALM: list[tuple[str, str, tuple[str, ...], str]] = [
    ("now", "Now", (), "Recording"),
    ("tomorrow", "Now", ("Tomorrow",), "Your usual range"),
    ("next-week", "Now", ("Next week",), "Your usual range"),
    ("day", "Timeline", ("Day",), "Phone"),
    ("week", "Timeline", ("Week",), "On average"),
    ("month", "Timeline", ("Month",), "On average"),
    ("portrait", "Portrait", (), "What Aniki understands so far"),
    ("people", "Portrait", ("People",), "The last 26 weeks. Only from calls and messages with you"),
    ("everybody", "Portrait", ("People", "Everybody"), "Last on "),
    ("listening", "Portrait", ("Listening and watching",), "The last 7 days, compared with the 4 weeks before"),
    ("gives-away", "Portrait", ("What gives you away",), "What each source tells about you, alone or missing"),
    ("findings", "Findings", (), "What goes with what on your days, and what was different"),
    ("recorder", "Recorder", (), "Recording"),
    ("sources", "Recorder", ("Sources",), "Where things come from."),
    ("what-was-read", "Recorder", ("What was read",), "Every time Aniki looked somewhere"),
    ("gaps", "Recorder", ("Gaps",), "When Aniki didn't record, in the last 7 days."),
    ("battery", "Recorder", ("Battery",), "What Aniki takes from the battery"),
    ("storage", "Recorder", ("Storage",), "How much room the ledger takes"),
    ("backup", "Recorder", ("Backup",), "A copy for when this phone is lost."),
    ("lock", "Recorder", ("Lock",), "A lock against others."),
    ("files", "Recorder", ("Files you added",), "What came from files."),
    ("checks-and-tests", "Recorder", ("Checks and tests",), "How well Aniki records on this phone"),
    ("rights", "Recorder", ("Every right, one by one",), "What Aniki's apps have"),
    ("app-use", "Portrait", ("The phone", "App use over the months"), "Hours a day. Android counts in stretches of 30 days"),
]


# With nothing in the ledger, no line leads to these.
FILLED = {"everybody", "app-use"}

# And these say something else then. Of the timeline's pages, the words beside the four choices are looked at.
BARE = {"tomorrow": "Nothing is known of it yet.", "next-week": "Nothing is known of it yet.", "day": "", "week": "", "month": ""}

TABS = {"Now", "Timeline", "Portrait", "Findings", "Recorder", "Day", "Week", "Month", "Year"}


def calm() -> None:
    for name, tab, taps, text in CALM:
        opened = page(tab, *taps)
        expect(f"The page {name} opens", opened and until(lambda: shows(text), 10), [n.get("text") for n in nodes()][:30])
        picture(name)
        whole(name)


def with_nothing() -> None:
    """Each page opens and says something with nothing allowed, and none asks for anything (G3, S14)."""
    launch(3)
    typed = {}
    for name, tab, taps, text in CALM:
        if name in FILLED:
            continue
        opened = page(tab, *taps)
        text = BARE.get(name, text)
        words = until(lambda: any(text in w for w in (n.get("text") or "" for n in nodes()) if w and w not in TABS), 15)
        expect(f"With nothing allowed the page {name} opens and says something (G3)", opened and words, [n.get("text") for n in nodes()][:30])
        picture(f"bare-{name}")
        now = nodes()
        if name == "now":
            buttons = [described(n) for n in now if n.get("class") == "android.widget.Button"]
            expect("With nothing allowed, no button stands on the first screenful of Now (S14)", not buttons, buttons)
        if any(n.get("class") == "android.widget.EditText" for n in now):
            typed[name] = [described(n) for n in now if n.get("class") == "android.widget.EditText"]
    expect("None of these pages has a field to fill in (S14)", not typed, typed)
    expect("No crash on a page with nothing allowed (G3)", not crashes(), crashes()[:1500])


def edges(node) -> tuple:
    return tuple(map(int, re.findall(r"-?\d+", node.get("bounds"))))


def described(node) -> str:
    """What is said of a node by itself or by what it holds."""
    return " ".join(w for n in node.iter("node") for w in (n.get("content-desc"), n.get("text")) if w)


def whole(name: str) -> None:
    """No text is cut, and whatever can be tapped has a name and room for a finger (S11)."""
    wide, _ = size()
    dp = int(re.findall(r"\d+", sh("wm density").splitlines()[-1])[-1]) / 160
    cut, bare, small = set(), set(), set()
    for turn in range(2):
        if turn:
            scroll()
        now = nodes()
        around = {id(child): n for n in now for child in n}

        def halved(n) -> bool:
            """Whether it reaches to the edge of a list that it lies in, or beyond it, where it goes on."""
            box, outer = edges(n), around.get(id(n))
            while outer is not None:
                if outer.get("scrollable") == "true":
                    frame = edges(outer)
                    # A lazy row doesn't say which way it goes, but it is low.
                    sideways = "Horizontal" in (outer.get("class") or "") or frame[3] - frame[1] < 120 * dp
                    first, last = (0, 2) if sideways else (1, 3)
                    if box[first] <= frame[first] + 2 or box[last] >= frame[last] - 2:
                        return True
                outer = around.get(id(outer))
            return False

        for n in now:
            box = edges(n)
            if n.get("text") and not halved(n) and (box[3] - box[1] < 8 * dp or box[0] <= 0 or box[2] >= wide):
                cut.add(f"{n.get('text')[:40]} {box}")
            if n.get("clickable") == "true" and not halved(n):
                if not described(n):
                    bare.add(f"{n.get('class')} {box}")
                beside = box[0] <= 0 or box[2] >= wide
                if box[3] - box[1] < 48 * dp - 2 or box[2] - box[0] < 48 * dp - 2 and not beside:
                    small.add(f"{described(n)[:40]} {box}")
    expect(f"No text is cut on {name} (S11)", not cut, sorted(cut))
    expect(f"Whatever can be tapped on {name} has a name (S11)", not bare, sorted(bare))
    expect(f"Whatever can be tapped on {name} has room for a finger (S11)", not small, sorted(small))


def findings() -> None:
    """The tab says what stands, or why nothing does yet (S9)."""
    opened = show("Findings") and until(lambda: shows("Standing"), 20)
    says_so = any(map(shows, ("Aniki needs at least four weeks of days", "Nothing stands yet.", "That happens while the phone is on the charger."))) or any(find(w) is not None for w in ("Quite sure", "Fairly sure", "Losing ground"))
    expect("Findings says what stands, or why nothing does (S9)", opened and says_so, [n.get("text") for n in nodes()][:30])
    line = next((n for n in nodes() if n.get("clickable") == "true" and any(w in described(n) for w in ("Quite sure", "Fairly sure", "Losing ground"))), None)
    if line is not None:
        sh("input tap {} {}".format(*centre(line)))
        expect("A finding opens and says how sure it is (S9)", until(lambda: shows("How sure"), 15), [n.get("text") for n in nodes()][:30])
        picture("finding")
        sh("input keyevent KEYCODE_BACK")
        time.sleep(2)
    expect("And that it doesn't say why (S9)", seek(says("It says what goes together, not why.")), [n.get("text") for n in nodes()][:30])
    # The weeks have their dates for a name, so the first of them is found by what it looks like.
    weeks = show("Findings") and seek(lambda n: is_it(n, "Week by week")) and tap("Week by week", 3)
    a_week = lambda n: re.fullmatch(r"\w+ \d+(, \d+)? to \w+ \d+(, \d+)?", n.get("text") or "")  # noqa: E731
    opened = weeks and seek(a_week) and tap_on(a_week)
    expect("A week has a page (S23)", opened and until(lambda: shows("From Monday to Sunday"), 15), [n.get("text") for n in nodes()][:30])
    picture("a-week")
    whole("a-week")
    sh("input keyevent KEYCODE_BACK")
    time.sleep(1)
    expect("Back from it, the fold is still open (S23)", until(lambda: any(map(a_week, nodes())) or seek(a_week), 10), [n.get("text") for n in nodes()][:30])
    sh("cmd uimode night yes")
    time.sleep(3)
    show("Findings")
    picture("findings-dark")
    sh("cmd uimode night no")


def made(file="made.db") -> dict:
    """What came of each method, in the version that this [file] holds: how it stands, and what went wrong."""
    copy = OUT / "made"
    copy.mkdir(exist_ok=True)
    for name in (file, f"{file}-wal", f"{file}-shm"):
        adb("pull", f"/data/data/{APP}/databases/{name}", str(copy / name))
    try:
        with sqlite3.connect(copy / file) as db:
            return {m: (standing, trouble) for m, standing, trouble in db.execute("SELECT method, standing, trouble FROM result")}
    except sqlite3.Error:
        return {}
    finally:
        shutil.rmtree(copy, ignore_errors=True)


def portrait() -> None:
    """On the charger every method gets its turn (E7, E19), and Portrait says what came of them (S6)."""
    sh("dumpsys battery set ac 1")
    sh("dumpsys battery set status 2")
    sh(f"am force-stop {APP}")
    began = time.time()
    launch(5)
    # The dots of a sentence have words, and the percentage is behind them.
    sure = lambda node: any(word in (node.get("text") or "") for word in ("Quite sure", "Fairly sure", "Not sure"))  # noqa: E731
    # The register is what the tests of the engine check. Here it is enough that no more results come.
    seen, still = {}, 0
    while time.time() - began < 900 and still < 3:
        time.sleep(20)
        now = {(side, m): result for side in ("made.db", "alone-made.db") for m, result in made(side).items()}
        still = still + 1 if now and len(now) == len(seen) else 0
        seen = now
    count = Counter(standing for standing, _ in seen.values())
    notes.append(f"The methods of both versions took {time.time() - began:.0f} s with the waiting: {dict(count)}")
    expect("On the charger the methods are worked out (E7)", len(seen) > 160 and count["RUNS"] > 60, dict(count))
    expect("None of them breaks (E18)", seen and not count["BROKE"], [f"{m}: {trouble}" for m, (standing, trouble) in seen.items() if standing == "BROKE"])
    show("Now")
    told = show("Portrait") and until(lambda: shows("What Aniki understands so far"), 30) and seek(sure) and tap_on(sure) and (until(lambda: shows("% sure"), 5) or seek(says("% sure")))
    expect("Portrait says something, and how sure it is (S6)", told, [n.get("text") for n in nodes()][:30])
    top()
    picture("portrait-filled")
    for i in range(1, 4):
        scroll(2)
        picture(f"portrait-filled-{i}")
    sh("cmd uimode night yes")
    time.sleep(3)
    show("Portrait")
    top()
    picture("portrait-filled-dark")
    sh("cmd uimode night no")
    time.sleep(3)
    show("Portrait")
    top()
    opened = tap("How it is worked out", 2) or seek(lambda n: is_it(n, "How it is worked out")) and tap("How it is worked out", 5)
    opened = opened and seek(lambda n: is_it(n, "Your sleep through the week")) and tap("Your sleep through the week", 5)
    expect("A method shows what came of it (E7)", opened and until(lambda: not shows("Not worked out yet") and shows("What it rests on"), 10), [n.get("text") for n in nodes()][:20])
    picture("a-method-filled")
    # The owner's word on a sentence (S6).
    show("Now")
    show("Portrait")
    top()
    opened = seek(sure) and tap_on(sure) and (until(lambda: shows("That's wrong"), 5) or seek(says("That's wrong")))
    expect("What is behind a sentence is one tap away (S6)", opened, [n.get("text") for n in nodes()][:30])
    picture("a-sentence")
    expect("And it can be called wrong (B4)", opened and tap("That's wrong", 5) and until(lambda: (last("said.verdict") or {}).get("verdict") == "wrong", 10), last("said.verdict"))
    sh("dumpsys battery reset")


def lay_down(name: str, text: str):
    """Puts a file on the phone, and returns its number in the phone's list."""
    file = OUT / "hand-over"
    file.write_text(text)
    adb("push", str(file), f"/sdcard/Download/{name}", check=True)
    file.unlink()
    sh("content call --uri content://media --method scan_volume --arg external_primary")
    row = until(lambda: re.search(r"_id=(\d+)", sh(f"content query --uri content://media/external/file --projection _id --where \"_display_name='{name}'\"")), 20)
    return row and row[1]


def reads_it() -> bool:
    return until(lambda: shows("Add it") or shows("It can't be added"), 20) is not None and not shows("It can't be added")


def pick(name: str) -> bool:
    """Chooses a file as its owner would: on the page of the source, and then in Android's own list."""
    opened = page("Sources", "Your own files") and tap("Choose", 10)
    time.sleep(4)
    picture("choose-a-file")
    if not until(lambda: shows(name), 8):
        tap("Show roots", 5)
        time.sleep(2)
        tap("Downloads", 5) or tap("Download", 5)
        time.sleep(3)
    return opened and tap(name, 10) and reads_it()


def hand_over(name: str, number: str) -> bool:
    """Opens a file with Aniki as a file manager would. Android lets the cable's shell pass on such a right, but not root."""
    said = sh(f"su shell am start -a android.intent.action.VIEW -d content://media/external/file/{number} -t text/csv --grant-read-uri-permission -n {APP}/.MainActivity")
    notes.append(f"Handing over {name}: {said[-200:]}")
    return reads_it()


def add_files() -> None:
    """A table and a conversation of the owner's, each added by hand (Y2, Y3)."""
    day = time.gmtime(clock() / 1000 - 86_400)
    date = time.strftime("%Y-%m-%d", day)
    lay_down("statement.csv", f"Date;Amount;What for\n{date} 12:30;-4,20;Bread\n{date} 13:05;-1.012,00;Tickets\n;0,00;Balance\n")
    seen = pick("statement.csv") and seek(says("Tickets"))
    expect("A table is read before it is added (Y3)", seen, [n.get("text") for n in nodes()][:30])
    picture("a-table")
    added = tap("Add it", 5) and until(lambda: shows("2 are in the ledger now"), 15)
    expect("Its rows go into the ledger (Y3)", added and [e["What for"] for e in events("file.statement")] == ["Bread", "Tickets"], events("file.statement"))
    tap("Done", 5)
    said = "\n".join(f"{time.strftime('%m/%d/%y', day)}, {at} - {who}: {what}" for at, who, what in (("12:01", "Robin", "Your code is 482913"), ("12:02", "Kim", "ok"), ("12:02", "Robin", "bring the map")))
    name = "WhatsApp Chat with Robin.txt"
    number = lay_down(name, said + "\n")
    seen = (hand_over(name, number) or pick(name)) and until(lambda: shows("Which of them are you?"), 10)
    expect("A conversation is told from a table (Y2)", seen, [n.get("text") for n in nodes()][:30])
    picture("a-conversation")
    added = seek(lambda n: is_it(n, "Add it")) and tap("Add it", 5) and until(lambda: shows("3 are in the ledger now"), 15)
    words = "\n".join(e["text"] for e in events("file.chat_words"))
    expect("It goes in without its secrets, and the owner is known by who else is there (Y2)", added and "482913" not in words and "map" in words and [e.get("own") for e in events("file.chat")] == [None, True, None], events("file.chat"))
    tap("Done", 5)
    to_timeline()
    opened = tap("Find", 10) and fill(0, date) and until(lambda: shows("The whole day"), 10) and tap("The whole day", 5) and seek(says("From your files"))
    expect("The day has what the file says (Y3)", opened and seek(says("Bread")), [n.get("text") for n in nodes()][:40])
    picture("a-day-with-a-file")
    to_timeline()
    found = tap("Find", 10) and fill(0, "Robin") and until(lambda: any(n.get("text") == "Robin" and n.get("class") != "android.widget.EditText" for n in nodes()), 90)
    expect("Whoever is only in a file is found as well (Y2)", found, [n.get("text") for n in nodes()][:30])


def two_versions() -> None:
    """Two versions of everything, side by side in one place, and a mark elsewhere (V6). By now a mark, a table and a conversation were entered."""
    to_timeline()
    tap("Day", 5)
    apart = "≠ Your entries change something here"
    # What was entered is of today by the clock. Whether that is the day on top or the one before depends on when the invented life got up.
    told = until(lambda: shows(apart), 60) or tap("The day before", 5) and until(lambda: shows(apart), 90)
    told = told and tap(apart, 5) and until(lambda: shows("The two versions differ here in"), 15)
    expect("A day says that the two versions differ, and then in what (V6)", told, [n.get("text") for n in nodes()][:30])
    picture("versions-of-a-day")
    to_timeline()
    alone = tap("Find", 10) and fill(0, "Robin") and tap_line("Robin") and until(lambda: shows(apart), 15) and tap(apart, 5) and until(lambda: shows("Devices alone: nothing of this is known"), 15)
    expect("The devices alone know nobody who is only in a file (V4)", alone, [n.get("text") for n in nodes()][:30])
    picture("versions-of-a-person")
    to_timeline()
    expect("What is being recorded now is told (S5)", show("Now") and until(lambda: shows("Recording"), 30), [n.get("text") for n in nodes()][:30])
    picture("now")
    scroll(1)
    picture("now-further-down")
    opened = seek(lambda n: is_it(n, "What came in last")) and not shows("Where you are") and tap("What came in last", 5) and seek(says("Where you are"))
    expect("Where you are is only seen after a tap on What came in last (S5)", opened, [n.get("text") for n in nodes()][:30])
    picture("now-what-came-in")
    seek(lambda n: is_it(n, "Ask a question")) and tap("Ask a question")
    asked = fill(0, "How long did I sleep last week?") and tap("Ask", 5) and until(lambda: shows("Asleep at night: the middle of"), 20)
    expect("A question is answered from the ledger (S7)", asked, [n.get("text") for n in nodes()][:20])
    picture("an-answer")
    asked = fill(0, "How much cheese do I eat?") and tap("Ask", 5) and until(lambda: shows("Aniki doesn't understand that"), 20)
    expect("What isn't understood is said (S7)", asked, [n.get("text") for n in nodes()][:20])
    sh("input keyevent KEYCODE_BACK")
    to_timeline()
    # It is one of the three sentences at the top, or it stands under its area.
    home = "so Aniki calls it home"

    def at_home() -> bool:
        # The three at the top can change while this goes down the page, so it is looked for from the top each time, and the area is opened only when it is closed.
        top()
        if seek(says(home)):
            return True
        top()
        return seek(lambda n: is_it(n, "Home and places")) and tap("Home and places", 5) and seek(says(home))

    told = show("Portrait") and until(at_home, 90)
    expect("The page of what Aniki understands has something from the first days (S6)", told, [n.get("text") for n in nodes()][:30])
    picture("portrait")
    both = seek(lambda n: is_it(n, "With and without your entries")) and tap("With and without your entries", 5) and until(lambda: shows("Days that differ"), 60)
    expect("Both versions stand side by side in one place (V6)", both, [n.get("text") for n in nodes()][:30])
    picture("versions")
    to_timeline()
    show("Portrait")
    listed = seek(lambda n: is_it(n, "How it is worked out")) and tap("How it is worked out", 5) and until(lambda: shows("Your usual night"), 10)
    expect("Every method is listed with how it stands (E6)", listed and any(says(words)(n) for n in nodes() for words in ("Worked out", "Waits for", "Not worked out yet")), [n.get("text") for n in nodes()][:30])
    picture("methods")
    opened = seek(lambda n: is_it(n, "How regular your waking is")) and tap("How regular your waking is", 5) and seek(says("Phillips"))
    expect("A method names its yardstick (E8)", opened, [n.get("text") for n in nodes()][:30])
    picture("a-method")


def moments() -> None:
    """Everything that is stored is on the timeline, by kind and by moment (S3)."""
    to_timeline()
    tap("Day", 5)
    tap("The day before", 5)
    seek(lambda n: is_it(n, "Everything"))
    chosen = tap("Notifications", 5) or tap("Phone", 5)
    expect("The day can be narrowed to one kind (S3)", chosen, [n.get("text") for n in nodes()][:30])
    picture("timeline-one-kind")
    tap("Everything", 5)
    opened = seek(lambda n: is_it(n, "Asleep")) and tap("Asleep", 3) and seek(lambda n: is_it(n, "What else was going on then")) and tap("What else was going on then", 5)
    expect("And one moment tells everything at once (S3)", opened and until(lambda: shows("Everything that Aniki has for this moment"), 15), [n.get("text") for n in nodes()][:30])
    picture("one-moment")


def two_days_back() -> None:
    """The life ends at midnight. The day before today is whole, but whoever went to bed late has no night in it yet, and
    that hangs on the day of the week on which this runs. The one before that has its night in any case."""
    show("Now")
    to_timeline()
    for _ in range(2):
        tap("The day before", 5)
        time.sleep(3)


def along_the_day() -> None:
    """A finger along the lanes reads the day out and opens the moment where it is lifted. One that goes upwards scrolls (S17)."""
    def lane():
        return next((n for n in nodes() if (n.get("content-desc") or "").startswith("Places: ")), None)

    node = lane()
    if node is None:
        expect("The lanes can be found (S17)", False, [n.get("content-desc") for n in nodes()][:30])
        return
    x0, _, x1, _ = map(int, re.findall(r"-?\d+", node.get("bounds")))
    _, y = centre(node)
    wide = x1 - x0
    finger = subprocess.Popen(["adb", "shell", f"input swipe {x0 + wide // 5} {y} {x0 + wide * 3 // 5} {y} 6000"])
    time.sleep(3)
    picture("timeline-finger")
    finger.wait(timeout=60)
    expect("A finger along the lanes ends on the page of a moment (S17)", until(lambda: shows("15 minutes before"), 15), [n.get("text") for n in nodes()][:20])
    sh("input keyevent KEYCODE_BACK")
    until(lambda: lane() is not None, 10)
    sh(f"input swipe {x0 + wide // 2} {y} {x0 + wide // 2} {y - 400} 600")
    time.sleep(1.5)
    after = lane()
    moved = after is None or centre(after)[1] < y - 50
    expect("A finger that goes upwards from the lanes scrolls the page (S17)", moved and not shows("15 minutes before"), f"{y} {after is not None and centre(after)}")
    top()


def head() -> list:
    """What stands above the timeline: which day, week or month it is."""
    words = [n.get("text") for n in nodes() if n.get("text")]
    return words[:words.index("Day")] if "Day" in words else words[:3]


def by_swipe() -> None:
    """A finger sideways on the page goes to the next day, and one on something that scrolls sideways by itself doesn't (S17)."""
    w, h = size()
    here = head()
    tap("The day before", 5)
    before = until(lambda: head() != here and head(), 10)
    title = next((n for n in nodes() if n.get("text") == (before or here)[0]), None)
    y = centre(title)[1] if title is not None else h // 8
    sh(f"input swipe {w * 4 // 5} {y} {w // 5} {y} 400")
    expect("A swipe on the head of the page brings back the day after (S17)", before and until(lambda: head() == here, 10), f"{here} {before} {head()}")
    chip = find("Everything") if seek(lambda n: is_it(n, "Everything")) else None
    if chip is not None:
        y = centre(chip)[1]
        sh(f"input swipe {w * 4 // 5} {y} {w // 5} {y} 400")
        time.sleep(1.5)
    top()
    expect("A swipe along the kinds of things changes neither the date nor the page (S17)", chip is not None and head() == here, f"{here} {head()}")


def to_timeline() -> None:
    """Closes the keyboard and every page, and shows the timeline."""
    if "mInputShown=true" in sh("dumpsys input_method | grep mInputShown"):
        sh("input keyevent KEYCODE_BACK")
        time.sleep(1)
    launch(2)
    tap("Timeline")
    top()


def tap_line(words: str) -> bool:
    """A tap on a line of the page, and not on the field in which the same words stand."""
    node = until(lambda: next((n for n in nodes() if n.get("text") == words and n.get("class") != "android.widget.EditText"), None), 10)
    if node is None:
        return False
    x, y = centre(node)
    sh(f"input tap {x} {y}")
    time.sleep(2)
    return True


def tap_on(wanted) -> bool:
    """A tap on the first thing that is [wanted]."""
    node = next((n for n in nodes() if wanted(n)), None)
    if node is None:
        return False
    x, y = centre(node)
    sh(f"input tap {x} {y}")
    time.sleep(2)
    return True


def find_somebody() -> None:
    """Any moment is found by who, where, what or when (S4), and each of them has a page (S12)."""
    opened = tap("Find", 10) and until(lambda: shows("came up most"), 15)
    expect("The search offers what came up most (S4)", opened and shows("People"), [n.get("text") for n in nodes()][:30])
    picture("find")
    for words, wanted in (("sleep", "Sleep"), ("home", "Home"), ("hikers", "The hikers"), ("friend 1", "Friend 1")):
        found = fill(0, words) and until(lambda: any(n.get("text") == wanted and n.get("class") != "android.widget.EditText" for n in nodes()), 10)
        expect(f'"{words}" finds {wanted} (S4)', found, [n.get("text") for n in nodes()][:30])
    picture("find-a-person")
    opened = tap_line("Friend 1") and until(lambda: shows("From whom") and shows("Mostly between"), 15)
    expect("A person has a page (S12)", opened, [n.get("text") for n in nodes()][:30])
    picture("a-person")
    expect("It goes day by day (S12)", seek(says("Day by day")))
    picture("a-person-day-by-day")
    # L6, from the page of the one who is meant.
    known = len(query("SELECT 1 FROM record r JOIN stream s ON s.id = r.stream WHERE s.name = 'phone.notices'"))
    opened = seek(lambda n: is_it(n, "Erase…")) and tap("Erase…", 5) and until(lambda: any(re.fullmatch(r"[\d,]+ entries", n.get("text") or "") for n in nodes()), 30)
    expect("Erasing says first how much it is (L6)", opened, [n.get("text") for n in nodes()][:30])
    picture("erase")
    asked = tap("Erase it", 5) and until(lambda: shows("Nobody can bring them back"), 10)
    picture("erase-for-good")
    done = asked and tap("Erase for good", 5) and until(lambda: shows("entries are gone"), 60)
    expect("It asks once more, and then it is gone (L6)", done, [n.get("text") for n in nodes()][:30])
    picture("erased")
    left = len(query("SELECT 1 FROM record r JOIN stream s ON s.id = r.stream WHERE s.name = 'phone.notices'"))
    expect("The ledger has fewer entries, and a note (L6)", left < known and len(events("recorder.erased")) == 1, f"{known}, {left}, {events('recorder.erased')[:1]}"[:300])
    expect("The recorder goes on afterwards (L6)", until(recording, 30))
    tap("Done", 5)
    until(lambda: shows("Hour by hour"), 90)
    time.sleep(20)
    opened = tap("Find", 10) and fill(0, "friend 1") and until(lambda: shows("People"), 15)
    texts = [n.get("text") for n in nodes() if n.get("class") != "android.widget.EditText"]
    expect("Nobody finds them any more (L6)", opened and "Friend 1" not in texts and "Friend 10" in texts, texts[:30])


def without_secrets() -> None:
    """The same messages as in the unit tests, by way of a notification and as a text, on the pattern machine of a real Android (R13)."""
    lines = [line.split("\t") for line in MESSAGES.read_text("utf-8").splitlines() if line and not line.startswith("#")]
    neighbour("letters", [text for text, *_ in lines])
    laid = lay_texts([text for text, *_ in lines])
    for tries in range(1, 4):
        read_now()
        if until(lambda: len(events("phone.texts")) >= laid, 30):
            break
        notes.append(f"After {tries} rounds there are {len(events('phone.texts'))} of {laid} texts: {standing().get('texts')} {reads('texts')[-3:]}")
    names = {e["id"]: e.get("from") for e in notices()}
    letters = {names[e["of"]]: e.get("text", "") for e in events("phone.notice_words") if (names.get(e["of"]) or "").startswith("Letter ")}
    numbers = {key: ledger.unpack(enc, body, 0)["number"] for key, enc, body in query("SELECT r.key, r.enc, r.body FROM record r JOIN stream s ON s.id = r.stream WHERE s.name = 'phone.texts'")}
    texts = {numbers[e["of"]]: e.get("text", "") for e in events("phone.text_words") if e["of"] in numbers}
    expect("The texts are in the phone's store", laid == len(lines), laid)
    for what, came in (("notification", [letters.get(f"Letter {i + 1}") for i in range(len(lines))]), ("text message", [texts.get(str(5550200 + i)) for i in range(len(lines))])):
        there = [(text, rest, said) for (text, *rest), said in zip(lines, came) if said is not None]
        # From Android 15 on, Android hides a notification in which it suspects a code, but the companion is allowed to see it.
        hidden = [text for text, rest, said in there if said != text and not re.search(r"\[(code|card|password)]", said)]
        leaks = [(said, secret) for _, rest, said in there for secret in (rest[0].split("|") if rest else []) if secret in said]
        changed = [(text, said) for text, rest, said in there if not rest and said != text and text not in hidden]
        lost = [text for (text, *_), said in zip(lines, came) if said is None]
        notes.append(f"Of {len(lines)} messages {len(there)} came as a {what}; Android hid {len(hidden)} of them itself")
        expect(f"No code, password or card number from a {what} is in the ledger (R13)", there and not leaks, leaks[:5] or "none came")
        expect(f"Every {what} comes (R13)", not lost, lost)
        expect(f"A {what} without a secret comes through word for word (R13)", not changed, changed[:3])
    raw = b"".join(body if enc == 0 else zlib.decompress(body) for enc, body in query("SELECT r.enc, r.body FROM record r JOIN stream s ON s.id = r.stream WHERE s.name IN ('phone.notice_words', 'phone.text_words')"))
    expect("Nor anywhere in the words that are stored (R13)", not [s for s in (b"482913", b"4111 1111", b"378282246310005", b"Sunshine!42") if s in raw])


def held_back() -> None:
    """On Android 16 and later, a notification with a code keeps its sentence and loses its code (R11, R13)."""
    if int(sh("getprop ro.build.version.sdk")) < 36:
        return
    # The simulated phones don't hide anything by themselves, so whether the right was given is looked up as well.
    mode = sh(f"appops get {MATE} RECEIVE_SENSITIVE_NOTIFICATIONS")
    expect("The companion may see notifications in which Android suspects a code (R11)", "allow" in mode, mode)
    before = len(events("phone.notice_words"))
    sentence, code = "The parcel arrives on Tuesday", "739104"
    neighbour("letters", [f"Your Example code is {code}. {sentence}."])

    def fresh() -> list:
        read_now()
        return events("phone.notice_words")[before:]

    came = until(fresh, 60, 0) or []
    said = " ".join(e.get("text", "") for e in came)
    expect("A notification with a code keeps its sentence and not its code (R11, R13)", sentence in said and code not in said, said or "nothing came")


def left_alone() -> None:
    """Switched off or paused, the companion doesn't listen, and what comes meanwhile is never read (T3)."""
    for source in ("notices", "playing"):
        script("off", source)
    expect("With both sources off, Android has let go of the listener (T3)", until(lambda: not hears(), 30), sh(f"dumpsys activity services {MATE}")[:400])
    neighbour("post", {"id": 7, "title": "Robin", "text": "Written while it was off", "kind": "msg"})
    time.sleep(2)
    for source in ("notices", "playing"):
        script("on", source)
    read_now()
    expect("On again, it listens (T3)", until(hears, 30))
    neighbour("post", {"id": 8, "title": "Robin", "text": "Written afterwards", "kind": "msg"})
    time.sleep(2)
    read_now()
    words = str(events("phone.notice_words"))
    expect("What came while it was off isn't kept, also when it is still on the screen (T3)", "Written afterwards" in words and "Written while it was off" not in words, words[-300:])
    script("off", "everything")
    expect("A pause stops the companion as well (T3)", until(lambda: not hears() and not recording(), 30))
    script("on", "everything")
    expect("And it goes on with Aniki (T3)", until(lambda: (look(), hears())[1], 60, 5))


def export(number: int, days: range) -> None:
    """Lays down an invented export in the layout of Samsung Health, with one night for each of the last [days]."""
    now = datetime.fromtimestamp(clock() / 1000, timezone.utc)
    code = (now + timedelta(seconds=number)).strftime("%Y%m%d%H%M%S")
    folder = OUT / "export" / f"samsunghealth_test_{code}"
    details = folder / "jsons/com.samsung.health.hrv/v"
    details.mkdir(parents=True)
    rows = ""
    for back in days:
        to = now.replace(hour=1, minute=0, second=0, microsecond=0) - timedelta(days=back)
        name = f"v{to:%Y%m%d}"
        rows += f"{to - timedelta(hours=7):%Y-%m-%d %H:%M:%S}.000,{name}.binning_data.json,{to + timedelta(hours=1):%Y-%m-%d %H:%M:%S}.000,UTC+0000,{to:%Y-%m-%d %H:%M:%S}.000,{name},\n"
        (details / f"{name}.binning_data.json").write_text(f'[{{"rmssd":{20 + back}.5,"start_time":{int(to.timestamp()) * 1000}}}]')
    (folder / f"com.samsung.health.hrv.{code}.csv").write_text(
        "\ufeffcom.samsung.health.hrv,6310010,6\nstart_time,binning_data,update_time,time_offset,end_time,datauuid\n" + rows, encoding="utf-8")
    (folder / f"com.samsung.new.thing.{code}.csv").write_text("com.samsung.new.thing,1,1\nflavour,\nsweet,\n")
    (folder / "readme.html").write_text("nothing to read")
    sh(f"mkdir -p '{EXPORTS}'")
    adb("push", str(folder), f"{EXPORTS}/", check=True)
    sh(f"touch -d '{now - timedelta(hours=1):%Y-%m-%dT%H:%M:%S}' '{EXPORTS}/{folder.name}'")


def exports() -> None:
    """Exports of Samsung Health: the first by hand, the next by themselves."""
    launch(3)
    show("Sources")
    expect("There is a button for the folder of the export", seek(lambda n: is_it(n, "Choose")) and tap("Choose"))
    time.sleep(4)
    picture("export-folder")
    there = bool(until(lambda: shows("samsunghealth_test") or shows("Samsung Health"), 10))
    chosen = tap("Use this folder", 10) or tap('Allow access to "Samsung Health"', 5) or tap("Select", 5)
    tap("Allow", 10)
    until(lambda: events("samsung.export"), 60)
    nights, found = events("samsung.health.hrv"), last("samsung.export")
    expect("The picker opens where Samsung Health leaves its exports", there and chosen)
    expect("The export is read (H2)", len(nights) == 3, f"{standing().get('export')} {nights} {found}")
    expect("Each row comes with its finer detail (H3)", nights and all("rmssd" in n.get("detail", {}).get("binning_data", "") for n in nights), nights[:1])
    expect("What nobody knows is kept or listed (H3)", len(events("samsung.new.thing")) == 1 and found.get("unread") == ["readme.html"], found)
    show("Files you added")
    told = until(lambda: shows("The newest is from") and shows("It covers"), 10) or (scroll(1), shows("The newest is from") and shows("It covers"))[1]
    expect("The screen says how old it is and what it covers (H5)", told)
    picture("export-read")

    # A month later there is another, which holds the same nights again.
    sh("dumpsys battery unplug")
    export(2, range(4, -1, -1))
    look(10)
    expect("It waits for the charger (B7)", len(events("samsung.export")) == 1)
    sh("dumpsys battery reset")
    until(lambda: len(events("samsung.export")) > 1, 240, 5)
    expect("On the charger it is found and read by itself (H2)", len(events("samsung.export")) == 2, standing().get("export"))
    expect("Only what is new is added (H4)", len(events("samsung.health.hrv")) == 5, last("samsung.export"))


PICTURE = base64.b64decode(
    "/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDABsSFBcUERsXFhceHBsgKEIrKCUlKFE6PTBCYFVlZF9VXVtqeJmBanGQc1tdhbWGkJ6jq62rZ4C8ybqmx5moq6T/wAALCAAIAAgBAREA/8QAFAABAAAAAAAAAAAAAAAAAAAAAP/EABQQAQAAAAAAAAAAAAAAAAAAAAD/2gAIAQEAAD8AP//Z")


def photo(at: datetime, offset: str, latitude: float, longitude: float) -> bytes:
    """A small grey picture with the lines that a camera writes: when, by which clock, and where."""
    def lines(rows: list, begin: int) -> bytes:
        head, data = struct.pack(">H", len(rows)), b""
        after = begin + 2 + 12 * len(rows) + 4
        for tag, kind, count, value in rows:
            if len(value) > 4:
                head += struct.pack(">HHLL", tag, kind, count, after + len(data))
                data += value + b"\0" * (len(value) % 2)
            else:
                head += struct.pack(">HHL", tag, kind, count) + value.ljust(4, b"\0")
        return head + struct.pack(">L", 0) + data

    def degrees(x: float) -> bytes:
        whole = round(abs(x) * 3_600_000)
        return struct.pack(">6L", whole // 3_600_000, 1, whole % 3_600_000 // 60_000, 1, whole % 60_000, 1000)

    ascii_, long_, ratio = 2, 4, 5
    camera = [(0x9003, ascii_, 20, at.strftime("%Y:%m:%d %H:%M:%S").encode() + b"\0"), (0x9011, ascii_, 7, offset.encode() + b"\0")]
    place_ = [(1, ascii_, 2, b"N\0" if latitude >= 0 else b"S\0"), (2, ratio, 3, degrees(latitude)), (3, ascii_, 2, b"E\0" if longitude >= 0 else b"W\0"), (4, ratio, 3, degrees(longitude))]
    second = 8 + 2 + 2 * 12 + 4
    third = second + len(lines(camera, second))
    text = b"MM\0\x2a" + struct.pack(">L", 8) + lines([(0x8769, long_, 1, struct.pack(">L", second)), (0x8825, long_, 1, struct.pack(">L", third))], 8) + lines(camera, second) + lines(place_, third)
    body = b"Exif\0\0" + text
    return PICTURE[:2] + b"\xff\xe1" + struct.pack(">H", len(body) + 2) + body + PICTURE[2:]


def photos() -> None:
    """When and where a photo was taken, and nothing of what is on it (Y2)."""
    taken = datetime.fromtimestamp(clock() / 1000, timezone.utc).replace(hour=9, minute=30, second=5, microsecond=0) - timedelta(days=1)
    local = taken + timedelta(hours=2)
    for folder, name in (("DCIM/Camera", "one.jpg"), ("DCIM/Screenshots", "two.jpg"), ("Pictures", "sent.jpg")):
        file = OUT / name
        file.write_bytes(photo(local, "+02:00", 51.5, -0.125))
        sh(f"mkdir -p /sdcard/{folder}")
        adb("push", str(file), f"/sdcard/{folder}/{name}", check=True)
        file.unlink()
    sh("content call --uri content://media --method scan_volume --arg external_primary")
    # It is work for the charger.
    sh("dumpsys battery set ac 1")
    sh("dumpsys battery set status 2")
    launch(5)
    until(recording, 40)
    look(6)
    expect("Photos wait to be allowed (G3)", standing().get("photos", {}).get("state") == "waiting" and not events("phone.photos"), standing().get("photos"))
    old = int(sh("getprop ro.build.version.sdk")) < 33
    for right in (["READ_EXTERNAL_STORAGE"] if old else ["READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO"]) + ["ACCESS_MEDIA_LOCATION"]:
        sh(f"pm grant {APP} android.permission.{right}")
    # By itself it would wait until the phone has been up for a while.
    read_now()
    until(lambda: events("phone.photos"), 60)
    kept = query("SELECT r.t0, r.zone FROM record r JOIN stream s ON s.id = r.stream WHERE s.name = 'phone.photos' ORDER BY r.id")
    said = sorted(events("phone.photos"), key=lambda e: e["kind"])
    expect("The camera's folder is read, and nothing that others sent (Y2)", [e["kind"] for e in said] == ["photo", "screenshot"], f"{said} {standing().get('photos')}")
    there = said and abs(said[0].get("latitude", 0) - 51.5) < 0.0001 and abs(said[0].get("longitude", 0) + 0.125) < 0.0001 and "latitude" not in said[-1]
    expect("A photo says where it was taken (Y2)", there, said)
    expect("And when, by the camera's own clock (Y2)", (int(taken.timestamp()) * 1000, 120) in kept, f"{kept} {taken}")
    seen = len(reads("photos"))
    read_now()
    expect("A second look brings nothing twice (R9)", len(reads("photos")) > seen and len(events("phone.photos")) == 2, f"{seen} {reads('photos')[-2:]}")
    sh("dumpsys battery reset")


def weathers() -> None:
    """What the weather was on a day that only an old photo knows of, from the file that comes inside the app (Y4)."""
    if standing().get("weather", {}).get("state") == "missing":
        return notes.append("This app came without the weather file")
    sh("dumpsys battery set ac 1")
    sh("dumpsys battery set status 2")
    day = datetime.fromtimestamp(clock() / 1000, timezone.utc).replace(hour=12, minute=0, second=0, microsecond=0) - timedelta(days=60)
    file = OUT / "old.jpg"
    file.write_bytes(photo(day, "+00:00", 51.5, -0.125))
    adb("push", str(file), "/sdcard/DCIM/Camera/old.jpg", check=True)
    file.unlink()
    sh("content call --uri content://media --method scan_volume --arg external_primary")
    read_now()
    until(lambda: len(events("phone.photos")) == 3, 60)
    # The photo and the weather are fetched side by side, so the weather may have to be asked for once more.
    read_now()
    until(lambda: events("world.weather"), 60)
    skies = events("world.weather")
    notes.append(f"The weather of {len(skies)} days, the first: {skies[:1]}")
    fair = skies and all(s["city"] == "London" and -15 < s["low"] <= s["high"] < 40 for s in skies)
    expect("A day of long ago has the weather of the nearest city (Y4)", fair, f"{skies[:2]} {standing().get('weather')}")
    seen = len(skies)
    read_now()
    expect("It comes once (R9)", len(events("world.weather")) == seen, len(events("world.weather")))
    named = page("Sources", "Weather and air") and seek(says("Copernicus"))
    expect("Its page names whom the numbers come from", named, [n.get("text") for n in nodes()][:30])
    picture("weather-source")
    to_timeline()
    opened = tap("Find", 10) and fill(0, day.strftime("%Y-%m-%d")) and until(lambda: shows("The whole day"), 10) and tap("The whole day", 5)
    expect("That day tells its weather (Y4)", opened and until(lambda: any(says("London: ")(n) for n in nodes()), 10), [n.get("text") for n in nodes()][:20])
    picture("a-day-with-weather")
    to_timeline()
    sh("dumpsys battery reset")


def at_rest() -> None:
    """The phone lies there, and nobody uses it (B2, B3)."""
    sh("dumpsys battery unplug")
    launch(3)

    # On a Wi-Fi that stays in its place, one position is enough. The pretended ones only come when they are placed, and
    # not sooner than two minutes after the last.
    def settled() -> bool:
        place(51.4779, 0.0)
        return last("phone.moves").get("moving") is False

    home = until(settled, 280, 15)
    rest()
    look(20)
    expect("It has seen that the phone stays where it is (R15)", home, f"{events('phone.moves')[-3:]} {events('phone.network')[-2:]}")
    expect("At rest it asks for no position (R15)", not asking(), asking())
    busy = [s for s in sensors() if not re.search("step|significant", s, re.I)]
    expect("At rest it listens to no sensor but those that count by themselves (B3)", not busy, busy)
    expect("At rest nothing of it keeps the phone awake (B2)", not held(), held())
    next_look = alarms()
    expect("The next look is an hour off (B2)", next_look and min(next_look) > 50, next_look)
    before = worked()
    time.sleep(90)
    took = worked() - before
    expect("In a minute and a half of rest it does next to nothing (B2)", took < 0.3, f"{took} s of processor time")
    before, began = worked(), time.time()
    sh(ROUND)
    until(lambda: not held(), 60, 0.3)
    awake_for = time.time() - began
    notes.append(f"A round at rest: {awake_for:.1f} s awake, {worked() - before:.2f} s of processor time; {took:.2f} s in the 90 s before it")
    # Twenty-four of them a day have to stay within ten minutes.
    expect("A round is over in seconds (B2)", awake_for < 20, f"{awake_for:.1f} s")


def fixes() -> list:
    return [(t, a, b) for times, columns in events("phone.location") for t, a, b in zip(times, columns[0], columns[1])]


def on_the_move() -> None:
    """Out of the house, somewhere else, and home again (R15)."""
    sh("svc wifi disable")
    time.sleep(8)
    look()
    left = last("phone.moves")
    expect("Leaving the Wi-Fi is a sign that the phone has moved (R15)", left.get("moving") is True, left)
    request = until(asking, 20)
    notes.append(f"On the way it asks: {request}")
    expect("Then it asks, once in four minutes (R15)", request and any(re.search(r"\+4m0s|@?240\.?0*s|240000", r) for r in request), request or sh("dumpsys location")[:3000])
    through = asked_through()
    expect("It asks the network's service, and never GPS or the combined service (R15)", through.get("network") and not through.get("gps") and not through.get("fused"), through or sh("dumpsys location")[:3000])
    already = len(fixes())
    # Android passes on no second position within two minutes of the first.
    time.sleep(130)
    place(51.49, 0.03)
    away = until(lambda: (look(), any(abs(a - 51.49) < 0.0005 for _, a, _ in fixes()[already:]))[1], 300, 10)
    expect("It sees where the phone goes (R15)", away, fixes()[-5:])
    # With the screen off, a simulated phone doesn't look for its Wi-Fi.
    joined = clock()
    sh("svc wifi enable")
    awake()
    until(lambda: (look(), last("phone.network").get("over") == "wifi")[1], 90, 5)
    rest()
    time.sleep(130)
    place(51.4779, 0.0)
    home = until(lambda: (look(), last("phone.moves").get("moving") is False)[1], 500, 10)
    expect("Back on a Wi-Fi one more position is enough (R15)", home and not asking(), f"{events('phone.moves')[-3:]} {asking()}")
    # On a Wi-Fi it asks at once, to know where that is.
    trip = [t for t, _, _ in fixes()[already:]]
    apart = [round((b - a) / 60_000, 1) for a, b in zip(trip, trip[1:]) if b < joined]
    notes.append(f"Minutes between the positions of the trip: {apart}, and {sum(t >= joined for t in trip)} on arriving")
    expect("The positions lie minutes apart (R15)", trip and all(m > 1.5 for m in apart), apart)
    # GPS gives a position that Aniki hasn't asked for, a few steps from home. Of others' positions it takes one in 30 seconds.
    print("gps", [sh(f"cmd location providers {order}") for order in ("add-test-provider gps", "set-test-provider-enabled gps true")], flush=True)
    time.sleep(35)
    sh("cmd location providers set-test-provider-location gps --location 51.4782,0.0 --accuracy 5")
    borrowed = until(lambda: (look(), any(abs(a - 51.4782) < 0.00005 and by == 1 for _, columns in events("phone.location") for a, by in zip(columns[0], columns[5])))[1], 90, 5)
    expect("A position that GPS worked out for another app is taken along (R15)", borrowed, fixes()[-5:])
    expect("Aniki has still asked nothing of GPS (R15)", not asked_through().get("gps"), asked_through())
    sh("cmd location providers remove-test-provider gps")


def low_battery() -> None:
    """The battery runs low, and fills again (B4)."""
    sh("dumpsys battery unplug")
    launch(3)
    for level, pace, words in ((15, "sparing", "Slowed down"), (8, "bare", "almost empty")):
        sh(f"dumpsys battery set level {level}")
        time.sleep(2)
        tap("OK", 2)  # Android's own warning
        read_all()
        got = until(lambda: last("recorder.pace").get("pace") == pace, 20)
        expect(f"At {level}% it slows down and writes it down (B4)", got, events("recorder.pace")[-3:])
        show("Recorder")
        top()
        expect(f"At {level}% the screen says so (B4)", until(lambda: shows(words), 10))
        picture(f"battery-at-{level}")
    sh("dumpsys battery set level 15")
    sh("svc wifi disable")
    time.sleep(8)
    look()
    expect("With a low battery it asks for no position, even on the way (B4)", last("phone.moves").get("moving") is True and not asking(), f"{last('phone.moves')} {asking()}")
    sh("dumpsys battery set level 60")
    sh("settings put global low_power 0")
    time.sleep(2)
    look()
    expect("With enough in it, it goes on as before (B4)", last("recorder.pace").get("pace") == "full" and until(asking, 20), last("recorder.pace"))
    sh("svc wifi enable")
    time.sleep(10)


def paused() -> None:
    """A pause holds until its owner ends it."""
    launch(3)
    show("Recorder")
    top()
    tap("Pause")
    expect("Paused, it stops", until(lambda: not recording(), 20))
    look()
    expect("And nothing wakes it", not recording())
    cost = last("recorder.cost")
    notes.append(f"What it took by its own count: {cost}")
    expect("It has counted what each source took (B5)", cost.get("mAh") and cost.get("capacity_mAh"), cost)
    tap("Record")
    expect("One tap, and it goes on", until(recording, 20))
    sh("dumpsys battery reset")


WORDS = "seven quiet words for a test"


def write(field: str, words: str) -> bool:
    """Types into a field, and puts the keyboard away again."""
    done = tap(field, 8)
    # A tap puts the cursor where it lands, which can be in the middle of what is there.
    sh("input keyevent KEYCODE_MOVE_END")
    sh(f"input text '{words.replace(' ', '%s')}'")
    time.sleep(1)
    if "mInputShown=true" in sh("dumpsys input_method"):
        sh("input keyevent KEYCODE_BACK")
        time.sleep(1)
    return done


def fill(which: int, words: str, right=None) -> bool:
    """
    Puts [words] into the field with this number, in place of what is there, and looks whether they came in letter by
    letter, because a phone that is busy may swap two. Where a field shows only dots, [right] is how else to tell.
    """
    def there():
        fields = [n for n in nodes() if n.get("class") == "android.widget.EditText"]
        return fields[which] if len(fields) > which else None

    for _ in range(4):
        node = until(there, 10)
        if node is None or (right() if right else node.get("text") == words):
            break
        sh("input tap {} {}".format(*centre(node)))
        time.sleep(1)
        # Android 12 may leave the cursor where the tap put it, so both sides of it are emptied.
        many = len(node.get("text") or "") + 1
        sh("input keyevent KEYCODE_MOVE_END " + "KEYCODE_DEL " * many + "KEYCODE_FORWARD_DEL " * many)
        sh(f"input text '{words.replace(' ', '%s')}'")
        time.sleep(1)
        if "mInputShown=true" in sh("dumpsys input_method"):
            sh("input keyevent KEYCODE_BACK")
            time.sleep(1)
    node = there()
    return node is not None and bool(right() if right else node.get("text") == words)


def opened_by_age(key: Path, file: Path) -> bytes:
    """What the program age makes of a locked file. It takes the passphrase from a terminal only, so it gets one."""
    out = OUT / "by-age.db.gz"
    child, terminal = pty.fork()
    if child == 0:
        os.execvp("age", ["age", "-d", "-i", str(key), "-o", str(out), str(file)])
    said = b""
    while True:
        try:
            some = os.read(terminal, 1024)
        except OSError:
            break
        if not some:
            break
        said += some
        if said.rstrip().endswith(b":"):
            os.write(terminal, WORDS.encode() + b"\n")
            said = b""
    os.waitpid(child, 0)
    found = out.read_bytes() if out.exists() else b""
    out.unlink(missing_ok=True)
    return found


def backed_up() -> None:
    """Chooses a passphrase and a folder the way its owner would, then puts the files together again on this computer."""
    os.environ["ANIKI_PASSPHRASE"] = WORDS
    launch(3)
    show("Backup")
    time.sleep(3)
    expect("Without a passphrase there is no backup (L12)", tap("Choose a passphrase") and not shows("Pick a folder"))
    time.sleep(2)
    tap("Show it")
    fill(0, WORDS)
    write("Once more", WORDS[:-1])
    lock = find("Lock the backups")
    expect("Two that differ aren't taken", lock is not None and shows("Type it once more, from what you wrote down."), [n.get("text") for n in nodes()][:12])
    alike = fill(1, WORDS, lambda: shows("The two are the same."))
    tap("Hide it")
    picture("passphrase")
    expect("A passphrase can be chosen", alike and tap("Lock the backups"))
    until(lambda: shows("Documents") or shows("Use this folder"), 40)
    time.sleep(2)
    picture("backup-folder")
    made = tap("New folder", 5) or tap("Create new folder", 5) or (tap("More options", 5) and tap("New folder", 5))
    time.sleep(1)
    sh("input text Aniki")
    time.sleep(1)
    tap("OK", 8)
    time.sleep(3)
    picture("backup-folder-made")
    chosen = tap("Use this folder", 10) or tap('Allow access to "Aniki"', 5) or tap("Select", 5)
    tap("Allow", 10)
    time.sleep(8)
    picture("backed-up")
    expect("A folder can be picked", chosen, f"new folder: {made}")
    found = sh("find /sdcard/ -name 'aniki-*.db.gz.age' 2>/dev/null").split()
    if not expect("The first backup file is there (L10)", found, sh("ls -R /sdcard/ | head -60")):
        return
    folder = OUT / "backup"
    folder.mkdir()
    adb("pull", found[0], str(folder), check=True)
    piece = next(folder.glob("*.db.gz.age"))
    beside = sh(f"ls '{Path(found[0]).parent}'").split()
    keys = [name for name in beside if name.endswith("-key.age")]
    expect("The key file lies beside it, and nothing else does", len(keys) == 1 and len(beside) == 2, beside)
    adb("pull", str(Path(found[0]).parent / keys[0]), str(folder), check=True)
    inside = piece.read_bytes() + (folder / keys[0]).read_bytes()
    expect("Neither can be read as it is (L12)", inside.startswith(b"age-encryption.org/v1") and not any(w in inside for w in (b"SQLite", b"AGE-SECRET", WORDS.encode())))
    by_age = opened_by_age(folder / keys[0], piece)
    expect("The program age opens it with the passphrase (L3)", by_age[:2] == b"\x1f\x8b", f"{len(by_age)} bytes: {by_age[:40]}")
    joined = OUT / "joined.db"
    joined.unlink(missing_ok=True)
    count = ledger.join(folder, joined)
    whole, copy = ledger.contents(book()), ledger.contents(joined)
    same = all(whole.get(k) == v for k, v in copy.items())
    expect("A computer can read the backup, entry for entry (L3, L11)", count > 100 and same, f"{count} entries in {piece.name}, same: {same}")
    print(subprocess.run([sys.executable, str(Path(ledger.__file__)), "list", str(joined)], capture_output=True, text=True).stdout)

    # Two days later, by a clock that is moved on.
    def files() -> list:
        return sorted(sh("find /sdcard/ -name 'aniki-*.db.gz.age' 2>/dev/null").split())

    before = sh(f"md5sum '{found[0]}'").split()[0]
    sh("dumpsys battery unplug")
    sh("settings put global auto_time 0")
    sh("date $(date -d @$(( $(date +%s) + 172800 )) +%m%d0300%Y.00)")
    look(10)
    expect("Off the charger it adds no file (B7)", files() == found, files())
    sh("dumpsys battery set temp 400")
    sh("dumpsys battery set ac 1")
    look(10)
    expect("Nor while the battery is hot (B7)", files() == found, files())
    sh("dumpsys battery set temp 250")
    look(10)
    until(lambda: len(files()) > 1, 60)
    sh("dumpsys battery reset")
    expect("Charging and cool, it adds one for the day (L10)", len(files()) == 2, files())
    look(10)
    expect("One a day is enough (L10)", len(files()) == 2, files())
    expect("The first file stays as it was (L10)", sh(f"md5sum '{found[0]}'").split()[0] == before)
    for new in files():
        if new not in found:
            adb("pull", new, str(folder), check=True)
    joined.unlink()
    more = ledger.join(folder, joined)
    whole, copy = ledger.contents(book()), ledger.contents(joined)
    expect("Both files together make the ledger again (L11)", more > count and all(whole.get(k) == v for k, v in copy.items()), f"{count}, then {more}")
    joined.unlink()
    ends = [run[4] for run in lives()]
    expect("A run ends where the clock was moved (L4)", "the clock was moved" in ends, ends)
    launch(3)
    show("Backup")
    time.sleep(3)
    tap("Try the passphrase")
    time.sleep(1)
    write("Passphrase", "seven wrong words for a test")
    tap("Open the newest file")
    expect("The wrong passphrase opens nothing (L12)", until(lambda: shows("That didn't work: this isn't the passphrase"), 40), [n.get("text") for n in nodes()][:12])
    # Here nobody can see what was typed, so a slip of the simulated phone shows only when nothing opens.
    for _ in range(3):
        write("Passphrase", "")
        sh("input keyevent KEYCODE_MOVE_END")
        sh("input keyevent " + " ".join(["KEYCODE_DEL"] * 40))
        write("Passphrase", WORDS)
        tap("Open the newest file")
        opens = until(lambda: any((n.get("text") or "").startswith("It opens.") for n in nodes()), 40)
        if opens:
            break
    expect("The right one opens it (L12)", opens, [n.get("text") for n in nodes()][:12])
    picture("passphrase-tried")
    # Somebody tidies up, and the next backup finds no folder.
    sh(f"rm -r '{Path(found[0]).parent}'")
    sh("date $(date -d @$(( $(date +%s) + 86400 )) +%m%d%H%M%Y.00)")
    look(10)
    launch(3)
    show("Recorder")
    top()
    expect("A backup that fails is told on the first screen", until(lambda: any("backup didn't work" in (n.get("text") or "") for n in nodes()), 30), [n.get("text") for n in nodes()][:12])
    picture("backup-failed")


def widget() -> None:
    """The day on a home screen (S24). The small test app plays the home screen, because those of simulated phones differ."""
    adb("install", "-r", str(Path(APK).with_name("neighbour.apk")), check=True)
    sh(f"appwidget grantbind --package {NEIGHBOUR} --user 0")

    def wall() -> None:
        awake()
        sh(f"am force-stop {NEIGHBOUR}")
        sh(f"am start -W -n {NEIGHBOUR}/.Wall")
        time.sleep(2)

    def strips() -> list:
        return [n for n in nodes() if (n.get("content-desc") or "").startswith(("Today so far", "Nothing is known of today"))]

    def written() -> list:
        return [n for n in nodes() if n.get("text")]

    def high_letters() -> int:
        """How high the time stands on the larger one. The sentence takes the room there is, whatever its letters."""
        return max([edges(n)[3] - edges(n)[1] for n in written() if re.match(r"\d{1,2}:\d\d", n.get("text"))], default=0)

    def beside() -> int:
        """How light the widget's own ground is, just left of its strip, from 0 to 255."""
        left, top, _, bottom = edges(strips()[0])
        raw = subprocess.run(["adb", "exec-out", "screencap"], capture_output=True, timeout=60).stdout
        wide, high = int.from_bytes(raw[:4], "little"), int.from_bytes(raw[4:8], "little")
        at = len(raw) - wide * high * 4 + ((top + bottom) // 2 * wide + left - 8) * 4
        return sum(raw[at:at + 3]) // 3

    launch(4)
    wall()
    drawn = until(lambda: len(strips()) == 2, 60)
    expect("The widget shows the day in one row and in two (S24)", drawn, [described(n) for n in nodes()][:3])
    picture("widget")
    ground, tall = beside(), high_letters()
    sh("cmd uimode night yes")
    time.sleep(3)
    wall()
    expect("It is dark when the phone is (S24)", until(lambda: len(strips()) == 2, 20) and beside() < 100 < ground, (ground, beside()))
    picture("widget-dark")
    sh("cmd uimode night no")
    sh("settings put system font_scale 2.0")
    wall()
    large = until(lambda: len(strips()) == 2, 20) and high_letters()
    expect("Its letters are larger when the phone's are (S24, S11)", large and large > tall, (tall, large))
    picture("widget-large")
    sh("settings put system font_scale 1.0")
    wall()
    for strip in strips()[:1]:
        sh("input tap {} {}".format(*centre(strip)))
    expect("A tap on it opens Aniki (S24)", until(lambda: shows("Recording"), 20), [n.get("text") for n in nodes()][:12])
    notes.append(f"A PIN for the widget: {sh(f'locksettings set-pin {PIN}')}")
    # Aniki's lock is on from the start, but counts only now that the phone has one. The next round draws it again.
    wall()
    look()
    shut = until(lambda: not strips() and [n.get("text") for n in written()] == ["Open Aniki"] * 2, 60, 5)
    expect("With Aniki's lock on it says Open Aniki and nothing else (S24, P1)", shut, [described(n) for n in written()])
    picture("widget-locked")
    notes.append(sh(f"locksettings clear --old {PIN}"))
    expect("No crash in the widget (S24)", not crashes(), crashes()[:1500])


def readable() -> None:
    """The screens in the dark and with large letters (S11)."""
    sh("cmd uimode night yes")
    sh("settings put system font_scale 1.5")
    launch(6)
    picture("dark-and-large")
    for name in ("Sources", "Backup", "Checks and tests"):
        expect(f"In the dark and with large letters {name} can be reached (S11)", show(name))
        picture(f"dark-{name.lower().replace(' ', '-')}")
    for scale, some in (("1.5", ("Now", "Timeline", "Portrait", "Findings", "Recorder", "People")), ("2.0", ("Now", "Recorder"))):
        sh(f"settings put system font_scale {scale}")
        launch(6)
        for name in some:
            opened = page("Portrait", name) if name == "People" else page(name)
            expect(f"With letters {scale} times as large {name} can be reached (S11)", opened)
            picture(f"dark-{scale.replace('.', '-')}-{name.lower()}")
            whole(f"{name} with letters {scale} times as large")
    expect("No crash in the dark and with large letters (S11)", not crashes(), crashes()[:1500])
    sh("settings put system font_scale 1.0")
    sh("cmd uimode night no")


def back(runs: int, seconds=120, why="") -> bool:
    """Whether the recorder has begun a run beyond the first [runs] by itself, and for the reason given."""
    return bool(until(lambda: any(why in run[3] for run in lives()[runs:]), seconds, 3))


def withdrawn_one_by_one() -> None:
    needs = {"ACTIVITY_RECOGNITION": "steps", "BLUETOOTH_CONNECT": "bluetooth", "READ_CALL_LOG": "calls", "READ_CALENDAR": "calendar", "ACCESS_BACKGROUND_LOCATION": None}
    for permission, source in needs.items():
        if "granted=true" not in "".join(line for line in sh(f"dumpsys package {APP}").splitlines() if f".{permission}:" in line):
            continue
        before, runs = records(), len(lives())
        sh(f"pm revoke {APP} android.permission.{permission}")
        # Android waits four times as long after each fall. Opening the app doesn't have to wait.
        came = back(runs, 20) or (launch(4), back(runs))[1]
        until(lambda: not source or standing().get(source, {}).get("state") in ("waiting", "missing"), 60)
        now = standing()
        others = {s: e.get("detail") for s, e in now.items() if e["state"] == "failing"}
        fine = came and not others and records() >= before and not crashes()
        if source:
            fine = fine and now.get(source, {}).get("state") in ("waiting", "missing")
        expect(f"Without {permission} the rest goes on (G4)", fine, f"back: {came}, {source}: {now.get(source)}, failing: {others}, {crashes()[:600]}")
        if permission == "READ_CALENDAR":
            launch(5)
            # What could still be allowed stands at the top of this page.
            opened = show("Sources") and until(lambda: shows("Where things come from"), 10)
            asked = shows("Read the calendar") or (scroll(1), shows("Read the calendar"))[1]
            expect("What was taken back in Android is not asked for again (T4)", opened and not asked)
        sh(f"pm grant {APP} android.permission.{permission}")
    launch(5)


def killed() -> None:
    launch(3)
    time.sleep(70)  # a service that has held for a minute is brought back at once
    before, runs, since = records(), len(lives()), clock()
    end()
    expect("Killed, it comes back by itself (R2)", back(runs), sh(f"dumpsys activity services {APP}")[:400])
    notes.append(f"It took {(lives()[-1][1] - since) // 1000} s to come back after the kill")
    time.sleep(8)
    now = lives()
    cause = now[runs - 1][4] if len(now) > runs else None
    expect("The gap has a cause (R1)", cause and "signal" in cause, now[-3:])
    # Under the service lie two nets that wait for an hour at the most. They are cut short here.
    for net, spring in (("alarm", lambda: sh(ROUND)), ("timer", lambda: sh(f"cmd jobscheduler run -f {APP} 1"))):
        runs = len(lives())
        end()
        said = spring()
        # Android may be quicker than the net. What counts is that it is back.
        expect(f"Killed again, it is back within a minute, by the {net} or by Android itself (R2)", back(runs, 60), f"{said} {[r[3] for r in lives()[-2:]]}")
        time.sleep(5)
    notes.append(f"After the kills: {[(r[3], r[4]) for r in lives()[-4:]]}")
    expect("Nothing stored was lost", records() >= before)


def without_battery_rights() -> None:
    """Android may keep an app without battery rights from starting again. Then it has to say so (S2)."""
    def told():
        return noticed(2)

    sh(f"dumpsys deviceidle whitelist -{APP}")
    launch(3)
    time.sleep(65)
    expect("While it records, it says nothing (S2)", not told())
    runs = len(lives())
    end()
    # Android may end a service again that it has just brought back. Then the alarm has to do it.
    until(lambda: back(runs, 0) or told(), 200)
    came, says = back(runs, 0), told()
    notes.append(f"Killed without battery rights: {'came back by itself' if came else 'stayed down'}, {'said so' if says else 'said nothing'}")
    expect("Without battery rights it comes back or says that it can't (S2)", came or says, sh(f"dumpsys activity services {APP}")[:400])
    launch(6)
    expect("Once it records again, the notice is gone (S2)", recording() and not told())
    sh(f"dumpsys deviceidle whitelist +{APP}")


def updated() -> None:
    before, runs = records(), len(lives())
    adb("install", "-r", APK, check=True, wait=300)
    expect("Updated, it goes on by itself (Q2)", back(runs, 240), sh(f"dumpsys activity services {APP}")[:400])
    time.sleep(8)
    expect("The update kept the ledger (Q2)", records() >= before, f"{before} before, {records()} after")
    notes.append(f"After the update: {[(r[3], r[4]) for r in lives()[-2:]]}")


def restarted() -> None:
    before, runs, worked_before = records(), len(lives()), states(standing()).get("working", [])
    # Bank apps want them off. The cable itself stays connected, or the test would lose the phone.
    sh("settings put global development_settings_enabled 0")
    save_log("logcat-before-restart.txt")
    # By their order and not by the clock, which this restart sets right again: an earlier step moved it days ahead.
    log = len(reads())
    ahead = clock() - time.time() * 1000
    adb("reboot")
    time.sleep(20)
    adb("wait-for-device", wait=300)
    until(lambda: sh("getprop sys.boot_completed") == "1", 300)
    root()
    awake()
    sh("input keyevent KEYCODE_MENU")
    expect("After a restart it starts by itself (R2)", back(runs, 400), sh(f"dumpsys activity services {APP}")[:400])
    time.sleep(10)
    now = lives()
    notes.append(f"After the restart: {[(r[3], r[4]) for r in now[-3:]]}")
    expect("The restart is the known cause of the gap (R1)", len(now) > runs and "restarted" in (now[runs - 1][4] or ""), now[-3:])
    expect("The restart lost nothing", records() >= before)
    look()
    works = states(standing()).get("working", [])
    expect("With developer options off everything goes on (Q3)", set(worked_before) <= set(works), f"{sorted(set(worked_before) - set(works))}: {states(standing())} {failing()}")
    quiet = [d for d, *_ in reads()[log:] if d in ("health_connect", "calendar", "call_list", "usage_log")]
    expect("What is kept elsewhere waits until the phone has started up", not quiet, quiet)
    launch(3)
    show("What was read")

    def again() -> bool:
        tap("Read everything now")
        time.sleep(8)
        return not failing()

    settled = until(again, 240, 20)
    notes.append(f"After the restart, what was tried and failed: {failing()}")
    expect("Asked for, everything is read again", settled and any(d == "calendar" for d, *_ in reads()[log:]), failing())
    # Nothing may wait until the old time comes round again.
    expect("The restart has set the clock back by days", ahead - (clock() - time.time() * 1000) > 86_400_000, ahead)
    pretend_places()
    began = now[-1][1]

    def goes_on() -> bool:
        place(51.5, 0.01)
        tap("Read everything now")
        time.sleep(8)
        rows = query("SELECT s.name FROM record r JOIN stream s ON s.id = r.stream WHERE r.t1 BETWEEN ? AND ?", began, clock() + 60_000)
        return {"phone.location", "phone.apps", "phone.battery"} <= {name for name, in rows}

    expect("With the clock set back, places and app use go on (L4)", until(goes_on, 200, 15), [(s, t) for s, t in standing().items() if s in ("places", "apps")])
    if MATE in sh("pm list packages"):
        neighbour("post", {"id": 9, "title": "Robin", "text": "Written after the restart", "kind": "msg"})
        time.sleep(2)
        read_now()
        expect("The companion listens again after a restart (R11)", hears() and "Written after the restart" in str(events("phone.notice_words")), events("phone.notice_words")[-2:])
    expect("No crash in all of this", not crashes(), crashes()[:2500])


def brought_back() -> None:
    """A new phone with the old files and the passphrase has the whole ledger again (L7, L11)."""
    folder = OUT / "backup"
    old = OUT / "old.db"
    old.unlink(missing_ok=True)
    count = ledger.join(folder, old)
    before = ledger.contents(old)
    adb("uninstall", APP)
    adb("install", "-r", APK, check=True, wait=300)
    script()
    sh("rm -rf /sdcard/Documents/Old; mkdir -p /sdcard/Documents/Old")
    for file in folder.iterdir():
        if file.name.endswith(".age"):
            adb("push", str(file), "/sdcard/Documents/Old/", check=True)
    launch(8)
    show("Backup")
    time.sleep(3)
    seek(lambda n: is_it(n, "Choose a passphrase"))
    tap("Choose a passphrase")
    time.sleep(2)
    words = "other quiet words for a new phone"
    tap("Show it")
    fill(0, words)
    fill(1, words, lambda: shows("The two are the same."))
    tap("Lock the backups")
    until(lambda: shows("Documents") or shows("Use this folder"), 40)
    time.sleep(2)
    tap("Old", 8)
    time.sleep(2)
    picture("old-folder")
    chosen = tap("Use this folder", 10) or tap('Allow access to "Old"', 5) or tap("Select", 5)
    tap("Allow", 10)
    time.sleep(10)
    opened = chosen and seek(lambda n: is_it(n, "Bring back a ledger")) and tap("Bring back a ledger")
    expect("The files of the other ledger are found (L11)", opened and until(lambda: shows(" files, "), 20), [n.get("text") for n in nodes()][:14])
    write("Its passphrase", "not these words")
    tap("Put it together")
    expect("The wrong passphrase brings nothing back (L12)", until(lambda: shows("this isn't the passphrase"), 60), [n.get("text") for n in nodes()][:14])
    sh("input keyevent KEYCODE_BACK")
    seek(lambda n: is_it(n, "Bring back a ledger")) and tap("Bring back a ledger")
    until(lambda: shows(" files, "), 20)
    for _ in range(3):
        write("Its passphrase", "")
        sh("input keyevent KEYCODE_MOVE_END " + "KEYCODE_DEL " * 40)
        write("Its passphrase", WORDS)
        tap("Put it together")
        until(lambda: shows("entries are together") or shows("this isn't the passphrase"), 120)
        together = shows("entries are together")
        if together:
            break
    expect("The right one puts them together (L7)", together, [n.get("text") for n in nodes()][:14])
    picture("brought-back")
    runs = len(lives())
    tap("Start Aniki again with it")
    until(lambda: len(lives()) > runs and recording(), 90, 3)
    time.sleep(10)
    after = ledger.contents(book())
    same = [k for k, v in before.items() if after.get(k) != v]
    expect("Entry for entry, the old ledger is there again (L11)", count > 100 and not same, f"{count} entries, {len(same)} of them not the same: {same[:3]}")
    look()
    expect("And it goes on behind it", ledger.contents(book()).keys() > after.keys() and recording() and not failing(), failing())
    expect("No crash on the way", not crashes(), crashes()[:2500])
    old.unlink()


def says_nothing_aloud() -> None:
    """What was recorded must not stand in Android's own log, which other tools can read (G9)."""
    uids = re.findall(rf"package:{re.escape(APP)}(?:\.companion|\.reader)? uid:(\d+)", sh(f"pm list packages -U {APP}"))
    names = {name for uid in uids for name in (uid, f"u0_a{int(uid) - 10_000}")}
    # Date, time and then the user, for the number of a process can look just like it. The first two go: 51.49 seconds past the minute is no place.
    ours = [line.split(None, 2)[2] for line in adb("logcat", "-d", "-v", "uid", wait=120).splitlines() if names & set(line.split()[2:3])]
    # Android writes there how long it tidied up the app's memory, and that can be 51.49 microseconds.
    ours = [re.sub(r"\b\d+(?:\.\d+)?(?:[num]?s|[KMG]?B)\b", "", line) for line in ours]
    words = ("Rehearsal", "Secret", "Recital", "5550100", "51.4779", "51.49", "AndroidWifi", "samsunghealth_test", "Robin", "minutes of the", "482913", "First tune")
    secrets = [(word, line[:300]) for word in words for line in ours if word in line][:5]
    notes.append(f"Lines of the app in Android's log: {len(ours)}")
    expect("Android's own log holds nothing of what was recorded (G9)", ours and not secrets, secrets or "no line of the app was found")


def save_log(name: str) -> None:
    keep = (APP, "Aniki", "AndroidRuntime", "ActivityManager: Killing", "ActivityManager: Scheduling restart")
    (OUT / name).write_text("\n".join(line for line in adb("logcat", "-d", wait=120).splitlines() if any(k in line for k in keep))[-400_000:])


# Android's own reports, as tests of their readers need them. Every action on the phone may fail alone.


PIN = "1234"


def alone(what: str, action) -> None:
    try:
        action()
    except Exception as e:
        notes.append(f"Could not {what}: {type(e).__name__}: {e}")
        traceback.print_exc()
    try:
        picture(what.replace(" ", "-"))
    except Exception as e:
        notes.append(f"No picture after trying to {what}: {e}")


def answering(intent: str) -> str:
    """The package that Android would open for [intent], or nothing."""
    found = re.findall(r"^\s*([\w.]+)/[\w.$]+\s*$", sh(f"cmd package resolve-activity --brief -a {intent}"), re.M)
    return found[-1] if found and found[-1] != "android" else ""


def used(app: str) -> set:
    return {name for name, _ in accesses(app)}


def noted(app: str, op: str) -> bool:
    """Whether Android has noted this access, over or still going on."""
    lines = [line.strip() for line in sh(f"appops get {app}").splitlines() if line.strip().startswith(f"{op}:")]
    print(app, lines, flush=True)
    return any("time=" in line or "running" in line for line in lines)


def past_the_first_question() -> None:
    """The camera of the older images asks once about places, and does nothing until it has its answer."""
    if tap("Next", 4):
        time.sleep(3)


def let(app: str) -> None:
    for right in ("CAMERA", "RECORD_AUDIO", "ACCESS_COARSE_LOCATION", "ACCESS_FINE_LOCATION"):
        sh(f"pm grant {app} android.permission.{right}")


def leave() -> None:
    sh("input keyevent KEYCODE_HOME")
    time.sleep(3)


def open_the_camera() -> None:
    intent = "android.media.action.STILL_IMAGE_CAMERA"
    app = answering(intent)
    if app:
        let(app)
    notes.append(f"Camera app: {app or 'none answers'}")
    notes.append(sh(f"am start -W -a {intent}"))
    time.sleep(6)
    past_the_first_question()
    picture("camera-open")
    leave()
    notes.append(f"Camera noted for it: {noted(app, 'CAMERA') if app else False}")


def record_sound() -> None:
    """With whatever of Android's own asks for the microphone. All are tried: not every one leads there on every version."""
    offered = sh("cmd package query-activities --brief -a android.provider.MediaStore.RECORD_SOUND")
    notes.append(f"Apps that offer to record sound: {' '.join(offered.split())[:300]}")
    for way, intent in (
        ("a recorder", "android.provider.MediaStore.RECORD_SOUND"), ("a video", "android.media.action.VIDEO_CAMERA"),
        ("voice search", "android.speech.action.RECOGNIZE_SPEECH"), ("the voice command", "android.intent.action.VOICE_COMMAND"),
    ):
        app = answering(intent)
        if not app:
            notes.append(f"Sound by {way}: no app answers")
            continue
        let(app)
        sh(f"am start -W -a {intent}")
        time.sleep(6)
        if way == "a video":
            past_the_first_question()
            shutter = find("Shutter")
            press = (lambda: sh("input tap {} {}".format(*centre(shutter)))) if shutter is not None else (lambda: sh("input keyevent KEYCODE_CAMERA"))
            press()
            time.sleep(3)
            picture("filming")
            press()
        elif way == "a recorder":
            tap("Record", 3) or tap("Start recording", 3)
            time.sleep(3)
            tap("Stop", 3) or tap("Stop recording", 3)
        time.sleep(3)
        picture(f"sound-by-{way.replace(' ', '-')}")
        leave()
        heard = noted(app, "RECORD_AUDIO")
        notes.append(f"Sound by {way} ({app}): {'Android noted the microphone' if heard else 'no access to the microphone was noted'}")


def ask_for_a_position() -> None:
    sh("cmd location set-location-enabled true")
    sh("svc wifi enable")
    pretend_places()
    place(51.4779, 0.0)
    launch(8)
    for _ in range(3):
        read_all()
        time.sleep(5)
        place(51.4779, 0.0)
        time.sleep(5)
        if any("LOCATION" in name for name in used(APP)):
            break
    notes.append(f"Position noted for Aniki: {sorted(n for n in used(APP) if 'LOCATION' in n)}")


def fingerprints() -> str:
    return sh("dumpsys fingerprint")


def finger(number: int) -> None:
    adb("emu", "finger", "touch", str(number))
    time.sleep(1)
    print("finger remove:", adb("emu", "finger", "remove").strip(), flush=True)
    time.sleep(1.5)


def set_a_pin() -> None:
    notes.append(f"Setting a PIN: {sh(f'locksettings set-pin {PIN}')}")
    sh("settings put secure lock_screen_lock_after_timeout 0")


def enrol_a_finger() -> None:
    """Goes through Android's pages, whatever they are on this version: a button where there is one, a finger where not."""
    sh("am start -W -a android.settings.FINGERPRINT_ENROLL")
    time.sleep(4)
    before = None
    for _ in range(40):
        # A page that moves can't be read, and what was read of the page before must not pass for it.
        sh("rm -f /sdcard/ui.xml")
        now = nodes()
        words = [n.get("text") for n in now if n.get("text")]
        if words != before:
            before = words
            picture("enrolling")
            notes.append(f"  Enrolment page: {' / '.join(words)[:200]}")
        if any(n.get("class") == "android.widget.EditText" for n in now):
            sh(f"input text {PIN}")
            sh("input keyevent KEYCODE_ENTER")
            time.sleep(4)
            continue
        button = next((n for word in ("Done", "I agree", "Agree", "More", "Next", "Start", "Continue") for n in now if is_it(n, word)), None)
        if button is not None:
            sh("input tap {} {}".format(*centre(button)))
            time.sleep(3)
            if is_it(button, "Done"):
                break
            continue
        finger(1)
    enrolled = re.search(r'"count":\s*[1-9]', fingerprints())
    notes.append(f"A finger is enrolled: {bool(enrolled)}")
    leave()


def locked() -> str:
    return ", ".join(sorted(set(re.findall(r"deviceLocked=\w+", sh("dumpsys trust"))))) or "unknown"


def lock() -> None:
    sh("input keyevent KEYCODE_SLEEP")
    time.sleep(8)
    sh("input keyevent KEYCODE_WAKEUP")
    time.sleep(3)


def unlock_with_the_finger() -> None:
    lock()
    notes.append(f"Locked: {locked()}")
    picture("locked")
    finger(1)
    time.sleep(3)
    notes.append(f"After the enrolled finger: {locked()}")


def try_another_finger() -> None:
    lock()
    for attempt in (1, 2):
        finger(2)
        time.sleep(3)
        notes.append(f"After try {attempt} with another finger: {locked()}")
        picture("another-finger")


def save_the_reports() -> None:
    for file, command in (("appops.txt", "dumpsys appops --history --include-discrete 0"), ("fingerprint.txt", "dumpsys fingerprint"), ("face.txt", "dumpsys face")):
        said = adb("shell", command)
        if not said.strip() or "Can't find service" in said:
            notes.append(f"No {file} on this phone: {said.strip()[:200] or 'an empty answer'}")
            continue
        (OUT / file).write_text(said)
        notes.append(f"{file}: {len(said.splitlines())} lines")


def reports() -> None:
    alone("allow it", lambda: notes.append("The script: " + ("failed" if script().startswith("FAILED") else "done")))
    alone("open the camera", open_the_camera)
    alone("record sound", record_sound)
    alone("ask for a position", ask_for_a_position)
    alone("set a PIN", set_a_pin)
    alone("enrol a finger", enrol_a_finger)
    alone("unlock with the finger", unlock_with_the_finger)
    alone("try another finger", try_another_finger)
    alone("save the reports", save_the_reports)
    alone("take the PIN away", lambda: notes.append(sh(f"locksettings clear --old {PIN}")))
    expect("Android's report of accesses is saved", (OUT / "appops.txt").exists())


# What it reads, how it lives, and what it tells. No part needs another, so three simulated phones can share the work.
PARTS = {
    "reads": [
        install, nothing_allowed, everything_allowed, refused_by_the_ledger, switched_off, imports, health, exports, photos, weathers, from_guna, from_the_companion,
        nothing_goes_unlogged, pages, one_left_out, switched_from_outside, androids_diary, readable, says_nothing_aloud, reader_taken_away, companion_taken_away,
    ],
    "tells": [install, over_the_last, photos, weathers, timeline, widget],
    "reports": [install, reports],
    "lives": [
        install, with_nothing, everything_allowed, with_the_companion, at_rest, on_the_move, low_battery, paused, backed_up, says_nothing_aloud, withdrawn_one_by_one, killed,
        without_battery_rights, updated, restarted, brought_back,
    ],
}


def main() -> int:
    for step in PARTS[sys.argv[3]] if len(sys.argv) > 3 else dict.fromkeys(PARTS["reads"] + PARTS["lives"] + PARTS["tells"]):
        print(f"--- {step.__name__}", flush=True)
        try:
            step()
        except Exception as e:  # a step that can't be carried out is a failed step, not the end
            expect(f"Step {step.__name__}", False, f"{type(e).__name__}: {e}")
            traceback.print_exc()
            picture(f"broken-{step.__name__}")
    save_log("logcat.txt")
    for old in (OUT / "ledger").glob("*"):
        old.unlink()
    bad = [r for r in results if not r[1]]
    with open(OUT / "report.md", "w") as f:
        f.write(f"# Simulated phone: {len(results) - len(bad)} of {len(results)} passed\n\n")
        f.writelines(f"- {n}\n" for n in notes)
        f.write("\n")
        f.writelines(f"- {'passed' if good else 'FAILED'}: {what}{'' if good else ' -- ' + detail}\n" for what, good, detail in results)
    print((OUT / "report.md").read_text())
    return int(bool(bad))


if __name__ == "__main__":
    sys.exit(main())
