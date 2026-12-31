"""The comparison of the finished apps with their pages in docs (T2, G9). Run with: python3 -m unittest discover tools"""
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent / "ci"))
import dex  # noqa: E402
import doors  # noqa: E402

PAGE = doors.PAGES["app.aniki"].read_text()
COMPANION = doors.PAGES["app.aniki.companion"].read_text()
READER = doors.PAGES["app.aniki.reader"].read_text()


class Doors(unittest.TestCase):
    def problems(self, name, *uses, words=(), parent="java/lang/Object", own=(), page=PAGE):
        parts = dex.Parts()
        parts.add("app/aniki/MainActivity", "androidx/activity/ComponentActivity", {"onCreate"}, set(), set())
        parts.add("androidx/activity/ComponentActivity", "android/app/Activity", {"onCreate"}, set(), set())
        parts.add(f"app/aniki/{name}", parent, set(own), set(uses), set(words))
        return doors.compare(parts, page)

    def test_a_class_may_use_its_own_door(self):
        self.assertEqual(self.problems("record/sources/Places$alarm$1", "android/location/LocationManager.getProviders", "android/os/Handler.post"), [])
        self.assertEqual(self.problems("record/sources/Places", "android/telephony/TelephonyManager"), [], "naming a class reads nothing yet")

    def test_and_no_other(self):
        self.assertIn("belongs to Places", self.problems("record/sources/Screen", "android/location/LocationManager.getProviders")[0])
        self.assertRegex(self.problems("record/sources/Calls", "android/content/ContentResolver.query")[0], "belongs to .*KeptKt")

    def test_each_app_has_doors_of_its_own(self):
        listens = "android/service/notification/StatusBarNotification.getNotification"
        self.assertEqual(self.problems("companion/Ears", listens, page=COMPANION), [])
        self.assertIn("on no list", self.problems("companion/Ears", listens)[0], "the recorder may not listen itself")
        self.assertIn("belongs to Ears", self.problems("companion/Texts", listens, page=COMPANION)[0])
        self.assertIn("on no list", self.problems("companion/Ears", "android/location/LocationManager.getProviders", page=COMPANION)[0], "nor the companion do anything else")

    def test_what_the_helper_apps_share_counts_on_the_page_of_the_app_it_is_in(self):
        asks = "android/content/pm/PackageManager.getPackageInfo"
        self.assertEqual(self.problems("hand/Wants", asks, page=COMPANION), [])
        self.assertIn("belongs to Hatch, Wants", self.problems("hand/Outbox", asks, page=COMPANION)[0])
        self.assertIn("on no list", self.problems("hand/Wants", "android/location/LocationManager.getProviders", page=COMPANION)[0])

    def test_the_reader_may_see_the_screen_and_nobody_else(self):
        sees = ("android/accessibilityservice/AccessibilityService", "android/view/accessibility/AccessibilityNodeInfo.getText",
                "android/view/accessibility/AccessibilityEvent.getEventType", "android/view/accessibility/AccessibilityWindowInfo.getRoot")
        for use in sees[1:]:
            self.assertEqual(self.problems("reader/Eyes", use, page=READER), [], use)
            self.assertIn("belongs to Eyes", self.problems("reader/Hatch", use, page=READER)[0], use)
            self.assertIn("on no list", self.problems("reader/Eyes", use)[0], use)
            self.assertIn("on no list", self.problems("reader/Eyes", use, page=COMPANION)[0], use)

    def test_no_app_may_press_or_capture_whatever_its_page_says(self):
        def found(kind, *uses, own=(), parent="android/accessibilityservice/AccessibilityService"):
            parts = dex.Parts()
            parts.add(kind, parent, set(own), set(uses), set())
            return doors.strangers(parts)

        for name in sorted(doors.ACTS):
            told = found("app/aniki/reader/Eyes", f"android/view/accessibility/AccessibilityNodeInfo.{name}")
            self.assertEqual(len(told), 1, name)
            self.assertIn("app.aniki.reader.Eyes calls", told[0])
        inherited = found("app/aniki/reader/Eyes", "app/aniki/reader/Eyes.performGlobalAction")
        self.assertIn("calls android.accessibilityservice.AccessibilityService.performGlobalAction", inherited[0])
        self.assertIn("core.Anything calls", found("app/aniki/core/Anything", "com/example/Other.takeScreenshot")[0])
        self.assertIn("defines onCreateInputMethod", found("app/aniki/reader/Eyes", own=["onCreateInputMethod"])[0])
        self.assertEqual(found("app/aniki/reader/Eyes", "android/view/accessibility/AccessibilityNodeInfo.getText", own=["onServiceConnected"]), [])
        self.assertEqual(found("androidx/core/Something", "android/view/View.performAction", parent="java/lang/Object"), [], "libraries have their own")

    def test_only_the_readers_taps_may_write_a_setting_whatever_a_page_says(self):
        def found(kind, use):
            parts = dex.Parts()
            parts.add(kind, "java/lang/Object", set(), {use}, set())
            return doors.strangers(parts)

        for table in ("Secure", "System", "Global"):
            for call in ("putString", "putInt", "putLong", "putFloat"):
                use = f"android/provider/Settings${table}.{call}"
                for kind in ("app/aniki/reader/Eyes", "app/aniki/reader/Pause$late$1", "app/aniki/MainActivity", "app/aniki/companion/Ears", "app/aniki/companion/Taps"):
                    told = found(kind, use)
                    self.assertEqual(len(told), 1, f"{kind} {use}")
                    self.assertIn("only app.aniki.reader.Taps may", told[0])
                for kind in ("app/aniki/reader/Taps", "app/aniki/reader/Taps$Companion"):
                    self.assertEqual(found(kind, use), [], f"{kind} {use}")
            self.assertEqual(found("app/aniki/reader/Eyes", f"android/provider/Settings${table}.getString"), [], "reading is for the pages")
        self.assertEqual(found("androidx/core/Something", "android/provider/Settings$System.putInt"), [], "libraries have their own")

    def test_what_nobody_has_decided_on_stops_the_build(self):
        for use in ("android/content/ClipboardManager.getPrimaryClip", "android/provider/UserDictionary$Words.CONTENT_URI", "java/net/URL.openConnection",
                    "android/content/Context.sendBroadcast", "android/webkit/WebView.loadUrl", "java/lang/Runtime.exec", "android/hardware/camera2/CameraManager.openCamera"):
            self.assertIn("on no list", self.problems("ui/Screens", use)[0], use)

    def test_only_the_source_of_names_may_ask_for_the_contacts(self):
        use = "android/provider/ContactsContract$Contacts.CONTENT_URI"
        for kind in ("ui/Screens", "record/sources/Calls"):
            self.assertIn("which belongs to Contacts", self.problems(kind, use)[0], kind)

    def test_what_is_inherited_is_known_by_its_first_owner(self):
        self.assertIn("belongs to MainActivity", self.problems("ui/Screens", "app/aniki/MainActivity.startActivity")[0])
        self.assertEqual(self.problems("ui/Screens", "app/aniki/MainActivity.onCreate"), [], "its own method is no call of Android's")

    def test_a_report_is_named_with_its_words_and_is_no_call_of_android(self):
        page = "| `battery_diary` | `diary` | Android's own battery diary | DUMP, usage access | `phone.diary` | the report `appops --history --include-discrete 0` |  |"
        self.assertEqual(doors.rules(page), [])

    def test_addresses_of_other_stores_and_pages(self):
        self.assertIn("content://sms", self.problems("ui/Screens", words=["content://sms/inbox"])[0])
        self.assertIn("https://", self.problems("ui/Screens", words=["https://example.org"])[0])

    def test_a_library_nobody_has_decided_on(self):
        parts = dex.Parts()
        for kind in ("androidx/core/Something", "kotlin/Unit", "com/google/mediapipe/tasks/genai/LlmInference", "app/aniki/Aniki"):
            parts.add(kind, "java/lang/Object", set(), set(), set())
        self.assertEqual(doors.strangers(parts), ["it holds com.google.mediapipe, a library that is on no list"])


if __name__ == "__main__":
    unittest.main()
