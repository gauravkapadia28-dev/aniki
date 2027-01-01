"""The installers may only give rights that let the apps read, and one with which the reader can switch itself on again (Q6). Run with: python3 -m unittest discover tools

A new line in one of the scripts that does something to the phone fails here until it is added below.
"""
import re
import unittest
from pathlib import Path

HERE = Path(__file__).resolve().parent

RIGHTS = {
    "ACTIVITY_RECOGNITION",  # steps
    "BLUETOOTH_CONNECT",  # which devices come and go
    "POST_NOTIFICATIONS",  # its own
    "READ_CALL_LOG",
    "READ_CONTACTS",  # names for the numbers of people you had contact with
    "READ_CALENDAR",
    "READ_CELL_BROADCASTS",  # public warnings the phone received
    "ACCESS_FINE_LOCATION",
    "ACCESS_COARSE_LOCATION",
    "ACCESS_BACKGROUND_LOCATION",
    "PACKAGE_USAGE_STATS",  # which app was used when, and with DUMP the battery diary
    "DUMP",  # Android's own battery diary; the build refuses any other report (T2)
    "ACCESS_AMBIENT_LIGHT_STATS",  # in how much light the screen was lit; it only reads
}
COMMANDS = {
    "install -r APK",
    "shell pm grant APP android.permission.RIGHT",
    "shell appops set APP GET_USAGE_STATS allow",
    "shell appops set --uid APP MANAGE_EXTERNAL_STORAGE allow",  # the list of files; Aniki only reads it
    "shell dumpsys deviceidle whitelist +APP",  # the recorder may go on while the phone sleeps
    "shell appops set APP AUTO_REVOKE_PERMISSIONS_IF_UNUSED ignore",  # and while nobody opens it for months
    "shell am start -n APP/.MainActivity",
    # The companion gets the two rights it exists for.
    "install -r COMPANION",
    "shell pm grant MATE android.permission.READ_SMS",
    "shell appops set --uid MATE READ_RESTRICTED_MESSAGES allow",
    "shell appops set --uid MATE RECEIVE_SENSITIVE_NOTIFICATIONS allow",
    "shell cmd notification allow_listener MATE/MATE.Ears",
    "shell dumpsys deviceidle whitelist +MATE",
    # The reader shows a notification, and after a pause it switches itself on again. It is never switched on here (Q7).
    "install -r READER",
    "shell pm grant LENS android.permission.POST_NOTIFICATIONS",
    "shell pm grant LENS android.permission.WRITE_SECURE_SETTINGS",
    "shell appops set LENS ACCESS_RESTRICTED_SETTINGS allow",
    "shell appops set LENS AUTO_REVOKE_PERMISSIONS_IF_UNUSED ignore",
    "shell dumpsys deviceidle whitelist +LENS",
    # Orders to Aniki itself: which sources there are, and which to switch off or on.
    "shell am broadcast -a APP.ORDER -n APP/.record.Switchboard",
    "shell am broadcast -a APP.ORDER -n APP/.record.Switchboard --es source WHICH",
}


def tidy(command: str) -> str:
    for name, stands_for in (("COMPANION", r'\S*aniki-companion\.apk|\$mateapk\b'), ("READER", r'\S*aniki-reader\.apk|\$lensapk\b'), ("APK", r'\S*aniki-phone\.apk|\$apk'), ("MATE", r"\$mate\b"), ("LENS", r"\$lens\b"), ("APP", r"\$app\b"), ("RIGHT", r"\$right\b"), ("ORDER", r"\$1|\$action\b"), ("WHICH", r"\$2|\$source\b")):
        command = re.sub(stands_for, name, command, flags=re.I)
    return " ".join(command.split())


class Rights(unittest.TestCase):
    def test_bash(self):
        text = (HERE / "install.sh").read_text()
        self.assertEqual(set(re.search(r"for right in ([A-Z_ ]+);", text)[1].split()), RIGHTS)
        found = {tidy(re.split(r" >| \|\||; then", line)[0].replace('"', "")) for line in re.findall(r"^\s*(?:if )?on (.+)$", text, re.M)}
        self.assertEqual(found, COMMANDS)
        self.assertNotIn("enabled_accessibility_services", text)
        # Nothing reaches the phone but through "on".
        self.assertEqual(set(re.findall(r'"\$adb" ([\w-]+)', text)), {"-s", "devices", "start-server"})

    def test_powershell(self):
        text = (HERE / "install.ps1").read_text()
        self.assertEqual(set(re.findall(r"'([A-Z_]+)'", re.search(r"foreach \(\$right in (.+?)\)", text)[1])), RIGHTS)
        found = {tidy(" ".join(p.strip(" '\"") for p in line.split(","))) for line in re.findall(r"On @\((.+?)\)", text)}
        self.assertNotIn("enabled_accessibility_services", text)
        self.assertEqual(set(re.findall(r"Order '?([\w$.]+)", text)), {"LIST", "$What.ToUpper"})
        self.assertEqual(found, COMMANDS)
        self.assertEqual(set(re.findall(r"Run \$script:Adb @\('([\w-]+)'\)", text)), {"devices", "start-server"})


if __name__ == "__main__":
    unittest.main()
