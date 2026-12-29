# Aniki: for whoever builds here

A personal recorder for one phone, for its owner alone. Read `README.md`, `docs/decisions.md`, `docs/data.md`, `docs/doors.md`, `docs/doors-companion.md` and `docs/doors-reader.md` first. What the app has to do is in a Claude Doc of the owner's, "Aniki: product requirements": its second tab numbers every requirement (R1, L2, Q4 and so on), and tests name the numbers they cover. That document wins over this repository where the two differ. Read it before starting a new build, and ask the owner before changing what it asks for.

## Rules that don't bend

1. No `INTERNET` permission in any app, and no library that wants one. No language model, large or small, and no library that runs one. `tools/ci/apk.py` stops a build that has any of these, or the camera or microphone.
2. Microphone and camera only ever by an act of the owner, never in the background. No build has them yet.
3. The app works with everything refused. A missing sensor, permission or other app is a state to show, never an error. Each new source needs a test with nothing allowed.
4. The ledger is only added to. No code updates or deletes an entry, but for `Ledger.erase`, which is there for what the owner erases (L6) and for nothing else. The format of series is pinned by `FormatTest` and `tools/test_ledger.py`; a new format gets a new number and both readers learn it.
5. A gap is unknown, never zero.
6. Nothing about the owner in this repository, which may be public: no readings, places, names, apps, habits or dates, in code, tests, screenshots, issues or commit messages. Invent examples, and don't hint at a city or a language.
7. Whatever is read comes through a door in `core/…/Doors.kt`, belongs to one source and is logged. A source that is off is not read at all. What the owner took back outside the app stays off, and the first screen doesn't ask for it again.
8. Battery first, on the phone and on the watch: live on what is kept anyway or arrives by itself, and ask for the rest sparingly. No sensor runs all day. All of it together may take 2% of a full battery a day.
9. Nothing leaves the app but the backup and the test report, each set going by the owner. A backup is locked with the owner's passphrase, and the passphrase is never stored. Nothing recorded goes into Android's own log. The companion and the reader hand what they get to Aniki alone, and take codes, passwords and card numbers out before it stores anything (`core/…/Redact.kt`).
10. Samsung's sensor kit never enters the repository or a release. Its licence forbids it.

## How it is laid out

What is shown and how: `docs/build-4.1.md`. A new stream needs its words in `core/…/Plain.kt` and its line in `phone/…/ui/Happenings.kt`; tests go through all of them.

`core` is plain Kotlin with no Android in it: put everything there that can be computed or tested without a phone. `store` is the ledger with its log of reads. `record` keeps a recorder alive and holds the sources that any device could have. `engine` is plain Kotlin as well: it reads the ledger through `Book`, writes nothing to it, and is tested on the invented people of `Invented.kt`; keep the seeds that a number is tuned on apart from those that a test measures. Its methods and daily numbers are entries in `engine/src/main/resources/register`; `docs/build-4.md` says how one is written. `phone` adds the others and the screens. `companion` is an app of its own, without a screen: it hears notifications, follows players and reads texts, for as long as `phone/…/sources/Mate.kt` asks it to. What such an app needs to hand things over, its box, Aniki's orders and the door that answers Aniki alone, is in `hand`. `reader` is a third app, without a screen as well, that reads the text on the screen, only while it is switched on in Aniki and in Android: `Eyes.kt` is the wiring, `Visit.kt` says what a visit is, `Walk.kt` reads a window. The watch app of an earlier plan rests on the branch `watch-for-build-6`.

A source is one class (see `record/…/Source.kt`): what it needs, its way of reading (kept, arrives, asked for), `start`, `visit` on a round, `flush`, `stop`. Long work goes into an `Errand`, which has a thread of its own and waits for the charger. The recorder guards each source on its own, so one may simply throw. It hands what it reads to `Recording` with the door it came in by: `look` for something that is kept elsewhere, `saw` and `write` for what arrives. Streams are described in `core/…/Streams.kt` and doors in `core/…/Doors.kt`; run `tools/write-pages.sh` after a change to either. A source that somebody else listens for, like the companion, also has `off`.

A new call of Android's needs a line in `Doors.kt`, or in the list of harmless ones in `tools/ci/doors.py` if it can tell nothing about the owner and send nothing anywhere. Until then the build stops.

## Building and trying it

GitHub Actions does all of it on every push: unit tests, lint, the app, `tools/ci/apk.py`, which takes the finished app apart, and `tools/ci/device.py`, which puts it through refusals, switches, kills, updates, backups and restarts on simulated phones with Android 12, 16 and 17. It compares the app's log of reads with Android's own record of accesses. The installers are tried on Windows and on a Mac when they change. A push to `main` also publishes a release, so work on a branch and merge when everything is green. The weather that comes inside the app is made by a workflow of its own, on Mondays and from `main` only: start it by hand before a release, so that the newest days are in it.

The simulated phones take most of an hour, so they run only for `main` and for branches named `build-…`, and not for a commit whose message begins with `WIP`. With `[look]` in the message, on any branch but `main`, one phone goes through the timeline and takes pictures. A new push cancels what is still running on the same branch.

A run leaves its results on branches that can be read with Git alone: `ci-out-<branch>-test` has `failures.md`, `apk.log` and `build.log`, and `ci-out-<branch>-phone-<version>-<reads, lives or tells>` has `report.md`, the pictures and the phone's log. They go when the branch goes.

In a cloud environment that was set up with `tools/cloud/setup.sh`, a session can compile everything and run the unit tests itself: `gradle :core:test :engine:test :store:testDebugUnitTest :record:testDebugUnitTest :phone:testDebugUnitTest :phone:lintRelease`. Where Google's Maven can't be reached, `core` and `engine` still compile with `kotlinc` alone, and the rest is left to GitHub.

The repository names its commits with SHA-256. Clone it with a Git of version 2.42 or newer.

## Style

Few comments, and those say why. Words the owner reads are plain and short, in the second person, without jargon. When something fails, say what happened and what to do. Kotlin official style; no dependency without a reason written in `docs/decisions.md`. Code from others only under a licence that allows it, with a line in `docs/borrowed.md`.
