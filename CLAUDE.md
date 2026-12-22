# Aniki: for whoever builds here

A personal recorder for one phone and one watch, for their owner alone. Read `README.md`, `docs/decisions.md` and `docs/data.md` first. What the app has to do is in a Claude Doc of the owner's, "Aniki: product requirements": its second tab numbers every requirement (R1, L2, Q4 and so on), and tests name the numbers they cover. That document wins over this repository where the two differ. Read it before starting a new build, and ask the owner before changing what it asks for.

## Rules that don't bend

1. No `INTERNET` permission in either app, and no library that wants one. `tools/ci/apk.py` stops a build that has it, or the camera or microphone.
2. Microphone and camera only ever by an act of the owner, never in the background. No build has them yet.
3. The app works with everything refused. A missing sensor, permission or other app is a state to show, never an error. Each new source needs a test with nothing allowed.
4. The ledger is only added to. No code updates or deletes an entry. The format of series is pinned by `FormatTest` and `tools/test_ledger.py`; a new format gets a new number and both readers learn it.
5. A gap is unknown, never zero.
6. Nothing about the owner in this repository, which may be public: no readings, places, names, apps, habits or dates, in code, tests, screenshots, issues or commit messages. Invent examples, and don't hint at a city or a language.
7. Samsung's sensor kit never enters the repository or a release. Its licence forbids it.

## How it is laid out

`core` is plain Kotlin with no Android in it: put everything there that can be computed or tested without a phone. `store` is the ledger. `record` keeps a recorder alive and is shared by both apps. `phone` and `watch` add their sources and screens.

A source is one class (see `record/…/Source.kt`): what it needs, `start`, `visit` every quarter of an hour, `flush`, `stop`. The recorder guards each on its own, so a source may simply throw. Its stream is described in `core/…/Streams.kt`; run `tools/write-data-page.sh` afterwards.

## Building and trying it

GitHub Actions does all of it on every push: unit tests, lint, both apps, a check of what they ask for, and `tools/ci/device.py`, which puts them through refusals, kills, updates, backups and restarts on simulated phones (Android 10 and 16) and a simulated watch. The Windows installer is tried on Windows. A push to `main` also publishes a release, so work on a branch and merge when everything is green.

Sessions without access to Google's Maven can't build the Android parts. They can compile `core` with `kotlinc` and run its tests, check the rest against a platform stub, and read the results of a run on the branches `ci-out-test`, `ci-out-phone-29`, `ci-out-phone-36` and `ci-out-watch`: `report.md`, `failures.md`, screenshots and logs.

The repository names its commits with SHA-256. Clone it with a Git of version 2.42 or newer.

## Style

Few comments, and those say why. Words the owner reads are plain and short, in the second person, without jargon. When something fails, say what happened and what to do. Kotlin official style; no dependency without a reason written in `docs/decisions.md`.
