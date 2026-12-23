#!/usr/bin/env python3
"""
Makes the file with the weather and the air of many cities that comes inside the app (Y4). The phone fetches nothing:
everybody gets the whole file, and nobody learns which city is theirs.

  weather.py make weather.aniki          from the open archive, for the largest cities of the world
  weather.py show weather.aniki "City"   what the file says of one of them

Weather: ERA5 by the Copernicus Climate Change Service. Air: the forecasts of the Copernicus Atmosphere Monitoring
Service. Both as Open-Meteo.com lays them out for everybody, CC BY 4.0. Cities: Natural Earth, in the public domain.
"""
import argparse
import json
import math
import struct
import sys
import urllib.request
import zlib
from datetime import date, datetime, timedelta, timezone
from zoneinfo import ZoneInfo

MAGIC = b"ANIKI WEATHER 1\n"
SOURCES = [
    "Weather: ERA5 hourly data, Copernicus Climate Change Service. Neither the European Commission nor ECMWF is responsible for any use of it.",
    "Air: CAMS global atmospheric composition forecasts, Copernicus Atmosphere Monitoring Service.",
    "Both by way of Open-Meteo.com, CC BY 4.0. Summed up by the day for Aniki.",
    "Cities: Natural Earth.",
]
CITIES = "https://raw.githubusercontent.com/nvkelso/natural-earth-vector/master/geojson/ne_10m_populated_places.geojson"
BEGIN = date(2024, 1, 1)
HOUR = 3600

# Name, unit, how a byte stands for a number, the size of its steps, and where it begins. A byte of 0 says that nothing is known.
COLUMNS = [
    ("low", "°C", "even", 0.5, -65), ("high", "°C", "even", 0.5, -65), ("night", "°C", "even", 0.5, -65), ("dew_point", "°C", "even", 0.5, -65),
    ("rain", "mm", "square", 0.01, 0), ("rain_hours", "h", "even", 1, 0), ("pressure", "hPa", "even", 0.5, 925), ("pressure_range", "hPa", "even", 0.2, 0),
    ("gust", "m/s", "even", 0.4, 0), ("sun", "MJ/m²", "even", 0.15, 0), ("cloud", "%", "even", 0.5, 0),
    ("pm2_5", "µg/m³", "square", 0.02, 0), ("pm10", "µg/m³", "square", 0.03, 0), ("ozone", "µg/m³", "even", 2, 0), ("no2", "µg/m³", "square", 0.005, 0), ("uv", "", "even", 0.1, 0),
]


def to_byte(value, column) -> int:
    if value is None:
        return 0
    _, _, kind, step, begin = column
    x = (value - begin) / step
    return 1 + max(0, min(254, round(x if kind == "even" else math.sqrt(max(x, 0)))))


def of_byte(byte: int, column):
    if byte == 0:
        return None
    _, _, kind, step, begin = column
    x = byte - 1
    return begin + step * (x if kind == "even" else x * x)


# From hours to days


def hour_of(day: date, hour: int, zone) -> int:
    """The number of the first full hour since 1970 that begins at or after this time on the wall."""
    return math.ceil(datetime(day.year, day.month, day.day, hour, tzinfo=zone).timestamp() / HOUR)


def part(hours: list, first: int, a: int, b: int, share=0.85):
    """The known values from hour [a] up to [b], or None when too many are missing."""
    if a < first or b > first + len(hours):
        return None
    known = [v for v in hours[a - first:b - first] if v == v]
    return known if len(known) >= share * (b - a) else None


def mean(some):
    return None if some is None else sum(some) / len(some)


def of_day(day: date, zone) -> tuple:
    return hour_of(day, 0, zone), hour_of(day + timedelta(days=1), 0, zone)


def temperature(h, first, day, zone):
    a, b = of_day(day, zone)
    some = part(h, first, a, b)
    # The night before this day, whoever sleeps when.
    night = part(h, first, hour_of(day - timedelta(days=1), 22, zone), hour_of(day, 6, zone))
    return [None if some is None else min(some), None if some is None else max(some), mean(night)]


