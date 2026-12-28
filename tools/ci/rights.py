"""The list of rights, and how it is compared with a phone and with what an app asks for (Q8).

The list lives beside this file in rights.tsv: one line for each right, with its name, whether it is used or not, the
app or apps that use it, and the reason, separated by tabs.
"""
from pathlib import Path

USED = "used"
NOT = "not"
GETTABLE = {"normal", "dangerous", "development", "appop"}
HEALTH = ("healthconnect", "healthfitness")


def listed(path) -> dict:
    """The rights of the file, as name -> (used or not, set of apps, reason)."""
    found = {}
    for number, line in enumerate(Path(path).read_text("utf-8").splitlines(), 1):
        if not line.strip():
            continue
        cells = line.split("\t")
        if len(cells) != 4:
            raise ValueError(f"{path}:{number}: expected 4 tab-separated fields, found {len(cells)}")
        name, used, apps, reason = cells
        named = {app.strip() for app in apps.split(",") if app.strip() and app.strip() != "-"}
        found[name.strip()] = (used.strip(), named, reason)
    return found


def on_phone(text: str) -> dict:
    """What `pm list permissions -f` prints, as name -> (package, protectionLevel)."""
    found = {}
    name = None
    package = ""
    protection = ""
    for line in text.splitlines():
        line = line.strip()
        if line.startswith("+ permission:"):
            if name is not None:
                found[name] = (package, protection)
            name, package, protection = line[len("+ permission:"):].strip(), "", ""
        elif name is not None and line.startswith("package:"):
            package = line[len("package:"):].strip()
        elif name is not None and line.startswith("protectionLevel:"):
            protection = line[len("protectionLevel:"):].strip()
    if name is not None:
        found[name] = (package, protection)
    return found


def counts(package: str) -> bool:
    """The rights that count are those of Android and of Health Connect."""
    name = package.lower()
    return package == "android" or any(word in name for word in HEALTH)


def can_get(protection: str) -> bool:
    return any(word.strip() in GETTABLE for word in protection.split("|"))


def strangers(listed: dict, on_phone: dict) -> list:
    """The rights of the phone that count and can be got, and that the file does not hold (Q8)."""
    return sorted(
        name for name, (package, protection) in on_phone.items()
        if name not in listed and counts(package) and can_get(protection) and ".health.WRITE_" not in name
    )


def asked(apk_rights, app: str, listed: dict) -> list:
    """The rights an app asks for although the file says not, names another app, or does not hold (Q8)."""
    bad = []
    for name in apk_rights:
        if name.startswith("app.aniki"):
            continue  # An app makes those for itself.
        if name not in listed:
            bad.append(name)
            continue
        used, apps, _ = listed[name]
        if used != USED or app not in apps:
            bad.append(name)
    return bad
