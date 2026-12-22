# Aniki

A personal recorder for one's own phone and watch. It keeps what the sensors and the system notice in a ledger on the phone, and works entirely offline: the apps don't ask for the internet permission, so Android itself keeps them from sending or fetching anything.

- `core`: formats, signal handling, checks and the watch link, in plain Kotlin
- `store`: the ledger, a database that is only ever added to
- `record`: what keeps a recorder going, shared by phone and watch
- `phone`, `watch`: the two apps
- `tools`: the installer, and `ledger.py`, which reads a ledger without the app

Every push is built and tried out on simulated phones and a simulated watch. The finished apps are under Releases.
