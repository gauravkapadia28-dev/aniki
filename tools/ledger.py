#!/usr/bin/env python3
"""Reads an Aniki ledger without Aniki. Needs Python 3.10 or later and nothing else.

    ledger.py join  <backup folder> <ledger.db>     put the nightly backup files together again
    ledger.py list  <ledger.db>                     what is in it
    ledger.py show  <ledger.db> <stream> [count]    the newest entries of one stream
    ledger.py reads <ledger.db> [source] [count]    the log of reads: what was looked at, through which door
    ledger.py trace <ledger.db> <number>            one entry, and the way back to where it came from
    ledger.py csv   <ledger.db> <folder>            everything, one CSV file per stream
    ledger.py same  <ledger.db> <ledger.db>         whether two ledgers hold the same entries

A ledger and its backup files are ordinary SQLite databases. Times are UTC, in milliseconds since 1970, with
the local offset in minutes beside them. docs/data.md describes the streams, docs/doors.md the doors.
"""
import csv
import gzip
import json
import re
import shutil
import sqlite3
import sys
import tempfile
import zlib
from datetime import datetime, timedelta, timezone
from pathlib import Path

JSON, SERIES, PACKED_JSON = 0, 1, 2


class Damaged(ValueError):
    pass


def numbers(data: bytes):
    """Yields the whole numbers in [data]: seven bits a byte, the lowest first, the top bit saying that more follow."""
    value = shift = 0
    for byte in data:
        value |= (byte & 0x7F) << shift
        if byte & 0x80:
            shift += 7
        else:
            yield value
            value = shift = 0
    if shift:
        raise Damaged("a number is cut off")


def signed(n: int) -> int:
    return (n >> 1) ^ -(n & 1)


def series(body: bytes, t0: int):
    """Unpacks a series. Returns the times and one list per column; a missing value is None."""
    if len(body) < 3 or body[0] != 1:
        raise Damaged("not a version 1 series")
    data = zlib.decompress(body[2:]) if body[1] & 1 else body[2:]
    n = numbers(data)
    try:
        columns = next(n)
        decimals = [next(n) for _ in range(columns)]
        count = next(n)
        times, t = [], t0
        for _ in range(count):
            t += signed(next(n))
            times.append(t)
        channels = []
        for places in decimals:
            values, before = [], 0
            for _ in range(count):
                code = next(n)
                if code == 0:
                    values.append(None)
                else:
                    before += signed(code - 1)
                    values.append(before / 10**places if places else before)
            channels.append(values)
    except StopIteration:
        raise Damaged("a series is cut off") from None
    return times, channels


def unpack(enc: int, body: bytes, t0: int):
    """The content of an entry: JSON as Python values, a series as (times, columns)."""
    if enc == JSON:
        return json.loads(body)
    if enc == PACKED_JSON:
        return json.loads(zlib.decompress(body))
    if enc == SERIES:
        return series(body, t0)
    raise Damaged(f"unknown encoding {enc}")


def connect(path) -> sqlite3.Connection:
    if not Path(path).exists():
        raise SystemExit(f"{path} does not exist")
    return sqlite3.connect(path)


def local(t: int, offset: int) -> str:
    return datetime.fromtimestamp(t / 1000, timezone(timedelta(minutes=offset))).isoformat(sep=" ", timespec="milliseconds")


def plain(t: int) -> str:
    return datetime.fromtimestamp(t / 1000, timezone.utc).strftime("%Y-%m-%d %H:%M:%S UTC")


def names(db) -> dict:
    """The columns of each series stream, as the ledger itself describes them."""
    return {name: [c.split("|")[0] for c in columns.split(";") if c] for name, columns in db.execute("SELECT name, columns FROM stream")}


# How a piece is added to the ones before it. What was stored never changes, and what counts up is taken where it stands higher.
MERGE = (
    "INSERT OR IGNORE INTO main.meta SELECT * FROM piece.meta",
    "INSERT OR IGNORE INTO main.stream SELECT * FROM piece.stream",
    "INSERT OR IGNORE INTO main.device SELECT * FROM piece.device",
    """INSERT INTO main.life SELECT * FROM piece.life WHERE true ON CONFLICT(id) DO UPDATE
       SET alive = excluded.alive, ended = coalesce(excluded.ended, ended) WHERE excluded.alive >= alive""",
    """INSERT INTO main.tally SELECT * FROM piece.tally WHERE true ON CONFLICT DO UPDATE
       SET records = excluded.records, samples = excluded.samples, bytes = excluded.bytes, last = excluded.last WHERE excluded.records > records""",
    """INSERT INTO main.read SELECT * FROM piece.read WHERE true ON CONFLICT(id) DO UPDATE
       SET t1 = excluded.t1, seen = excluded.seen, kept = excluded.kept, first = excluded.first, last = excluded.last, trouble = excluded.trouble
       WHERE excluded.t1 >= t1 AND excluded.seen >= seen AND excluded.kept >= kept""",
    "INSERT OR IGNORE INTO main.record SELECT * FROM piece.record",
)


