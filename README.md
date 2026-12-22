# Aniki

A personal recorder for one's own phone. It keeps what the phone notices, and what the watch's health app has stored on the phone, in a ledger there. It works entirely offline: the app doesn't ask for the internet permission, so Android itself keeps it from sending or fetching anything.

Everything it reads goes through a list of doors, [docs/doors.md](docs/doors.md), and every look is logged. The build takes the finished app apart and refuses it when it finds a way of reading, or a way out, that isn't on that list.

- `core`: formats, signal handling, checks and the list of doors, in plain Kotlin
- `store`: the ledger, a database that is only ever added to
- `record`: what keeps a recorder going
- `phone`: the app
- `tools`: the installer, and `ledger.py`, which reads a ledger without the app

Every push is built and tried out on simulated phones. The finished app is under Releases.
