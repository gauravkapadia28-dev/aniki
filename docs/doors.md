# What Aniki can read, and through what

Written from `Doors.kt`; change it there. The build takes the finished app `app.aniki` apart and compares it with these tables. It
fails when a class uses something that is listed for another, or that is listed nowhere.

## Doors

| Door | Source | What it is | Right | Fills | Uses | In |
| --- | --- | --- | --- | --- | --- | --- |
| `health_connect` | `health` | Health Connect | one right for each kind of record | `health.*` | `androidx.health.connect.client` | `Health`, `HealthType`, `HealthTypesKt` |
| `export_folder` | `export` | The folder with Samsung Health's exports | the folder you chose | `samsung.*` | `android.provider.DocumentsContract`, `android.content.ContentResolver.openInputStream` | `OwnersFolder`, `SamsungExports` |
| `step_counter` | `steps` | The step counter | ACTIVITY_RECOGNITION | `phone.steps` | sensor number 19 |  |
| `movement_on_a_walk` | `walk` | The movement sensor, for a minute of a walk | none | `phone.walk` | sensor number 1 |  |
| `screen` | `screen` | Screen on, off and unlocked, as Android calls it out | none | `phone.screen` | the call `android.intent.action.SCREEN_ON`, the call `android.intent.action.SCREEN_OFF`, the call `android.intent.action.USER_PRESENT`, the call `android.intent.action.DREAMING_STARTED`, the call `android.intent.action.DREAMING_STOPPED` |  |
| `usage_log` | `apps` | Android's log of app use | usage access | `phone.apps` | `android.app.usage` | `Apps` |
| `sound` | `audio` | Where sound goes, never the sound itself | none | `phone.audio` | the call `android.media.VOLUME_CHANGED_ACTION`, the call `android.media.RINGER_MODE_CHANGED`, `android.media` | `Audio` |
| `movement_in_the_hand` | `hold` | The movement sensor, while the screen is on | none | `phone.hold` | sensor number 1 |  |
| `settings` | `settings` | Android's settings for screen, sound and flight mode | none | `phone.settings` | `android.provider.Settings.System`, `android.provider.Settings.Global`, `android.content.res.Configuration`, `android.database.ContentObserver`, `android.content.ContentResolver.registerContentObserver` | `PhoneSettings` |
| `wallpaper` | `wallpaper` | The number and the main colours of the wallpaper, never the picture | none | `phone.wallpaper` | `android.app.WallpaperManager`, `android.app.WallpaperColors` | `Wallpaper` |
| `next_alarm` | `alarm` | For when the next alarm clock is set, and by which app | none | `phone.alarm` | the call `android.app.action.NEXT_ALARM_CLOCK_CHANGED`, `android.app.AlarmManager.getNextAlarmClock`, `android.app.AlarmManager.AlarmClockInfo` | `NextAlarm` |
| `location` | `places` | Android's network location service, and the positions other apps ask for | ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION, ACCESS_BACKGROUND_LOCATION | `phone.location`, `phone.moves` | `android.location` | `Places` |
| `motion_alarm` | `places` | The sensor that rings once when the phone is moved | none | `phone.moves` | sensor number 17, `android.hardware.TriggerEvent`, `android.hardware.TriggerEventListener`, `android.hardware.SensorManager.requestTriggerSensor`, `android.hardware.SensorManager.cancelTriggerSensor`, `android.hardware.SensorManager.getDefaultSensor` | `Places` |
| `wifi_stays` | `places` | Whether the phone is on a Wi-Fi that stays in its place, without its name | none | `phone.moves` | `android.net.ConnectivityManager`, `android.net.Network`, `android.net.NetworkCapabilities` | `Places` |
| `connection` | `network` | Which connection is in use, and the name of the Wi-Fi | ACCESS_FINE_LOCATION | `phone.network` | `android.net.ConnectivityManager`, `android.net.Network`, `android.net.NetworkCapabilities`, `android.net.wifi` | `NetworkState` |
| `cells` | `cells` | The mobile cells in reach | ACCESS_FINE_LOCATION | `phone.cells` | `android.telephony` | `Cells` |
| `operator` | `operator` | Which country's mobile network the phone is on, and whose SIM it has | none | `phone.operator` | `android.telephony.TelephonyManager` | `Operator` |
| `car_screen` | `car` | Whether Android Auto shows the phone on a car's screen | none | `phone.car` | the store `androidx.car.app.connection`, the call `androidx.car.app.connection.action.CAR_CONNECTION_UPDATED`, `android.content.pm.PackageManager.resolveContentProvider` | `CarScreen` |
| `light` | `light` | The light sensor | none | `phone.light` | sensor number 5 |  |
| `light_by_day` | `light_day` | Android's own count of the light around the lit screen, for the last seven days | ACCESS_AMBIENT_LIGHT_STATS | `phone.light_day` | `android.hardware.display.DisplayManager`, `java.lang.Class.getMethod`, `java.lang.reflect` | `LightDay` |
| `near` | `near` | The sensor for something close to the screen | none | `phone.near` | sensor number 8 |  |
| `pressure` | `pressure` | The barometer | none | `phone.pressure` | sensor number 6 |  |
| `temperature` | `temperature` | The thermometer | none | `phone.temperature` | sensor number 13 |  |
| `humidity` | `humidity` | The humidity sensor | none | `phone.humidity` | sensor number 12 |  |
| `bluetooth` | `bluetooth` | Bluetooth devices, as Android calls them out, and how full they are | BLUETOOTH_CONNECT | `phone.bluetooth` | the call `android.bluetooth.device.action.ACL_CONNECTED`, the call `android.bluetooth.device.action.ACL_DISCONNECTED`, `android.bluetooth`, `java.lang.Class.getMethod`, `java.lang.reflect` | `Bluetooth` |
| `paired_devices` | `paired` | The list of paired Bluetooth devices | BLUETOOTH_CONNECT | `phone.paired` | `android.bluetooth` | `Paired` |
| `call_list` | `calls` | The phone's call list | READ_CALL_LOG | `phone.calls` | the store `call_log`, `android.provider.CallLog` | `Calls` |
| `contacts` | `contacts` | The names and numbers in the phone's contacts | READ_CONTACTS | `phone.contacts` | the store `com.android.contacts`, `android.provider.ContactsContract` | `Contacts` |
| `calendar` | `calendar` | The phone's calendar | READ_CALENDAR | `phone.calendar` | the store `com.android.calendar`, `android.provider.CalendarContract` | `CalendarEvents` |
| `photos` | `photos` | The phone's list of photos and videos, and in each photo the lines about where it was taken | READ_MEDIA_IMAGES, READ_MEDIA_VIDEO, READ_EXTERNAL_STORAGE, ACCESS_MEDIA_LOCATION | `phone.photos` | the store `media`, `android.provider.MediaStore`, `android.media.ExifInterface`, `android.content.ContentResolver.openFileDescriptor`, `android.os.ParcelFileDescriptor` | `Photos` |
| `recordings` | `recordings` | The phone's list of sound recordings, and the length of one from its file where the list has none | READ_MEDIA_AUDIO, READ_EXTERNAL_STORAGE | `phone.recordings` | the store `media`, `android.provider.MediaStore`, `android.media.MediaMetadataRetriever`, `android.content.ContentResolver.openFileDescriptor`, `android.os.ParcelFileDescriptor` | `Recordings` |
| `weather_file` | `weather` | The file with the weather of many cities that comes inside Aniki | none | `world.weather` | `android.content.res.AssetManager`, `android.content.Context.getAssets` | `CityWeather` |
| `battery` | `battery` | What Android says of the battery | none | `phone.battery`, `phone.power`, `phone.capacity` | the call `android.intent.action.BATTERY_CHANGED`, the call `android.intent.action.ACTION_POWER_CONNECTED`, the call `android.intent.action.ACTION_POWER_DISCONNECTED`, the call `android.os.action.POWER_SAVE_MODE_CHANGED`, the call `android.os.action.DEVICE_IDLE_MODE_CHANGED`, `android.os.BatteryManager`, `android.content.Context.registerReceiver`, `android.os.PowerManager.isDeviceIdleMode`, `android.os.PowerManager.isPowerSaveMode`, `android.os.PowerManager.isInteractive`, `android.os.PowerManager.addThermalStatusListener`, `android.os.PowerManager.removeThermalStatusListener`, `android.os.PowerManager.OnThermalStatusChangedListener` | `Battery`, `BatteryKt` |
| `battery_diary` | `diary` | Android's own battery diary | DUMP, usage access | `phone.diary` | the report `batterystats` |  |
| `clock` | `clock` | The clock and the time zone | none | `phone.clock` | the call `android.intent.action.TIMEZONE_CHANGED`, the call `android.intent.action.TIME_SET`, `android.provider.Settings.Global` | `Clock` |
| `installed_apps` | `installed` | The list of installed apps | QUERY_ALL_PACKAGES | `phone.installed` | `android.content.pm.PackageManager.getInstalledPackages`, `android.content.pm.PackageManager.getApplicationLabel` | `Installed` |
| `sensor_list` | `sensors` | The list of sensors | none | `phone.sensors` | `android.hardware.SensorManager.getSensorList` | `SensorList` |
| `about_the_phone` | `device` | Model and software version | none | `phone.device` | `android.os.Build`, `java.lang.Class.getField`, `java.lang.reflect.Field` | `DeviceFacts` |
| `guna_entries` | `guna` | What you entered in Guna, as far as Guna hands it over | the switch in Guna's settings | `guna.*` | the store `app.guna.tracker.handover` |  |
| `your_files` | `files` | A file that you open with Aniki or share with it | the file you picked | `file.*` | `android.content.ContentResolver.openInputStream`, `android.content.ContentResolver.query`, `android.content.ContentResolver.getType`, `android.provider.OpenableColumns` | `Added` |
| `usage_totals` | `app_totals` | Android's own totals of app use | usage access | `phone.app_totals` | `android.app.usage` | `AppTotals` |
| `screen_totals` | `screen_totals` | Android's own totals of the screen | usage access | `phone.screen_totals` | `android.app.usage` | `ScreenTotals` |
| `data_use` | `app_data` | Android's count of data for each app | usage access | `phone.app_data` | `android.app.usage`, `android.content.pm.PackageManager.getPackagesForUid` | `AppData` |
| `app_storage` | `app_sizes` | Android's count of the room that apps take | usage access | `phone.app_sizes` | `android.app.usage.StorageStatsManager`, `android.app.usage.StorageStats`, `android.os.storage.StorageManager` | `AppSizes` |

