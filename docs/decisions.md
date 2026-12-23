# Decisions

What was decided, why, and what would change it. The requirements themselves are in the product document, which the owner keeps outside this repository.

1. **No internet permission.** The app doesn't declare it, so Android enforces what a promise could only state. Nothing on the phone has to be trusted with the data except the phone. What comes from outside, such as weather, comes in with the updates.

2. **Nothing about the owner in this repository.** No readings, places, names, habits or dates, not in tests, screenshots, commit messages or issues either. Examples are invented. Builds are tried on simulated devices only.

3. **A ledger that is only added to.** SQLite with triggers that refuse updates and deletes. A correction is a new entry. Everything worked out later can be thrown away and computed again, so mistakes in analysis never cost data.

4. **Blocks of readings, in a format with a second reader.** One row per reading would cost ten times the space. A block holds a few hundred readings as differences, compressed. `tools/ledger.py` reads the same bytes without the app, and a test pins the format, because the data has to outlive the app.

5. **No Google services.** Location and activity use what Android itself has. The app keeps working on phones without Google.

6. **Battery before detail.** The recorder lives on what the phone and its health apps keep anyway, takes what arrives by itself, and asks for the rest in single readings. It makes a round every quarter of an hour while the phone is in use or moving, once an hour while it rests, and leaves long work for the charger. Positions are asked for only after a sign that the phone has moved, because they cost more than everything else together. It counts what each source takes and holds the dearest back when the whole goes over 2% of the battery on two days running.

7. **The watch is left alone.** Its health tracking runs anyway, and the results reach the phone. The app reads them there, from Health Connect and from the export that the owner makes in Samsung Health. An app for the watch comes later, for sessions that the owner starts; what was written for it is on the branch `watch-for-build-6`.

8. **Samsung's sensor kit stays outside.** Its licence forbids passing it on, so it is not in this repository or in the released app.

9. **No second encryption of the ledger.** Android already encrypts the storage with the screen lock and shuts other apps out. A key kept on the same phone would add little, and a lost key would lose years. Backups do leave the app, so they get a passphrase of their own in build 2. Until then the app says that they are not encrypted.

10. **A throwaway signing key, in the open.** Every build has to carry the same signature or updates won't install, and this repository is public for now, so a real secret has nowhere to live in it. Anyone could sign an app with this key, which matters only to someone who installs apps from elsewhere under the name `app.aniki`. When the repository is private, a new key takes over by rotation (`apksigner lineage`), so the ledger stays in place.

11. **One background service, and a net under it.** The service listens. An alarm and a scheduled job check that it is alive and bring it back. Each source is guarded on its own: one that breaks is tried again later, at growing intervals, while the others go on. The installer also takes the app off the list of those that Android stops, and strips of their rights, when nobody has opened them for some months. Alarms and jobs [don't count as use](https://developer.android.com/topic/performance/app-hibernation), and the app has to work for an owner who never looks at it.

12. **Doors, and a log of every look.** The owner wants to see everything that is read, switch off any of it and trace each entry back. So there is one list of ways to read (`Doors.kt`), and the code takes from it what it opens: the number of a sensor, the name of a store, the one report of the system. Each look has a line in the ledger with its door, its right, how much was looked at and how much was kept; what arrives by itself is counted by the hour, because a line for each reading of a sensor would be larger than the readings. Each entry points at the line that brought it.

13. **The build enforces the list.** `tools/ci/apk.py` takes the finished app apart, class by class, and stops when a class uses a part of Android that is listed for another or listed nowhere. A review can miss a line; this can't. It also stops at a library nobody has decided on, at machine code of unknown origin, and at anything that looks like a model.

14. **Android's battery diary, by the right called DUMP.** It is the only witness for hours in which the recorder was down, and the only source for what the app took by Android's own count. The right is wide: with it an app could ask for almost any report of the system. So one class can ask, for one report, whose name comes from the list of doors, and of that report only the lines about screen, app in front, charger, sound, camera and torch are kept. The right can only be given over the cable, and the app does without it.

15. **Orders from the computer go to a receiver that asks for DUMP.** The cable's shell has that right, and no app has it unless it was given over the cable. That makes it the narrowest guard Android offers for this.

16. **A backup stays on the phone.** The picker is asked for folders on the phone only, and a folder of any other keeper is refused, because an online service would carry the ledger away.

17. **The libraries.** AndroidX with Compose for the screens, Kotlin's coroutines, and Google's client for Health Connect, which is the only way to read it on Android 10 to 13. The client brings Google's collections for Java along. None of them asks for the internet.

18. **Jobs clone this repository by hand.** It names its commits with SHA-256, which GitHub's own checkout step did not cope with when the first build ran.
