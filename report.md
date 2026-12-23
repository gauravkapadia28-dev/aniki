# Simulated phone: 67 of 70 passed

- Android 10 (API 29), Android SDK built for x86_64
- Everything allowed: {'missing': ['bluetooth', 'guna', 'health', 'notices', 'playing', 'steps', 'texts', 'walk'], 'waiting': ['export'], 'working': ['apps', 'audio', 'battery', 'calendar', 'calls', 'cells', 'clock', 'device', 'diary', 'hold', 'humidity', 'installed', 'light', 'near', 'network', 'places', 'pressure', 'screen', 'sensors', 'settings', 'temperature']}
-   health: missing, Health Connect needs an update or isn't installed
-   export: waiting, export
-   steps: missing, This device has no such sensor
-   walk: missing, This device counts no steps, so a walk goes unnoticed
-   bluetooth: missing, This phone has no Bluetooth
-   notices: missing, Aniki's companion isn't on this phone. The install script brings it along
-   playing: missing, Aniki's companion isn't on this phone. The install script brings it along
-   texts: missing, Aniki's companion isn't on this phone. The install script brings it along
-   guna: missing, Guna isn't on this phone
- A round at rest: 0.1 s awake, 0.04 s of processor time; 0.00 s in the 90 s before it
- On the way it asks: ['UpdateRecord[gps app.aniki(10146 foreground) Request[ACCURACY_FINE gps requested=+4m0s0ms fastest=+4m0s0ms] null]']
- Minutes between the positions of the trip: [], and 1 on arriving
- What it took by its own count: {'capacity_mAh': 1000, 'mAh': {'installed': 0.007124010055555556, 'screen': 1.8390555555555557e-05, 'battery': 0.0007108658888888888, 'hold': 0.15595979677777777, 'network': 9.474166666666666e-06, 'guna': 1.5583333333333333e-07, 'temperature': 0.020564603611140715, 'humidity': 0.03291449822222223, 'audio': 1.3455e-05, 'near': 0.034184105888888885, 'export': 1.5194444444444443e-07, 'apps': 0.0008833239999999999, 'calendar': 0.00016985816666666666, 'settings': 0.0003638381111111111, 'rest': 0.9460818547777777, 'health': 2.9722222222222224e-07, 'pressure': 0.03366072883333333, 'clock': 6.580888888888889e-06, 'steps': 1.3299999999999999e-07, 'notices': 0.014053927722222224, 'diary': 0.008546737888888888, 'places': 1.6013413871666669, 'cells': 0.0004255336111111111, 'sensors': 0.00015166605555555555, 'texts': 0.0004013165, 'bluetooth': 1.0183333333333334e-07, 'light': 1.0646968438333333, 'calls': 0.000244557, 'playing': 0.0085363715, 'device': 0.00011675866666666665, 'rounds': 0.8325, 'walk': 1.3194444444444446e-07}, 'android': {'busy_s': 0.005, 'awake_s': 1.043, 'satellites_s': 397.479, 'sensors_s': 96.512}}
- Lines of the app in Android's log: 66
- It took 1 s to come back after the kill
- After the kills: [('brought back by Android', 'unknown'), ('brought back by Android', 'unknown'), ('brought back by Android', 'unknown'), ('brought back by Android', None)]
- Killed without battery rights: came back by itself, said nothing
- After the update: [('brought back by Android', 'unknown'), ('the app was updated', None)]
- After the restart: [('brought back by Android', 'unknown'), ('the app was updated', 'the device restarted'), ('the device restarted', None)]
- After the restart, what was tried and failed: {}

