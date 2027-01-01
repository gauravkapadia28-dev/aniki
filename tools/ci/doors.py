"""Compares a finished app with its page in docs: what it can read, through what, and what can leave it (T2, G9).

Each class of Aniki's may only use the parts of Android that the page lists for it, or that are harmless. What is on
neither list stops the build, until someone has decided what it is.
"""
import re
from pathlib import Path

DOCS = Path(__file__).resolve().parents[2] / "docs"
PAGES = {"app.aniki": DOCS / "doors.md", "app.aniki.companion": DOCS / "doors-companion.md", "app.aniki.reader": DOCS / "doors-reader.md"}
OURS = "app/aniki/"

# What is looked at. The rest of Java and Kotlin can reach nothing outside the app.
WATCHED = (
    "android.", "androidx.health.", "com.android.", "com.samsung.", "com.google.", "dalvik.", "java.net.", "javax.net.",
    "java.lang.ProcessBuilder", "java.lang.Process", "java.lang.Runtime.", "java.lang.reflect.",
    "java.lang.Class.forName", "java.lang.Class.getMethod", "java.lang.Class.getField", "java.lang.Class.getConstructor", "java.lang.Class.getDeclared",
)

# Parts of Android that tell nothing about the owner and send nothing anywhere: windows, clocks, notices, Aniki's own files.
HARMLESS = """
android.Manifest
android.app.Activity android.app.Application android.app.Service android.app.PendingIntent android.app.AlarmManager android.app.job
android.app.Notification android.app.NotificationChannel android.app.NotificationManager android.app.StatusBarManager
android.content.ActivityNotFoundException android.content.BroadcastReceiver android.content.ComponentName android.content.ContentUris
android.content.IntentFilter android.content.SharedPreferences android.content.UriPermission
android.content.ContentResolver.getPersistedUriPermissions android.content.ContentResolver.takePersistableUriPermission
android.content.ContentResolver.unregisterContentObserver
android.content.Context.checkSelfPermission android.content.Context.getApplicationContext android.content.Context.getCacheDir
android.content.Context.getContentResolver android.content.Context.getDatabasePath android.content.Context.getFilesDir
android.content.Context.getMainExecutor android.content.Context.getPackageManager android.content.Context.getPackageName
android.content.Context.getResources android.content.Context.getSharedPreferences android.content.Context.getString
android.content.Context.getSystemService android.content.Context.startForegroundService android.content.Context.stopService
android.content.Intent.<init> android.content.Intent.addCategory android.content.Intent.getAction android.content.Intent.getIntExtra
android.content.Intent.getParcelableExtra android.content.Intent.getStringExtra android.content.Intent.putExtra
android.content.Intent.setPackage android.content.Intent.setType
android.content.pm.ActivityInfo android.content.pm.ApplicationInfo android.content.pm.PackageInfo android.content.pm.ProviderInfo
android.content.pm.ResolveInfo
android.content.pm.PackageManager.hasSystemFeature android.content.pm.PackageManager.NameNotFoundException
android.content.res.Resources
android.database.Cursor android.database.DatabaseErrorHandler android.database.DatabaseUtils android.database.sqlite
android.graphics android.hardware.Sensor
android.app.KeyguardManager.isDeviceSecure android.hardware.biometrics android.os.CancellationSignal
android.app.AlertDialog android.content.Context.databaseList android.content.Context.deleteDatabase android.content.Intent.makeRestartActivityTask java.lang.Runtime.getRuntime java.lang.Runtime.exit
android.net.Uri
android.os.Build.VERSION.SDK_INT android.os.Bundle android.os.Debug android.os.Handler android.os.HandlerThread android.os.IBinder
android.os.LocaleList android.os.Looper android.os.Process android.os.SystemClock android.os.PowerManager.newWakeLock android.os.PowerManager.WakeLock
android.provider.DocumentsContract.buildDocumentUri
android.service.quicksettings
android.telephony.PhoneNumberUtils.areSamePhoneNumber
android.text.format android.util.DisplayMetrics android.util.SizeF android.util.TypedValue android.view.Window android.view.WindowManager
""".split()

# Classes of others that may be in the app. A new library comes with a reason in docs/decisions.md.
LIBRARIES = (
    "androidx/", "android/support/", "kotlin/", "kotlinx/", "_COROUTINE/", "org/intellij/lang/", "org/jetbrains/annotations/",
    # Google's collections for Java and the notes for compilers that go with them. The part that talks to Health Connect brings them along.
    "com/google/common/", "com/google/thirdparty/publicsuffix/", "com/google/errorprone/annotations/", "com/google/j2objc/annotations/",
    "javax/annotation/", "org/checkerframework/",
)


