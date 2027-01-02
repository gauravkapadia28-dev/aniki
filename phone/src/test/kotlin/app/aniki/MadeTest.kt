package app.aniki

import android.content.Context
import android.text.format.DateUtils
import androidx.test.core.app.ApplicationProvider
import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.engine.Chapter
import app.aniki.engine.Chronicle
import app.aniki.engine.Day
import app.aniki.engine.Episode
import app.aniki.engine.Figure
import app.aniki.engine.Fit
import app.aniki.engine.Hours
import app.aniki.engine.Invented
import app.aniki.engine.Kind
import app.aniki.engine.Known
import app.aniki.engine.Less
import app.aniki.engine.Night
import app.aniki.engine.NumberFact
import app.aniki.engine.Register
import app.aniki.engine.Side
import app.aniki.engine.Small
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
import app.aniki.ui.Worked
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
private const val FIRST = 20_003L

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

    @Test
    fun fiveYearsOfHoursTakeLittleRoom() {
        val made = Made(app, "five-years.db", Side.WITH)
        val names = listOf("pulse", "steps", "screen", "light", "asleep")
        for (number in 0L until 66) {
            val hours = (number * 28 until (number + 1) * 28).flatMap { date -> names.map { name -> Hours(name, date, DoubleArray(48) { (date * 48 + it).toDouble() }) } }
            made.put(Chapter(number, number * 28 * DAY, (number + 1) * 28 * DAY, true, hours = hours), 0, "")
        }
        assertEquals(66 * 28, made.hours("light").size)
        assertEquals(List(48) { 48.0 + it }, made.hours("light").getValue(1).toList())
        made.close()
        val file = app.getDatabasePath("five-years.db")
        val bytes = file.parentFile!!.listFiles()!!.filter { it.name.startsWith(file.name) }.sumOf { it.length() }
        println("hours of five years: $bytes bytes")
        assertTrue("$bytes", bytes in 1_000_000 until 40_000_000)
        app.deleteDatabase("five-years.db")
    }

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
            for (name in listOf("pulse", "steps", "screen", "light", "asleep")) {
                val kept = made.with.hours(name)
                val told = direct.hours.filter { it.name == name }
                assertTrue(name, told.isNotEmpty())
                // The ledger here begins with the invented life. What was told of the evening before isn't in it.
                for (h in told.filter { it.day > one.start / DAY }) assertEquals(h.values.toList(), kept.getValue(h.day).toList())
            }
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

        // S18: who is in this life, by calls and messages alone.
        val circle = timed("the people", 1_000) { story.circle(now) }!!
        assertTrue("${circle.says}", circle.says!!.startsWith("You are in touch with ") && circle.most.size == 5)
        assertTrue("${circle.most.map { it.name }}", circle.most.any { it.name == "Friend 1" } && circle.most.all { it.weeks.size == 26 })
        val everybody = timed("everybody", 1_000) { story.everybody() }
        assertEquals(circle.people + circle.groups, everybody.size)
        assertEquals(everybody.size, everybody.map { it.page }.distinct().size)
        assertTrue("${everybody.map { it.title }}", everybody.single { it.title == "The hikers" }.about.startsWith("A group, last on "))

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

    /** S9: what stands on the page of a number is kept with the results, and no method is taken for it. */
    @Test
    fun whatIsSaidAboutANumberIsKept() {
        val both = Both(app, null)
        both.with.days(some(40))
        fun fact(name: String, what: (List<Figure>) -> String?) = object : NumberFact {
            override val id = name
            override fun of(figures: List<Figure>, known: Known) = what(figures)
        }
        val facts = listOf(fact("b_second") { "Of ${it.size} days." }, fact("a_first") { "First." }, fact("quiet") { null })
        Night(Register.own, both, emptyMap(), without = Register.own.methods.mapTo(HashSet()) { it.id }, facts = facts).work()
        val valid = both.with.figures("steps").count { it.valid }
        assertEquals(listOf("a_first" to "First.", "b_second" to "Of $valid days."), both.with.about("steps"))
        assertEquals(emptyList<Pair<String, String>>(), both.with.about("no_such"))
        assertTrue(both.with.all().keys.none { it == "a_first" } && both.with.results().keys.none { it == "a_first" })
    }

    /** S9: the page of a number has them behind a fold, each with what it comes from, and no fold without any. */
    @Test
    fun thePageOfANumberSaysWhatIsKnownOfIt() {
        app.made.with.days(some(40))
        fun story() = runBlocking { Worked(app, Story(app, Log(app), Side.WITH)).measure("steps")!! }
        assertTrue(story().more.isEmpty())
        fun fact(name: String, line: String) = object : NumberFact {
            override val id = name
            override fun of(figures: List<Figure>, known: Known) = line
        }
        Night(Register.own, app.made, emptyMap(), without = Register.own.methods.mapTo(HashSet()) { it.id }, facts = listOf(fact("gone", "One."), fact("car", "Two."))).work()
        val title = Register.own.tools.first { it.id == "car" }.title
        assertEquals(listOf(Triple("Two.", title, Page.tool("car")), Triple("One.", null, null)), story().more.map { Triple(it.title, it.about, it.page) })
    }

    /** Puts days into a version as if the chapters had been written, [values] giving the figures of each measure by position. */
    private fun Made.days(values: Map<String, DoubleArray>) {
        val size = values.values.first().size
        val figures = values.flatMap { (id, some) ->
            val way = Register.own.measure(id)!!.ways.first().id
            some.indices.filter { !some[it].isNaN() }.map { Figure(id, FIRST + it, some[it], way, 1.0, emptyMap()) }
        }
        val days = List(size) { Day(FIRST + it, (FIRST + it) * DAY, (FIRST + it + 1) * DAY, true) }
        put(Chapter(1, FIRST * DAY, (FIRST + size) * DAY, false, days = days, zones = mapOf(0L to 0), figures = figures), 0, Register.own.print)
    }

    private fun some(size: Int): Map<String, DoubleArray> =
        listOf("steps", "sleep_hours", "screen_hours", "night_pulse", "work_hours", "fell_asleep").zip(Small.invented(5, size).values.toList()).toMap()

    private fun found(made: Both) = Side.entries.map { made.of(it).found()?.json() }

    /** V4 and E1: what is entered changes nothing in the version alone, and what was found comes back after a clear. */
    @Test
    fun theVersionAloneFindsTheSameWhateverIsEntered() {
        val one = Invented(505, 120)
        fun night(name: String, more: List<Entry>): Pair<Both, List<String?>> {
            val ledger = Ledger(app, "phone", "invented", "test", "$name.db")
            ledger.fill(one)
            ledger.append(more)
            val both = Both(app, null)
            val scribe = Scribe(app, ledger, both) { one.end }
            assertTrue("${scribe.trouble}", scribe.write())
            assertTrue("${scribe.trouble}", scribe.find())
            val first = found(both)
            both.clear()
            assertEquals(listOf(null, null), found(both))
            scribe.write()
            assertTrue("${scribe.trouble}", scribe.find())
            assertEquals("the same after everything was thrown away", first, found(both))
            assertTrue("nothing has changed", scribe.find { false })
            ledger.append(listOf(Entry.packed("said.question", one.end - 1, one.end - 1, 120, 1, Json.obj("x" to "steps", "y" to "sleep_hours"), "q")))
            assertTrue("a question of your own is a change", !scribe.find { false })
            assertEquals(first, found(both))
            return both to first
        }
        val meals = (1L until 110).map { d ->
            val t = one.start + d * DAY + 12 * HOUR
            Entry.packed("guna.food", t, t, 120, 1, Json.obj("entry" to "m$d", "version" to 1, "payload" to Json.Raw("{}")), "m$d@1")
        }
        val without = night("without", emptyList()).second
        val with = night("with", meals).second
        assertTrue(without[0]!!, Found.of(without[0]!!).finished > 0)
        assertEquals("to the last digit", without[Side.ALONE.ordinal], with[Side.ALONE.ordinal])
    }

    @Test
    fun aNightThatIsCutShortKeepsWhatWasThere() {
        val ledger = Ledger(app, "phone", "invented", "test", null)
        val both = Both(app, null)
        val scribe = Scribe(app, ledger, both) { (FIRST + 400) * DAY }
        assertTrue("${scribe.trouble}", scribe.find())
        for (side in Side.entries) assertEquals("too few days", listOf(0L, -1L), both.of(side).found()!!.run { listOf(first, finished) })
        for (side in Side.entries) both.of(side).days(some(200))
        assertTrue("${scribe.trouble}", scribe.find())
        val before = found(both)
        assertEquals(FIRST + 198, both.with.found()!!.finished)
        for (side in Side.entries) both.of(side).days(some(230))
        for (calls in listOf(0, 3)) {
            var left = calls
            assertTrue(!scribe.find { left-- > 0 })
            assertEquals(before, found(both))
        }
        assertNull(scribe.trouble)

        // The one that is further behind goes first.
        both.with.put(Found(FIRST, FIRST + 1, emptyList(), emptyList(), null, 0), "old")
        both.alone.put(Found(FIRST, FIRST + 2, emptyList(), emptyList(), null, 0), "old")
        assertTrue(!scribe.find { both.with.foundStamp() == "old" })
        assertEquals(FIRST + 228, both.with.found()!!.finished)
        assertEquals("old", both.alone.foundStamp())

        // What breaks is told, and what was there stays.
        assertTrue(scribe.find())
        val kept = found(both)
        for (side in Side.entries) both.of(side).days(some(240))
        for (side in Side.entries) both.of(side).writableDatabase.execSQL("DROP TABLE figure")
        assertTrue(!scribe.find())
        assertTrue("${scribe.trouble}", "figure" in scribe.trouble!!)
        assertEquals(kept, found(both))
    }

    /** S8: a question of your own is tested on the days after it alone, and the version alone never hears of it. */
    @Test
    fun aSavedQuestionCountsFromTheDayAfter() {
        val ledger = Ledger(app, "phone", "invented", "test", null)
        val both = Both(app, null)
        val scribe = Scribe(app, ledger, both) { (FIRST + 400) * DAY }
        for (side in Side.entries) both.of(side).days(some(400))
        val id = "night_pulse>sleep_hours>1"
        fun night(): Found {
            assertTrue("${scribe.trouble}", scribe.find())
            return both.with.found()!!
        }
        fun say(day: Int, gone: Boolean = false) = ((FIRST + day) * DAY + 12 * HOUR).let { t ->
            ledger.append(listOf(Entry.packed("said.question", t, t, 0, 1, Json.obj("x" to "night_pulse", "y" to "sleep_hours", "lag" to 1, "sign" to 1, "gone" to (if (gone) true else null)), "$id@$t")))
        }
        val before = night()
        val alone = both.alone.found()!!.json()
        assertTrue(before.links.none { it.id == id })

        say(100)
        val asked = night()
        val link = asked.links.single { it.id == id }
        assertEquals(Origin.YOURS, link.origin)
        assertEquals(FIRST + 100, link.named)
        assertTrue("only the days after the 100th: ${link.days}", link.days in 150..298)
        assertEquals(before.asked + 1, asked.asked)

        say(120)
        assertEquals("saved twice, it keeps its days", asked.json(), night().json())
        say(150, gone = true)
        assertEquals("taken back, it is gone", before.json(), night().json())
        say(399)
        val anew = night()
        anew.links.single { it.id == id }.let {
            assertEquals(0, it.days)
            assertEquals("it begins anew", 0.2, it.sure, 1e-9)
        }
        fun stood(found: Found) = found.links.filter { it.moves.isNotEmpty() }.associate { it.id to it.moves }
        assertTrue("${before.links.map { it.id to it.sure }}", stood(before).isNotEmpty())
        assertEquals("what stood before its date keeps its place", stood(before), stood(anew))
        assertEquals("the version alone never hears of it", alone, both.alone.found()!!.json())
    }

    /** S9: since when something keeps a finding from standing is known only from what was found before, so the night hands that on. */
    @Test
    fun whatLimitsAFindingIsCarriedOn() {
        val both = Both(app, null)
        both.with.days(some(200))
        val scribe = Scribe(app, Ledger(app, "phone", "invented", "test", null), both) { (FIRST + 400) * DAY }
        assertTrue("${scribe.trouble}", scribe.find())
        val plain = both.with.found()!!.json()
        both.with.put(Found.of(plain.replaceFirst("\"limits\":[]", "\"limits\":[[1,2]]")), "old")
        val link = both.with.found()!!.links.single { it.aside.limits.isNotEmpty() }
        assertTrue("${scribe.trouble}", scribe.find())
        assertTrue("it was found anew", both.with.foundStamp() != "old")
        assertEquals(listOf(link.id to listOf(1L to 2L)), both.with.found()!!.links.filter { it.aside.limits.isNotEmpty() }.map { it.id to it.aside.limits.map { limit -> limit.from to limit.to } })
    }

    /** E16: what the ledger says of updates stands beside what was different after a trip. */
    @Test
    fun anUpdateNearATripIsNamed() {
        val ledger = Ledger(app, "phone", "invented", "test", null)
        fun said(stream: String, day: Int, vararg fields: Pair<String, Any?>) =
            Entry.packed(stream, (FIRST + day) * DAY + HOUR, (FIRST + day) * DAY + HOUR, 0, 1, Json.obj(*fields), "$stream@$day")
        fun device(day: Int, model: String, android: String, patch: String) = said("phone.device", day, "model" to model, "android" to android, "patch" to patch)
        ledger.append(
            listOf(
                device(5, "One", "14", "a"), device(99, "Two", "14", "b"), device(102, "Two", "14", "c"), device(104, "Two", "15", "c"),
                said("recorder.start", 5, "app" to "1"), said("recorder.start", 101, "app" to "2"), said("recorder.start", 150, "app" to "2"),
            ),
        )
        val both = Both(app, null)
        fun jitter(t: Int) = (t * 37 % 11).toDouble()
        both.with.days(mapOf("home_hours" to DoubleArray(200) { if (it in 100..102) 0.0 else 12 + jitter(it) / 10 }, "steps" to DoubleArray(200) { (if (it < 100) 5_000 else 9_000) + 10 * jitter(it) }))
        val scribe = Scribe(app, ledger, both) { (FIRST + 200) * DAY }
        assertTrue("${scribe.trouble}", scribe.find())
        val trip = both.with.found()!!.events.single()
        assertEquals("another phone, an update of Aniki, an update of the phone", trip.explained["steps"])
    }

    /** E19 with 72 invented measures over five years, for both versions. The time is that of this thread's own work. */
    @Test
    fun fiveYearsOfFindingsAreNotTooMuch() {
        val ids = Register.own.measures.map { it.id }.filter { it != "height" }
        assertEquals(72, ids.size)
        val days = ids.zip(Small.person(7, 0.3, 5 * 365, ids.size).values.toList()).toMap()
        val ledger = Ledger(app, "phone", "invented", "test", null)
        val both = Both(app, null)
        for (side in Side.entries) both.of(side).days(days)
        val scribe = Scribe(app, ledger, both) { (FIRST + 5 * 365) * DAY }
        // As NightTest measures it. Android's classes lack this one, so it is asked for by name.
        val clock = Class.forName("java.lang.management.ManagementFactory").getMethod("getThreadMXBean").invoke(null)
        val time = Class.forName("java.lang.management.ThreadMXBean").getMethod("getCurrentThreadCpuTime")
        fun seconds(): Double {
            val began = time.invoke(clock) as Long
            assertTrue("${scribe.trouble}", scribe.find())
            return (time.invoke(clock) as Long - began) / 1e9
        }
        val checked = seconds()
        val check = both.with.found()!!.check!!
        for (side in Side.entries) both.of(side).days(days)
        val plain = seconds()
        assertEquals(check.week, both.with.found()!!.check!!.week)
        println("findings took %.1f s with the weekly check and %.1f s without, %d links".format(checked, plain, both.with.found()!!.links.size))
        assertTrue("$checked", checked < 60)
        assertTrue("$plain", plain < 10)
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
        Ledger(app, "phone", "an invented phone", "test", name).use {
            it.fill(one, ms)
            it.append(pieces(today, zone))
            it.append(totals(today, zone))
        }
        val made = File("build/invented-ledger.db")
        app.getDatabasePath(name).copyTo(made, overwrite = true)
        assertTrue("${made.length()} bytes", made.length() > 1_000_000 && !File(app.getDatabasePath(name).path + "-wal").exists())
    }

    /** What played on the 35 dates before [today], for the page about listening. */
    private fun pieces(today: Long, zone: Long): List<Entry> {
        val names = listOf("music", "podcasts").map { Entry.packed("phone.installed", today * DAY - zone - 98 * DAY, today * DAY - zone - 98 * DAY, 120, 1, Json.obj("app" to "com.example.$it", "name" to it.replaceFirstChar(Char::uppercase)), "com.example.$it@1@0") }
        fun piece(date: Long, hour: Double, app: String, title: String, by: String?, minutes: Long): List<Entry> {
            val at = date * DAY - zone + (hour * HOUR).toLong()
            fun one(t: Long, state: String, into: Long) = Entry.packed("phone.playing", t, t, 120, 1, Json.obj("app" to "com.example.$app", "state" to state, "title" to title, "by" to by, "length_s" to minutes * 60, "at_s" to into), "com.example.$app@$t")
            return listOf(one(at, "playing", 0), one(at + minutes * 60_000, "paused", minutes * 60))
        }
        return names + (today - 35 until today).flatMap { date ->
            val weekday = Math.floorMod(date + 3, 7L)
            listOfNotNull(
                if (weekday < 5) piece(date, 8.1 + date % 3 / 20.0, "podcasts", "Morning Talk", null, 25) else null,
                if (date % 3 == 0L) piece(date, 22.2, "music", "Slow Rivers", "The Lanterns", 34) else null,
                if (weekday == 5L) piece(date, 17.5, "music", "Paper Boats", "Ada and the Tide", 12) else null,
            ).flatten()
        }
    }

    /** What Android counted by itself in six stretches of 30 days and in a year before them, and the data of the newest stretch. */
    private fun totals(today: Long, zone: Long): List<Entry> {
        fun total(span: String, back: Long, days: Long, minutes: Long): Entry {
            val from = (today - back) * DAY - zone
            val rows = listOf("chat" to 38, "reader" to 26, "video" to 18, "maps" to 10, "mail" to 6, "shop" to 2).map { (app, share) -> listOf("com.example.$app", minutes * days * 600L * share) }
            return Entry.packed("phone.app_totals", from, from, 120, rows.size, Json.obj("span" to span, "until" to from + days * DAY, "rows" to rows), "$span:$from")
        }
        val months = listOf(236L, 221L, 214L, 228L, 225L, 205L).mapIndexed { i, minutes -> total("month", 183L - i * 30, 30, minutes) }
        val data = (33L downTo 4L).map { back ->
            val from = (today - back) * DAY - zone + 20 * HOUR
            val rows = listOf(listOf("com.example.video", "wifi", 610_000_000L, 9_000_000L), listOf("com.example.reader", "wifi", 95_000_000L, 6_000_000L), listOf("com.example.chat", "mobile", 14_000_000L, 21_000_000L), listOf("com.example.maps", "mobile", 8_000_000L, 1_000_000L))
            Entry.packed("phone.app_data", from, from + 2 * HOUR - 1, 120, rows.size, Json.obj("rows" to rows), "$from")
        }
        val screen = ((today - 33) * DAY - zone).let { from ->
            Entry.packed("phone.screen_totals", from, from, 120, 1, Json.obj("span" to "month", "until" to from + 30 * DAY, "on" to 2_700, "on_ms" to 30 * 252 * 60_000L, "unlocked" to 1_890, "unlocked_ms" to 30 * 231 * 60_000L), "month:$from")
        }
        return listOf(total("year", 400, 365, 242)) + months + data + screen
    }

    /** 6a.30: what more questions set back on trial is kept until the next time. */
    @Test
    fun whatWentBackOnTrialIsKept() {
        fun link(state: Stand, y: String = "sleep_hours", origin: Origin = Origin.ADVANCE, sign: Int = 1) = FoundLink("steps", y, 1, sign, origin, false, false, null, state, 0.9, 0.05, 90, emptyList(), null, null, null, emptyList())
        fun found(asked: Int, vararg links: FoundLink) = Found(20_000, 20_100, links.toList(), emptyList(), null, asked, listOf(foundCase("swim>up", "steps", state = links[0].state)))
        val one = Both(app, null).with
        one.put(found(5, link(Stand.STANDS), link(Stand.STANDS, "woke", Origin.SEARCH), link(Stand.STANDS, "pickups", sign = -1)), "a")
        assertNull("nothing was there before", one.setBack())
        one.put(found(5, link(Stand.TRIAL)), "b")
        assertNull("as many questions as before, so that isn't why", one.setBack())
        one.put(found(5, link(Stand.STANDS), link(Stand.STANDS, "woke", Origin.SEARCH), link(Stand.STANDS, "pickups", sign = -1)), "c")
        one.put(found(9, link(Stand.TRIAL), link(Stand.TRIAL, "woke", Origin.SEARCH), link(Stand.TRIAL, "pickups")), "d")
        assertEquals("neither what the search found by itself, nor one that goes the other way by now", 20_101L to listOf("steps>sleep_hours>1", "swim>up"), one.setBack()!!.let { it.date to it.ids })
        one.put(found(12, link(Stand.FADED)), "e")
        assertEquals("it stays until something else goes back", 20_101L, one.setBack()!!.date)
        assertEquals(12, one.found()!!.asked)
    }

    /** What holds for a while is kept with its date, and a method that never came to its end is known by how often it was begun. */
    @Test
    fun aFitAndATryAreKeptAndReadBack() {
        val both = Both(app, null)
        assertNull(both.fit("slow", Side.WITH))
        both.keep("slow", Side.WITH, Fit(20_000, "p", "{\"a\":[1,2.5]}"))
        assertEquals(listOf(20_000L, "p", "{\"a\":[1,2.5]}"), both.fit("slow", Side.WITH)!!.let { listOf(it.date, it.print, it.says) })
        assertNull(both.fit("slow", Side.ALONE))
        repeat(2) { both.begin("slow", Side.WITH) }
        assertEquals(mapOf(("slow" to Side.WITH) to 2), both.tries())
        both.end("slow", Side.WITH)
        assertEquals(emptyMap<Any, Any>(), both.tries())
        assertEquals(1, both.begun().size)
        assertNull(both.with.turns())
        both.with.turns(7, 9)
        assertEquals(7 to 9, both.with.turns())
        both.keep(emptySet())
        assertNull(both.fit("slow", Side.WITH))
    }
}
