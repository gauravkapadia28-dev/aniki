#!/usr/bin/env python3
"""What a real Android does with text messages that a test lays into it. Thrown away afterwards."""
import re
import shlex
import sys
import time
import traceback

sys.argv = [sys.argv[0], *sys.argv[1:3]]
import device as d

HELD = "/data/user_de/0/com.android.providers.telephony/databases/mmssms.db"
said = []


def tell(what, text=""):
    said.append(f"## {what}\n\n```\n{str(text).strip()[:6000]}\n```\n")
    print(said[-1], flush=True)


def lay(number, text, way=1, back=60_000):
    return d.sh(f"content insert --uri content://sms --bind address:s:{number} --bind date:l:{d.clock() - back} --bind type:i:{way} --bind body:s:{shlex.quote(text)}")


def state(when):
    tell(f"{when}: the store itself", d.sh(f"sqlite3 -header {HELD} 'SELECT count(*), type, sub_id, creator, thread_id IS NULL AS no_thread, min(date), max(date) FROM sms GROUP BY 2, 3, 4, 5' 2>&1"))
    tell(f"{when}: by the provider, as root", d.sh("content query --uri content://sms --projection _id:type:date:sub_id:creator:thread_id 2>&1")[:1500])
    before = len(d.reads("texts"))
    d.read_now(12)
    tell(f"{when}: by the companion", f"{d.reads('texts')[before:]}\n{len(d.events('phone.texts'))} texts\n{d.standing().get('texts')}")


def main():
    d.install()
    d.nothing_allowed()
    d.everything_allowed()
    d.with_the_companion()
    tell("Rights of the companion", d.sh("appops get app.aniki.companion") + "\n" + "\n".join(re.findall(r".*(?:READ_SMS|RESTRICT).*", d.sh("dumpsys package app.aniki.companion"))))
    tell("Files", d.sh(f"ls -laZ {HELD.rsplit('/', 1)[0]}"))
    tell("Views", d.sh(f"sqlite3 {HELD} .schema 2>&1 | grep -iE 'sms_restricted|CREATE TABLE sms |VIEW'"))
    tell("The messages app", d.sh("cmd role get-role-holders android.app.role.SMS; settings get secure sms_default_application"))
    state("Before")
    tell("A text by the provider", lay("5550001", "Dinner at eight?"))
    state("After one text")
    tell("A text with a code", lay("5550002", "Your verification code is 482913"))
    tell("Another", lay("5550003", "482913 is your one-time password. Do not share it", 1))
    tell("One that was sent", lay("5550004", "On my way", 2))
    state("After four texts")
    lines = [line.split("\t") for line in d.MESSAGES.read_text("utf-8").splitlines() if line and not line.startswith("#")]
    laid = d.lay_texts([text for text, *_ in lines])
    tell("Laid by the test", laid)
    state("After all")
    there = d.sh(f"sqlite3 {HELD} 'SELECT address FROM sms'").split()
    tell("Missing in the store", [text for i, (text, *_) in enumerate(lines) if str(5550200 + i) not in there])
    tell("Accesses", d.sh("appops get app.aniki.companion"))
    time.sleep(90)
    state("A while later")
    tell("Android's log", "\n".join(line for line in d.adb("logcat", "-d", wait=120).splitlines() if re.search(r"SmsProvider|MmsSms|OtpHelper|otp|READ_SMS|sms_restricted", line, re.I))[:6000])


try:
    main()
except Exception:
    tell("It broke", traceback.format_exc())
(d.OUT / "texts.md").write_text("\n".join(said) + "\n" + "\n".join(f"- {n}" for n in d.notes) + "\n" + "\n".join(str(r) for r in d.results), "utf-8")