The doors `notifications`, `players`, `text_messages` are opened by the companion. They have a page of their own, doors-companion.md.

The doors `screen_pages`, `screen_typed`, `reader_state` are opened by the reader. They have a page of their own, doors-reader.md.

## What opens them

These classes open what the table above names, and nothing else.

| What | Uses | In |
| --- | --- | --- |
| Sensors, by their numbers | `android.hardware.SensorManager`, `android.hardware.SensorEventListener`, `android.hardware.SensorEvent` | `SensorSource`, `Steps`, `Glance`, `Hold`, `Walk` |
| What Android calls out | `android.content.Context.registerReceiver`, `android.content.Context.unregisterReceiver` | `Announced`, `AnnouncedKt` |
| Lists that the phone or another app keeps | `android.content.ContentResolver.query` | `KeptKt`, `OwnersFolder` |
| Reports of the system | `java.lang.ProcessBuilder`, `java.lang.Process` | `SystemReport` |

## What it looks at for its own running

Also while every source is off. It reaches the ledger only as words about the recorder, such as its pace. While recording is paused, nothing is looked at.

| What | Uses | In |
| --- | --- | --- |
| How full the battery is, whether it charges, how warm it is and what it holds | `android.os.BatteryManager`, `android.os.PowerManager.isPowerSaveMode`, `android.content.Context.registerReceiver`, `java.lang.Class.forName`, `java.lang.Class.getConstructor`, `java.lang.Class.getMethod`, `java.lang.reflect` | `Power`, `Capacity` |
| Whether the screen is on and the charger connected | `android.os.PowerManager.isInteractive`, `android.content.Context.registerReceiver`, `android.content.Context.unregisterReceiver` | `Recorder` |
| Whether the phone is unlocked, so that its notification says no more than "Recording" on a locked one | `android.app.KeyguardManager.isKeyguardLocked`, `android.os.PowerManager.isInteractive` | `Notices` |
| Whether Aniki's own notification is still there, so that one you swiped away stays away. Android shows an app only its own here | `android.service.notification.StatusBarNotification.getId` | `Notices` |
| Whether the screen is on, because the widget is only drawn while it is | `android.os.PowerManager.isInteractive` | `Widgets` |
| How its last run ended | `android.app.ActivityManager`, `android.app.ApplicationExitInfo` | `Recorder` |
| How often the phone was started | `android.provider.Settings.Global` | `Time` |
| What it took from the battery itself | `android.os.health` | `CostBook` |
| Its own rights, and asking for them | `android.app.AppOpsManager`, `android.os.PowerManager.isIgnoringBatteryOptimizations`, `android.content.pm.PackageManager.isAutoRevokeWhitelisted`, `androidx.health.connect.client.PermissionController` | `PhoneNeedKt`, `NeedKt`, `MainActivity` |
| The rights that the phone knows, which app made them and which of them Aniki's apps have, for the page that lists them one by one. The test report gets one number from it, and nothing is kept | `android.content.pm.PackageManager.getInstalledPackages`, `android.content.pm.PackageManager.getPackageInfo`, `android.content.pm.PackageManager.checkPermission`, `android.content.pm.PackageManager.getApplicationInfo`, `android.content.pm.PackageManager.getApplicationLabel`, `android.content.pm.PermissionInfo`, `android.content.Context.getAssets`, `android.content.res.AssetManager` | `RightsBook` |
| Whether the list of files may be read | `android.os.Environment.isExternalStorageManager` | `PhoneNeed` |
| Which file you have just opened with it or shared with it. It is read by the door for your files, and stored once you say so | `android.content.Intent.getData` | `MainActivity` |
| Which phone this is, for the name of the ledger and for a page of Samsung's | `android.os.Build.MANUFACTURER`, `android.os.Build.MODEL` | `Aniki`, `PhoneNeed` |
| Which software it runs, to keep one copy of a report that can't be read | `android.os.Build.DISPLAY` | `SystemReport` |
| Whether Samsung Health is installed, for the first screen | `android.content.pm.PackageManager.getPackageInfo` | `MainModel` |
| Whether Guna is installed, and whether it hands anything over | `android.content.pm.PackageManager.getPackageInfo`, `android.content.pm.PackageManager.resolveContentProvider` | `Guna` |
| Whether its companion is installed and what that may do, telling it what to listen to, and fetching what it has heard | `android.content.pm.PackageManager.getPackageInfo`, `android.content.pm.PackageManager.checkPermission`, `android.provider.Settings.Secure`, `android.content.ContentResolver.call`, `android.content.ContentResolver.query` | `Mate` |

## What can leave

Nothing leaves the phone by itself.

| What | Uses | In |
| --- | --- | --- |
| The backup, locked, into the folder you chose on the phone. There it looks for its own files, and opens the newest when you try the passphrase | `android.content.ContentResolver.openOutputStream`, `android.content.ContentResolver.openInputStream`, `android.content.ContentResolver.query`, `android.provider.DocumentsContract` | `BackupFolder`, `ShelfKt` |
| A full copy, locked as well, in the place you chose on the phone | `android.provider.DocumentsContract` | `Backup` |
| The test report, once you have seen it and tapped Share | `android.content.Intent.createChooser`, `android.content.Context.startActivity`, `android.app.Activity.startActivity` | `MainActivity` |
| The day as a picture and one sentence, to the home screen, if you add the widget | `android.appwidget`, `android.widget.RemoteViews` | `Widget`, `Widgets` |
| One line in Android's own log, when the recorder isn't let start. It says nothing about you | `android.util.Log` | `RecorderService` |
