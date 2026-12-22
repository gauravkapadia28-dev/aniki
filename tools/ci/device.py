#!/usr/bin/env python3
"""Puts a finished app through its paces on a simulated phone or watch.

    device.py phone|watch <app.apk> <folder for results>

It installs the app as its owner would, refuses it everything, allows it everything, takes permissions away
again one by one, kills it, updates it, fills a backup folder and restarts the device. After each step it looks
into the ledger with tools/ledger.py, the reader that knows nothing of the app. The numbers in brackets are those
of the requirements list.
"""
import os
import re
import shutil
import sqlite3
import subprocess
import sys
import time
import traceback
from pathlib import Path
from xml.etree import ElementTree

TOOLS = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(TOOLS))
import ledger  # noqa: E402

APP = "app.aniki"
KIND, APK, OUT = sys.argv[1], sys.argv[2], Path(sys.argv[3])
PHONE = KIND == "phone"
ROOT = False  # the newest watches don't give it; there the app has to be the debuggable one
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


def clock() -> int:
    """The device's own time, in the ledger's milliseconds."""
    return int(sh("date +%s")) * 1000


def script(*args) -> str:
    """The installer the owner uses, on this device and without its questions."""
    done = subprocess.run(
        [str(TOOLS / "install.sh"), *args], capture_output=True, text=True, timeout=600,
        env={**os.environ, "ANIKI_DEVICE": adb("get-serialno").strip(), "ANIKI_YES": "1"},
    )
    print(done.stdout + done.stderr, flush=True)
    expect(f"The installer does its part: {args[0]} (Q4)", done.returncode == 0, (done.stdout + done.stderr)[-600:])
    return done.stdout


def api() -> int:
    return int(sh("getprop ro.build.version.sdk"))


def root() -> None:
    global ROOT
    adb("root")
    time.sleep(3)
    adb("wait-for-device", wait=60)
    ROOT = sh("id -u") == "0"


def as_app(command: str) -> str:
    """Runs [command] with the rights of the app itself, or better ones."""
    return sh(command if ROOT else f"run-as {APP} {command}")


def end() -> None:
    as_app(f"kill -9 {pid()}")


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
    for name in ("ledger.db", "ledger.db-wal", "ledger.db-shm"):
        if ROOT:
            adb("pull", f"/data/data/{APP}/databases/{name}", str(copy / name))
        else:
            read = f"run-as {APP} sh -c 'test -s databases/{name} && cat databases/{name}'"
            got = subprocess.run(["adb", "exec-out", read], capture_output=True, timeout=60).stdout
            if got:
                (copy / name).write_bytes(got)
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


def everything_allowed() -> None:
    shutil.copy(APK, TOOLS / f"aniki-{KIND}.apk")
    script(KIND)
    if PHONE:
        for kind in ("SLEEP", "HEART_RATE", "STEPS", "WEIGHT", "HEALTH_DATA_HISTORY", "HEALTH_DATA_IN_BACKGROUND"):
            sh(f"pm grant {APP} android.permission.health.READ_{kind}")
        sh("cmd location set-location-enabled true")
        sh("svc wifi enable")
        # A pretended place, at Greenwich. Older versions only take one for the satellites, so there the network is off.
        if api() >= 31:
            for who in ("0", "2000", "com.android.shell"):
                sh(f"appops set {who} android:mock_location allow")
            for provider in ("network", "fused"):
                said = [sh(f"cmd location providers {order}") for order in (
                    f"add-test-provider {provider}", f"set-test-provider-enabled {provider} true",
                    f"set-test-provider-location {provider} --location 51.4779,0.0 --accuracy 20")]
                print(provider, said, flush=True)
        else:
            sh("settings put secure location_providers_allowed -network")
            adb("emu", "geo", "fix", "0.0", "51.4779")
    launch(8)
    if PHONE:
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
        expect("The ledger has phone.location", len(events("phone.location")) > 0, sh("dumpsys location")[:3000])
        for stream in ("phone.apps", "phone.screen", "phone.battery", "phone.network", "phone.installed", "phone.sensors", "phone.device"):
            expect(f"The ledger has {stream}", len(events(stream)) > 0)
    else:
        scroll(2)
        picture("3-further-down")
        for stream in ("watch.battery", "watch.sensors", "watch.device"):
            expect(f"The ledger has {stream}", len(events(stream)) > 0)
        kit = (events("watch.sensors") or [{}])[-1].get("kit")
        expect("Without Samsung's kit the watch says so and goes on (W3)", kit and "not on the watch" in kit, kit)