def join(folder: Path, target: Path) -> int:
    """Puts backup files together and returns how many entries they hold. Each begins where the one before it ended."""
    # Android adds a number in brackets when a name is taken, for instance after a backup that was cut off.
    named = re.compile(r"aniki-(\w+)-[\d-]+-(\d+)\.db(?: \(\d+\))?\.gz")
    found = [(m[1], int(m[2]), p) for p in folder.iterdir() if (m := named.fullmatch(p.name))]
    if not found:
        raise SystemExit(f"no backup files in {folder}")
    if len({mark for mark, _, _ in found}) > 1:
        raise SystemExit(f"{folder} holds the files of more than one ledger. Move those with the same four signs after \"aniki-\" into a folder of their own.")
    if target.exists():
        raise SystemExit(f"{target} exists already")
    out = None
    reached = 0
    with tempfile.TemporaryDirectory() as work:
        for _, first, piece in sorted(found, key=lambda f: (f[1], f[2].name)):
            plain = Path(work) / "piece.db"
            try:
                with gzip.open(piece) as packed, open(plain, "wb") as f:
                    shutil.copyfileobj(packed, f)
                if out is None:
                    shutil.copyfile(plain, target)
                    out = sqlite3.connect(target)
                    out.execute("SELECT count(*) FROM record")
                else:
                    out.execute("ATTACH ? AS piece", (str(plain),))
                    with out:
                        for step in MERGE:
                            out.execute(step)
                    out.execute("DETACH piece")
            except (OSError, EOFError, zlib.error, sqlite3.DatabaseError) as e:
                if out:
                    out.close()
                target.unlink(missing_ok=True)
                raise SystemExit(f"{piece.name} is damaged: {e}. Move it out of the folder to join the others without it.") from None
            if first > reached + 1:
                print(f"Missing: the file with the entries from {reached + 1} to {first - 1}", file=sys.stderr)
            reached = out.execute("SELECT max(id) FROM record").fetchone()[0]
    count = out.execute("SELECT count(*) FROM record").fetchone()[0]
    out.close()
    return count


def contents(path) -> dict:
    db = connect(path)
    rows = db.execute(
        """SELECT d.uid, coalesce(r.origin, r.id), s.name, r.t0, r.t1, r.zone, r.n, r.enc, r.body, r.key, r.seen, r.read
           FROM record r JOIN device d ON d.id = r.device JOIN stream s ON s.id = r.stream"""
    )
    return {(row[0], row[1]): row[2:] for row in rows}


def listing(path) -> None:
    db = connect(path)
    print("Devices")
    for uid, kind, label, first in db.execute("SELECT uid, kind, label, first_seen FROM device ORDER BY id"):
        print(f"  {label} ({kind}), since {local(first, 0)}")
    print("Runs of the recorder")
    for kind, started, alive, reason, ended in db.execute(
        "SELECT d.kind, l.started, l.alive, l.reason, l.ended FROM life l JOIN device d ON d.id = l.device ORDER BY l.started"
    ):
        print(f"  {kind}: {local(started, 0)} to {local(alive, 0)}, {reason}" + (f"; {ended}" if ended else ""))
    print("Streams: entries, samples, bytes, first, last")
    for name, records, samples, size, first, last in db.execute(
        """SELECT s.name, count(*), sum(r.n), sum(length(r.body)), min(r.t0), max(r.t1)
           FROM record r JOIN stream s ON s.id = r.stream GROUP BY s.name ORDER BY s.name"""
    ):
        print(f"  {name}: {records}, {samples}, {size}, {local(first, 0)}, {local(last, 0)}")


def entries(db, stream: str, order: str = "", limit: int = -1):
    return db.execute(
        f"""SELECT d.label, r.t0, r.t1, r.zone, r.enc, r.body FROM record r JOIN stream s ON s.id = r.stream
            JOIN device d ON d.id = r.device WHERE s.name = ? ORDER BY r.t0 {order} LIMIT ?""",
        (stream, limit),
    )


