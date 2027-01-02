# Build 4, and how several sessions can work on it at once

For the conversation that coordinates it, and for every thread it starts. `CLAUDE.md` holds the rules, `docs/decisions.md` the reasons for what is there, and the owner's document "Aniki: product requirements" says what the app has to do. That document is private, so read it through the Claude Docs connector. The numbers below are the ones in its second tab.

## Where things stand

| Build | What it does | State |
| --- | --- | --- |
| 1 | Records what the phone and its health apps know | Released. On trial on the owner's phone, see `docs/test-build.md` |
| 2 | Notifications, texts, what plays; locked backups; Guna's door | On the branch `build-2`. Released once build 1 has passed on the phone |
| 3 | Sleeps, places, ways, people and days on a timeline; search; files, photos, weather; erasing; restoring | On the branch `build-3`. Released after build 2 |
| 4 | What is usual, what shape the days have, and what that says about its owner | This page |

No build rests on one that hasn't passed on the phone, so nothing is merged to `main` without the owner's word. A push to `main` is a release.

## What build 4 has to do

- **The register** (E6 to E8, E18, E25): each method is an entry in a file, with its question, what it reads and the second best of that, its computation, the days it needs, its yardstick with source, people and year, what it expects, and where it comes from. A method runs, waits for more days, or waits for a source, and the app shows which.
- **Daily numbers** (E4, E20, E21): each has its sources in order of preference, says which it used and how much of the day that saw, and stays blank below its minimum. What arrives late lands on its own day.
- **Three computations** (E5): the usual range, formulas with their yardsticks, and rhythms with states.
- **Statements** (S6, E9, E23 to E25): the Portrait, in chapters. Each says how sure it is, what it rests on, which rival comes closest and what would change it. The days that follow keep the score.
- **Now and the question bar** (S5, S7).
- **Two versions** (V3, V4, V6): one from the devices alone, one with what the owner enters. Entered is whatever begins with `guna.`, `said.` or `file.`. The version alone never reads those, and a test takes them out of the ledger to prove it.
- **No illness is named** (P3), and a night's work ends within 15 minutes with five years in the ledger (E19).

## First, by one thread alone: the floor

Everything else stands on these, so nobody else starts before they are merged into `build-4`. The thread stays afterwards and looks after the floor.

1. `engine/…/Figures of a day`: a measure with its ways, in the order in which they are trusted, and the share of the day each of them saw. They are written with the chapters and follow the same law (E1): the same ledger gives the same numbers.
2. `engine/…/Register`: the reader of `engine/src/main/resources/register/*.json`. It refuses an entry that names no expectation, or a yardstick without its source, people and year.
3. `engine/…/Night`: runs what is due, method by method, each guarded by itself, within a time it is given, and goes on where it stopped.
4. `phone/…/made`: figures and results beside the chapters, for both versions. It can still be thrown away as a whole.
5. The switch between the versions, and the two new tabs *Now* and *Portrait*, still empty. *Reads*, *Sources* and *Checks* move under *Recorder*, as the requirements have it. `tools/ci/device.py` learns the new way there.
6. For each kind of piece below, one worked example with its test, so that the others can copy the pattern.

## What the floor offers

