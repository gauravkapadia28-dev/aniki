"""Tests of the reader. Run with: python3 -m unittest discover tools"""
import base64
import contextlib
import gzip
import hashlib
import hmac
import io
import json
import os
import sqlite3
import struct
import tempfile
import unittest
import zipfile
import zlib
from pathlib import Path
from unittest import mock

import ledger

NOON = 1_797_908_400_000

# The tables as the app makes them, without the triggers. See store/.../Schema.kt.
SCHEMA = """
CREATE TABLE meta(name TEXT PRIMARY KEY, value TEXT NOT NULL) WITHOUT ROWID;
CREATE TABLE device(id INTEGER PRIMARY KEY, uid TEXT NOT NULL UNIQUE, kind TEXT NOT NULL, label TEXT NOT NULL, first_seen INTEGER NOT NULL);
CREATE TABLE life(id INTEGER PRIMARY KEY, device INTEGER NOT NULL, origin INTEGER, started INTEGER NOT NULL, alive INTEGER NOT NULL, app TEXT NOT NULL, reason TEXT NOT NULL, ended TEXT, UNIQUE(device, origin));
CREATE TABLE stream(id INTEGER PRIMARY KEY, name TEXT NOT NULL UNIQUE, kind TEXT NOT NULL, columns TEXT NOT NULL, about TEXT NOT NULL);
CREATE TABLE record(id INTEGER PRIMARY KEY AUTOINCREMENT, device INTEGER NOT NULL, origin INTEGER, stream INTEGER NOT NULL, t0 INTEGER NOT NULL, t1 INTEGER NOT NULL, zone INTEGER NOT NULL, n INTEGER NOT NULL, enc INTEGER NOT NULL, body BLOB NOT NULL, key TEXT, seen INTEGER NOT NULL, read INTEGER, UNIQUE(device, origin), UNIQUE(stream, key));
CREATE TABLE read(id INTEGER PRIMARY KEY AUTOINCREMENT, device INTEGER NOT NULL, source TEXT NOT NULL, door TEXT NOT NULL, rights TEXT, about TEXT, t0 INTEGER NOT NULL, t1 INTEGER NOT NULL, seen INTEGER NOT NULL, kept INTEGER NOT NULL, first INTEGER, last INTEGER, trouble TEXT);
CREATE TABLE tally(device INTEGER NOT NULL, stream INTEGER NOT NULL, day INTEGER NOT NULL, records INTEGER NOT NULL, samples INTEGER NOT NULL, bytes INTEGER NOT NULL, last INTEGER NOT NULL, PRIMARY KEY(device, stream, day)) WITHOUT ROWID;
CREATE TABLE mark(name TEXT PRIMARY KEY, value TEXT NOT NULL) WITHOUT ROWID;
"""


class Format(unittest.TestCase):
    def test_reads_what_the_app_writes(self):
        # The same bytes as in core/.../FormatTest.kt.
        times, (first, second) = ledger.series(bytes.fromhex("01000200020400d00f13e40fd10f00c801dd01329701009313"), NOON)
        self.assertEqual(times, [NOON, NOON + 1000, NOON + 990, NOON + 2000])
        self.assertEqual(first, [1000, None, 900, 1010])
        self.assertEqual(second, [-0.25, 0.5, None, 12.75])

    def test_reads_a_compressed_series(self):
        body = bytes.fromhex("0101789c6364fcc2cc70817f148ec25138bce1464e5130a818a5460e0500aaa0f8d4")
        times, (rate,) = ledger.series(body, NOON)
        self.assertEqual(len(times), 500)
        self.assertEqual(times[-1], NOON + 499_000)
        self.assertEqual(rate[:8], [60, 61, 62, 63, 64, 65, 66, 60])

    def test_refuses_damage(self):
        for body in ("", "0200", "01000200", "01000200020400d00f13e4"):
            with self.assertRaises(ledger.Damaged):
                ledger.series(bytes.fromhex(body), NOON)


# A key for tests. It opens nothing else.
KEY = "AGE-SECRET-KEY-1EGTZVFFV20835NWYV6270LXYVK2VKNX2MMDKWYKLMGR48UAWX40Q2P2LM0"


