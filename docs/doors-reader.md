# What Aniki's reader can read, and through what

Written from `Doors.kt`; change it there. The build takes the finished app `app.aniki.reader` apart and compares it with these tables. It
fails when a class uses something that is listed for another, or that is listed nowhere.

The reader has no screen of its own. It reads only while it is switched on in Aniki and in Android's accessibility settings.
Then it keeps the text of the windows in front of you, and never that of a password field, of a password app or of an app you
left out. It takes out codes, passwords and card numbers before anything is stored, presses nothing and changes nothing on the
screen, and hands what it keeps to Aniki alone. What you type is kept only while that source is on.

## Doors

| Door | Source | What it is | Right | Fills | Uses | In |
| --- | --- | --- | --- | --- | --- | --- |
| `screen_pages` | `pages` | The text on the screen, as Android hands it to an accessibility service | accessibility access for the reader | `screen.pages`, `screen.text` | the call `android.intent.action.SCREEN_OFF`, `android.accessibilityservice.AccessibilityService`, `android.accessibilityservice.AccessibilityServiceInfo`, `android.view.accessibility.AccessibilityEvent`, `android.view.accessibility.AccessibilityNodeInfo`, `android.view.accessibility.AccessibilityWindowInfo` | `Eyes`, `Walk` |
| `screen_typed` | `typed` | What you type, as Android tells an accessibility service of it | accessibility access for the reader | `screen.typed`, `screen.keys` | `android.accessibilityservice.AccessibilityService`, `android.view.accessibility.AccessibilityEvent`, `android.view.accessibility.AccessibilityNodeInfo` | `Eyes`, `Walk` |
| `reader_state` | `pages` | What the reader itself did: started, ended, held back or paused | accessibility access for the reader | `screen.reader` | `android.accessibilityservice.AccessibilityService` | `Eyes` |

## What opens them

These classes open what the table above names, and nothing else.

| What | Uses | In |
| --- | --- | --- |
| What Android calls out, to the reader | `android.content.Context.registerReceiver`, `android.content.Context.unregisterReceiver` | `Eyes` |

## What it looks at for its own running

Also while every source is off. It reaches the ledger only as words about the recorder, such as its pace. While recording is paused, nothing is looked at.

| What | Uses | In |
| --- | --- | --- |
| Whether Aniki is on the phone, and whether it is Aniki that asks | `android.content.pm.PackageManager.checkSignatures`, `android.content.pm.PackageManager.getPackageInfo` | `Hatch`, `Wants` |
| Whether the screen is on and unlocked, because nothing is read while it isn't | `android.os.PowerManager.isInteractive`, `android.app.KeyguardManager.isKeyguardLocked` | `Eyes` |
| Which app is the keyboard, which keep passwords and which are browsers, so that the first two are never read. And which are the settings and the home screen, and what the phone calls its page for accessibility, to tell whether an app objects | `android.provider.Settings.Secure.getString`, `android.content.pm.PackageManager.queryIntentActivities`, `android.content.pm.PackageManager.queryIntentServices`, `android.content.pm.ServiceInfo` | `Around` |
| The name of an app that seems to object, for the notification that offers to pause the reader | `android.content.pm.PackageManager.getApplicationInfo`, `android.content.pm.PackageManager.getApplicationLabel` | `Pause` |
| Android's switch for the reader, to switch it on again when you tap Resume. No other class of any of the apps writes a setting | `android.provider.Settings.Secure.getString`, `android.provider.Settings.Secure.putString`, `android.provider.Settings.Secure.putInt` | `Taps` |

## What can leave

Nothing leaves the phone by itself.

| What | Uses | In |
| --- | --- | --- |
| What it has kept, to Aniki and to no other app | `android.content.ContentProvider`, `android.content.ContentValues`, `android.database.MatrixCursor` | `Hatch` |