# Calls that would press, change or capture something on the screen, or take over the keyboard. No page may allow them,
# so they are looked for by their names alone, whatever class they are called on.
ACTS = {
    "performAction", "performGlobalAction", "dispatchGesture", "takeScreenshot", "takeScreenshotOfWindow", "getSoftKeyboardController",
    "onCreateInputMethod", "getInputMethod", "getMagnificationController", "getTouchInteractionController",
    "getFingerprintGestureController", "getBrailleDisplayController", "getAccessibilityButtonController",
    "attachAccessibilityOverlayToDisplay", "attachAccessibilityOverlayToWindow", "setAnimationScale",
}


# Android's tables of settings, and the one class that may write into them: it switches the reader on again when its owner
# taps Resume. Like ACTS, no page can allow this to anyone else.
SETTINGS = {"android/provider/Settings$Secure", "android/provider/Settings$System", "android/provider/Settings$Global"}
WRITER = "app/aniki/reader/Taps"


def covers(rule: str, use: str) -> bool:
    return use == rule or use.startswith(rule + ".")


def rules(page: str) -> list:
    """The tables of the page, as (what may be used, the classes that may)."""
    out = []
    for line in page.splitlines():
        cells = [c.strip() for c in line.strip("|").split(" | ")] if line.startswith("| ") else []
        if len(cells) not in (3, 7) or cells[0] in ("Door", "What", "---"):
            continue
        # The names of calls, stores and reports aren't parts of Android that a class uses; the code takes them from the list.
        uses = re.findall(r"`([^`]+)`", re.sub(r"the (call|store|report) `[^`]+`", "", cells[-2]))
        out += [(use, set(re.findall(r"`([^`]+)`", cells[-1]))) for use in uses]
    return out


def outer(kind: str) -> str:
    return kind.rsplit("/", 1)[1].split("$")[0]


def compare(parts, page: str) -> list:
    """What Aniki's own classes use beyond the page, one line for each."""
    allowed = rules(page)
    problems = set()
    for kind, uses in parts.uses.items():
        if not kind.startswith(OURS):
            continue
        name = outer(kind)
        for use in uses:
            if "." not in use:
                continue  # Only names a class. Nothing is read before something of it is called.
            called = parts.origin(use).replace("/", ".").replace("$", ".")
            ways = [(rule, classes) for rule, classes in allowed if covers(rule, called)]
            if not called.startswith(WATCHED) or any(name in classes for _, classes in ways):
                continue
            # Where both lists cover a call, the one that names it more closely decides.
            harmless = max((len(rule) for rule in HARMLESS if covers(rule, called)), default=0)
            if harmless > max((len(rule) for rule, _ in ways), default=0):
                continue
            problems.add(f"{name} uses {called}, which " + (f"belongs to {', '.join(sorted(set().union(*(c for _, c in ways))))}" if ways else "is on no list"))
        for word in parts.words[kind]:
            # An address of another app's store or of a page on the web would be a way around the list.
            if re.search(r"\b(content|https?|ftp|wss?)://", word):
                problems.add(f"{name} holds the address {word[:80]}")
    return sorted(problems)


def acts(parts) -> list:
    """Which class of Aniki's calls something of ACTS, or takes over the keyboard by defining it."""
    found = set()
    for kind, uses in parts.uses.items():
        if not kind.startswith(OURS):
            continue
        name = kind.replace("/", ".")
        for use in uses:
            if "." in use and use.rsplit(".", 1)[1] in ACTS:
                found.add(f"{name} calls {parts.origin(use).replace('/', '.')}, which no app of Aniki's may")
        if "onCreateInputMethod" in parts.own[kind]:
            found.add(f"{name} defines onCreateInputMethod, which no app of Aniki's may")
    return sorted(found)


def writes(parts) -> list:
    """Which class of Aniki's writes a setting of Android's although it isn't the one that may."""
    found = set()
    for kind, uses in parts.uses.items():
        if not kind.startswith(OURS) or kind.split("$")[0] == WRITER:
            continue
        for use in uses:
            called = parts.origin(use)
            table, dot, member = called.partition(".")
            if dot and table in SETTINGS and member.startswith("put"):
                found.add(f"{kind.replace('/', '.')} calls {called.replace('/', '.')}, which only {WRITER.replace('/', '.')} may")
    return sorted(found)


def strangers(parts) -> list:
    """Libraries that nobody has decided on, and calls that no page may allow."""
    found = {"/".join(kind.split("/")[:3]) for kind in parts.uses if "/" in kind and not kind.startswith((OURS, *LIBRARIES))}
    return [f"it holds {name.replace('/', '.')}, a library that is on no list" for name in sorted(found)] + acts(parts) + writes(parts)
