"""What the build refuses, without an app to take apart (G1, G2, G6)."""
import unittest

import apk
import dex
import doors


def asks(*names) -> list:
    return [f"android.permission.{name}" for name in names]


READER = asks("POST_NOTIFICATIONS", "RECEIVE_BOOT_COMPLETED", "WRITE_SECURE_SETTINGS", "QUERY_ADVANCED_PROTECTION_MODE")
SERVICE = "android:permission(0x01010006)='android.permission.BIND_ACCESSIBILITY_SERVICE'"


class Apk(unittest.TestCase):
    def test_a_trial_app_that_asks_for_the_internet(self):
        for app in ("com.example.trial", "app.aniki", "app.aniki.companion", "app.aniki.reader"):
            self.assertTrue(any(p.startswith("INTERNET:") for p in apk.rights_problems(app, asks("INTERNET"), "")), app)

    def test_a_trial_app_that_calls_performGlobalAction(self):
        parts = dex.Parts()
        parts.add("app/aniki/trial/Eyes", "android/accessibilityservice/AccessibilityService", set(), {"app/aniki/trial/Eyes.performGlobalAction"}, set())
        self.assertIn("performGlobalAction", " ".join(doors.strangers(parts)))

    def test_aniki_may_not_change_settings(self):
        told = apk.rights_problems("app.aniki", asks("WRITE_SECURE_SETTINGS"), "")
        self.assertEqual([p.split(":")[0] for p in told], ["WRITE_SECURE_SETTINGS"])

    def test_the_reader_asks_for_its_four_rights_and_no_other(self):
        self.assertEqual(apk.rights_problems("app.aniki.reader", READER, SERVICE), [])
        for name in READER:
            less = apk.rights_problems("app.aniki.reader", [r for r in READER if r != name], SERVICE)
            self.assertIn("more or less than it should", less[0], name)
        more = apk.rights_problems("app.aniki.reader", READER + asks("ACCESS_NETWORK_STATE"), SERVICE)
        self.assertIn("ACCESS_NETWORK_STATE", more[0])
        for name in ("READ_SMS", "SYSTEM_ALERT_WINDOW", "CAMERA"):
            self.assertTrue(any(p.startswith(name + ":") for p in apk.rights_problems("app.aniki.reader", READER + asks(name), SERVICE)), name)

    def test_nobody_else_may_see_the_screen(self):
        for app, rights in (("app.aniki", []), ("app.aniki.companion", asks("READ_SMS"))):
            self.assertEqual([p.split(":")[0] for p in apk.rights_problems(app, rights, SERVICE)], ["BIND_ACCESSIBILITY_SERVICE"], app)


if __name__ == "__main__":
    unittest.main()