| For | Take | The example to copy |
| --- | --- | --- |
| A number for each day | An entry under `measures` in your chapter's file. Its ways stand in the order in which they are trusted. `common.json` has those that several chapters read | `sleep_hours` in `common.json` |
| A method | An entry under `methods`. `compute` names a computation, and `with` has its numbers and words | `sleep.json`, tested by `register/SleepTest.kt` |
| A task of build 6 | `register/six/r6b07.json` with a `chapter` and the lists `measures`, `methods`, `questions`, `cases` and `tools`, named in `six/files.txt`, and beside it `six/R6b07.kt`, named in `Pieces` | `RegisterTest.kt` |
| Something for the version with what is entered alone | `"guna": true` at a measure, method, question or case. `register.on(side)` is what a version knows | `NightTest.kt` |
| A method or tool that takes long | `"heavy": true` for once a week, or `"every": 28` in days. A method that foretells something puts what takes long into `work.fit { … }`; a tool needs its function in `Piece.tools`, and others read it with `known.kept("its_name")` | `NightTest.kt` |
| A tool that says more about a finding | A `Beside` in `Piece.besides`, with the id of its row in `tools` | `BesideTest.kt` |
| A number whose family isn't on the map of causes yet | Its id or its family under `groups` in `register/causes.json`, or an arrow of its own there, with a source or "by reason" | `CausesTest.kt` |
| A tool that says a sentence on the page of a number | A `NumberFact` in `Piece.facts`, with the id of its row in `tools`, which also names what it reads beside the number | `FactsTest.kt` |
| A measure that the open search leaves alone | `"search": false` | `TableTest.kt` |
| A method that rests on something else than daily numbers | An empty `reads`, and `of` with what it reads. Its computation calls `work.over(from, to)`, and throws `Lacking` if something isn't there | `NightTest.kt` |
| A comparison with others | A `yardstick` with source, people, year, where the number stands, and the numbers | `averages.json`, `Formulas.kt` |
| A computation | A line in `computes` of your file. It gets a `Work` with the valid figures and with everything else that is known, and returns names with values. It throws `NotYet` when days are missing, calls `go()` now and then if it is slow, and names the days it used with `only()` | `Usual.kt`, `Rhythms.kt`, `Statements.kt`, `Trends.kt` |
| Where somebody was | `known.places` has the position of every place, by the number that the `what` of a stay and the `from` and `to` of a trip have in `known.episodes` | `FiguresTest.kt` |
| Whom there was to do with | `known.ties(tie)`: people, groups, apps or devices, once for each chapter, with their days and ways. Somebody has one name in all of them | `BothTest.kt` |
| Every single reading of a kind | `rows:looks` in `of`, and `known.rows("looks")`: the rows of each date. `Rows.kt` lists the gatherings and says what each row holds, and any stream can be asked for by its own name. A task brings one of its own with `gathers` in its `Piece` | `RowsTest.kt` |
| What held at some moment | `known.stateAt("sound", at)`, the last row before it, with the same `rows:` in `of` | `RowsTest.kt` |
| Times with a beginning and an end | `spells` in your `Piece`, `spells:name` in `of` and `known.spells(name)`. One that still runs has no end | `RowsTest.kt` |
| What was written or played | `texts:others_words`, `own_words`, `notes` or `titles` in `of`, and `known.texts(name, from, to)`. For what runs once a week alone. Never put a word of it into a result | `RowsTest.kt` |
| A number made of other numbers | `"from": "derived"` at a way, with `by`, the name of a `Deriving` among the `derivings` of your `Piece`, and `of`, which names all that it reads: measures by their ids, and `rows:`, `hours:`, `spells:` or `known:ties`, with what the spells read as well. It sees a date and what was known by then (`Before`), and never a later day. What needs all that is known, like a habit, goes through `weekly`, which ends with the last Sunday before the day. Its figures are read like all others | `DerivedTest.kt` |
| Rows that can't be told without the weeks before | `listings` in your `Piece`: a `Listing` with what it reads and how it is made. It is read like a gathering | `DerivedTest.kt` |
| The apps, and the name behind a number | `known.apps`, and `known.nameOf(stream, field, number)` for a page that shows it | `RowsTest.kt` |
| Several witnesses, and doubt handed on | `Witnesses.weigh` and `Witnesses.handOn` | `WitnessesTest.kt` |
| Days from a source that stands in | `tendency` does it by itself: what the source told on the days that a better one saw as well says how much it counts, from 28 such days on | `StatementsTest.kt` |
| The doubt of the days below a result | `work.handOn(sure, before)`, and `"rests" to work.sure` to show it | `Rhythms.kt` |
| How sure a number is | `Figure.sure`: the certainty of the episodes it comes from, times how sure home or work is. It is 1 for what a device counted by itself, and what was read during a night is as sure as that night | `FiguresTest.kt` |
| The same with a source taken out | `known.sources` and `known.without(source, measure)`, for the last thirteen finished chapters. Both are empty until a night has worked it out | `Less.kt`, `BothTest.kt` |
| A question | A form in `Questions.kt` | "how much" |
| A screen | `model.worked(LocalSide.current)` has figures, results, methods and `known`. `besides` asks both versions, and `beside` writes the other one's value below | `ui/WorkedPages.kt` |
| Tests | `Kept.of(one)` works out both versions of an invented person in memory. `one.without(…)` takes sources away, `one.with(…)` adds entries. With `phone = false` there is only the life, which is fast enough for hundreds of people | `NightTest.kt`, `StatementsTest.kt` |

What the computations take and say. `usual` and `against` are described in their own files. `tendency` makes a statement about the days of the next seven dates, and about tomorrow: `with` has the words for `yes` and `no`, and `below`, `above` or both, and `"on": "weekdays"` or `"weekends"` looks at those days alone. Where it isn't about every day, `next` says about which, such as `days after a miss`. It needs 28 days to be judged fairly. Whatever returns `says` and `sure` also appears on *Portrait*.

