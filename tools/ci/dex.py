"""Takes a finished app apart: which class of it uses which parts of Android, and which words it holds.

Reads the format described at https://source.android.com/docs/core/runtime/dex-format, and nothing it doesn't need.
"""
import struct
import zipfile
from collections import defaultdict

# How many units of two bytes an instruction takes, by its number.
UNITS = [1] * 256
for numbers, units in (
    ((0x02, 0x05, 0x08, 0x13, 0x15, 0x16, 0x19, 0x1A, 0x1C, 0x1F, 0x20, 0x22, 0x23, 0x29, 0xFE, 0xFF), 2),
    ((0x03, 0x06, 0x09, 0x14, 0x17, 0x1B, 0x24, 0x25, 0x26, 0x2A, 0x2B, 0x2C, 0xFC, 0xFD), 3),
    ((0xFA, 0xFB), 4), ((0x18,), 5),
    (range(0x2D, 0x3E), 2), (range(0x44, 0x6E), 2), (range(0x6E, 0x73), 3), (range(0x74, 0x79), 3),
    (range(0x90, 0xB0), 2), (range(0xD0, 0xE3), 2),
):
    for number in numbers:
        UNITS[number] = units

FIELDS, CALLS, TYPES = range(0x52, 0x6E), {*range(0x6E, 0x73), *range(0x74, 0x79), 0xFA, 0xFB}, {0x1C, 0x1F, 0x20, 0x22, 0x23}


def name(descriptor: str) -> str:
    """Landroid/os/Build; becomes android/os/Build, and an array what it is made of."""
    descriptor = descriptor.lstrip("[")
    return descriptor[1:-1] if descriptor.startswith("L") else descriptor


class Dex:
    def __init__(self, data: bytes):
        if data[:4] != b"dex\n":
            raise ValueError("not a dex file")
        self.data = data
        sizes = struct.unpack_from("<14I", data, 56)
        (n_strings, at_strings, n_types, at_types, _, _, n_fields, at_fields, n_methods, at_methods, self.n_classes, self.at_classes) = sizes[:12]
        self.strings = [self.text(offset) for (offset,) in struct.iter_unpack("<I", data[at_strings:at_strings + 4 * n_strings])]
        self.types = [name(self.strings[i]) for (i,) in struct.iter_unpack("<I", data[at_types:at_types + 4 * n_types])]
        self.fields = [f"{self.types[owner]}.{self.strings[called]}" for owner, _, called in struct.iter_unpack("<HHI", data[at_fields:at_fields + 8 * n_fields])]
        self.methods = [f"{self.types[owner]}.{self.strings[called]}" for owner, _, called in struct.iter_unpack("<HHI", data[at_methods:at_methods + 8 * n_methods])]

    def number(self, at: int):
        """A number of seven bits a byte, and where the next thing begins."""
        value = shift = 0
        while True:
            byte = self.data[at]
            at += 1
            value |= (byte & 0x7F) << shift
            if byte < 0x80:
                return value, at
            shift += 7

    def text(self, at: int) -> str:
        _, at = self.number(at)
        return self.data[at:self.data.index(b"\0", at)].decode("utf-8", "replace")

    def classes(self):
        """Yields each class with its parent, the names of its own fields and methods, what its code uses, and the words in it."""
        for i in range(self.n_classes):
            kind, _, above, at_interfaces, _, _, at_members, at_values = struct.unpack_from("<8I", self.data, self.at_classes + 32 * i)
            parent = self.types[above] if above != 0xFFFFFFFF else None
            uses = {parent} if parent else set()
            own = set()
            if at_interfaces:
                (count,) = struct.unpack_from("<I", self.data, at_interfaces)
                uses |= {self.types[t] for t in struct.unpack_from(f"<{count}H", self.data, at_interfaces + 4)}
            words = set()
            for member, code in self.members(at_members) if at_members else ():
                own.add(member.rsplit(".", 1)[1])
                if code:
                    self.read(code, uses, words)
            if at_values:
                self.values(at_values, words)
            yield self.types[kind], parent, own, uses, words

    def members(self, at: int):
        """Yields each field and method of a class, and where the code of a method lies, which is 0 where it has none."""
        counts = []
        for _ in range(4):
            count, at = self.number(at)
            counts.append(count)
        for group in counts[:2]:
            field = 0
            for _ in range(group):
                step, at = self.number(at)
                _, at = self.number(at)
                field += step
                yield self.fields[field], 0
        for group in counts[2:]:
            method = 0
            for _ in range(group):
                step, at = self.number(at)
                _, at = self.number(at)
                code, at = self.number(at)
                method += step
                yield self.methods[method], code

    def read(self, at: int, uses: set, words: set) -> None:
        (size,) = struct.unpack_from("<I", self.data, at + 12)
        code = struct.unpack_from(f"<{size}H", self.data, at + 16)
        i = 0
        while i < size:
            unit = code[i]
            what = unit & 0xFF
            if what == 0 and unit:  # tables that lie among the instructions
                if unit == 0x0100:
                    i += code[i + 1] * 2 + 4
                elif unit == 0x0200:
                    i += code[i + 1] * 4 + 2
                elif unit == 0x0300:
                    i += (code[i + 1] * (code[i + 2] | code[i + 3] << 16) + 1) // 2 + 4
                else:
                    raise ValueError(f"unknown table {unit:#x}")
                continue
            if what in CALLS:
                uses.add(self.methods[code[i + 1]])
            elif what in FIELDS:
                uses.add(self.fields[code[i + 1]])
            elif what in TYPES:
                uses.add(self.types[code[i + 1]])
            elif what == 0x1A:
                words.add(self.strings[code[i + 1]])
            elif what == 0x1B:
                words.add(self.strings[code[i + 1] | code[i + 2] << 16])
            i += UNITS[what]
        if i != size:
            raise ValueError("the code was not read as it was written")

    def values(self, at: int, words: set) -> None:
        """The constants of a class, as far as they are words. Stops at the first kind it doesn't know."""
        count, at = self.number(at)
        for _ in range(count):
            head = self.data[at]
            kind, extra = head & 0x1F, head >> 5
            at += 1
            if kind in (0x1E, 0x1F):
                continue
            if kind in (0x1C, 0x1D):
                return
            if kind == 0x17:
                words.add(self.strings[int.from_bytes(self.data[at:at + extra + 1], "little")])
            at += extra + 1


class Parts:
    """A finished app, class by class."""

    def __init__(self):
        self.parents, self.own, self.uses, self.words = {}, defaultdict(set), defaultdict(set), defaultdict(set)

    def add(self, kind, parent, own, uses, words) -> None:
        self.parents[kind] = parent
        self.own[kind] |= own
        self.uses[kind] |= uses
        self.words[kind] |= words

    def origin(self, use: str) -> str:
        """A call that a class inherits is written down under the name of the class. This finds whose it is."""
        owner, dot, member = use.partition(".")
        while dot and owner in self.parents and member not in self.own[owner] and self.parents[owner]:
            owner = self.parents[owner]
        return owner + dot + member


def take_apart(apk) -> Parts:
    parts = Parts()
    with zipfile.ZipFile(apk) as packed:
        for part in packed.namelist():
            if part.startswith("classes") and part.endswith(".dex"):
                for found in Dex(packed.read(part)).classes():
                    parts.add(*found)
    return parts