- passed: The installer does its part (Q4)
- passed: There is a button for a round at once
- passed: No source breaks with everything allowed
- passed: Nothing waits but for the folder of the export
- passed: No crash with everything allowed
- passed: The ledger has phone.location
- passed: The ledger has phone.apps
- passed: The ledger has phone.screen
- passed: The ledger has phone.battery
- passed: The ledger has phone.network
- passed: The ledger has phone.installed
- passed: The ledger has phone.sensors
- passed: The ledger has phone.device
- passed: The ledger has phone.light
- passed: Without the companion its sources say that it is missing, and the rest goes on (R14)
- passed: The installer brings the companion along, and gives it its two rights (R14)
- passed: Then its sources work, and Android has it listen
- passed: It has seen that the phone stays where it is (R15)
- passed: At rest it asks for no position (R15)
- passed: At rest it listens to no sensor but those that count by themselves (B3)
- passed: At rest nothing of it keeps the phone awake (B2)
- passed: The next look is an hour off (B2)
- passed: In a minute and a half of rest it does next to nothing (B2)
- passed: A round is over in seconds (B2)
- passed: Leaving the Wi-Fi is a sign that the phone has moved (R15)
- passed: Then it asks, once in four minutes (R15)
- passed: It sees where the phone goes (R15)
- passed: Back on a Wi-Fi one more position is enough (R15)
- passed: The positions lie minutes apart (R15)
- passed: At 15% it slows down and writes it down (B4)
- passed: At 15% the screen says so (B4)
- passed: At 8% it slows down and writes it down (B4)
- passed: At 8% the screen says so (B4)
- passed: With a low battery it asks for no position, even on the way (B4)
- passed: With enough in it, it goes on as before (B4)
- passed: Paused, it stops
- passed: And nothing wakes it
- passed: It has counted what each source took (B5)
- passed: One tap, and it goes on
- passed: Without a passphrase there is no backup (L12)
- passed: Two that differ aren't taken
- passed: A passphrase can be chosen
- FAILED: A folder can be picked -- new folder: False
- FAILED: The first backup file is there (L10) -- /sdcard/:
Alarms
Android
DCIM
Download
Movies
Music
Notifications
Pictures
Podcasts
Ringtones
ui.xml

/sdcard/Alarms:

/sdcard/Android:
data
obb

/sdcard/Android/data:
com.google.android.apps.docs
com.google.android.apps.maps
com.google.android.gms
com.google.android.googlequicksearchbox
com.google.android.videos
com.google.android.youtube

/sdcard/Android/data/com.google.android.apps.docs:
cache
files

/sdcard/Android/data/com.google.android.apps.docs/cache:

/sdcard/Android/data/com.google.android.apps.docs/files:
pinned_docs_files_do_not_edit

/sdcard/Android/data/com.google.android.apps.docs/files/pinned_docs_files_do_not_edit:

/sdcard/Android/data/com.google.android.apps.maps:
cache
files
testdata

/sdcard/Android/data/com.google.android.apps.maps/cache:

/sdcard/Android/data/com.google.android.apps.maps/files:

/sdcard/Android/data/com.google.android.apps.maps/testdata:

/sdcard/Android/data/com.google.android.gms:
files

/sdcard/Android/data/com.google.android.gms/files:

/sdcard/Android/data/com.google.android.googlequicksearchbox:
files

/sdcard/Android/data/com.google.android.googlequicksearchbox/files:
download_cache
pending_blobs
- passed: Android's own log holds nothing of what was recorded (G9)
- passed: Without ACTIVITY_RECOGNITION the rest goes on (G4)
- passed: Without READ_CALL_LOG the rest goes on (G4)
- passed: Without READ_CALENDAR the rest goes on (G4)
- passed: What was taken back in Android is not asked for again (T4)
- passed: Without ACCESS_BACKGROUND_LOCATION the rest goes on (G4)
- passed: Killed, it comes back by itself (R2)
- passed: The gap has a cause (R1)
- passed: Killed again, it is back within a minute, by the alarm or by Android itself (R2)
- passed: Killed again, it is back within a minute, by the timer or by Android itself (R2)
- passed: Nothing stored was lost
- passed: While it records, it says nothing (S2)
- passed: Without battery rights it comes back or says that it can't (S2)
- passed: Once it records again, the notice is gone (S2)
- passed: Updated, it goes on by itself (Q2)
- passed: The update kept the ledger (Q2)
- passed: After a restart it starts by itself (R2)
- passed: The restart is the known cause of the gap (R1)
- passed: The restart lost nothing
- passed: With developer options off everything goes on (Q3)
- passed: What is kept elsewhere waits until the phone has started up
- passed: Asked for, everything is read again
- FAILED: The restart has set the clock back by days -- -20.250244140625
- passed: With the clock set back, places and app use go on (L4)
- passed: The companion listens again after a restart (R11)
- passed: No crash in all of this
