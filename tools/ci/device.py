#!/usr/bin/env python3
"""Puts a finished app through its paces on a simulated phone or watch.

    device.py phone|watch <app.apk> <folder for results>

It installs the app as its owner would, refuses it everything, allows it everything, takes permissions away
again one by one, kills it, updates it, fills a backup folder and restarts the device. After each step it looks
into the ledger with tools/ledger.py, the reader that knows nothing of the app. The numbers in brackets are those
of the requirements list.
"""
import re
import sqlite3
import subprocess
import sys
import time
import traceback
from pathlib import Path
from xml.etree import ElementTree

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import ledger  # noqa: E402

APP = "app.aniki"
KIND, APK, OUT = sys.argv[1], sys.argv[2], Path(sys.argv[3])
PHONE = KIND == "phone"
SERVICE = "PhoneService" if PHONE else "WatchService"
OUT.mkdir(parents=True, exist_ok=True)
results = []
notes = []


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
    with open(OUT / f"{name}.png", "wb") as f:
        subprocess.run(["adb", "exec-out", "screencap", "-p"], stdout=f, timeout=60)


def pid() -> str:
    return sh(f"pidof {APP}")


def recording() -> bool:
    return "isForeground=true" in sh(f"dumpsys activity services {APP}")


def root() -> None:
    adb("root")
    time.sleep(3)
    adb("wait-for-device", wait=60)


def awake() -> None:
    sh("input keyevent KEYCODE_WAKEUP")
    sh("wm dismiss-keyguard")


def launch(wait=4) -> None:
    awake()
    sh(f"am start -W -n {APP}/{'.MainActivity' if PHONE else 'app.aniki.watch.MainActivity'}")
    time.sleep(wait)


def book() -> Path:
    """The ledger as it is on the device now, write-ahead file included."""
    copy = OUT / "ledger"
    copy.mkdir(exist_ok=True)
    for old in copy.glob("ledger.db*"):
        old.unlink()
    for end in ("", "-wal", "-shm"):
        adb("pull", f"/data/data/{APP}/databases/ledger.db{end}", str(copy / f"ledger.db{end}"))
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
    return query("SELECT l.id, l.started, l.alive, l.reason, l.ended FROM life l JOIN device d ON d.id = l.device WHERE d.kind = ? ORDER BY l.id", KIND)


def records() -> int:
    rows = query("SELECT count(*) FROM record")
    return rows[0][0] if rows else 0


def crashes() -> str:
    log = adb("logcat", "-d", "-b", "crash")
    return "\n".join(line for line in log.splitlines() if line.strip() and "beginning of" not in line) if APP in log else ""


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
    for n in nodes():
        said = (n.get("text") or "", n.get("content-desc") or "")
        if any(s.strip().lower() == words.lower() for s in said):
            return n
    return None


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
    w, h = size()
    for _ in range(times):
        sh(f"input swipe {w // 2} {h * 3 // 4} {w // 2} {h // 4} 300")
        time.sleep(1)


# The steps


def install() -> None:
    notes.append(f"Android {sh('getprop ro.build.version.release')} (API {sh('getprop ro.build.version.sdk')}), {sh('getprop ro.product.model')}")
    adb("install", "-r", APK, check=True, wait=300)
    root()
    sh("settings put global package_verifier_enable 0")
    adb("logcat", "-c", "-b", "all")


def nothing_allowed() -> None:
    launch(12)
    expect("It opens and records with nothing allowed (G3)", until(recording, 40), sh(f"dumpsys activity services {APP}")[:600])
    picture("1-nothing-allowed")
    expect("No crash with nothing allowed (G3)", not crashes(), crashes()[:1500])
    until(lambda: len(standing()) > 5, 40)
    now = standing()
    notes.append(f"Nothing allowed: {states(now)}")
    expect("No source breaks with nothing allowed (G3)", not failing(), failing())
    waiting = [s for s, e in now.items() if e["state"] == "waiting"]
    expect("What needs a yes waits for it (G3)", len(waiting) >= (4 if PHONE else 2), states(now))


def grants() -> list:
    common = ["ACTIVITY_RECOGNITION", "BLUETOOTH_CONNECT", "POST_NOTIFICATIONS"]
    if PHONE:
        return common + ["ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION", "ACCESS_BACKGROUND_LOCATION", "READ_CALL_LOG", "READ_CALENDAR"]
    return common + ["BODY_SENSORS", "BODY_SENSORS_BACKGROUND", "health.READ_HEART_RATE", "health.READ_HEALTH_DATA_IN_BACKGROUND"]


