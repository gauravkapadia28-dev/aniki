#!/usr/bin/env python3
"""Only the update from the version that is out. Thrown away afterwards."""
import sys
import traceback

sys.argv = [sys.argv[0], *sys.argv[1:3]]
import device as d

try:
    d.install()
    d.over_the_last()
    d.picture("over-the-last")
    d.everything_allowed()
    d.with_the_companion()
    d.says_nothing_aloud()
except Exception:
    d.notes.append(traceback.format_exc())
d.save_log("logcat.txt")
bad = [r for r in d.results if not r[1]]
(d.OUT / "texts.md").write_text(f"{len(d.results) - len(bad)} of {len(d.results)}\n\n" + "\n".join(f"- {n}" for n in d.notes) + "\n\n" + "\n".join(f"- {'passed' if good else 'FAILED'}: {what}{'' if good else ' -- ' + detail}" for what, good, detail in d.results), "utf-8")
