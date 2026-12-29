# Decisions

What was decided, why, and what would change it. The requirements themselves are in the product document, which the owner keeps outside this repository.

1. **No internet permission.** The app doesn't declare it, so Android enforces what a promise could only state. Nothing on the phone has to be trusted with the data except the phone. What comes from outside, such as weather, comes in with the updates.

2. **Nothing about the owner in this repository.** No readings, places, names, habits or dates, not in tests, screenshots, commit messages or issues either. Examples are invented. Builds are tried on simulated devices only.

3. **A ledger that is only added to.** SQLite with triggers that refuse updates and deletes. A correction is a new entry. Everything worked out later can be thrown away and computed again, so mistakes in analysis never cost data.

4. **Blocks of readings, in a format with a second reader.** One row per reading would cost ten times the space. A block holds a few hundred readings as differences, compressed. `tools/ledger.py` reads the same bytes without the app, and a test pins the format, because the data has to outlive the app.

5. **No Google services.** Location and activity use what Android itself has. The app keeps working on phones without Google. Positions are asked of the network's service alone. Aniki never starts GPS, but takes along the positions Android has worked out for other apps, at most one in 30 seconds, because they cost next to nothing.

6. **Battery before detail.** The recorder lives on what the phone and its health apps keep anyway, takes what arrives by itself, and asks for the rest in single readings. It makes a round every quarter of an hour while the phone is in use or moving, once an hour while it rests, and leaves long work for the charger. Positions are asked for only after a sign that the phone has moved, because they cost more than everything else together. It counts what each source takes and holds the dearest back when the whole goes over 2% of the battery on two days running.

7. **The watch is left alone.** Its health tracking runs anyway, and the results reach the phone. The app reads them there, from Health Connect and from the export that the owner makes in Samsung Health. An app for the watch comes later, for sessions that the owner starts; what was written for it is on the branch `watch-for-build-6`.

8. **Samsung's sensor kit stays outside.** Its licence forbids passing it on, so it is not in this repository or in the released app.

