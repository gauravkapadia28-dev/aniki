import asyncio, json, re, time, urllib.request, urllib.parse
import numpy as np
BASE = "https://openmeteo.s3.us-west-2.amazonaws.com/"
def get(path):
    with urllib.request.urlopen(BASE + path, timeout=60) as r: return r.read()
def keys(prefix):
    x = get(f"?list-type=2&prefix={prefix}").decode()
    return re.findall(r"<Key>([^<]+)</Key>.*?<Size>(\d+)</Size>", x)
for m in ("copernicus_era5", "cams_global"): print(m, keys(f"data/{m}/static/"))
cities = json.load(urllib.request.urlopen("https://raw.githubusercontent.com/nvkelso/natural-earth-vector/master/geojson/ne_10m_populated_places.geojson"))["features"]
cities = sorted((c["properties"] for c in cities), key=lambda p: -p["POP_MAX"])[:400]
print(len(cities), cities[-1]["POP_MAX"])
async def main():
    import s3fs
    from omfiles import OmFileReaderAsync, OmFileReader
    import fsspec
    fs = fsspec.filesystem("s3", anon=True, client_kwargs={"region_name": "us-west-2"})
    for m in ("copernicus_era5", "cams_global"):
        for k, s in keys(f"data/{m}/static/"):
            if k.endswith(".om"):
                r = OmFileReader.from_fsspec(fs, "openmeteo/" + k)
                v = r.read_array(...) if r.is_array else None
                print(k, s, r.shape, None if v is None else (float(np.nanmin(v)), float(np.nanmax(v)), int(np.isnan(v).sum()), v[tuple(n // 2 for n in v.shape)]))
    afs = fsspec.filesystem("s3", anon=True, asynchronous=True, client_kwargs={"region_name": "us-west-2"}, config_kwargs={"max_pool_connections": 200})
    await afs.set_session()
    for path, ny, nx in (("data/copernicus_era5/dew_point_2m/chunk_988.om", 721, 1440), ("data/cams_global/pm10/chunk_2300.om", 451, 900)):
        t = time.time()
        r = await OmFileReaderAsync.from_fsspec(afs, "openmeteo/" + path)
        print(path, r.shape, r.chunks, f"{time.time() - t:.2f} s to open")
        gate = asyncio.Semaphore(150)
        async def one(c):
            y, x = round((c["LATITUDE"] + 90) / 180 * (ny - 1)), round((c["LONGITUDE"] + 180) / 360 * nx) % nx
            async with gate: return await r.read_array((slice(y, y + 1), slice(x, x + 1), slice(0, r.shape[2])))
        t = time.time()
        got = await asyncio.gather(*map(one, cities), return_exceptions=True)
        bad = [g for g in got if isinstance(g, Exception)]
        print(len(got), "cities in", f"{time.time() - t:.1f} s", len(bad), "failed", bad[:2], [float(np.nanmean(g)) for g in got[:5] if not isinstance(g, Exception)])
asyncio.run(main())