| `compute` | Reads | `with` | Says |
| --- | --- | --- | --- |
| `timing` (as before) | a time of the clock | `over` (14) | `middle`, `spread`, `days`, `nearest` |
| `day` | a measure that shows on which days somebody was looking, such as `screen_hours` or `sleep_hours` | `kind` of episode (required) | `hours` (24 shares), `fullest_from`, `emptiest_from`, `stability`, `variability`, `amplitude`, `index` (sleep regularity), `days` |
| `week` | one measure | `clock` | `weekdays` (7 middles from Monday), `highest`, `lowest`, `apart` (weekend less Monday to Friday), `sure`, `weeks`, `days` |
| `year` | one measure, two years of it | `clock` | `highest`, `lowest`, `swing`, `drift` a year, `sure`, `years`, `days` |
| `phases` | one or more measures | `clock` | `says`, `sure`, `rival`, `rival_sure`, `days`, and if there are phases: `phases`, `now`, `now_sure`, `now_for_days`, `now_usually_lasts`, `share`, `lasts`, `middles`, `began` |
| `trend` | one measure, 56 valid days or more. Not for one that is the same on most days | the words for `up` and `down` | a statement: `says`, `sure`, `before`, `late`, and the rest that `tendency` has |

`"clock": true` is for measures in hours of the clock, and holds for all that the method reads.

A day counts in full however old it is (E30). `over` is only for a question about the last days, or a number that depends on how long its stretch is.

`phases` lays four explanations beside each other: every day alike, a drift, kinds of days in no order, or phases that last. The week is taken out first. It says there are phases only if they explain the days better than the other three.

`Formulas.kt` also has `among` (a place among 100 people), `curve` (between published points), `age` and `body_mass`. `Witnesses.learn` tells from their agreement alone how reliable several sources are, and `Witnesses.judge` works out a web of inferences in which doubt is handed on. Nothing uses these two so far: no number for a day has three sources that err apart, and no method reads the result of another. A result may carry `in_words`, `mind_that` and `advice`, which the page of a method shows first. A measure stands in one file only: `night_oxygen`, `travel_hours`, `fitness`, `weight` and `height` are in `averages.json`, and any chapter may read them.

Give each measure the words that somebody would type for it, under `words`: the question bar finds it only by those and by its title. The page of a method shows whatever its result says, with `_` as a space, so choose names that can be read.

Each measure also has `high` and `low`: what a day with much or little of it is called in a sentence about a finding, such as "many steps" and "few steps". Both are needed, and no two measures share one. `family` names the measures that rest partly on the same readings, such as `sleep` for the length and the end of a night. That they go together on the same day is no finding. Leave it out for a measure that shares its readings with no other.

How an entry is written:

- A way has `id`, `title`, `from` (`episodes` with a `kind`, `entries` or `series` with a `stream`, `steps`, or `ties` with a `tie`), `take` (`sum`, `mean`, `median`, `low`, `high`, `spread`, `count`, `first`, `last`, `longest`, `begins`, `ends`, `middle`) and `seen`. `during` is `day`, `night` or `awake`. `where` narrows it down to the entries or episodes that have all the values it names, and `unless`, written the same way, leaves out those that have all of its values. One without the field is not left out. A yes or no is asked for as `"true"` or `"false"`. A `field` such as `binning_data.rmssd` is a value for each moment out of the file that Samsung keeps beside a row. A sleep has the field `asleep_min`, and with a watch that tells them apart also `awake_min`, `deep_min` and `rem_min`.
- A derived way has only `id`, `title`, `by`, `of`, `times` and `guna`. All ways of such a measure are derived. With `"guna": true`, or if it reads something that only the version with what is entered knows, the version alone takes the next way.
- `seen` says how it can be told that somebody was looking: `"phone"`, `"value"` when one value stands for the day, or `{"source": …}`, `{"entries": …, "minutes": …}`, `{"episodes": […]}`. `least` is the share of the day below which the number stays blank. `none` is what it is when somebody looked and there was nothing. Without it, that day is blank too.
- An entry counts on the day in which it begins. A sleep entered in Guna counts on the date on which it ends. What is for one date counts on that date, and a summary of several (`day_span`) is read by no number.
- `reads` names measures. A list in the place of a name holds those that stand in for each other, the best first.
- `view` is `day`, `week` or `none`: how far ahead what `expects` describes reaches, a day, a week, or nothing at all. Anything else, or nothing, is refused.
- A measure that reads a stream beginning with `guna.`, `said.` or `file.` is blank in the version alone, or takes the next way.
- A word that nobody knows is an error, and `RegisterTest` shows it. `version` goes up when a computation changes and the same readings give something else. Whoever raises a version puts the old entry, exactly as it was with its `chapter`, in `engine/src/main/resources/register/old/<id>@<version>.json`, and its file name on a line of `all.txt` there. Whoever changes what a computation gives adds a new name for it, such as `usual_2`, and leaves the old one in the code. An old version that looks a day or a week ahead runs once a week beside the present one, and leads again where it does better (E34). An old version whose entry says the same as a later one can't be run as it was, because only the code below it changed, so it has no turn: give what changes in the code a name of its own. A measure that nothing but an old version reads goes there too, as `<id>.json`, with its name in `all.txt`: it is worked out as before and shown nowhere. What a computation that is gone leaves behind is listed in `Register.lost`, and a test refuses it.
- "Doc 3 v2" holds private details beside its methods. Take the method, the paper and its numbers, and nothing about the owner.