9. **No second encryption of the ledger, but a lock on the backups.** Android already encrypts the storage with the screen lock and shuts other apps out. A key kept on the same phone would add little, and a lost key would lose years. Backups do leave the app, so each file is locked, in the format of [age](https://c2sp.org/age). The app keeps only the half of the key that locks. The half that opens is locked with the owner's passphrase and lies beside the files. So the phone can add a file every day without asking for the passphrase or keeping it anywhere, and `tools/ledger.py` or the program `age` opens the files on any computer. A forgotten passphrase loses the backups, not the ledger: a new one begins a new set with everything in it.

10. **A throwaway signing key, in the open.** Every build has to carry the same signature or updates won't install, and this repository is public for now, so a real secret has nowhere to live in it. Anyone could sign an app with this key, which matters only to someone who installs apps from elsewhere under the name `app.aniki`. When the repository is private, a new key takes over by rotation (`apksigner lineage`), so the ledger stays in place.

11. **One background service, and a net under it.** The service listens. An alarm and a scheduled job check that it is alive and bring it back. Each source is guarded on its own: one that breaks is tried again later, at growing intervals, while the others go on. The installer also takes the app off the list of those that Android stops, and strips of their rights, when nobody has opened them for some months. Alarms and jobs [don't count as use](https://developer.android.com/topic/performance/app-hibernation), and the app has to work for an owner who never looks at it.

12. **Doors, and a log of every look.** The owner wants to see everything that is read, switch off any of it and trace each entry back. So there is one list of ways to read (`Doors.kt`), and the code takes from it what it opens: the number of a sensor, the name of a store, the one report of the system. Each look has a line in the ledger with its door, its right, how much was looked at and how much was kept; what arrives by itself is counted by the hour, because a line for each reading of a sensor would be larger than the readings. Each entry points at the line that brought it.

13. **The build enforces the list.** `tools/ci/apk.py` takes the finished app apart, class by class, and stops when a class uses a part of Android that is listed for another or listed nowhere. A review can miss a line; this can't. It also stops at a library nobody has decided on, at machine code of unknown origin, and at anything that looks like a model.

14. **Android's battery diary, by the right called DUMP.** It is the only witness for hours in which the recorder was down, and the only source for what the app took by Android's own count. The right is wide: with it an app could ask for almost any report of the system. So one class can ask, for one report, whose name comes from the list of doors, and of that report only the lines about screen, app in front, charger, sound, camera and torch are kept. The right can only be given over the cable, and the app does without it.

15. **Orders from the computer go to a receiver that asks for DUMP.** The cable's shell has that right, and no app has it unless it was given over the cable. That makes it the narrowest guard Android offers for this.

16. **A backup stays on the phone.** The picker is asked for folders on the phone only, and a folder of any other keeper is refused, because an online service would carry the ledger away.

17. **The libraries.** AndroidX with Compose for the screens, Kotlin's coroutines, and Google's client for Health Connect, which is the only way to read it on Android 12 and 13. The client brings Google's collections for Java along. None of them asks for the internet.

18. **Jobs clone this repository by hand.** It names its commits with SHA-256, which GitHub's own checkout step did not cope with when the first build ran.

19. **Two pieces of cryptography are written here.** Android has X25519 only from version 13 on, and scrypt in none. The library that offers both for the age format, kage, brings 8 MB of BouncyCastle along and needs a newer Kotlin. `Curve25519.kt` and `Scrypt.kt` are some 200 lines after published descriptions. They have to give the numbers of RFC 7748 and RFC 7914, and all of it together has to pass the 92 test files that the makers of the format publish. The cipher and the hashes are Android's own.

20. **A companion for notifications and texts.** Android's guard against fraud turns away an app from elsewhere that wants to hear notifications or read texts, and such an app may be blocked at an update years later. So these two rights sit in an app of their own, and the recorder goes on without it. The companion has no screen. It listens for as long as Aniki asks it to, goes on while the recorder is down, and keeps what it heard until the recorder has stored it. Codes, passwords and card numbers are taken out before it stores anything. It answers only the app named `app.aniki` that carries the same signature. While the signing key is a throwaway in the open, the name is what counts: a phone holds only one app of a name.

21. **Words apart from who and when.** What a message says goes into a stream of its own beside the one that says who wrote, through which app and when. So the words can be erased by themselves, and most methods never touch them.

22. **In doubt, a code.** The filter for secrets works with patterns, in some twenty languages, and takes out too much rather than too little: a message that speaks of a one-time code loses every short number in it. Amounts, dates, times and the last digits of an account stay. The messages it is tested with are in `core/src/test/resources/messages.txt`, and the simulated phones get the same ones, because Android's patterns don't work exactly like Java's.

23. **An engine that knows no Android.** `engine` is plain Kotlin beside `core`. It sees the ledger through one small interface, `Book`, which can only be read, and everything it makes can be thrown away and made again. So it runs on a computer in seconds, against people who don't exist: `Invented.kt` makes up whole lives, to the second, and the late, vague and broken ledger that a phone in their pocket would have kept. The marks in the tests are measured on other people than those the numbers were found with.

24. **Chances instead of thresholds.** Sleep and places are each found with a hidden Markov model: at every moment each source fits some states better than others, and people pass from one state to the next at their own times of day, which it learns. A source that is missing says nothing, and the rest goes on with less certainty. So nothing breaks when the watch stays in the drawer or a right is refused, and each episode says how likely it is. The tests hold it to that: of what it calls nine in ten sure, nine in ten have to be right.

25. **Chapters of four weeks.** The engine writes its results in chapters. A chapter follows from the entries of its own time and of some days around it, and from nothing else, so it comes out the same whenever it is written, and an import from last spring only touches last spring. It begins with a waking, so that no night is cut in two.

26. **What disappears is written down.** A calendar doesn't say that a meeting was called off, it only holds it no longer. So each look is compared with what the ledger has of the days ahead, and what is missing is noted as gone.

27. **People are names and numbers, and nothing more.** The phone's list of calls says whose number is whose, and the app that shows text messages says it again. A number is the same with and without the code of its country, so two are taken for one when one ends with the other. No contact list is read, nobody gets a category or a score, and somebody who only writes to a group or by mail isn't counted as a contact.

28. **Erasing is the one exception to a ledger that is only added to.** It lifts the lock on deletions for one transaction, writes over what it deletes, empties the file beside the ledger and throws away everything that was worked out. A note stays: how many entries there were, their numbers, and a print of each import. With the numbers an old backup can't bring them back, and with the prints the phone's own lists can't. The note names the backup files that still hold them, and one button replaces those. One thing can still be told: the phone counts steps without a break, so the sum of those in an erased stretch shows.

29. **A place that is left out is still noticed.** Otherwise it couldn't be left out. A position there is looked at and thrown away, and so are the name of its Wi-Fi and the mobile cells until the phone turns up elsewhere. The log of reads shows that something was looked at and not kept.

30. **Every restored ledger is a new one.** It gets a new mark, so that its backups don't get in among those of the ledgers it was put together from.

31. **Files come in by hand, and as they say.** A table needs one column with times, and the owner names what it is; everything else is stored under the names that the file gives it. How it writes its times and numbers is worked out from the whole file, because one 3/4 or one 1,234 can't tell. Each row is known again by its content, so the same file twice adds nothing. A conversation that a chat app wrote out is taken apart like any message: who and when in one stream, the words in another, without codes and card numbers. A message that was also heard when it came counts once. A column that is called a password isn't stored.

32. **Of a photo, only when and where.** The phone's own list says which photos the camera's folder holds and when they were taken. Aniki opens each photo once, for the lines in which the camera wrote down the place and the time zone, and never decodes the picture. What others have sent lies in other folders and is left alone. Years of photos tell of places from before the recorder, so the timeline reaches back to the first one. The installer doesn't give this right, because it reaches so far back; the app asks for it.

33. **Weather and air, for everybody the same file.** An app without the internet can't ask what the weather was, and asking would tell somebody where it is. So once a week a job on GitHub sums up the days of 400 cities, and every build takes the file along. The phone picks the city nearest to its positions, and the ledger keeps that city's day, so that later work doesn't depend on which version of the app is there. The numbers come from models, for the hours of the city's own day, and a city of a million may still be some kilometres off. The last days are missing until the next update. The choice of cities is by size alone and says nothing about the owner.

34. **Two versions in two files.** One version is worked out from the devices alone, the other also from what the owner enters. The version alone gets a ledger that answers with nothing for every stream that begins with `guna.`, `said.` or `file.`, so no method has to remember the rule. The results lie in two files of the same shape. That takes twice the room, but no question can mix the versions up, and a test compares the files row by row with those of a ledger that holds no entries. A chapter that nothing was entered for is written once and put into both.

35. **Figures are written with the chapters.** A number for a day needs the same entries, nights and places as the chapter around it, so it is made in the same go and follows the same law: the same ledger gives the same numbers, and what arrives late changes only its own days. Each figure keeps which way it came by and what share of the day every way saw. Only days that were recorded alike are compared, so a day of saved battery doesn't look like a day of rest.

36. **Methods are entries in files.** What a method reads, how many days it needs, what it is compared with and what would show it wrong stand in `engine/src/main/resources/register`, one file for each chapter. A measure can be described there as well. So most methods need no new code. An entry with a word that nobody knows is refused, because a misspelt yardstick would otherwise be passed over in silence. The others go on.

37. **Results wait for the charger.** The chapters are brought up to date whenever somebody looks. The methods run after them, on the charger only, the one that waited longest first. Each is noted before it begins, so one that never ends goes to the back of the queue. One runs again when its entry or the chapters have changed. With what you enter, one whose sentence you called wrong goes ahead of the queue for as long as the sentence stands, also one that never ends.

38. **A statement is about days to come.** "Most of your nights are short" means that most of those of the next seven days will be. So the days that follow can show it wrong, and how often such statements were right can be counted. Nights that hang together count for fewer than they are; without that, the certainties came out too high.

39. **What a source is worth is seen by leaving it out.** On the charger, each finished chapter of the last year is worked out again without each source that a measure reads. Only the figures that come out differently are kept, beside the others, and they go when their chapter is written anew. That takes several nights the first time and one chapter a month from then on.

40. **Fresh while somebody looks.** Reading everything every minute would cost the battery of a day, and nobody looks all day. So each source says how old it may be while the app is open, and only then is it read more often. When the app is closed or the screen is off, nothing changes.

41. **The timeline reads the ledger, and not only the engine.** What the engine makes comes later and leaves things out. So the lines of a day are made from the entries themselves, folded where they come often, and a stream that nobody thought of gets a line of its own at the end. A test goes through all streams and fails when one can't be seen.

42. **Quiet or broken.** A day without calls and a call list that can't be read look the same from outside. Aniki tells them apart by what came before: what came on six of the seven days before yesterday and then on neither yesterday nor today is called missing, with the time of the last look beside it. Otherwise it only says that there was nothing yet.

43. **What the notification says.** On a locked phone it says that it records and nothing else, because anybody can read it there. On an unlocked one it names the kind of thing that was noticed last, never a person, a place or a word.

44. **A word on a sentence is an entry.** That's right, That's wrong and Don't look into this are written to the ledger like a mark, so they are in the backup and can be taken back. A method that is left alone isn't run any more, and its result goes.

45. **A third app for the screen.** The right to read the screen is the widest that Aniki would hold, and Android's guards treat it with the most suspicion. So it sits in an app of its own, `app.aniki.reader`, and neither the recorder nor the companion can ever ask for it. It can be left out or removed, and the other two go on. It may also write one of Android's settings, to switch itself on again when you ask it to after a pause. The build allows it no call that presses or captures anything. It reads only while you have switched it on, both in Aniki and in Android. A visit to a window is written down once it is over; until then it stays in the reader, written there once a minute, so that little is lost if the reader is ended.
