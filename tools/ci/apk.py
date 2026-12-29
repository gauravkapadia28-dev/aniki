#!/usr/bin/env python3
"""Takes finished apps apart and fails when one of them could do what Aniki must never do (G1, G2, G6, G9, T2, L14)."""
import os
import re
import subprocess
import sys
import zipfile
from pathlib import Path

import dex
import doors
import rights

NEVER = {
    "INTERNET": "it could send or fetch something",
    "RECORD_AUDIO": "no build before the sixth may use the microphone",
    "CAMERA": "no build before the sixth may use the camera",
    "CAPTURE_AUDIO_OUTPUT": "it could listen in",
    "READ_SMS": "texts belong in the companion app",
    "RECEIVE_SMS": "texts belong in the companion app",
    "BIND_NOTIFICATION_LISTENER_SERVICE": "notifications belong in the companion app",
    "BIND_ACCESSIBILITY_SERVICE": "it could read the screen",
    "SYSTEM_ALERT_WINDOW": "it could draw over other apps",
    "WRITE_SECURE_SETTINGS": "it could change the phone's settings",
}
# The companion and the reader each exist for two of them, and may ask for nothing beyond what stands in ONLY.
EXCEPT = {
    "app.aniki.companion": {"READ_SMS", "BIND_NOTIFICATION_LISTENER_SERVICE"},
    "app.aniki.reader": {"BIND_ACCESSIBILITY_SERVICE", "WRITE_SECURE_SETTINGS"},
}
ONLY = {
    "app.aniki.companion": {"android.permission.READ_SMS"},
    "app.aniki.reader": {
        "android.permission.POST_NOTIFICATIONS", "android.permission.RECEIVE_BOOT_COMPLETED",
        "android.permission.WRITE_SECURE_SETTINGS", "android.permission.QUERY_ADVANCED_PROTECTION_MODE",
    },
}
KEY = "0db25f64eafe93259eee306a4f1d7ad13d96372f4e9fbdb17c0892c7777f5eac"

# Machine code that comes with the libraries of the screens. A library that runs a model would bring its own.
NATIVE = {"libandroidx.graphics.path.so", "libdatastore_shared_counter.so"}
MODELS = (".tflite", ".litertlm", ".task", ".onnx", ".ort", ".gguf", ".ggml", ".pte", ".pt", ".mnn", ".ncnn", ".param", ".safetensors", ".mlmodel", ".pb", ".bin")

# The weather of many cities (Y4). It is the one large file that a screen doesn't need, and it says what it is.
WEATHER = ("assets/weather.aniki", b"ANIKI WEATHER ", 12_000_000)


def contents(apk: str) -> list:
    """What in the app is a model, runs one, or is too large to be anything a screen needs (G6)."""
    problems = []
    with zipfile.ZipFile(apk) as packed:
        for part in packed.infolist():
            name = part.filename
            if name == WEATHER[0] and packed.read(name).startswith(WEATHER[1]) and part.file_size < WEATHER[2]:
                continue
            if name.lower().endswith(MODELS):
                problems.append(f"{name} may be a model")
            elif name.endswith(".so") and Path(name).name not in NATIVE:
                problems.append(f"{name} is machine code that is on no list")
            elif part.file_size > 1_000_000 and not re.fullmatch(r"classes\d*\.dex|resources\.arsc", name):
                problems.append(f"{name} has {part.file_size / 1e6:.1f} MB, and nothing says what for")
    return problems


def rights_problems(app: str, asked: list, manifest: str) -> list:
    """What is wrong with the rights that [app] asks for in [asked] and names in its [manifest]."""
    fine = EXCEPT.get(app, set())
    problems = [f"{name}: {why}" for name, why in NEVER.items() if name not in fine and (any(p.endswith("." + name) for p in asked) or f"android.permission.{name}" in manifest)]
    if app in ONLY and set(asked) != ONLY[app]:
        problems.append(f"it asks for {sorted(set(asked) ^ ONLY[app])}, more or less than it should")
    return problems


def main(apks: list) -> int:
    tools = max((Path(os.environ["ANDROID_HOME"]) / "build-tools").iterdir(), key=lambda p: [int(n) for n in re.findall(r"\d+", p.name)])

    def run(tool: str, *args) -> str:
        return subprocess.run([str(tools / tool), *args], capture_output=True, text=True, check=True).stdout

    bad = 0
    listed_rights = rights.listed(Path(__file__).resolve().parent / "rights.tsv")
    for apk in apks:
        manifest = run("aapt2", "dump", "xmltree", "--file", "AndroidManifest.xml", apk)
        asked = sorted(set(re.findall(r"name='([^']+)'", run("aapt2", "dump", "permissions", apk))))
        name_of_app = run("aapt2", "dump", "packagename", apk).strip()
        print(f"{apk}: {name_of_app}, {Path(apk).stat().st_size / 1e6:.1f} MB")
        print("  asks for: " + ", ".join(p.removeprefix("android.permission.") for p in asked))
        problems = rights_problems(name_of_app, asked, manifest)
        if not re.search(r"allowBackup\(0x[0-9a-f]+\)=false", manifest):
            problems.append("Android may back it up")
        if re.search(r"debuggable\(0x[0-9a-f]+\)=true", manifest):
            problems.append("it can be opened with a debugger")
        if "EmojiCompatInitializer" in manifest:
            problems.append("it would ask for an emoji font from outside")
        signer = re.search(r"SHA-256 digest: ([0-9a-f]{64})", run("apksigner", "verify", "--print-certs", apk))
        if not signer or signer[1] != KEY:
            problems.append(f"signed with another key ({signer and signer[1]}), so it would not install as an update")
        for right in rights.asked(asked, name_of_app, listed_rights):
            problems.append(f"{right}: the list of rights does not allow {name_of_app} to ask for it (Q8)")
        parts = dex.take_apart(apk)
        page = doors.PAGES[name_of_app]
        problems += contents(apk) + doors.strangers(parts) + doors.compare(parts, page.read_text())
        print(f"  {len(parts.uses)} classes compared with {page.name}")
        for p in problems:
            print("  FAIL " + p)
        bad += len(problems)
        print("  fine" if not problems else f"  {len(problems)} problems")
    return int(bad > 0)


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
