"""The comparison of the list of rights with a phone and with what an app asks for (Q8)."""
import tempfile
import unittest
from pathlib import Path

import rights

PHONE = """\
Packages:
  + permission:android.permission.A_NORMAL
    package:android
    protectionLevel:normal
  + permission:android.permission.A_DANGEROUS
    package:android
    protectionLevel:dangerous
  + permission:android.permission.A_DEVELOPMENT
    package:android
    protectionLevel:development
  + permission:android.permission.A_APPOP
    package:android
    protectionLevel:appop
  + permission:android.permission.A_SIGNATURE
    package:android
    protectionLevel:signature
  + permission:android.permission.A_SIGNATURE_AND_DEVELOPMENT
    package:android
    protectionLevel:signature|privileged|development
  + permission:com.example.permission.A_OTHER
    package:com.example.other
    protectionLevel:normal
  + permission:android.permission.health.WRITE_SLEEP
    package:android
    protectionLevel:dangerous
  + permission:android.permission.A_UNKNOWN
    package:android
    protectionLevel:normal
"""

TSV = """\
android.permission.A_NORMAL\tused\tapp.aniki\tOne
android.permission.A_DANGEROUS\tused\tapp.aniki\tOne
android.permission.A_DEVELOPMENT\tused\tapp.aniki\tOne
android.permission.A_APPOP\tused\tapp.aniki\tOne
android.permission.A_SIGNATURE_AND_DEVELOPMENT\tnot\t-\tOne
"""

ASKED_TSV = """\
android.permission.GOOD\tused\tapp.aniki\tOne
android.permission.SHARED\tused\tapp.aniki,app.aniki.reader\tOne
android.permission.REFUSED\tnot\t-\tOne
android.permission.ANOTHER\tused\tapp.aniki.reader\tOne
"""


class Rights(unittest.TestCase):
    def listed(self, text):
        file = tempfile.NamedTemporaryFile("w", suffix=".tsv", delete=False)
        try:
            file.write(text)
            file.close()
            return rights.listed(file.name)
        finally:
            Path(file.name).unlink(missing_ok=True)

    def test_only_the_unknown_right_is_a_stranger(self):
        self.assertEqual(rights.strangers(self.listed(TSV), rights.on_phone(PHONE)), ["android.permission.A_UNKNOWN"])

    def test_the_file_of_the_app_holds_all_268(self):
        path = Path(__file__).resolve().parent / "rights.tsv"
        self.assertEqual(len(rights.listed(path)), 268)
        self.assertEqual(rights.listed(path)["android.permission.POST_NOTIFICATIONS"][1], {"app.aniki", "app.aniki.reader"})

    def test_an_app_may_not_ask_what_the_list_refuses_or_gives_to_another(self):
        listed = self.listed(ASKED_TSV)
        apk = [
            "android.permission.REFUSED",
            "android.permission.ANOTHER",
            "android.permission.UNKNOWN",
            "app.aniki.OWN",
            "android.permission.GOOD",
            "android.permission.SHARED",
        ]
        self.assertEqual(
            rights.asked(apk, "app.aniki", listed),
            ["android.permission.REFUSED", "android.permission.ANOTHER", "android.permission.UNKNOWN"],
        )
        self.assertEqual(rights.asked(["android.permission.SHARED"], "app.aniki.reader", listed), [])


if __name__ == "__main__":
    unittest.main()
