The recorder, for the phone and for the watch. Both apps keep what they notice in a ledger on the phone. Neither asks for the internet permission, so nothing can leave by itself.

## Before you start

Download the five files below into one folder on your computer: `aniki-phone.apk`, `aniki-watch.apk`, `install.ps1` (Windows), `install.sh` (Mac and Linux) and `ledger.py`. Open a terminal in that folder. On Windows 11, right-click in the folder and choose *Open in Terminal*.

Each step below gives the command for Windows first and then the one for a Mac or Linux.

## Phone

1. On a Samsung phone, switch off *Settings, Security and privacy, Auto Blocker*. While it is on, the phone refuses apps from outside the stores and takes no commands over the cable. Switch it on again when you are done; installing an update needs it off once more.
2. *Settings, About phone, Software information*: tap *Build number* until the phone says that developer mode is on. Then *Settings, Developer options*: switch on *USB debugging*.
3. Connect the cable and run

       powershell -ExecutionPolicy Bypass -File .\install.ps1 phone
       bash install.sh phone

   The phone asks whether it may trust the computer, and the script asks whether to allow the app everything it can use.
4. Open Aniki. What is still missing stands under *To record more*, each with its own button. Health Connect always does, because Android has its own page for it.
5. *Settings, Battery, Background usage limits, Never sleeping apps*: add Aniki. Without this, Samsung phones put recorders to sleep after a few days.
6. In Aniki, under *Checks*, pick a folder for the nightly backup. Until then, the only copy is on the phone.

You can refuse anything. The rest goes on without it, and the *Sources* screen says what is missing.

## Watch

1. Connect the watch to the same Wi-Fi as the computer.
2. *Settings, About watch, Software information*: tap *Software version* until the watch says that developer mode is on. Then *Settings, Developer options*: switch on *ADB debugging*, *Turn off automatic Wi-Fi* and *Wireless debugging*. Under *Wireless debugging*, choose *Pair new device*.
3. Run

       powershell -ExecutionPolicy Bypass -File .\install.ps1 watch
       bash install.sh watch

   and type in the address and the code the watch shows.
4. Open Aniki on the watch once. It hands over to the phone by Bluetooth, every quarter of an hour.
5. When everything is installed, switch *Wireless debugging* and *Turn off automatic Wi-Fi* off again. They use the battery.

## Single heartbeats

The watch's own sensors give a heart rate. The time between single beats, sweat response and skin temperature only come through Samsung's sensor kit, which nobody but Samsung may hand out. Without it, everything else works.

1. Download the *Samsung Health Sensor SDK* from https://developer.samsung.com/health/sensor. It is free, behind a sign-in and Samsung's licence.
2. Run this with the name of the file you downloaded:

       powershell -ExecutionPolicy Bypass -File .\install.ps1 kit samsung-health-sensor-sdk.zip
       bash install.sh kit samsung-health-sensor-sdk.zip

3. On the watch: *Settings, Apps, Health Platform*. Tap the title about ten times, until it says *Dev mode*. Samsung only opens the kit to test apps there.
4. Open Aniki on the watch and choose *Hand over now*. The watch then says that the kit works, or why it doesn't.

It records every beat from 22:00 to 09:00. The watch app can change that to all day or to never.

## After a week

*Checks* in the phone app answers the five questions this build is for: whether recording keeps going, whether the nights are whole, which sensors sleep with the screen, who writes to Health Connect, and what a day costs. *Share the report* sends the answers wherever you like. The report describes the devices and names the apps that write to Health Connect; places, contacts, readings and other apps stay out of it.

## Later

- An update installs over the old version and keeps everything.
- `install.ps1 backup <folder>` or `install.sh backup <folder>` copies the backup files to the computer, and `python ledger.py` reads them there without the app.
- Removing the app removes its ledger. Copy the backups first.