def lock(data: bytes, key: str | None = None, passphrase: str | None = None) -> bytes:
    """Locks a file as the app does, with numbers that aren't secret at all."""
    b64 = lambda b: base64.b64encode(b).rstrip(b"=")
    sealed = lambda k, number, plain: (body := ledger.chacha(k, number, plain, 1) if plain else b"") + ledger.seal(k, number, body)
    own, once, salt = b"file key of test", b"\5" * 32, b"\6" * 16
    if key:
        theirs, share = ledger.curve(ledger.secret(key), b"\x09" + bytes(31)), ledger.curve(once, b"\x09" + bytes(31))
        way, wrap = b"X25519 " + b64(share), ledger.derive(ledger.curve(once, theirs), share + theirs, ledger.VERSION + b"/X25519")
    else:
        way, wrap = b"scrypt " + b64(salt) + b" 10", hashlib.scrypt(passphrase.encode(), salt=ledger.VERSION + b"/scrypt" + salt, n=1024, r=8, p=1, dklen=32)
    head = ledger.VERSION + b"\n-> " + way + b"\n" + b64(sealed(wrap, bytes(12), own)) + b"\n---"
    out = head + b" " + b64(hmac.digest(ledger.derive(own, b"", b"header"), head, "sha256")) + b"\n" + salt
    pieces = [data[i : i + 65536] for i in range(0, len(data), 65536)] or [b""]
    for i, piece in enumerate(pieces):
        out += sealed(ledger.derive(own, salt, b"payload"), struct.pack(">xxxQB", i, i == len(pieces) - 1), piece)
    return out


class Locked(unittest.TestCase):
    def test_the_published_test_files_open_or_stay_shut_as_they_should(self):
        # From the makers of the format, https://github.com/C2SP/CCTV, for free use. The app is tested with the same ones.
        vectors = Path(__file__).resolve().parents[1] / "core/src/test/resources/age-vectors.zip"
        with zipfile.ZipFile(vectors) as files:
            self.assertEqual(len(files.namelist()), 92)
            for name in files.namelist():
                head, body = files.read(name).split(b"\n\n", 1)
                said = {}
                for line in head.decode().splitlines():
                    said.setdefault(line.split(": ", 1)[0], []).append(line.split(": ", 1)[1])
                out, opened = b"", True
                try:
                    for piece in ledger.unlocked(io.BytesIO(zlib.decompress(body) if "compressed" in said else body), said.get("identity", ()), said.get("passphrase", [None])[0]):
                        out += piece
                except ledger.Shut:
                    opened = False
                self.assertEqual(opened, said["expect"] == ["success"], name)
                if "payload" in said:
                    self.assertEqual(hashlib.sha256(out).hexdigest(), said["payload"][0], name)

    def test_long_files_come_back_whole(self):
        for size in (0, 1, 65535, 65536, 65537, 200_000):
            data = hashlib.shake_128(b"any").digest(size)
            self.assertEqual(b"".join(ledger.unlocked(io.BytesIO(lock(data, KEY)), [KEY])), data, size)