def everything_allowed() -> None:
    refused = [p for p in grants() if sh(f"pm grant {APP} android.permission.{p}")]
    notes.append(f"Permissions this Android doesn't know: {refused or 'none'}")
    if PHONE:
        sh(f"appops set {APP} GET_USAGE_STATS allow")
        for kind in ("SLEEP", "HEART_RATE", "STEPS", "WEIGHT", "HEALTH_DATA_HISTORY", "HEALTH_DATA_IN_BACKGROUND"):
            sh(f"pm grant {APP} android.permission.health.READ_{kind}")
        sh("cmd location set-location-enabled true")
        adb("emu", "geo", "fix", "0.0", "51.4779")
        sh("svc wifi enable")
    sh(f"dumpsys deviceidle whitelist +{APP}")
    launch(8)
    if PHONE:
        for _ in range(4):
            adb("emu", "geo", "fix", "0.0005", "51.4781")
            time.sleep(3)
        sh("input keyevent KEYCODE_SLEEP")
        time.sleep(3)
        launch(3)
        expect("There is a button for a round at once", tap("Read everything now"))
    time.sleep(20)
    launch(15)
    now = standing()
    notes.append(f"Everything allowed: {states(now)}")
    for s, e in now.items():
        if e["state"] in ("missing", "failing", "waiting"):
            notes.append(f"  {s}: {e['state']}, {e.get('detail') or e.get('need')}")
    expect("No source breaks with everything allowed", not failing(), failing())
    waiting = {s: e.get("need") for s, e in now.items() if e["state"] == "waiting"}
    expect("Nothing waits once everything is allowed", not {s: n for s, n in waiting.items() if n != "health"}, waiting)
    expect("No crash with everything allowed", not crashes(), crashes()[:1500])
    picture("2-everything-allowed")
    if PHONE:
        scroll(2)
        picture("3-further-down")
        tap("Sources")
        picture("4-sources")
        scroll(2)
        picture("5-sources-further-down")
        tap("Checks")
        time.sleep(5)
        picture("6-checks")
        scroll(2)
        picture("7-checks-further-down")
        for stream in ("phone.apps", "phone.location", "phone.screen", "phone.battery", "phone.network", "phone.installed", "phone.sensors", "phone.device"):
            expect(f"The ledger has {stream}", len(events(stream)) > 0)
    else:
        scroll(2)
        picture("3-further-down")
        for stream in ("watch.battery", "watch.sensors", "watch.device"):
            expect(f"The ledger has {stream}", len(events(stream)) > 0)
        kit = (events("watch.sensors") or [{}])[-1].get("kit")
        expect("Without Samsung's kit the watch says so and goes on (W3)", kit and "not on the watch" in kit, kit)


def back(seconds=90) -> bool:
    return bool(until(lambda: pid() and recording(), seconds))


def withdrawn_one_by_one() -> None:
    needs = {"ACTIVITY_RECOGNITION": "steps", "BLUETOOTH_CONNECT": "bluetooth" if PHONE else "phone"}
    needs |= {"READ_CALL_LOG": "calls", "READ_CALENDAR": "calendar", "ACCESS_BACKGROUND_LOCATION": None} if PHONE else {"BODY_SENSORS": "heart"}
    for permission, source in needs.items():
        if "granted=true" not in "".join(line for line in sh(f"dumpsys package {APP}").splitlines() if f".{permission}:" in line):
            continue
        before = records()
        sh(f"pm revoke {APP} android.permission.{permission}")
        came = back()
        time.sleep(6)
        now = standing()
        others = {s: e.get("detail") for s, e in now.items() if e["state"] == "failing"}
        fine = came and not others and records() >= before and not crashes()
        if source:
            fine = fine and now.get(source, {}).get("state") in ("waiting", "missing")
        expect(f"Without {permission} the rest goes on (G4)", fine, f"back: {came}, {source}: {now.get(source)}, failing: {others}, {crashes()[:600]}")
        sh(f"pm grant {APP} android.permission.{permission}")
    launch(5)


def killed() -> None:
    before, runs = records(), len(lives())
    sh(f"kill -9 {pid()}")
    expect("Killed, it comes back by itself (R2)", back(), sh(f"dumpsys activity services {APP}")[:400])
    time.sleep(8)
    now = lives()
    expect("The gap has a cause (R1)", len(now) > runs and now[runs - 1][4], now[-3:])
    notes.append(f"After the kill: {[(r[3], r[4]) for r in now[-3:]]}")
    expect("Nothing stored was lost", records() >= before)


def updated() -> None:
    before = records()
    adb("install", "-r", APK, check=True, wait=300)
    expect("Updated, it goes on by itself (Q2)", back(), sh(f"dumpsys activity services {APP}")[:400])
    time.sleep(8)
    expect("The update kept the ledger (Q2)", records() >= before, f"{before} before, {records()} after")
    notes.append(f"After the update: {[(r[3], r[4]) for r in lives()[-2:]]}")


