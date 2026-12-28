package app.aniki

import android.content.Context
import android.text.format.DateUtils
import androidx.test.core.app.ApplicationProvider
import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.engine.Chronicle
import app.aniki.engine.Episode
import app.aniki.engine.Invented
import app.aniki.engine.Kind
import app.aniki.engine.Less
import app.aniki.engine.Register
import app.aniki.engine.Side
import app.aniki.engine.Span
import app.aniki.engine.Tie
import app.aniki.engine.find.Check
import app.aniki.engine.find.Found
import app.aniki.engine.find.FoundLink
import app.aniki.engine.find.Origin
import app.aniki.engine.find.Stand
import app.aniki.made.Both
import app.aniki.made.Made
import app.aniki.made.Scribe
import app.aniki.record.Marks
import app.aniki.store.Ledger
import app.aniki.ui.Finder
import app.aniki.ui.Log
import app.aniki.ui.Page
import app.aniki.ui.Story
import app.aniki.ui.Tone
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

private const val HOUR = 3_600_000L
private const val DAY = 24 * HOUR

/** What the engine makes of a real ledger, and how the app keeps and tells it. The people in it don't exist. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MadeTest {
    private val app = ApplicationProvider.getApplicationContext<Context>() as Aniki

    private fun Entry.later(ms: Long, copy: String = "") = Entry(stream, t0 + ms, t1 + ms, zone, n, enc, body, key?.let { it + copy })

    /** Puts a life into a ledger, [ms] later than it was lived. */
    private fun Ledger.fill(one: Invented, ms: Long = 0, copy: String = "", streams: List<String> = Chronicle.READS) {
        for (life in one.lives()) alive(begin(life.started + ms, "test"), life.alive + ms)
        append(streams.flatMap { one.read(it, one.start, one.end) }.sortedBy { it.id }.map { it.entry.later(ms, copy) })
        append(listOf("chat", "reader", "video", "mail", "maps", "texts", "shop").map { Entry("phone.installed", one.start, one.start, 120, 1, 0, Json.obj("app" to "com.example.$it", "name" to it.replaceFirstChar(Char::uppercase)).toByteArray(), "com.example.$it@1@0") })
    }

    private fun told(e: Episode) = "${e.kind} ${e.from} ${e.to} %.6f ${e.what} ${Json.fields(Json.obj(*e.detail.map { (k, v) -> k to v }.toTypedArray()))}".format(e.certainty)
    private fun all(made: Made) = made.chapters().map { c -> c.number to made.episodes(c.from, c.to).filter { it.chapter == c.number }.map { told(it.episode) }.sorted() }

    /** E1: out of the ledger comes what the engine makes of the same life directly, and it can be thrown away. */
    @Test
    fun whatIsMadeCanBeThrownAwayAndMadeAgain() {
        val one = Invented(501, 40)
        val ledger = Ledger(app, "phone", "invented", "test", null)
        ledger.fill(one)
        val made = Both(app, null)
        val scribe = Scribe(app, ledger, made) { one.end }
        assertTrue("${scribe.trouble}", scribe.write())
        val chronicle = Chronicle(one, ledger.earliest(Chronicle.READS - "recorder.source", 0)!!)
        for ((number, episodes) in all(made.with)) {
            val direct = chronicle.write(number, one.end)
            assertEquals(direct.episodes.map(::told).sorted(), episodes)
            assertEquals(direct.days.map { it.number to it.from }, made.with.days(direct.from, direct.to).map { it.number to it.from })
            val dates = direct.days.map { it.number }.toSet()
            for (measure in listOf("steps", "screen_hours")) {
                assertEquals(direct.parts.filter { it.measure == measure }.map { it.day to it.values.toList() }, made.with.parts(measure).filter { it.day in dates }.map { it.day to it.values.toList() })
            }
            assertTrue(direct.parts.isNotEmpty())
        }
        assertTrue("nothing new, nothing written", !scribe.write(maxAge = HOUR))
        val before = all(made.with)
        val sleeps = made.with.episodes(one.start, one.end).filter { it.episode.kind == Kind.SLEEP }.map { k -> k.episode.entries.map { ledger.record(it)!!.entry } }
        assertTrue("an episode opens down to its entries (T8)", sleeps.size > 30 && sleeps.all { it.isNotEmpty() } && sleeps.count { s -> s.any { it.stream == "health.sleep" } } > 25)
        made.clear()
        assertTrue(scribe.write())
        assertEquals(before, all(made.with))
    }

    private fun alone(made: Made) = made.alone().map { "${it.source} ${it.measure} ${it.chapter} ${it.known} ${it.lost}" }

    /** S20, and that it fits into a night. */
    @Test
    fun whatEachSourceTellsByItselfGoesOnWhereItWasCutShort() {
        val one = Invented(504, 98)
        val ledger = Ledger(app, "phone", "invented", "test", null)
        ledger.fill(one)
        val made = Both(app, null)
        val scribe = Scribe(app, ledger, made) { one.end }
        fun <T> timed(what: String, work: () -> T): T {
            val began = System.nanoTime()
            return work().also { println("$what took ${(System.nanoTime() - began) / 1_000_000} ms") }
        }
        timed("writing the chapters") { scribe.write() }
        scribe.leftAlone()
        assertTrue("not before the chapter was worked out without each source", made.with.alone().isEmpty() && made.with.aloneSpan() == null)
        timed("working it out without each source") { scribe.lessen() }
        val sources = Less.sources(Register.own.measures)
        var asked = 0
        scribe.leftAlone { asked++ < 3 }
        assertEquals(sources.take(3).toSet(), made.with.alone().map { it.source }.toSet())
        asked = 0
        timed("working out what each of ${sources.size} sources tells by itself") { scribe.leftAlone { asked++ >= 0 } }
        assertEquals("only the missing ones", sources.size - 3, asked)
        assertEquals(null, scribe.trouble)

        val rows = made.with.alone()
        val chapter = made.with.chapters().last { it.settled }
        assertEquals(setOf(chapter.number), rows.map { it.chapter }.toSet())
        assertEquals(sources.toSet(), rows.map { it.source }.toSet())
        assertEquals("a row for each measure and source", sources.size * rows.map { it.measure }.distinct().size, rows.size)
        assertTrue(rows.any { it.known } && rows.any { it.lost } && rows.any { !it.known })
        assertTrue(made.with.aloneSpan()!!.let { it.last - it.first in 26..29 })
        assertTrue("not for the version alone", made.alone.alone().isEmpty())

        // Once in one go comes out the same, and there is nothing left to do.
        val kept = alone(made.with)
        val changes = made.with.changes()
        scribe.leftAlone()
        assertEquals(changes, made.with.changes())
        made.clear()
        assertTrue(made.with.alone().isEmpty())
        scribe.write()
        scribe.lessen()
        scribe.leftAlone()
        assertEquals(kept, alone(made.with))
        timed("the methods") { scribe.work() }
    }

    @Test
    fun anOlderShapeIsMadeAnew() {
        val name = "older.db"
        Made(app, name, Side.WITH).use { it.writableDatabase.execSQL("DROP TABLE alone") }
        app.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { it.version -= 1 }
        Made(app, name, Side.WITH).use { assertTrue(it.alone().isEmpty()) }
    }

    @Test
    fun anImportFromLongAgoChangesOnlyItsOwnChapters() {
        val one = Invented(502, 130)
        val ledger = Ledger(app, "phone", "invented", "test", null)
        ledger.fill(one)
        val made = Both(app, null)
        val scribe = Scribe(app, ledger, made) { one.end }
        scribe.write()
        val before = made.with.chapters().associate { it.number to it.through }
        val old = one.start + 50 * DAY + 20 * HOUR
        ledger.append(listOf(Entry.packed("health.sleep", old, old + HOUR, 120, 1, Json.obj("app" to "com.example.other", "stages" to emptyList<Any>()), "late")))
        scribe.write()
        val anew = made.with.chapters().filter { before[it.number] != it.through }.map { it.number }
        assertEquals(before.keys.filter { Chronicle.reach(it).touches(Span(old, old + HOUR)) }, anew)
        assertTrue("$anew of ${before.keys}", anew.size < before.size)
    }

    /** The timeline reaches back over the years, and a December of long ago must not look like the last one. */
    @Test
    fun aDateOfAnotherYearSaysWhich() {
        val story = Story(app, Log(app))
        fun day(year: Int, month: Int, day: Int) = java.time.LocalDate.of(year, month, day).toEpochDay()
        val long = DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE
        assertEquals("Tuesday, December 22", story.date(day(2026, 12, 22), long, thisYear = 2026))
        assertEquals("Tue, December 24, 2024", story.date(day(2024, 12, 24), long, thisYear = 2026))
        assertEquals("Nov 24 to Dec 23", story.dates(day(2026, 11, 24), day(2026, 12, 23), thisYear = 2026))
        assertEquals("Nov 24 to Dec 23, 2025", story.dates(day(2025, 11, 24), day(2025, 12, 23), thisYear = 2026))
        assertEquals("Dec 24, 2025 to Dec 23, 2026", story.dates(day(2025, 12, 24), day(2026, 12, 23), thisYear = 2026))
    }

    /** S3 and S12 with five years of life. */
    @Test
    fun fiveYearsOpenWithinASecond() = runBlocking {
        val one = Invented(503, 98)
        val now = System.currentTimeMillis()
        val copies = 19
        // Whole weeks, so that Mondays stay Mondays.
        val last = Math.floorDiv(now - one.end, 7 * DAY) * 7 * DAY
        val some = Chronicle.READS - listOf("phone.screen", "phone.light", "phone.near")
        for (k in 0 until copies) app.ledger.fill(one, last - (copies - 1 - k) * 98 * DAY, "/$k", some)
        val began = System.nanoTime()
        assertTrue("${app.scribe.trouble}", app.scribe.write())
        println("five years were worked out in ${(System.nanoTime() - began) / 1_000_000_000} s, ${app.made.with.chapters().size} chapters")
        val evening = System.nanoTime()
        assertEquals(0, app.scribe.work())
        println("a night's work took ${(System.nanoTime() - evening) / 1_000_000} ms, and the files have ${listOf("made.db", "alone-made.db").map { app.getDatabasePath(it).length() / 1_000_000 }} MB")
        val story = Story(app, Log(app))
        val dates = story.dates()!!
        assertTrue("$dates", dates.last - dates.first > 1_800)
        fun <T> timed(what: String, limit: Long, work: suspend () -> T): T = runBlocking {
            val a = System.nanoTime()
            val out = work()
            val took = (System.nanoTime() - a) / 1_000_000
            println("$what took $took ms")
            assertTrue("$what took $took ms", took < limit)
            out
        }
        timed("the first day", 3_000) { story.day(dates.last - 3) }
        val day = timed("a day", 1_000) { story.day(dates.first + 700) }!!
        assertEquals(listOf("Sleep", "Places", "Moving", "People", "Phone"), day.lanes.map { it.title })
        assertTrue(day.summary, "asleep" in day.summary.lowercase() && "steps" in day.summary && "on the phone" in day.summary)
        assertTrue(day.moments.any { it.title == "Asleep" } && day.moments.any { it.title == "Home" })
        assertEquals(dates.first + 699, day.earlier)
        for ((days, name) in listOf(7 to "a week", 30 to "a month", 365 to "a year")) {
            val spread = timed(name, 1_000) { story.spread(dates.last - 3, days) }!!
            assertEquals(days, spread.strips.size)
            assertTrue(spread.strips.all { it.parts.all { (a, b, _) -> a in 0.0..1.0 && b in 0.0..1.0 && a <= b } })
            val tones = spread.strips.flatMap { s -> s.parts.map { it.third } }.toSet()
            assertTrue("$tones", tones.containsAll(listOf(Tone.ASLEEP, Tone.HOME, Tone.WORK, Tone.WAY)))
        }
        val home = app.made.with.atlas().sites.first().id
        val place = timed("a place", 2_000) { story.place(home) }!!
        assertEquals("Home", place.title)
        val asleep = day.moments.first { it.title == "Asleep" }.page.split(':', limit = 4)
        val night = timed("an episode", 1_000) { story.episode(Kind.valueOf(asleep[1]), asleep[2].toLong(), null) }!!
        assertTrue("${night.facts}", night.facts.map { it.first }.containsAll(listOf("When", "How long", "Asleep", "How sure")))
        assertEquals("nothing there", null, story.day(dates.first - 5))

        // S4: found by person, place, app, device, kind of time, plan and date.
        val finder = Finder(app, story, Log(app))
        fun found(words: String) = runBlocking { finder.find(words) }.associate { h -> h.title to h.some.map { it.title } }
        val most = timed("what came up most", 1_000) { finder.find("") }
        assertEquals(listOf("People", "Places", "Groups", "Apps", "Devices"), most.map { it.title })
        assertEquals("Friend 1", most[0].some[0].title)
        timed("a search", 1_000) { finder.find("fri") }
        assertTrue("${found("friend")}", found("friend").getValue("People").size == 12 && "Place" !in found("friend"))
        assertEquals(listOf("Friend 11"), found("+99 5550111")["People"])
        assertEquals(listOf("Home"), found("home")["Places"])
        assertEquals(listOf("Chat"), found("chat")["Apps"])
        assertEquals(listOf("Sleep"), found("nap")["Kinds of time"])
        assertEquals(listOf("The hikers"), found("hikers")["Groups"])
        assertTrue(found("plan 3").getValue("In the calendar").contains("Plan 3"))
        val then = java.time.LocalDate.ofEpochDay(dates.last - 40)
        for (words in listOf("$then", "${then.dayOfMonth} ${then.month}", "${then.month} ${then.dayOfMonth} ${then.year}")) {
            assertEquals(words, listOf(Page.day(dates.last - 40)), runBlocking { finder.find(words) }.first { it.title == "Days" }.some.map { it.page })
        }
        assertTrue("nothing is called that", found("zzz").isEmpty())

        // S12: all about each of them.
        val friend = timed("a person", 1_000) { finder.tie(Tie.PERSON, "Friend 1") }!!
        assertTrue("${friend.facts}", friend.facts.map { it.first }.containsAll(listOf("On", "In all", "From whom", "Through", "Mostly between", "Where you were", "Most often on", "First", "Last")))
        assertTrue(friend.days.size == 60 && friend.columns.all { c -> c.all.filterNotNull().max() == 1.0 })
        val chat = timed("an app", 1_000) { finder.tie(Tie.APP, "com.example.chat") }!!
        assertEquals("Chat", chat.title)
        assertTrue("a number leads to the same person", finder.tie(Tie.PERSON, "05550111")?.title == "Friend 11" || finder.tie(Tie.PERSON, "+995550111")?.title == "Friend 11")
        assertTrue("${finder.tie(Tie.PERSON, "Friend 11")!!.keys}", finder.tie(Tie.PERSON, "Friend 11")!!.keys.containsAll(listOf("Friend 11", "+995550111")))
        assertTrue(timed("all sleeps", 1_000) { finder.kind(Kind.SLEEP, null) }!!.moments.size == 200)
        assertEquals(setOf("People", "Apps"), day.others.map { it.title }.toSet() - "Devices")
        assertTrue("${place.others.map { it.title }}", place.others.map { it.title }.containsAll(listOf("People you were in touch with there", "Apps you used there")))
        assertEquals(listOf("Calls", "People"), finder.restsOn(listOf("phone.calls")).map { it.title })

        // T5: whoever is left out is so by all their names.
        for (key in friend.keys) app.prefs.leave(friend.part, key, true)
        assertTrue(finder.tie(Tie.PERSON, "Friend 1")!!.left && !finder.tie(Tie.PERSON, "Friend 2")!!.left)

        // Y1: one tap is enough, and the word can come later.
        val noon = app.made.with.day(dates.last - 5)!!.let { (it.from + it.to) / 2 }
        val marks = Marks(app.ledger, { 120 }) { noon }
        val at = marks.mark()
        assertEquals("A moment you marked", story.day(dates.last - 5)!!.moments.first { it.page == Page.mark(at) }.title)
        marks.call(at, " headache ")
        val marked = story.day(dates.last - 5)!!
        assertEquals("headache", marked.moments.first { it.page == Page.mark(at) }.title)
        assertEquals(marked.moments.map { it.page }.indexOf(Page.mark(at)), marked.moments.map { it.page }.lastIndexOf(Page.mark(at)))
        assertTrue(marked.lanes.last().title == "Marks" && marked.lanes.last().says.startsWith("headache at"))
        assertEquals(listOf("headache"), found("head")["Your marks"])
        assertEquals("once", finder.marked("headache")!!.facts[0].second)
        assertEquals(listOf("headache"), story.mark(at)!!.words)
        marks.remove(at)
        assertEquals(null, story.mark(at))
        assertTrue(story.day(dates.last - 5)!!.lanes.none { it.title == "Marks" })
        assertEquals("the ledger keeps every word", 3, app.ledger.read("said.mark", 0, Long.MAX_VALUE / 2).size)

        // Y2: photos stand on their day as well, those of one hour together and with the place's name.
        val spot = app.made.with.atlas().sites.first()
        fun photo(t: Long, kind: String, vararg fields: Pair<String, Any>) = Entry.packed("phone.photos", t, t, 120, 1, Json.obj("kind" to kind, *fields), "$kind@$t")
        val here = arrayOf<Pair<String, Any>>("latitude" to spot.latitude, "longitude" to spot.longitude)
        app.ledger.append(listOf(photo(noon, "photo", *here), photo(noon + 60_000, "photo", *here), photo(noon + 120_000, "video"), photo(noon + 130_000, "screenshot"), photo(noon + 2 * HOUR, "photo")))
        val taken = story.day(dates.last - 5)!!.moments.filter { "phone.photos" in it.page }
        assertEquals(listOf("2 photos and a video", "A screenshot", "A photo"), taken.map { it.title })
        assertTrue(taken[0].about, taken[0].about.startsWith("Until ") && taken[0].about.endsWith("Home"))
        assertEquals(3, Log(app).between("phone.photos", noon, noon + 120_000).size)

        // Y3: rows of the owner's files stand on their day, and reach back to before the recorder.
        fun filed(t: Long, long: Long, key: String, vararg fields: Pair<String, Any>) = Entry.packed("file.my_bank", t, t + long, 120, 1, Json.obj(*fields), key)
        val old = (dates.first - 400) * DAY - 2 * HOUR
        app.ledger.append((1..15).map { filed(noon + it, 0, "n$it", "Amount" to -4.2, "What for" to "Bread $it") } + filed(noon / DAY * DAY - 2 * HOUR, DAY - 1, "whole", "Amount" to 1200) + filed(old + 12 * HOUR, 0, "old", "Amount" to 7))
        assertEquals(dates.first - 400..dates.last, story.dates()!!)
        val spent = story.day(dates.last - 5)!!.files.single()
        assertEquals(listOf("My bank", Page.table("file.my_bank")), listOf(spent.title, spent.page))
        assertTrue("${spent.some.map { it.title to it.about }}", spent.some[0].time == "that day" && spent.some[0].title == "Amount 1,200" && spent.some[1].title == "Bread 1" && spent.some[1].about == "Amount -4.2")
        assertEquals("the rest is only counted", 12 to 4, spent.some.size to spent.more)
        assertTrue("a day without an hour stands on one date only", story.day(dates.last - 6)!!.files.isEmpty() && story.day(dates.last - 4)!!.files.isEmpty())
        val early = story.day(dates.first - 400)!!
        assertEquals(listOf("Amount 7"), early.files.single().some.map { it.title })
        assertTrue("no lanes where nobody was watching", early.lanes.isEmpty() && early.summary.startsWith("From before Aniki"))
        assertEquals("one can go on from there", listOf(null, dates.first - 399), listOf(early.earlier, story.day(early.later!!)!!.number))
        assertTrue(story.day(early.later!!)!!.run { files.isEmpty() && moments.isEmpty() && summary.isEmpty() && later == dates.first - 398 })
        assertEquals(365, story.spread(dates.first - 40, 365)!!.strips.size)

        // L5: a word of the owner's is an entry of its own, and changes nothing that was worked out.
        val before = all(app.made.with)
        story.call(home, "Under the roof")
        assertEquals("Under the roof", story.place(home)!!.title)
        assertTrue(story.day(dates.first + 700)!!.moments.none { it.title == "Home" })
        story.call(home, " ")
        assertEquals("Home", story.place(home)!!.title)
        story.judge(Kind.SLEEP, asleep[2].toLong(), null, true)
        assertTrue(story.episode(Kind.SLEEP, asleep[2].toLong(), null)!!.wrong)
        assertTrue(story.day(dates.first + 700)!!.moments.first { it.title == "Asleep" }.about.contains("wrong"))
        story.judge(Kind.SLEEP, asleep[2].toLong(), null, false)
        assertTrue(!story.episode(Kind.SLEEP, asleep[2].toLong(), null)!!.wrong)
        assertEquals("nothing is ever taken out of the ledger", 4, listOf("said.name", "said.wrong").sumOf { app.ledger.read(it, 0, Long.MAX_VALUE / 2).size })
        assertEquals(before, all(app.made.with))
    }

    /** V5: each version keeps its own findings, and none outlives a clear. */
    @Test
    fun whatWasFoundIsKeptByItsOwnVersion() {
        val both = Both(app, null)
        val link = FoundLink(
            "a", "b", 1, 1, Origin.SEARCH, false, false, null, Stand.TRIAL, 0.01, 0.02, 3,
            emptyList(), null, null, null, emptyList(),
        )
        val found = Found(20_003L, 20_500L, listOf(link), emptyList(), Check(2900L, 4, 20_300L), 7)
        assertNull(both.with.found())
        assertNull(both.with.foundStamp())
        both.with.put(found, "stamp-1")
        assertEquals(found.json(), both.with.found()!!.json())
        assertEquals("stamp-1", both.with.foundStamp())
        assertNull("the other version has none of it", both.alone.found())
        assertNull(both.alone.foundStamp())
        both.with.writableDatabase.execSQL("UPDATE finding SET says = 'not json' WHERE name = 'found'")
        assertNull(both.with.found())
        both.with.put(found, "stamp-1")
        both.with.clear()
        assertNull(both.with.found())
        assertNull(both.with.foundStamp())
    }

    @Test
    fun withAnEmptyLedgerThereIsNothingToTell() = runBlocking {
        val story = Story(app, Log(app))
        assertEquals(false, story.refresh())
        assertEquals(null, story.trouble)
        assertEquals(null, story.dates())
        assertEquals(null, story.day(20_000))
        assertEquals(null, story.spread(20_000, 7))
    }

    /** Leaves a ledger behind for the simulated phone, whose own is only minutes old. */
    @Test
    fun aLifeForTheSimulatedPhone() {
        val now = System.currentTimeMillis()
        val zone = 2 * HOUR
        val today = Math.floorDiv(now + zone, DAY)
        // The life begins on a Monday and ends last midnight.
        val one = Invented(504, 98 + Math.floorMod(today + 3, 7L).toInt())
        val ms = today * DAY - zone - one.end
        assertEquals(0L, Math.floorMod(ms, 7 * DAY))
        val name = "invented.db"
        Ledger(app, "phone", "an invented phone", "test", name).use { it.fill(one, ms) }
        val made = File("build/invented-ledger.db")
        app.getDatabasePath(name).copyTo(made, overwrite = true)
        assertTrue("${made.length()} bytes", made.length() > 1_000_000 && !File(app.getDatabasePath(name).path + "-wal").exists())
    }
}
