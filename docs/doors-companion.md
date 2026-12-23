# What Aniki's companion can read, and through what

Written from `Doors.kt`; change it there. The build takes the finished app `app.aniki.companion` apart and compares it with these tables. It
fails when a class uses something that is listed for another, or that is listed nowhere.

The companion has no screen. It listens only to what is switched on in Aniki, takes out codes, passwords and card numbers before
anything is stored, and hands the rest to Aniki, which writes it into the ledger with the door it came through.

## Doors

| Door | Source | What it is | Right | Fills | Uses | In |
| --- | --- | --- | --- | --- | --- | --- |
| `notifications` | `notices` | Notifications, as Android hands them to a listener | notification access for the companion | `phone.notices`, `phone.notice_words`, `phone.notices_gone` | `android.service.notification`, `android.app.Notification`, `android.app.Person` | `Ears` |
| `players` | `playing` | What players tell Android about what they play, never the sound itself | notification access for the companion | `phone.playing` | `android.media.session`, `android.media.MediaMetadata` | `Players` |
| `text_messages` | `texts` | The phone's text messages | the companion's right to read them, and on Android 17 the one for what the system keeps back | `phone.texts`, `phone.text_words` | the store `sms`, `android.provider.Telephony`, `android.content.ContentResolver.query` | `Texts` |

## What it looks at for its own running

Also while every source is off. It reaches the ledger only as words about the recorder, such as its pace. While recording is paused, nothing is looked at.

| What | Uses | In |
| --- | --- | --- |
| Whether Aniki is on the phone, and whether it is Aniki that asks | `android.content.pm.PackageManager.checkSignatures`, `android.content.pm.PackageManager.getPackageInfo` | `Hatch`, `Wants` |
| Having Android bind the listener again, once Aniki wants it to listen | `android.service.notification.NotificationListenerService.requestRebind` | `Wants` |

## What can leave

Nothing leaves the phone by itself.

| What | Uses | In |
| --- | --- | --- |
| What it has heard, to Aniki and to no other app | `android.content.ContentProvider`, `android.content.ContentValues`, `android.database.MatrixCursor` | `Hatch` |
