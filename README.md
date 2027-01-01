# Aniki

A personal recorder for one's own phone. It keeps what the phone notices, what the watch's health app has stored on the phone, and what its owner adds from files, in a ledger there. It works entirely offline: the app doesn't ask for the internet permission, so Android itself keeps it from sending or fetching anything.

Everything it reads goes through a list of doors, [docs/doors.md](docs/doors.md), and every look is logged. The build takes the finished app apart and refuses it when it finds a way of reading, or a way out, that isn't on that list.

Notifications and text messages come by way of a companion, a second app without a screen, with [a list of its own](docs/doors-companion.md). It hands what it hears to Aniki and to no other app. Aniki works without it.

A third app, the reader, reads the text on the screen, only while it is switched on in Aniki and in Android, with [a list of its own](docs/doors-reader.md). The installer brings it along if its file lies beside the script, and never switches it on. Aniki has no switch for it yet.

- `core`: formats, signal handling, checks and the list of doors, in plain Kotlin
- `store`: the ledger, a database that is only ever added to
- `record`: what keeps a recorder going
- `engine`: what turns the ledger into sleeps, places, trips and days, in plain Kotlin
- `phone`: the app
- `hand`: how a helper app hands things over to Aniki, and to Aniki alone
- `companion`: the second app, which hears notifications and reads texts
- `reader`: the third app, for the text on the screen
- `tools`: the installer, and `ledger.py`, which reads a ledger without the app

Every push is built and tried out on simulated phones. The finished app is under Releases.
