# Decisions

What was decided, why, and what would change it. Newest last. The requirements themselves are in the product document, which the owner keeps outside this repository.

1. **No internet permission.** Neither app declares it, so Android enforces what a promise could only state. Nothing on the phone has to be trusted with the data except the phone. Imports from outside, such as weather, come in as files.

2. **Nothing about the owner in this repository.** No readings, places, names, habits or dates, not in tests, screenshots, commit messages or issues either. Examples are invented. Builds are tried on simulated devices only.

3. **A ledger that is only added to.** SQLite with triggers that refuse updates and deletes. A correction is a new entry. Everything worked out later can be thrown away and computed again, so mistakes in analysis never cost data.

4. **Blocks of readings, in a format with a second reader.** One row per reading would cost ten times the space. A block holds a few hundred readings as differences, compressed. `tools/ledger.py` reads the same bytes without the app, and a test pins the format, because the data has to outlive the app.

5. **No Google services.** Location, activity and transfer use what Android itself has. The app keeps working on phones without Google, and no other company's code runs in it.

6. **Watch to phone over plain Bluetooth.** Google's data layer needs its services and can go through its cloud. A serial Bluetooth connection between two paired devices needs neither. The watch deletes a reading only after the phone has stored it and said so.

7. **Samsung's sensor kit stays outside.** Its licence forbids passing it on, so it is not in this repository or in the released apps. The owner downloads it, a script translates it and puts it on the watch, and the app finds it there by the names of its classes. When it is missing or changes, the rest goes on.

8. **No second encryption of the ledger.** Android already encrypts the storage with the screen lock and shuts other apps out. A key kept on the same phone would add little, and a lost key would lose years. Backups do leave the phone, so they get a passphrase of their own in a later build. Until then the app says that they are not encrypted.

9. **A throwaway signing key, in the open.** Every build has to carry the same signature or updates won't install, and this repository is public for now, so a real secret has nowhere to live in it. Anyone could sign an app with this key, which matters only to someone who installs apps from elsewhere under the name `app.aniki`. When the repository is private, a new key takes over by rotation (`apksigner lineage`), so the ledger stays in place.

10. **One background service, and a net under it.** The service listens. An alarm and a scheduled job, a quarter of an hour apart, check that it is alive and bring it back. Each source is guarded on its own: one that breaks is tried again later, at growing intervals, while the others go on.

11. **Jobs clone this repository by hand.** It names its commits with SHA-256, which GitHub's own checkout step did not cope with when the first build ran.