def rain(h, first, day, zone):
    some = part(h, first, *of_day(day, zone))
    return [None, None] if some is None else [sum(some), sum(v >= 0.1 for v in some)]


def pressure(h, first, day, zone):
    """The archive has it in pascals, and people read it in hundreds of them."""
    some = part(h, first, *of_day(day, zone))
    return [None, None] if some is None else [mean(some) / 100, (max(some) - min(some)) / 100]


def average(h, first, day, zone):
    return [mean(part(h, first, *of_day(day, zone)))]


def highest(h, first, day, zone):
    some = part(h, first, *of_day(day, zone))
    return [None if some is None else max(some)]


def sunshine(h, first, day, zone):
    some = part(h, first, *of_day(day, zone))
    return [None if some is None else sum(some) * HOUR / 1e6]


def cloud(h, first, day, zone):
    return [mean(part(h, first, hour_of(day, 6, zone), hour_of(day, 18, zone)))]


def eight_hours(h, first, day, zone):
    """The highest mean of eight hours in a row, by which ozone is judged."""
    a, b = of_day(day, zone)
    some = part(h, first, a, b)
    if some is None or len(some) < b - a:
        return [None]
    return [max(sum(some[i:i + 8]) / 8 for i in range(len(some) - 7))]


# How many columns come out of these. Out of the others it is one.
WIDE = {temperature: 3, rain: 2, pressure: 2}

# What is read of the archive, and which columns it fills, in their order.
READS = [
    ("copernicus_era5", "temperature_2m", temperature), ("copernicus_era5", "dew_point_2m", average), ("copernicus_era5", "precipitation", rain), ("copernicus_era5", "pressure_msl", pressure),
    ("copernicus_era5", "wind_gusts_10m", highest), ("copernicus_era5", "shortwave_radiation", sunshine), ("copernicus_era5", "cloud_cover", cloud),
    ("cams_global", "pm2_5", average), ("cams_global", "pm10", average), ("cams_global", "ozone", eight_hours), ("cams_global", "nitrogen_dioxide", average), ("cams_global", "uv_index", highest),
]


# The file


def pack(first: date, days: int, made: date, cities: list, table: list) -> bytes:
    """[cities] are name, country, latitude, longitude and zone; [table] has for each its columns, each a row of bytes, one for a day."""
    blocks, heads, at = [], [], 0
    for city, columns in zip(cities, table):
        # One day is much like the one before it, so the differences press together better.
        plain = b"".join(bytes((c[i] - (c[i - 1] if i else 0)) & 255 for i in range(days)) for c in columns)
        block = zlib.compress(plain, 9)
        heads.append([*city, at, len(block)])
        blocks.append(block)
        at += len(block)
    epoch = date(1970, 1, 1)
    head = zlib.compress(json.dumps({
        "first": (first - epoch).days, "days": days, "made": (made - epoch).days, "columns": COLUMNS, "cities": heads, "sources": SOURCES,
    }, ensure_ascii=False, separators=(",", ":")).encode(), 9)
    return MAGIC + struct.pack(">L", len(head)) + head + b"".join(blocks)


def unpack(data: bytes) -> tuple:
    if not data.startswith(MAGIC):
        raise ValueError("this isn't a file with weather")
    n = struct.unpack(">L", data[len(MAGIC):len(MAGIC) + 4])[0]
    begin = len(MAGIC) + 4 + n
    head = json.loads(zlib.decompress(data[len(MAGIC) + 4:begin]))
    table = []
    for *_, at, length in head["cities"]:
        plain, days = zlib.decompress(data[begin + at:begin + at + length]), head["days"]
        columns = []
        for c in range(len(head["columns"])):
            row, last = bytearray(), 0
            for d in plain[c * days:(c + 1) * days]:
                last = (last + d) & 255
                row.append(last)
            columns.append(bytes(row))
        table.append(columns)
    return head, table


# Where it comes from


