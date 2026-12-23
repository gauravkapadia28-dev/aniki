#!/usr/bin/env python3
"""Reads an Aniki ledger without Aniki. Needs Python 3.10 or later and nothing else.

    ledger.py join  <backup folder> <ledger.db>     put the nightly backup files together again
    ledger.py open  <locked file> <ledger.db>       open a single file of a backup
    ledger.py list  <ledger.db>                     what is in it
    ledger.py show  <ledger.db> <stream> [count]    the newest entries of one stream
    ledger.py reads <ledger.db> [source] [count]    the log of reads: what was looked at, through which door
    ledger.py trace <ledger.db> <number>            one entry, and the way back to where it came from
    ledger.py csv   <ledger.db> <folder>            everything, one CSV file per stream
    ledger.py same  <ledger.db> <ledger.db>         whether two ledgers hold the same entries

A ledger and its backup files are ordinary SQLite databases. Times are UTC, in milliseconds since 1970, with
the local offset in minutes beside them. docs/data.md describes the streams, docs/doors.md the doors.

Files that end in .age are locked. The key file beside them opens them, and your passphrase opens the key file.
It is asked for, or taken from the variable ANIKI_PASSPHRASE. The program age (https://age-encryption.org) does the
same: age -d -i <key file> <locked file>
"""
import base64
import csv
import getpass
import hashlib
import hmac
import json
import os
import re
import shutil
import sqlite3
import struct
import sys
import tempfile
import zlib
from array import array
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
       SET records = excluded.records, samples = excluded.samples, bytes = excluded.bytes, last = excluded.last""",
    """INSERT INTO main.read SELECT * FROM piece.read WHERE true ON CONFLICT(id) DO UPDATE
       SET t1 = excluded.t1, seen = excluded.seen, kept = excluded.kept, first = excluded.first, last = excluded.last, trouble = excluded.trouble
       WHERE excluded.t1 >= t1 AND excluded.seen >= seen AND excluded.kept >= kept""",
    "INSERT OR IGNORE INTO main.record SELECT * FROM piece.record",
)

LOCAL = "(t0 + zone * 60000)"
RECOUNT = (
    "DELETE FROM tally",
    f"""INSERT INTO tally(device, stream, day, records, samples, bytes, last)
        SELECT device, stream, ({LOCAL} - (({LOCAL} % 86400000) + 86400000) % 86400000) / 86400000, count(*), sum(n), sum(length(body)), max(min(t1, seen)) FROM record GROUP BY 1, 2, 3""",
)


# Locked files. The format is that of age, version 1: https://c2sp.org/age

class Shut(ValueError):
    """The file stays shut."""


VERSION = b"age-encryption.org/v1"
SHUT = "it isn't a locked file, or not a whole one"
FIELD = 2**255 - 19


def curve(secret: bytes, point: bytes) -> bytes:
    """X25519, RFC 7748."""
    k = int.from_bytes(secret, "little") & (1 << 254) - 8 | 1 << 254
    u = int.from_bytes(point, "little") & (1 << 255) - 1
    x2, z2, x3, z3, before = 1, 0, u, 1, 0
    for t in reversed(range(255)):
        bit = k >> t & 1
        if bit != before:
            x2, x3, z2, z3 = x3, x2, z3, z2
        before = bit
        a, b = x2 + z2, x2 - z2
        aa, bb = a * a % FIELD, b * b % FIELD
        da, cb = (x3 - z3) * a % FIELD, (x3 + z3) * b % FIELD
        x3, z3 = (da + cb) ** 2 % FIELD, u * (da - cb) ** 2 % FIELD
        x2, z2 = aa * bb % FIELD, (aa - bb) * (aa + 121665 * (aa - bb)) % FIELD
    if before:
        x2, z2 = x3, z3
    return (x2 * pow(z2, FIELD - 2, FIELD) % FIELD).to_bytes(32, "little")


def chacha(key: bytes, number: bytes, data: bytes, first: int) -> bytes:
    """ChaCha20, RFC 8439. All blocks are worked on at once: each has 64 bits of its own in sixteen very long numbers."""
    blocks = (len(data) + 63) // 64
    ones = int.from_bytes(b"\1\0\0\0\0\0\0\0" * blocks, "little")
    mask = ones * 0xFFFFFFFF
    start = [ones * w for w in struct.unpack("<12I", b"expand 32-byte k" + key)]
    start.append(int.from_bytes(struct.pack(f"<{blocks}Q", *range(first, first + blocks)), "little"))
    start += [ones * w for w in struct.unpack("<3I", number)]
    x = list(start)
    for a, b, c, d in 10 * ((0, 4, 8, 12), (1, 5, 9, 13), (2, 6, 10, 14), (3, 7, 11, 15), (0, 5, 10, 15), (1, 6, 11, 12), (2, 7, 8, 13), (3, 4, 9, 14)):
        for p, q, r, by in ((a, b, d, 16), (c, d, b, 12), (a, b, d, 8), (c, d, b, 7)):
            x[p] = x[p] + x[q] & mask
            turned = x[r] ^ x[p]
            x[r] = (turned << by | turned >> 32 - by) & mask
    stream = array("I", bytes(64 * blocks))
    for i, (word, begun) in enumerate(zip(x, start)):
        stream[i::16] = array("I", (word + begun & mask).to_bytes(8 * blocks, "little"))[::2]
    return (int.from_bytes(data, "little") ^ int.from_bytes(stream.tobytes()[: len(data)], "little")).to_bytes(len(data), "little")


def seal(key: bytes, number: bytes, body: bytes) -> bytes:
    """Poly1305, RFC 8439: sixteen bytes that only the key can give for this body."""
    once = chacha(key, number, bytes(32), 0)
    r, s = int.from_bytes(once[:16], "little") & 0x0FFFFFFC0FFFFFFC0FFFFFFC0FFFFFFF, int.from_bytes(once[16:], "little")
    whole = body + bytes(-len(body) % 16) + struct.pack("<QQ", 0, len(body))
    total = 0
    for i in range(0, len(whole), 16):
        total = (total + int.from_bytes(whole[i : i + 16], "little") + (1 << 128)) * r % (2**130 - 5)
    return (total + s & (1 << 128) - 1).to_bytes(16, "little")


def unseal(key: bytes, number: bytes, sealed: bytes) -> bytes | None:
    """What was sealed, or None if the key doesn't fit or a byte was changed."""
    body = sealed[:-16]
    if not hmac.compare_digest(seal(key, number, body), sealed[-16:]):
        return None
    return chacha(key, number, body, 1) if body else b""