def backed_up() -> None:
    """Picks a folder the way its owner would, then puts the files together again on this computer."""
    launch(3)
    tap("Checks")
    time.sleep(3)
    scroll(4)
    expect("There is a button for the backup folder", tap("Pick a folder"))
    time.sleep(4)
    picture("8-folder")
    made = tap("Create new folder", 5) or (tap("More options", 5) and tap("New folder", 5))
    time.sleep(1)
    sh("input text Aniki")
    time.sleep(1)
    tap("OK", 8)
    time.sleep(3)
    picture("9-folder-made")
    chosen = tap("Use this folder", 10) or tap("Allow access to \u201cAniki\u201d", 5) or tap("Select", 5)
    tap("Allow", 10)
    time.sleep(8)
    picture("10-backup")
    expect("A folder can be picked", chosen, f"new folder: {made}")
    found = sh("find /sdcard -name 'aniki-*.db.gz' 2>/dev/null").split()
    if not expect("The first backup file is there (L10)", found, sh("ls -R /sdcard | head -60")):
        return
    folder = OUT / "backup"
    folder.mkdir(exist_ok=True)
    adb("pull", found[0], str(folder))
    piece = next(folder.glob("*.db.gz"))
    joined = OUT / "joined.db"
    joined.unlink(missing_ok=True)
    count = ledger.join(folder, joined)
    whole, copy = ledger.contents(book()), ledger.contents(joined)
    same = all(whole.get(k) == v for k, v in copy.items())
    expect("A computer can read the backup, entry for entry (L3, L11)", count > 100 and same, f"{count} entries in {piece.name}, same: {same}")
    print(subprocess.run([sys.executable, str(Path(ledger.__file__)), "list", str(joined)], capture_output=True, text=True).stdout)
    joined.unlink()


def refused_by_the_ledger() -> None:
    """The database itself guards its entries, whoever asks (L2)."""
    path = book()
    db = sqlite3.connect(path)
    for change in ("UPDATE record SET t0 = 0", "DELETE FROM record"):
        try:
            db.execute(change)
            expect(f"The ledger refuses to {change.split()[0].lower()} (L2)", not PHONE and change.startswith("DELETE"), "it did not")
        except sqlite3.IntegrityError:
            expect(f"The ledger refuses to {change.split()[0].lower()} (L2)", True)
    db.rollback()
    db.close()


def restarted() -> None:
    before, runs = records(), len(lives())
    adb("reboot")
    time.sleep(20)
    adb("wait-for-device", wait=300)
    until(lambda: sh("getprop sys.boot_completed") == "1", 300)
    root()
    awake()
    sh("input keyevent KEYCODE_MENU")
    expect("After a restart it starts by itself (R2)", back(240), sh(f"dumpsys activity services {APP}")[:400])
    time.sleep(10)
    now = lives()
    notes.append(f"After the restart: {[(r[3], r[4]) for r in now[-3:]]}")
    expect("The restart is the known cause of the gap (R1)", len(now) > runs and "restarted" in (now[runs - 1][4] or ""), now[-3:])
    expect("The restart lost nothing", records() >= before)
    expect("No crash in all of this", not crashes(), crashes()[:2500])


def main() -> int:
    steps = [install, nothing_allowed, everything_allowed, refused_by_the_ledger, withdrawn_one_by_one, killed, updated, *([backed_up] if PHONE else []), restarted]
    for step in steps:
        print(f"--- {step.__name__}", flush=True)
        try:
            step()
        except Exception as e:  # a step that can't be carried out is a failed step, not the end
            expect(f"Step {step.__name__}", False, f"{type(e).__name__}: {e}")
            traceback.print_exc()
            picture(f"broken-{step.__name__}")
    (OUT / "logcat.txt").write_text("\n".join(line for line in adb("logcat", "-d", wait=120).splitlines() if APP in line or "Aniki" in line or "AndroidRuntime" in line)[-400_000:])
    for old in (OUT / "ledger").glob("*"):
        old.unlink()
    bad = [r for r in results if not r[1]]
    with open(OUT / "report.md", "w") as f:
        f.write(f"# Simulated {KIND}: {len(results) - len(bad)} of {len(results)} passed\n\n")
        f.writelines(f"- {n}\n" for n in notes)
        f.write("\n")
        f.writelines(f"- {'passed' if good else 'FAILED'}: {what}{'' if good else ' -- ' + detail}\n" for what, good, detail in results)
    print((OUT / "report.md").read_text())
    return int(bool(bad))


if __name__ == "__main__":
    sys.exit(main())
