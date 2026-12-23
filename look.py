import json, re, time, urllib.request
BASE = "https://openmeteo.s3.us-west-2.amazonaws.com/"
def get(path):
    with urllib.request.urlopen(BASE + path, timeout=60) as r:
        return r.read()
def ls(prefix, flat=False):
    out, token = [], ""
    while True:
        x = get(f"?list-type=2&prefix={prefix}{'' if flat else '&delimiter=/'}{token}").decode()
        out += [(k, int(s), d) for k, d, s in re.findall(r"<Key>([^<]+)</Key><LastModified>([^<]+)</LastModified>.*?<Size>(\d+)</Size>", x)]
        out += [(p, 0, "") for p in re.findall(r"<CommonPrefixes><Prefix>([^<]+)</Prefix>", x)]
        more = re.search(r"<NextContinuationToken>([^<]+)<", x)
        if not more: return out
        token = "&continuation-token=" + urllib.parse.quote(more[1])
import urllib.parse
def tried(f):
    try: f()
    except Exception as e: print("FAILED", type(e).__name__, e)
def one():
    print("models:", [p.split("/")[1] for p, _, _ in ls("data/")])
def two():
    for model in ("copernicus_era5", "cams_global", "copernicus_era5_land", "ecmwf_ifs"):
        some = ls(f"data/{model}/")
        print(model, [p.split("/")[2] for p, _, _ in some])
def three():
    for model, names in (("copernicus_era5", ("temperature_2m", "precipitation", "pressure_msl", "surface_pressure")), ("cams_global", ("pm2_5", "ozone", "uv_index"))):
        for name in names:
            some = ls(f"data/{model}/{name}/", flat=True)
            print(model, name, len(some), some[:2], some[-4:])
        print(get(f"data/{model}/static/meta.json").decode()[:1500])
def four():
    import fsspec, numpy as np
    from omfiles import OmFileReader
    fs = fsspec.filesystem("s3", anon=True, client_kwargs={"region_name": "us-west-2"}, default_block_size=65536)
    for path, name in (("data/copernicus_era5/temperature_2m/", "era5"), ("data/copernicus_era5/precipitation/", "era5 rain"), ("data/cams_global/pm2_5/", "cams")):
        keys = [k for k, s, _ in ls(path, flat=True)]
        for key in [k for k in keys if "year" in k][-2:] + [k for k in keys if "chunk" in k][-2:]:
            t = time.time()
            r = OmFileReader.from_fsspec(fs, "openmeteo/" + key)
            print(name, key, r.shape, r.chunks, r.dtype, r.scale_factor, r.add_offset, r.num_children, r.is_group)
            ny, nx, nt = r.shape
            y, x = round((51.5 + 90) / 180 * (ny - 1)), round((0 + 180) / 360 * nx) % nx
            v = r.read_array((slice(y, y + 1), slice(x, x + 1), slice(0, nt)))
            print("  one point:", v.shape, np.nanmin(v), np.nanmean(v), np.nanmax(v), "missing", int(np.isnan(v).sum()), "first", v.ravel()[:6], f"{time.time() - t:.1f} s")
for f in (one, two, three, four): tried(f)
