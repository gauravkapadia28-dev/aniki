# What Aniki's reader can read, and through what

Written from `Doors.kt`; change it there. The build takes the finished app `app.aniki.reader` apart and compares it with these tables. It
fails when a class uses something that is listed for another, or that is listed nowhere.

The reader has no screen of its own, and it doesn't read anything yet. The doors below are what it may use once it does. It
presses nothing and changes nothing on the screen, and hands what it keeps to Aniki alone.

## Doors

| Door | Source | What it is | Right | Fills | Uses | In |
| --- | --- | --- | --- | --- | --- | --- |
| `screen_pages` | `pages` | The text on the screen, as Android hands it to an accessibility service | accessibility access for the reader | `screen.pages`, `screen.text` | `android.accessibilityservice.AccessibilityService`, `android.accessibilityservice.AccessibilityServiceInfo`, `android.view.accessibility.AccessibilityEvent`, `android.view.accessibility.AccessibilityNodeInfo`, `android.view.accessibility.AccessibilityWindowInfo` | `Eyes`, `Walk` |
| `screen_typed` | `typed` | What you type, as Android tells an accessibility service of it | accessibility access for the reader | `screen.typed`, `screen.keys` | `android.accessibilityservice.AccessibilityService`, `android.view.accessibility.AccessibilityEvent`, `android.view.accessibility.AccessibilityNodeInfo` | `Eyes`, `Walk` |
| `reader_state` | `pages` | What the reader itself did: started, ended, held back or paused | accessibility access for the reader | `screen.reader` | `android.accessibilityservice.AccessibilityService` | `Eyes` |

## What it looks at for its own running

Also while every source is off. It reaches the ledger only as words about the recorder, such as its pace. While recording is paused, nothing is looked at.

| What | Uses | In |
| --- | --- | --- |
| Whether Aniki is on the phone, and whether it is Aniki that asks | `android.content.pm.PackageManager.checkSignatures`, `android.content.pm.PackageManager.getPackageInfo` | `Hatch`, `Wants` |

## What can leave

Nothing leaves the phone by itself.

| What | Uses | In |
| --- | --- | --- |
| What it has kept, to Aniki and to no other app | `android.content.ContentProvider`, `android.content.ContentValues`, `android.database.MatrixCursor` | `Hatch` |