def far(a: tuple, b: tuple) -> float:
    """Kilometres between two places."""
    p, q = math.radians(a[0]), math.radians(b[0])
    h = math.sin((q - p) / 2) ** 2 + math.cos(p) * math.cos(q) * math.sin(math.radians(b[1] - a[1]) / 2) ** 2
    return 2 * 6371 * math.asin(math.sqrt(min(h, 1)))


def largest(places: list, many: int, apart=60.0) -> list:
    """The [many] largest cities, without those that lie beside a larger one. Their weather is the same."""
    chosen = []
    for p in sorted(places, key=lambda p: -p["POP_MAX"]):
        here = (p["LATITUDE"], p["LONGITUDE"])
        if all(far(here, (c[2], c[3])) >= apart for c in chosen):
            try:
                ZoneInfo(p["TIMEZONE"])
            except Exception:
                continue
            chosen.append([p["NAME"], p["ADM0NAME"], round(here[0], 3), round(here[1], 3), p["TIMEZONE"]])
        if len(chosen) == many:
            break
    return chosen


def spots(cities: list, ny: int, nx: int, ground=None) -> list:
    """The cell of the grid for each city: the nearest, and the nearest on land where it is known what is land."""
    out = []
    for _, _, latitude, longitude, *_ in cities:
        y, x = (latitude + 90) / 180 * (ny - 1), (longitude + 180) / 360 * nx
        near = sorted((((j - y) ** 2 + (i - x) ** 2, j, i % nx) for j in range(round(y) - 1, round(y) + 2) for i in range(round(x) - 1, round(x) + 2) if 0 <= j < ny))
        land = [n for n in near if ground is not None and ground[n[1]][n[2]] > -999]
        out.append((land or near)[0][1:])
    return out


