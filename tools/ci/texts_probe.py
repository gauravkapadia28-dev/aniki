#!/usr/bin/env python3
"""Only what the phone tests do with text messages. Thrown away afterwards."""
import re
import sys
import traceback

sys.argv = [sys.argv[0], *sys.argv[1:3]]
import device as d

try:
    d.install()
    d.nothing_allowed()
    d.everything_allowed()
    d.with_the_companion()
    d.notes.append(d.sh("ls -la /data/user/0/com.android.providers.telephony/databases/"))
    d.without_secrets()
    d.notes.append(d.sh("sqlite3 -header /data/user/0/com.android.providers.telephony/databases/mmssms.db 'SELECT count(*), type, sub_id, creator, thread_id IS NULL AS no_thread FROM sms GROUP BY 2, 3, 4, 5' 2>&1"))
except Exception:
    d.notes.append(traceback.format_exc())
bad = [r for r in d.results if not r[1]]
(d.OUT / "texts.md").write_text(f"{len(d.results) - len(bad)} of {len(d.results)}\n\n" + "\n".join(f"- {n}" for n in d.notes) + "\n\n" + "\n".join(f"- {'passed' if good else 'FAILED'}: {what}{'' if good else ' -- ' + detail}" for what, good, detail in d.results), "utf-8")