def show(path, stream: str, count: int) -> None:
    db = connect(path)
    columns = names(db).get(stream)
    if columns is None:
        raise SystemExit(f"no stream called {stream}")
    for label, t0, t1, zone, enc, body in reversed(list(entries(db, stream, "DESC", count))):
        content = unpack(enc, body, t0)
        if enc == SERIES:
            times, channels = content
            for i, t in enumerate(times):
                print(local(t, zone), *(f"{c}={v[i]}" for c, v in zip(columns, channels) if v[i] is not None))
        else:
            print(local(t0, zone), json.dumps(content, ensure_ascii=False))


def line(read) -> str:
    """A line of the log of reads in words."""
    number, source, door, rights, about, t0, t1, seen, kept, trouble = read
    said = f"{number}: {plain(t0)}" + (f" to {plain(t1)}" if t1 - t0 >= 1000 else "") + f", {source} through {door}"
    return said + (f" ({about})" if about else "") + (f" by {rights}" if rights else "") + f": looked at {seen}, kept {kept}" + (f"; {trouble}" if trouble else "")


READS = "SELECT id, source, door, rights, about, t0, t1, seen, kept, trouble FROM read"


def reads(path, source: str | None, count: int) -> None:
    db = connect(path)
    where, args = (" WHERE source = ?", (source, count)) if source else ("", (count,))
    for read in reversed(db.execute(f"{READS}{where} ORDER BY id DESC LIMIT ?", args).fetchall()):
        print(line(read))


def trace(path, number: int) -> None:
    db = connect(path)
    found = db.execute(
        """SELECT s.name, d.label, r.t0, r.t1, r.zone, r.enc, r.body, r.seen, r.read FROM record r
           JOIN stream s ON s.id = r.stream JOIN device d ON d.id = r.device WHERE r.id = ?""", (number,)).fetchone()
    if not found:
        raise SystemExit(f"no entry has the number {number}")
    stream, label, t0, t1, zone, enc, body, seen, read = found
    content = unpack(enc, body, t0)
    print(f"Entry {number} of {stream}, for {local(t0, zone)}" + (f" to {local(t1, zone)}" if t1 > t0 else ""))
    if enc == SERIES:
        print(f"  {len(content[0])} readings of {', '.join(names(db)[stream])}")
    else:
        print("  " + json.dumps(content, ensure_ascii=False)[:2000])
        if stream.startswith("health."):
            print(f"Written by {content.get('app')}" + (f" on {content['device']}" if content.get("device") else ""))
    print(f"Stored on {label} at {plain(seen)}")
    if read is None:
        print("Aniki's own words about itself, so nothing was read for it")
    else:
        print("Brought by read " + line(db.execute(f"{READS} WHERE id = ?", (read,)).fetchone()))


def export(path, folder: Path) -> None:
    db = connect(path)
    folder.mkdir(parents=True, exist_ok=True)
    for stream, columns in names(db).items():
        with open(folder / f"{stream}.csv", "w", newline="", encoding="utf-8") as f:
            out = csv.writer(f)
            if columns:
                out.writerow(["device", "utc_ms", "local", *columns])
                for label, t0, _, zone, enc, body in entries(db, stream):
                    times, channels = unpack(enc, body, t0)
                    out.writerows([label, t, local(t, zone), *(c[i] for c in channels)] for i, t in enumerate(times))
            else:
                out.writerow(["device", "utc_ms", "until_ms", "local", "content"])
                out.writerows([label, t0, t1, local(t0, zone), json.dumps(unpack(enc, body, t0), ensure_ascii=False)] for label, t0, t1, zone, enc, body in entries(db, stream))
        print(folder / f"{stream}.csv")


def main(args) -> int:
    match args:
        case ["join", folder, target]:
            print(f"{join(Path(folder), Path(target))} entries in {target}")
        case ["list", path]:
            listing(path)
        case ["show", path, stream]:
            show(path, stream, 20)
        case ["show", path, stream, count]:
            show(path, stream, int(count))
        case ["reads", path]:
            reads(path, None, 50)
        case ["reads", path, count] if count.isdigit():
            reads(path, None, int(count))
        case ["reads", path, source]:
            reads(path, source, 50)
        case ["reads", path, source, count]:
            reads(path, source, int(count))
        case ["trace", path, number]:
            trace(path, int(number))
        case ["csv", path, folder]:
            export(path, Path(folder))
        case ["same", one, two]:
            a, b = contents(one), contents(two)
            missing, extra = len(a.keys() - b.keys()), len(b.keys() - a.keys())
            differ = sum(a[k] != b[k] for k in a.keys() & b.keys())
            print(f"{len(a)} and {len(b)} entries; {missing} only in the first, {extra} only in the second, {differ} differ")
            return int(bool(missing or extra or differ))
        case _:
            print(__doc__)
            return 2
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