async def fetch(cities: list, first: int, last: int):
    """Goes through [READS] and hands out, for each, all hours from [first] up to [last] for every city."""
    import asyncio

    import fsspec
    import numpy as np
    from omfiles import OmFileReader, OmFileReaderAsync

    where = {"client_kwargs": {"region_name": "us-west-2"}, "anon": True}
    ground = OmFileReader.from_fsspec(fsspec.filesystem("s3", **where), "openmeteo/data/copernicus_era5/static/HSURF.om").read_array(...)
    fs = fsspec.filesystem("s3", asynchronous=True, config_kwargs={"max_pool_connections": 250}, **where)
    session = await fs.set_session()
    gate = asyncio.Semaphore(200)

    async def piece(model: str, name: str, n: int, all_hours):
        path = f"openmeteo/data/{model}/{name}/chunk_{n}.om"
        for tries in range(4):
            try:
                reader = await OmFileReaderAsync.from_fsspec(fs, path)
                break
            except FileNotFoundError:
                print(f"  {path} isn't there", flush=True)
                return
            except Exception as e:
                if tries == 3:
                    raise
                print(f"  once more for {path}: {type(e).__name__} {e}", flush=True)
                await asyncio.sleep(2 ** tries)
        ny, nx, long = reader.shape
        here = spots(cities, ny, nx, ground if model == "copernicus_era5" else None)

        async def one(c: int):
            y, x = here[c]
            for tries in range(4):
                try:
                    async with gate:
                        got = await reader.read_array((slice(y, y + 1), slice(x, x + 1), slice(0, long)))
                    break
                except Exception:
                    if tries == 3:
                        raise
                    await asyncio.sleep(2 ** tries)
            a, b = max(n * long, first), min((n + 1) * long, last)
            all_hours[c, a - first:b - first] = got.reshape(-1)[a - n * long:b - n * long]

        await asyncio.gather(*map(one, range(len(cities))))

    for model, name, _ in READS:
        long = json.loads(urllib.request.urlopen(f"https://openmeteo.s3.us-west-2.amazonaws.com/data/{model}/static/meta.json", timeout=60).read())["chunk_time_length"]
        hours = np.full((len(cities), last - first), np.nan, np.float32)
        todo = list(range(first // long, (last - 1) // long + 1))
        for i in range(0, len(todo), 8):
            await asyncio.gather(*(piece(model, name, n, hours) for n in todo[i:i + 8]))
        yield hours
    await session.close()


async def make(many: int, begin: date, end: date) -> bytes:
    cities = largest([f["properties"] for f in json.load(urllib.request.urlopen(CITIES, timeout=120))["features"]], many)
    zones = [ZoneInfo(c[4]) for c in cities]
    days = [begin + timedelta(days=i) for i in range((end - begin).days + 1)]
    first = hour_of(begin - timedelta(days=2), 0, timezone.utc)
    last = hour_of(end + timedelta(days=2), 0, timezone.utc)
    table = [[] for _ in cities]
    reads = iter(READS)
    at = 0
    async for hours in fetch(cities, first, last):
        model, name, sums = next(reads)
        wide = WIDE.get(sums, 1)
        for c, row in enumerate(hours):
            some = row.tolist()
            columns = [bytearray() for _ in range(wide)]
            for day in days:
                for column, value, spec in zip(columns, sums(some, first, day, zones[c]), COLUMNS[at:at + wide]):
                    column.append(to_byte(value, spec))
            table[c] += map(bytes, columns)
        at += wide
        print(f"{model} {name} is done", flush=True)
    return pack(begin, len(days), datetime.now(timezone.utc).date(), cities, table)


def odd(data: bytes) -> list:
    """What can't be right about a file."""
    head, table = unpack(data)
    n, out = head["days"], []
    for city, columns in zip(head["cities"], table):
        for spec, column in zip(COLUMNS, columns):
            # The last days come in later.
            missing = column[:-10].count(0)
            if missing > n * 0.05:
                out.append(f"{city[0]}: {missing} days without {spec[0]}")
            # A number in another unit than the one thought of ends at one of the ends.
            edge = column.count(255) + (column.count(1) if spec[2] == "even" and spec[4] else 0)
            if edge > n * 0.02:
                out.append(f"{city[0]}: {edge} days at the end of what {spec[0]} can be")
        low, high = columns[0], columns[1]
        if any(a > b for a, b in zip(low, high) if a and b):
            out.append(f"{city[0]}: a low above the high")
    # Somewhere it is winter and somewhere summer.
    highs = [of_byte(c[1][n // 2], COLUMNS[1]) for c in table if c[1][n // 2]]
    if len(highs) < len(table) * 0.95 or max(highs) - min(highs) < 10 or not -30 < sum(highs) / len(highs) < 45:
        out.append(f"the highs of one day are strange: {sorted(highs)[:3]} to {sorted(highs)[-3:]}")
    return out


def main() -> int:
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("do", choices=["make", "show"])
    p.add_argument("file")
    p.add_argument("city", nargs="?")
    p.add_argument("--cities", type=int, default=400)
    p.add_argument("--begin", type=date.fromisoformat, default=BEGIN)
    a = p.parse_args()
    if a.do == "make":
        import asyncio

        data = asyncio.run(make(a.cities, a.begin, datetime.now(timezone.utc).date() - timedelta(days=1)))
        wrong = odd(data)
        print(f"{len(data) / 1e6:.1f} MB, {len(wrong)} oddities", *wrong[:20], sep="\n  ")
        if len(wrong) > a.cities * 0.05:
            return 1
        with open(a.file, "wb") as f:
            f.write(data)
        return 0
    head, table = unpack(open(a.file, "rb").read())
    print(f"{len(head['cities'])} cities, {head['days']} days from {date(1970, 1, 1) + timedelta(days=head['first'])}")
    for city, columns in zip(head["cities"], table):
        if a.city and a.city.lower() in city[0].lower():
            print(city[:5])
            for i in range(max(0, head["days"] - 20), head["days"]):
                print(date(1970, 1, 1) + timedelta(days=head["first"] + i), {s[0]: None if c[i] == 0 else round(of_byte(c[i], s), 1) for s, c in zip(COLUMNS, columns)})
    return 0


if __name__ == "__main__":
    sys.exit(main())