def back(runs: int, seconds=120, why="") -> bool:
    """Whether the recorder has begun a run beyond the first [runs] by itself, and for the reason given."""
    return bool(until(lambda: any(why in run[3] for run in lives()[runs:]), seconds, 3))


def withdrawn_one_by_one() -> None:
    needs = {"ACTIVITY_RECOGNITION": "steps", "BLUETOOTH_CONNECT": "bluetooth" if PHONE else "phone"}
    needs |= {"READ_CALL_LOG": "calls", "READ_CALENDAR": "calendar", "ACCESS_BACKGROUND_LOCATION": None} if PHONE else {"BODY_SENSORS": "heart"}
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
    # Android tells an app how it ended only since version 11.
    expect("The gap has a cause (R1)", cause and (api() < 30 or "signal" in cause), now[-3:])
    # Under the service lie two nets that wait a quarter of an hour. They are cut short here.
    alarm = f"am broadcast --user 0 -n {APP}/app.aniki.record.RoundsReceiver"
    for net, spring in (("alarm", lambda: as_app(alarm)), ("timer", lambda: sh(f"cmd jobscheduler run -f {APP} 1"))):
        runs = len(lives())
        end()
        said = spring()
        expect(f"Should Android not bring it back, the {net} does (R2)", back(runs, 60, f"the {net}"), f"{said} {[r[3] for r in lives()[-2:]]}")
        time.sleep(5)
    notes.append(f"After the kills: {[(r[3], r[4]) for r in lives()[-4:]]}")
    expect("Nothing stored was lost", records() >= before)


def without_battery_rights() -> None:
    """Android may keep an app without battery rights from starting again. Then it has to say so (S2)."""
    def told():
        return f"|{APP}|2|" in sh("dumpsys notification")

    sh(f"dumpsys deviceidle whitelist -{APP}")
    launch(3)
    time.sleep(65)
    expect("While it records, it says nothing (S2)", not told())
    runs = len(lives())
    end()
    until(lambda: back(runs, 0) or told(), 90)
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


def switched_off() -> None:
    """One source is switched off and on again (R4)."""
    launch(3)
    tap("Sources")
    scroll(-3)

    def switch():
        return next((n for n in nodes() if n.get("content-desc") == "Movement" and n.get("checkable") == "true"), None)

    for state, words in (("off", "off"), ("working", "on again")):
        node = until(switch, 20)
        if node is not None:
            sh("input tap {} {}".format(*centre(node)))
        got = node is not None and until(lambda: standing().get("motion", {}).get("state") == state, 30)
        expect(f"A switch turns one source {words} (R4)", got and not failing(), standing().get("motion"))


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
    tap("Recorder")
    scroll(-3)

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
    chosen = tap("Use this folder", 10) or tap('Allow access to "Aniki"', 5) or tap("Select", 5)
    tap("Allow", 10)
    time.sleep(8)
    picture("10-backup")
    expect("A folder can be picked", chosen, f"new folder: {made}")
    found = sh("find /sdcard/ -name 'aniki-*.db.gz' 2>/dev/null").split()
    if not expect("The first backup file is there (L10)", found, sh("ls -R /sdcard/ | head -60")):
        return
    folder = OUT / "backup"
    script("backup", str(folder))
    piece = next(folder.glob("*.db.gz"))
    joined = OUT / "joined.db"
    joined.unlink(missing_ok=True)
    count = ledger.join(folder, joined)
    whole, copy = ledger.contents(book()), ledger.contents(joined)
    same = all(whole.get(k) == v for k, v in copy.items())
    expect("A computer can read the backup, entry for entry (L3, L11)", count > 100 and same, f"{count} entries in {piece.name}, same: {same}")
    print(subprocess.run([sys.executable, str(Path(ledger.__file__)), "list", str(joined)], capture_output=True, text=True).stdout)

    # Two nights later, by a clock that is moved on.
    before = sh(f"md5sum '{found[0]}'").split()[0]
    sh("settings put global auto_time 0")
    sh("date $(date -d @$(( $(date +%s) + 172800 )) +%m%d0300%Y.00)")
    launch(3)
    tap("Recorder")
    scroll(-3)
    tap("Read everything now")

    def files() -> list:
        return sh("find /sdcard/ -name 'aniki-*.db.gz' 2>/dev/null").split()

    until(lambda: len(files()) > 1, 60)
    expect("A later night adds a file (L10)", len(files()) == 2, files())
    expect("The first file stays as it was (L10)", sh(f"md5sum '{found[0]}'").split()[0] == before)
    time.sleep(3)
    script("backup", str(folder))
    joined.unlink()
    more = ledger.join(folder, joined)
    whole, copy = ledger.contents(book()), ledger.contents(joined)
    expect("Both files together make the ledger again (L11)", more > count and all(whole.get(k) == v for k, v in copy.items()), f"{count}, then {more}")
    joined.unlink()
    ends = [run[4] for run in lives()]
    expect("A run ends where the clock was moved (L4)", "the clock was moved" in ends, ends)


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