def derive(secret: bytes, salt: bytes, use: bytes) -> bytes:
    return hmac.digest(hmac.digest(salt, secret, "sha256"), use + b"\1", "sha256")


def plain64(text: bytes) -> bytes:
    try:
        data = base64.b64decode(text + b"=" * (-len(text) % 4), validate=True)
    except ValueError:
        raise Shut(SHUT) from None
    if base64.b64encode(data).rstrip(b"=") != text:
        raise Shut(SHUT)
    return data


def secret(text: str) -> bytes:
    """The number in a key that is written AGE-SECRET-KEY-1..."""
    n = 0
    for sign in text.strip().lower().removeprefix("age-secret-key-1")[:-6]:
        n = n << 5 | "qpzry9x8gf2tvdw0s3jn54khce6mua7l".index(sign)
    return (n >> 4).to_bytes(32, "big")


def by_keys(stanzas, keys) -> bytes | None:
    shares = []
    for args, body in stanzas:
        if args[0] == b"X25519":
            if len(args) != 2 or len(body) != 32 or len(share := plain64(args[1])) != 32:
                raise Shut(SHUT)
            shares.append((share, body))
    for key in map(secret, keys):
        own = curve(key, b"\x09" + bytes(31))
        for share, body in shares:
            shared = curve(key, share)
            if not any(shared):
                raise Shut(SHUT)
            if found := unseal(derive(shared, share + own, VERSION + b"/X25519"), bytes(12), body):
                return found
    return None


def by_passphrase(stanzas, passphrase: str) -> bytes | None:
    args, body = stanzas[0]
    if args[0] != b"scrypt":
        return None
    if len(args) != 3 or len(body) != 32 or not re.fullmatch(rb"[1-9][0-9]{0,2}", args[2]) or int(args[2]) > 20 or len(salt := plain64(args[1])) != 16:
        raise Shut(SHUT)
    if not hasattr(hashlib, "scrypt"):
        raise SystemExit("This Python can't work with passphrases. Use the one from python.org.")
    n = 1 << int(args[2])
    key = hashlib.scrypt(passphrase.encode(), salt=VERSION + b"/scrypt" + salt, n=n, r=8, p=1, maxmem=min(2**31 - 1, 2048 * n + (1 << 20)), dklen=32)
    return unseal(key, bytes(12), body)


def unlocked(file, keys=(), passphrase: str | None = None):
    """Yields what is in a locked file, piece by piece."""
    header = b""

    def line() -> bytes:
        nonlocal header
        header += (text := file.readline(1 << 16))
        if not text.endswith(b"\n"):
            raise Shut(SHUT)
        return text[:-1]

    if line() != VERSION:
        raise Shut(SHUT)
    stanzas = []
    while (now := line()).startswith(b"-> "):
        args = now[3:].split(b" ")
        if any(not a or any(not 33 <= c <= 126 for c in a) for a in args):
            raise Shut(SHUT)
        body = b""
        while True:
            body += plain64(part := line())
            if len(part) > 64:
                raise Shut(SHUT)
            if len(part) < 64:
                break
        stanzas.append((args, body))
    if not stanzas or not now.startswith(b"--- ") or len(mark := plain64(now[4:])) != 32:
        raise Shut(SHUT)
    if len(stanzas) > 1 and any(args[0] == b"scrypt" for args, _ in stanzas):
        raise Shut(SHUT)
    key = by_keys(stanzas, keys) if passphrase is None else by_passphrase(stanzas, passphrase)
    if key is None:
        raise Shut("it was locked with something else")
    if not hmac.compare_digest(mark, hmac.digest(derive(key, b"", b"header"), header[: -len(now) - 1] + b"---", "sha256")):
        raise Shut("it was changed after it was locked")
    if len(nonce := file.read(16)) != 16:
        raise Shut(SHUT)
    key = derive(key, nonce, b"payload")
    count = 0
    while True:
        sealed = file.read(65536 + 16)
        if len(sealed) < 16 + bool(count):
            raise Shut("its end is missing")
        number = struct.pack(">xxxQ", count)
        piece = unseal(key, number + b"\0", sealed) if len(sealed) == 65536 + 16 else None
        last = piece is None
        if last and (piece := unseal(key, number + b"\1", sealed)) is None:
            raise Shut("it was changed or cut short after it was locked")
        yield piece
        if last:
            if file.read(1):
                raise Shut("something was added at its end")
            return
        count += 1