class Pieces(unittest.TestCase):
    def setUp(self):
        self.work = tempfile.TemporaryDirectory()
        self.folder = Path(self.work.name)

    def tearDown(self):
        self.work.cleanup()

    def ledger(self, name, rows, streams=("phone.screen",), alive=NOON, seen=3):
        path = self.folder / name
        db = sqlite3.connect(path)
        db.executescript(SCHEMA)
        db.execute("INSERT INTO device VALUES(1, 'abc', 'phone', 'Test phone', ?)", (NOON,))
        db.execute("INSERT INTO life VALUES(1, 1, NULL, ?, ?, '0.1', 'started', NULL)", (NOON, alive))
        for i, s in enumerate(streams, 1):
            db.execute("INSERT INTO stream VALUES(?, ?, 'event', '', '')", (i, s))
        db.execute("INSERT INTO read VALUES(1, 1, 'screen', 'screen', NULL, NULL, ?, ?, ?, 1, 1, 1, NULL)", (NOON, NOON + 60_000, seen))
        for i, stream in rows:
            db.execute("INSERT INTO record VALUES(?, 1, NULL, ?, ?, ?, 570, 1, 0, ?, NULL, ?, ?)", (i, stream, NOON + i, NOON + i, b'{"is":"on"}', NOON, 1 if stream == 1 else None))
        db.commit()
        db.close()
        return path

    def test_joins_the_nights_into_one(self):
        whole = self.ledger("whole.db", [(i, 1 + (i > 12)) for i in range(1, 16)], ("phone.screen", "phone.power"), NOON + 9)
        # Ten comes before two in the alphabet, but not in the ledger.
        for start, end, streams, alive in ((1, 2, 1, NOON), (3, 9, 1, NOON + 5), (10, 15, 2, NOON + 9)):
            piece = self.ledger("piece.db", [(i, 1 + (i > 12)) for i in range(start, end + 1)], ("phone.screen", "phone.power")[:streams], alive, seen=start)
            with gzip.open(self.folder / f"aniki-3f2a-2026-12-22-{start}.db.gz", "wb") as f:
                f.write(piece.read_bytes())
            piece.unlink()
        joined = self.folder / "joined.db"
        self.assertEqual(ledger.join(self.folder, joined), 15)
        with contextlib.redirect_stdout(io.StringIO()) as said:
            self.assertEqual(ledger.main(["same", str(whole), str(joined)]), 0)
        self.assertIn("15 and 15 entries", said.getvalue())
        self.assertEqual(sqlite3.connect(joined).execute("SELECT alive FROM life").fetchall(), [(NOON + 9,)])
        self.assertEqual(sqlite3.connect(joined).execute("SELECT seen FROM read").fetchall(), [(10,)], "the line that went on counting is there once, as it stood last")

    def pieces(self, *made):
        """Files of a backup: the name's end, the entries from and to, and how far the recorder had come by then."""
        for name, start, end, alive in made:
            piece = self.ledger("piece.db", [(i, 1) for i in range(start, end + 1)], alive=NOON + alive, seen=3 + alive)
            with gzip.open(self.folder / f"aniki-3f2a-{name}", "wb") as f:
                f.write(piece.read_bytes())
            piece.unlink()

    def test_the_order_of_the_files_does_not_matter(self):
        # A second set of files began anew, on a day when the first set was already long.
        self.pieces(("2026-12-22-1.db.gz", 1, 4, 1), ("2026-12-23-5.db.gz", 5, 6, 2), ("2026-12-24-1.db (1).gz", 1, 9, 4), ("2026-12-23-1.db.gz", 1, 7, 3))
        joined = self.folder / "joined.db"
        with contextlib.redirect_stderr(io.StringIO()) as said:
            self.assertEqual(ledger.join(self.folder, joined), 9)
        self.assertEqual(said.getvalue(), "")
        db = sqlite3.connect(joined)
        self.assertEqual(db.execute("SELECT alive FROM life").fetchall(), [(NOON + 4,)])
        self.assertEqual(db.execute("SELECT seen FROM read").fetchall(), [(7,)], "what counts up is taken where it stood last")

    def test_what_was_erased_does_not_come_back(self):
        # Erased after the first two files were written. The third begins anew, and comes before the second when they are joined.
        note = json.dumps({"entries": 2, "numbers": [[2, 2], [5, 5]], "not_again": "", "files": []}).encode()
        for name, rows in (("2026-12-22-1", (1, 2, 3, 4)), ("2026-12-23-5", (5, 6)), ("2026-12-24-1", (1, 3, 4, 6, 7))):
            piece = self.ledger("piece.db", [(i, 1 + (i == 7)) for i in rows], ("phone.screen", "recorder.erased"))
            db = sqlite3.connect(piece)
            db.execute("UPDATE record SET body = ? WHERE stream = 2", (note,))
            db.commit()
            db.close()
            with gzip.open(self.folder / f"aniki-3f2a-{name}.db.gz", "wb") as f:
                f.write(piece.read_bytes())
            piece.unlink()
        joined = self.folder / "joined.db"
        self.assertEqual(ledger.join(self.folder, joined), 5)
        self.assertEqual([i for i, in sqlite3.connect(joined).execute("SELECT id FROM record ORDER BY id")], [1, 3, 4, 6, 7])

    def test_says_when_a_file_is_missing(self):
        self.pieces(("2026-12-22-1.db.gz", 1, 4, 1), ("2026-12-24-8.db.gz", 8, 9, 3))
        # Half a file has another name and is left alone.
        (self.folder / "aniki-3f2a-2026-12-25-10.db.gz.part").write_bytes(b"half")
        with contextlib.redirect_stderr(io.StringIO()) as said:
            self.assertEqual(ledger.join(self.folder, self.folder / "joined.db"), 6)
        self.assertEqual(said.getvalue(), "Missing: the file with the entries from 5 to 7\n")

    def test_names_a_damaged_file(self):
        self.pieces(("2026-12-22-1.db.gz", 1, 40, 1), ("2026-12-23-41.db.gz", 41, 80, 2))
        second = self.folder / "aniki-3f2a-2026-12-23-41.db.gz"
        second.write_bytes(second.read_bytes()[:-200])
        with self.assertRaises(SystemExit) as why:
            ledger.join(self.folder, self.folder / "joined.db")
        self.assertIn("aniki-3f2a-2026-12-23-41.db.gz can't be used: its end is missing", str(why.exception))
        self.assertFalse((self.folder / "joined.db").exists(), "nothing half joined stays behind")

    def test_does_not_mix_two_ledgers(self):
        for mark in ("3f2a", "9c1e"):
            (self.folder / f"aniki-{mark}-2026-12-22-1.db.gz").write_bytes(b"")
        with self.assertRaises(SystemExit):
            ledger.join(self.folder, self.folder / "joined.db")

    def test_opens_locked_files_with_the_passphrase(self):
        self.pieces(("2026-12-22-1.db.gz", 1, 4, 1), ("2026-12-23-5.db.gz", 5, 9, 2))
        plain = self.folder / "aniki-3f2a-2026-12-23-5.db.gz"
        locked = self.folder / "aniki-3f2a-q8xz-2026-12-23-5.db.gz.age"
        locked.write_bytes(lock(plain.read_bytes(), KEY))
        plain.unlink()
        joined = self.folder / "joined.db"
        with self.assertRaises(SystemExit) as why:
            ledger.join(self.folder, joined)
        self.assertIn("key file is missing", str(why.exception))
        (self.folder / "aniki-3f2a-q8xz-key.age").write_bytes(lock(f"# a word before it\n{KEY}\n".encode(), passphrase="four words by chance"))
        self.assertNotIn(KEY[20:].encode(), (self.folder / "aniki-3f2a-q8xz-key.age").read_bytes())
        with mock.patch("getpass.getpass", side_effect=["three words", "four words by chance"]) as asked, contextlib.redirect_stderr(io.StringIO()) as said:
            self.assertEqual(ledger.join(self.folder, joined), 9)
        self.assertEqual(asked.call_count, 2)
        self.assertEqual(said.getvalue(), "aniki-3f2a-q8xz-key.age: it was locked with something else\n")
        # One file by itself, and with the passphrase given beforehand.
        with mock.patch.dict(os.environ, ANIKI_PASSPHRASE="four words by chance"):
            ledger.main(["open", str(locked), str(self.folder / "one.db")])
        self.assertEqual(sqlite3.connect(self.folder / "one.db").execute("SELECT min(id), max(id) FROM record").fetchone(), (5, 9))
        for no in ({"ANIKI_PASSPHRASE": "wrong"}, {}):
            with mock.patch.dict(os.environ, no), mock.patch("getpass.getpass", return_value=""), contextlib.redirect_stderr(io.StringIO()):
                with self.assertRaises(SystemExit) as why:
                    ledger.join(self.folder, self.folder / "again.db")
            self.assertIn("stay shut", str(why.exception))

    def test_a_locked_file_that_was_changed_is_refused(self):
        self.pieces(("2026-12-22-1.db.gz", 1, 4, 1))
        plain = self.folder / "aniki-3f2a-2026-12-22-1.db.gz"
        locked = bytearray(lock(plain.read_bytes(), KEY))
        locked[-30] ^= 1
        (self.folder / f"{plain.name}.age").write_bytes(locked)
        plain.unlink()
        (self.folder / "aniki-3f2a-q8xz-key.age").write_bytes(lock(KEY.encode(), passphrase="words"))
        with mock.patch.dict(os.environ, ANIKI_PASSPHRASE="words"), self.assertRaises(SystemExit) as why:
            ledger.join(self.folder, self.folder / "joined.db")
        self.assertIn("changed or cut short", str(why.exception))

    def test_notices_a_difference(self):
        one = self.ledger("one.db", [(1, 1), (2, 1)])
        two = self.ledger("two.db", [(1, 1), (3, 1)])
        with contextlib.redirect_stdout(io.StringIO()):
            self.assertEqual(ledger.main(["same", str(one), str(two)]), 1)

    def test_finds_the_way_back_to_the_source(self):
        path = self.ledger("one.db", [(1, 1), (2, 2)], ("phone.screen", "recorder.note"))
        with contextlib.redirect_stdout(io.StringIO()) as said:
            ledger.main(["trace", str(path), "1"])
            ledger.main(["trace", str(path), "2"])
            ledger.main(["reads", str(path)])
            ledger.main(["reads", str(path), "light"])
        lines = said.getvalue().splitlines()
        self.assertEqual(lines[0], "Entry 1 of phone.screen, for 2026-12-22 12:30:00.001+09:30")
        self.assertEqual(lines[3], "Brought by read 1: 2026-12-22 03:00:00 UTC to 2026-12-22 03:01:00 UTC, screen through screen: looked at 3, kept 1")
        self.assertIn("own words about itself", lines[7])
        self.assertEqual(lines[8:], [lines[3].removeprefix("Brought by read ")], "and nothing was read by the source light")
        with self.assertRaises(SystemExit):
            ledger.main(["trace", str(path), "3"])

    def test_writes_tables_anyone_can_open(self):
        path = self.ledger("one.db", [(1, 1)])
        with contextlib.redirect_stdout(io.StringIO()):
            ledger.main(["csv", str(path), str(self.folder / "out")])
            ledger.main(["list", str(path)])
        self.assertEqual((self.folder / "out" / "phone.screen.csv").read_text().splitlines()[1].split(",")[:4], ["Test phone", str(NOON + 1), str(NOON + 1), "2026-12-22 12:30:00.001+09:30"])


if __name__ == "__main__":
    unittest.main()