Some kinds of entry in Guna feed no daily number in 5a: `food_after` is a list of words, which a daily number can't hold, and waits for build 6; `effect_check` only means something beside what it was about, and waits for Findings; `season_mark` and `stay` say what a time was like, and can join the choice of days later; `hunch` and `hunch_outcome` are forecasts of yours, and can be scored beside Aniki's once 5c is there; `note` is free text, and stays on the timeline.

## Then side by side

Each piece has files of its own. What isn't listed under a piece isn't changed by it.

| Piece | Requirements | Its files |
| --- | --- | --- |
| The usual range, and *Now* | E5, S5 | `engine/…/Usual.kt`, `phone/…/ui/Now.kt` |
| Rhythms and states | E3's days as input | `engine/…/Rhythms.kt` |
| Formulas and yardsticks | E8 | `engine/…/Formulas.kt`, `engine/…/register/averages.json` |
| Witnesses and doubt | E23, E24 | `engine/…/Witnesses.kt` |
| Statements and their score, and *Portrait* | S6, E9, E25 | `engine/…/Statements.kt`, `phone/…/ui/Portrait.kt` |
| The question bar | S7 | `engine/…/Questions.kt`, `phone/…/ui/Ask.kt` |
| The register, one chapter to a thread: sleep and rhythm; heart and strain; illness; body and movement; places; attention; people; mind and habits | E6 | `engine/…/register/<chapter>.json` and a test of the same name |

A thread that needs something of the floor changed says so in its report, and the floor's thread does it once for all. That thread alone changes `Chronicle.kt`, `Story.kt`, `Pages.kt`, `MainActivity.kt`, `Made.kt`, `Doors.kt`, `Streams.kt`, `docs/decisions.md`, `tools/ci/device.py` and the workflows, and it merges the pieces into `build-4`.

A method comes from the owner's "Doc 3 v2", which is also private. Each is checked against the paper it names before it goes into the register, and the entry says where the number stands. What can't be found there doesn't go in.

## When a piece is done

- It is tested on people who don't exist. `engine/src/invented` makes up whole lives, to the second, and the broken ledger that a phone in their pocket would have kept. Extend that rather than writing a second one. Find the numbers on some people and measure on others.
- What says "80% sure" is right 80 times in 100, within five. A test holds it to that.
- With a source taken out, the result is less certain or blank, and never wrong with confidence.
- `docs/release.md` has a line for whatever its owner will see of it, under *New in 0.4*.
- `gradle :engine:test` passes in the session, and so do the other unit tests where it can compile the apps. On GitHub every branch gets the unit tests, lint and the check of the finished app. The simulated phones run for `build-4` alone, once the pieces are merged. They take most of an hour and share a limited number of machines.

## The cloud environment

`tools/cloud/setup.sh` says at its top which settings it needs: the domain `dl.google.com`, one variable, and the script itself. With them a session compiles the apps and runs all unit tests. Without them it can still do the engine, which is most of this build.

## For the project's instructions

To paste under *Project settings, General, Project instructions*:

```text
Aniki is a personal recorder for one phone, for its owner alone. This project makes build 4. docs/build-4.md in the
repository says what that is and which thread works on which files. What the app has to do is in the Claude Doc
"Aniki: product requirements", which wins over the repository where the two differ.

- Start from the branch build-4, not from main. Open one draft pull request to build-4 per thread.
- The floor comes first, by one thread alone. Nobody else starts before it is merged into build-4.
- Before you call work done, run the unit tests that CLAUDE.md names and put their last line in your report.
- If you can't reach something you need, such as the Claude Docs connector, dl.google.com or a branch, say what is
  missing in your first message and stop. Don't guess at a requirement.
- The repository can be read by anybody. Nothing about its owner goes into code, tests, screenshots, issues, pull
  requests or commit messages.
- No internet permission, no language model, and no library that brings either.
- Merge nothing to main and publish nothing without the owner's yes: a push to main is a release. Don't force-push.
- The repository guna-app may be read and never written to.
```
