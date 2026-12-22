#!/usr/bin/env python3
"""Reads finished apps and fails when one of them could do what Aniki must never do (G1, G2, L14)."""
import os
import re
import subprocess
import sys
from pathlib import Path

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
}
KEY = "0db25f64eafe93259eee306a4f1d7ad13d96372f4e9fbdb17c0892c7777f5eac"

tools = max((Path(os.environ["ANDROID_HOME"]) / "build-tools").iterdir(), key=lambda p: [int(n) for n in re.findall(r"\d+", p.name)])


def run(tool: str, *args) -> str:
    return subprocess.run([str(tools / tool), *args], capture_output=True, text=True, check=True).stdout


bad = 0
for apk in sys.argv[1:]:
    manifest = run("aapt2", "dump", "xmltree", "--file", "AndroidManifest.xml", apk)
    asked = sorted(set(re.findall(r"name='([^']+)'", run("aapt2", "dump", "permissions", apk))))
    print(f"{apk}: {Path(apk).stat().st_size / 1e6:.1f} MB")
    print("  asks for: " + ", ".join(p.removeprefix("android.permission.") for p in asked))
    problems = [f"{name}: {why}" for name, why in NEVER.items() if any(p.endswith("." + name) for p in asked) or f"android.permission.{name}" in manifest]
    if not re.search(r"allowBackup\(0x[0-9a-f]+\)=false", manifest):
        problems.append("Android may back it up")
    if re.search(r"debuggable\(0x[0-9a-f]+\)=true", manifest):
        problems.append("it can be opened with a debugger")
    signer = re.search(r"SHA-256 digest: ([0-9a-f]{64})", run("apksigner", "verify", "--print-certs", apk))
    if not signer or signer[1] != KEY:
        problems.append(f"signed with another key ({signer and signer[1]}), so it would not install as an update")
    for p in problems:
        print("  FAIL " + p)
    bad += len(problems)
    print("  fine" if not problems else f"  {len(problems)} problems")
sys.exit(int(bad > 0))