# Backups

def keys_beside(folder: Path) -> list:
    """What opens the locked files in [folder], from the key files that lie beside them."""
    files = sorted(folder.glob("aniki-*-key.age"))
    if not files:
        raise SystemExit(f"The files in {folder} are locked, and their key file is missing. Its name ends in -key.age. Aniki puts it beside the files again at the next backup.")
    given = os.environ.get("ANIKI_PASSPHRASE")
    known, keys = [given] if given else [], []
    for file in files:
        tried = 0
        while True:
            for words in known[tried:]:
                tried += 1
                try:
                    with open(file, "rb") as f:
                        keys += [k for k in b"".join(unlocked(f, passphrase=words)).decode().split() if k.startswith("AGE-SECRET-KEY-1")]
                    break
                except Shut as e:
                    print(f"{file.name}: {e}", file=sys.stderr)
            else:
                words = "" if given else getpass.getpass(f"Passphrase for {file.name}, or nothing to go on without it: ")
                if words:
                    known.append(words)
                    continue
            break
    if not keys:
        raise SystemExit("Without the passphrase the files stay shut.")
    return keys


def unpack_file(file: Path, keys, target: Path) -> None:
    """Writes the database that is in a backup file to [target]."""
    with open(file, "rb") as f, open(target, "wb") as out:
        gunzip = zlib.decompressobj(31)
        for part in unlocked(f, keys) if file.suffix == ".age" else iter(lambda: f.read(1 << 16), b""):
            out.write(gunzip.decompress(part))
        if not gunzip.eof:
            raise EOFError("its end is missing")


def open_one(file: Path, target: Path) -> None:
    if target.exists():
        raise SystemExit(f"{target} exists already")
    keys = keys_beside(file.absolute().parent) if file.suffix == ".age" else ()
    try:
        unpack_file(file, keys, target)
    except (OSError, EOFError, zlib.error, Shut) as e:
        target.unlink(missing_ok=True)
        raise SystemExit(f"{file} can't be opened: {e}") from None


def join(folder: Path, target: Path) -> int:
    """Puts backup files together and returns how many entries they hold. Each begins where the one before it ended."""
    # Android adds a number in brackets when a name is taken, for instance after a backup that was cut off.
    named = re.compile(r"aniki-(\w+)(?:-[a-z0-9]{4})?-\d{4}-\d\d-\d\d-(\d+)\.db(?:\.gz)?(?: \(\d+\))?\.(?:gz|age)")
    found = [(m[1], int(m[2]), p) for p in folder.iterdir() if (m := named.fullmatch(p.name))]
    if not found:
        raise SystemExit(f"no backup files in {folder}")
    if len({mark for mark, _, _ in found}) > 1:
        raise SystemExit(f"{folder} holds the files of more than one ledger. Move those with the same four signs after \"aniki-\" into a folder of their own.")
    if target.exists():
        raise SystemExit(f"{target} exists already")
    keys = keys_beside(folder) if any(p.suffix == ".age" for _, _, p in found) else ()
    out = None
    reached = 0
    with tempfile.TemporaryDirectory() as work:
        for _, first, piece in sorted(found, key=lambda f: (f[1], f[2].name)):
            plain = Path(work) / "piece.db"
            try:
                unpack_file(piece, keys, plain)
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
            except (OSError, EOFError, zlib.error, sqlite3.DatabaseError, Shut) as e:
                if out:
                    out.close()
                target.unlink(missing_ok=True)
                raise SystemExit(f"{piece.name} can't be used: {e}. Move it out of the folder to join the others without it.") from None
            if first > reached + 1:
                print(f"Missing: the file with the entries from {reached + 1} to {first - 1}", file=sys.stderr)
            reached = out.execute("SELECT max(id) FROM record").fetchone()[0]
    with out:
        # What was erased after some of the files were written came back with them.
        notes = out.execute("SELECT r.enc, r.body FROM record r JOIN stream s ON s.id = r.stream WHERE s.name = 'recorder.erased'").fetchall()
        for enc, body in notes:
            out.executemany("DELETE FROM record WHERE id BETWEEN ? AND ?", unpack(enc, body, 0)["numbers"])
        if notes:
            for step in RECOUNT:
                out.execute(step)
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
        case ["open", file, target]:
            open_one(Path(file), Path(target))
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