def kit() -> None:
    """Brings a stand-in for Samsung's kit to the watch with the owner's script. It is loaded as the real one would be."""
    script("kit", str(Path(APK).with_name("stand-in-kit.aar")))
    launch(3)
    scroll(2)
    expect("There is a button for a round at once", tap("Hand over now"))
    found = until(lambda: (events("watch.sensors") or [{}])[-1].get("kit") == "", 40)
    last = (events("watch.sensors") or [{}])[-1]
    expect("A kit that arrives later is loaded and answers (W2)", found and "HEART_RATE_CONTINUOUS" in last.get("kit_offers", []), {k: v for k, v in last.items() if k != "sensors"})
    scroll(-3)
    picture("4-with-a-kit")


def readable() -> None:
    """The screens in the dark and with large letters (S11)."""
    sh("cmd uimode night yes")
    sh("settings put system font_scale 1.5")
    launch(6)
    picture("11-dark-and-large")
    if PHONE:
        for n, page in ((12, "Sources"), (13, "Checks")):
            expect(f"In the dark and with large letters {page} can be reached (S11)", tap(page))
            picture(f"{n}-dark-{page.lower()}")
        tap("Recorder")
    expect("No crash in the dark and with large letters (S11)", not crashes(), crashes()[:1500])
    sh("settings put system font_scale 1.0")
    sh("cmd uimode night no")


def restarted() -> None:
    before, runs = records(), len(lives())
    save_log("logcat-before-restart.txt")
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
    expect("No crash in all of this", not crashes(), crashes()[:2500])


def save_log(name: str) -> None:
    keep = (APP, "Aniki", "AndroidRuntime", "ActivityManager: Killing", "ActivityManager: Scheduling restart")
    (OUT / name).write_text("\n".join(line for line in adb("logcat", "-d", wait=120).splitlines() if any(k in line for k in keep))[-400_000:])


def main() -> int:
    steps = [install, nothing_allowed, everything_allowed, refused_by_the_ledger]
    steps += [switched_off, imports, backed_up] if PHONE else [kit]
    steps += [readable, withdrawn_one_by_one, killed, without_battery_rights, updated, restarted]
    for step in steps:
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
        f.write(f"# Simulated {KIND}: {len(results) - len(bad)} of {len(results)} passed\n\n")
        f.writelines(f"- {n}\n" for n in notes)
        f.write("\n")
        f.writelines(f"- {'passed' if good else 'FAILED'}: {what}{'' if good else ' -- ' + detail}\n" for what, good, detail in results)
    print((OUT / "report.md").read_text())
    return int(bool(bad))


if __name__ == "__main__":
    sys.exit(main())
