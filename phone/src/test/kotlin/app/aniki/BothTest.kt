package app.aniki

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.engine.Amount
import app.aniki.engine.Chronicle
import app.aniki.engine.Invented
import app.aniki.engine.Kind
import app.aniki.engine.Less
import app.aniki.engine.Mark
import app.aniki.engine.Night
import app.aniki.engine.Register
import app.aniki.engine.Role
import app.aniki.engine.Row
import app.aniki.engine.RowBook
import app.aniki.engine.Side
import app.aniki.engine.Standing
import app.aniki.engine.Statement
import app.aniki.engine.Tie
import app.aniki.engine.View
import app.aniki.engine.numberOf
import app.aniki.engine.six.Deriving
import app.aniki.engine.six.Listing
import app.aniki.made.Both
import app.aniki.made.Made
import app.aniki.made.Scribe
import app.aniki.made.Verdict
import app.aniki.record.Power
import app.aniki.store.Ledger
import app.aniki.ui.Finder
import app.aniki.ui.Log
import app.aniki.ui.Page
import app.aniki.ui.Story
import app.aniki.ui.Worked
import app.aniki.ui.beside
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import app.aniki.engine.Kept as Memory

private const val HOUR = 3_600_000L
private const val DAY = 24 * HOUR

/** V3, V4 and V6: two versions of everything, and what the app keeps of them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BothTest {
    private val app = ApplicationProvider.getApplicationContext<Context>() as Aniki
    private val one = Invented(701, 70)

    private fun Ledger.fill() {
        for (life in one.lives()) alive(begin(life.started, "test"), life.alive)
        append(Chronicle.READS.flatMap { one.read(it, one.start, one.end) }.sortedBy { it.id }.map { it.entry })
    }

    private fun entry(stream: String, t: Long, key: String?, vararg fields: Pair<String, Any?>) = Entry.packed(stream, t, t, 120, 1, Json.obj(*fields), key)

    /** Conversations from a file, and one night that is called wrong. */
    private fun entered(night: Long): List<Entry> = (1L until 60).map { d -> (one.start + d * DAY + 15 * HOUR).let { t -> entry("file.chat", t, "c#$d", "with" to "Somebody else", "from" to "Somebody else", "length" to 9) } } +
        entry("said.wrong", one.end - HOUR, null, "kind" to "SLEEP", "from" to night, "wrong" to true)

    /** Every row of every table, but for the numbers that depend on what else is in the ledger. */
    private fun dump(made: Made): List<String> {
        val db: SQLiteDatabase = made.readableDatabase
        val tables = db.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT IN ('android_metadata', 'note', 'begun') ORDER BY name", null).use { c -> List(c.count) { c.moveToNext(); c.getString(0) } }
        return tables.flatMap { table ->
            db.rawQuery("SELECT * FROM $table", null).use { c ->
                val kept = c.columnNames.indices.filter { c.getColumnName(it) !in setOf("id", "through", "entries", "stamp") || table == "place" }
                List(c.count) {
                    c.moveToNext()
                    "$table ${kept.map {
                        when (c.getType(it)) {
                            android.database.Cursor.FIELD_TYPE_FLOAT -> "${c.getDouble(it)}"
                            android.database.Cursor.FIELD_TYPE_BLOB -> c.getBlob(it).contentToString()
                            else -> c.getString(it)
                        }
                    }}"
                }.sorted()
            }
        }
    }

    @Test
    fun theVersionAloneIsTheSameWhateverIsEntered() {
        fun made(name: String, more: List<Entry>): Both {
            val ledger = Ledger(app, "phone", "invented", "test", "$name.db")
            ledger.fill()
            ledger.append(more)
            val both = Both(app, null)
            val scribe = Scribe(app, ledger, both) { one.end }
            assertTrue("${scribe.trouble}", scribe.write())
            scribe.lessen()
            assertEquals(0, scribe.work())
            assertNull(scribe.trouble)
            return both
        }
        val without = made("without", emptyList())
        val night = without.with.right(Kind.SLEEP).first { it.episode.length > 5 * HOUR && it.episode.from > one.start + 20 * DAY }.episode
        val with = made("with", entered(night.from))
        val alone = dump(without.alone)
        assertTrue("${alone.size}", alone.size > 1_000 && alone.any { it.startsWith("figure") } && alone.any { it.startsWith("result") })
        assertEquals("the same to the last digit", alone, dump(with.alone))
        assertEquals("with nothing entered there is one version", alone, dump(without.with))
        assertNotEquals(alone, dump(with.with))
        assertTrue(with.alone.touches(Tie.PERSON, listOf("Somebody else")).isEmpty() && with.with.touches(Tie.PERSON, listOf("Somebody else")).size > 50)
        assertEquals("the wrong night is kept, and nothing rests on it", 1, with.with.last(Kind.SLEEP, limit = 500).size - with.with.right(Kind.SLEEP).size)
        assertEquals(1, with.alone.figures("sleep_hours").count { it.valid } - with.with.figures("sleep_hours").count { it.valid })
    }

    /** What the app reads back is what the engine had made. */
    @Test
    fun figuresAndResultsComeBackAsTheyWere() {
        val ledger = Ledger(app, "phone", "invented", "test", null)
        ledger.fill()
        val both = Both(app, null)
        Scribe(app, ledger, both) { one.end }.run {
            write()
            work()
        }
        val began = ledger.earliest(Chronicle.TELLS - "recorder.source", 0)!!
        val chapters = Chronicle(one, began).let { c -> (Chronicle.number(began)..Chronicle.number(one.end)).map { c.write(it, one.end) } }
        for (measure in Register.own.measures) assertEquals(chapters.flatMap { it.figures }.filter { it.measure == measure.id }.map { "$it" }, both.with.figures(measure.id).map { "$it" })
        val memory = Memory(chapters).also { Night(Register.own, it).work() }
        for (method in Register.own.methods) {
            val (a, b) = memory.result(method.id) to both.with.results().getValue(method.id)
            assertEquals(method.id, listOf(a.standing, a.from, a.to, a.used, a.more, a.lacks, a.version), listOf(b.standing, b.from, b.to, b.used, b.more, b.lacks, b.version))
            assertEquals(method.id, Json.write(a.says), Json.write(b.says))
        }
        assertEquals(memory.known(Side.WITH).stays(Role.HOME).map { "$it" }, both.known(Side.WITH).stays(Role.HOME).map { "$it" })
        // Times at the phone come without their entries, because there are so many of them.
        for (kind in Kind.entries) assertEquals(memory.known(Side.WITH).episodes(kind).map { "$it" }.sorted(), both.known(Side.WITH).episodes(kind).map { "$it" }.sorted())
        fun told(some: List<app.aniki.engine.Bond>) = some.map { b -> "${b.name} ${b.ways.toSortedMap()} ${b.days.map { listOf(it.day, it.often, it.long) }}" }.sorted()
        for (tie in Tie.entries) assertEquals(told(memory.known(Side.WITH).ties(tie)), told(both.known(Side.WITH).ties(tie)))
        assertEquals(memory.known(Side.WITH).days.map { it.number to it.from }, both.known(Side.WITH).days.map { it.number to it.from })
    }

    /** E9: with each source taken out, the same comes back as the engine makes in memory, and only what changed is done again. */
    @Test
    fun withoutASourceItIsKeptAsWell() {
        val ledger = Ledger(app, "phone", "invented", "test", null)
        ledger.fill()
        val both = Both(app, null)
        val scribe = Scribe(app, ledger, both) { one.end }
        scribe.write()
        assertTrue(both.known(Side.WITH).sources.isEmpty() && both.known(Side.WITH).without("health", "sleep_hours").isEmpty())
        scribe.lessen { false }
        assertTrue("out of time, so nothing half done", both.known(Side.WITH).without("health", "sleep_hours").isEmpty())
        scribe.lessen()
        assertNull(scribe.trouble)
        val began = ledger.earliest(Chronicle.TELLS - "recorder.source", 0)!!
        val settled = both.with.chapters().filter { it.settled }.map { it.number }
        fun memory(source: String) = Chronicle(Less(one, source), began).let { c -> settled.flatMap { c.write(it, one.end).figures } }
        val known = both.known(Side.WITH)
        fun told(some: List<app.aniki.engine.Figure>) = some.filter { it.value != null }.map { "$it" }
        for (source in listOf("health", "screen", "places")) memory(source).let { all ->
            for (measure in Register.own.measures) assertEquals("$source ${measure.id}", told(all.filter { it.measure == measure.id }), told(known.without(source, measure.id)))
        }
        assertTrue(told(known.without("health", "sleep_hours")).size > 30)
        assertEquals(Less.sources(Register.own.measures), known.sources)

        val changes = Side.entries.map { both.of(it).changes() }
        scribe.lessen()
        assertEquals("nothing to do", changes, Side.entries.map { both.of(it).changes() })
        val chapter = both.with.chapters().last { it.settled }
        val night = both.with.right(Kind.SLEEP).first { it.episode.from > chapter.from + 9 * DAY && it.episode.length > 5 * HOUR }.episode
        ledger.append(listOf(entry("said.wrong", one.end - 1, null, "kind" to "SLEEP", "from" to night.from, "wrong" to true)))
        scribe.write(maxAge = HOUR)
        assertTrue(chapter.number in both.with.whole() && both.alone.whole().isEmpty())
        scribe.lessen()
        assertTrue(both.with.whole().isEmpty())
        assertTrue(both.with.without("steps", "sleep_hours").count { it.valid } < both.alone.without("steps", "sleep_hours").count { it.valid })
    }

    /** A word of the owner's changes the chapter it is about, in one version only. A new register changes all of them. */
    @Test
    fun onlyWhatIsTouchedIsWrittenAnew() {
        val ledger = Ledger(app, "phone", "invented", "test", null)
        ledger.fill()
        val both = Both(app, null)
        val scribe = Scribe(app, ledger, both) { one.end }
        scribe.write()
        scribe.work()
        val changes = Side.entries.map { both.of(it).changes() }
        assertTrue("nothing to do", !scribe.write(maxAge = HOUR) && scribe.work() == 0)
        val night = both.with.right(Kind.SLEEP).first { it.episode.length > 5 * HOUR && it.episode.from > one.start + 3 * DAY }
        ledger.append(listOf(entry("said.wrong", one.end - 1, null, "kind" to "SLEEP", "from" to night.episode.from, "wrong" to true)))
        assertTrue(scribe.write(maxAge = HOUR))
        assertEquals("the version alone never hears of it", changes[0], both.alone.changes())
        assertTrue(both.with.changes() - changes[1] in 1..2)
        ledger.append(listOf(entry("said.wrong", one.end, null, "kind" to "SLEEP", "from" to night.episode.from, "wrong" to false)))
        scribe.write(maxAge = HOUR)
        assertEquals("taken back, both are the same again", dump(both.alone).filterNot { it.startsWith("result") }, dump(both.with).filterNot { it.startsWith("result") })

        // E6: with another entry in the register there is another result, and nothing else had to change.
        val entry = """{ "measures": [ { "id": "calls", "title": "Calls", "unit": "calls", "high": "much of it", "low": "little of it", "ways": [ { "id": "phone", "title": "the list of calls", "from": "episodes", "kind": "call", "take": "count", "seen": ["phone"], "none": 0 } ] } ],
            "methods": [ { "id": "usual_calls", "title": "Calls", "question": "How often do you call?", "reads": ["calls"], "compute": "usual", "view": "day", "days": 14, "expects": "The next days are alike", "origin": "a test" } ] }"""
        val register = Register.of(mapOf("people" to entry))
        val anew = Scribe(app, ledger, both, register) { one.end }
        assertTrue(anew.write(maxAge = HOUR) && anew.work() == 0)
        assertEquals(setOf("usual_calls"), both.with.results().keys)
        assertEquals(Standing.RUNS, both.with.results().getValue("usual_calls").standing)
        assertTrue(both.with.figures("sleep_hours").isEmpty())
    }

    /** A register whose one method asks for the rows of some gatherings and streams. */
    private fun asking(vararg of: String) = Register.of(
        mapOf(
            "people" to """{ "measures": [], "methods": [ { "id": "asks", "title": "Asks", "question": "What is there?", "reads": [], "of": [${of.joinToString { "\"$it\"" }}], "compute": "asks", "view": "none", "days": 1, "expects": "Nothing", "origin": "a test" } ] }""",
        ),
        setOf("asks"),
    )

    /** Single readings are kept as the engine gathered them. What was written is read in the ledger, and stands nowhere else. */
    @Test
    fun rowsAreKeptAsTheyWereGathered() {
        val register = asking("rows:looks", "rows:uses", "rows:notices", "rows:phone.settings", "rows:guna.food", "texts:others_words")
        assertEquals(emptyList<String>(), register.refused.map { "$it" })
        val t = one.start + 30 * DAY + 14 * HOUR
        val more = listOf(
            entry("phone.settings", one.start + 9 * DAY, null, "brightness" to 40),
            entry("guna.food", t, "f@1", "payload" to mapOf("name" to "Quince stew", "protein" to 12)),
            entry("phone.notices", t, null, "id" to "n@1", "app" to "com.example.chat", "kind" to "msg", "from" to "Somebody else"),
            entry("phone.notice_words", t, null, "of" to "n@1", "title" to "Marmalade", "text" to "bring the xylophone"),
        )
        val ledger = Ledger(app, "phone", "invented", "test", null)
        ledger.fill()
        ledger.append(more)
        val both = Both(app, null) { ledger }
        val scribe = Scribe(app, ledger, both, register) { one.end }
        assertTrue("${scribe.trouble}", scribe.write())
        assertNull(scribe.trouble)

        val book = one.with(*more.map { e -> Invented.Said(e.stream, e.t0, e.t1, *Json.fields(Entry.text(e.enc, e.body)).toList().toTypedArray(), key = e.key) }.toTypedArray())
        val memory = Side.entries.associateWith { side ->
            val chronicle = Chronicle(side.of(book), ledger.earliest(Chronicle.TELLS - "recorder.source", 0)!!, register.on(side).measures, register.on(side).gathers)
            both.of(side).chapters().flatMap { chronicle.write(it.number, one.end).rows }.groupBy { it.name }
        }
        fun told(rows: Map<Long, List<Row>>) = rows.toSortedMap().map { (day, some) -> "$day $some" }
        for (side in Side.entries) {
            val known = both.known(side)
            for (name in register.gathers.asked) assertEquals("$side $name", told(RowBook(memory.getValue(side)[name].orEmpty()).byDate), told(known.rows(name)))
            assertTrue(known.rows("looks").values.sumOf { it.size } > 1_000)
            assertEquals(40.0, known.stateAt("phone.settings", one.end)!!.fields.getValue("brightness"), 0.0)
            assertEquals(listOf("Marmalade\nbring the xylophone"), known.texts("others_words", 0, one.end).map { it.words }.toList())
            assertEquals("only what is asked for", 0, known.rows("pieces").size)
        }
        assertEquals(1, both.known(Side.WITH).rows("guna.food").values.sumOf { it.size })
        assertEquals("Quince stew", both.known(Side.WITH).nameOf("guna.food", "name", numberOf("quince stew")))
        assertEquals("the version alone knows nothing of what is entered", 0 to null, both.known(Side.ALONE).run { rows("guna.food").size to nameOf("guna.food", "name", numberOf("quince stew")) })
        val everything = Side.entries.flatMap { side -> dump(both.of(side)) + both.of(side).run { listOf("looks", "uses", "notices", "guna.food").flatMap { rows(it) }.flatMap { p -> p.rows.map { "$it" } } } }
        for (word in listOf("Marmalade", "xylophone", "Quince")) assertTrue(word, everything.none { word in it })

        // Another entry in the register, and other rows.
        val anew = Scribe(app, ledger, both, asking("rows:notices")) { one.end }
        assertTrue(anew.write(maxAge = HOUR))
        assertEquals(0 to true, both.known(Side.WITH).run { rows("looks").size to rows("notices").isNotEmpty() })
    }

    /** E4: on its pages, a number that is made of others says what it is made of, and not how much of a day it saw. */
    @Test
    fun aNumberMadeOfOthersSaysOfWhich() = runBlocking {
        val entry = """{ "measures": [ { "id": "slept", "title": "Three nights", "unit": "h", "high": "much", "low": "little", "ways": [ { "id": "made", "title": "the last three", "from": "derived", "by": "slept", "of": ["sleep_hours"] } ] },
            { "id": "sleep_hours", "title": "Sleep", "unit": "h", "high": "much", "low": "little", "ways": [ { "id": "phone", "title": "how the phone lay still", "from": "episodes", "kind": "sleep", "during": "night", "take": "sum", "field": "asleep_min", "seen": ["phone"], "least": 0.8 } ] } ] }"""
        // On one day a week it can't be told.
        val slept = Deriving { b -> b.history("sleep_hours").takeLast(3).takeIf { it.size == 3 && b.days.last().number % 7 != 0L }?.let { Amount(it.average()) } }
        val register = Register.of(mapOf("sleep" to entry), derivings = mapOf("slept" to slept))
        app.ledger.fill()
        val scribe = Scribe(app, app.ledger, app.made, register) { one.end }
        assertTrue(scribe.write() && scribe.work() == 0)
        val worked = Worked(app, Story(app, Log(app), Side.WITH), register)
        assertEquals(listOf("First" to "the last three", "Made of" to "Sleep"), worked.measure("slept")!!.ways)
        assertEquals("A number for each day, made of other numbers.", worked.measure("slept")!!.about)
        assertEquals(listOf("First" to "how the phone lay still, if it saw 80% of the night"), worked.measure("sleep_hours")!!.ways)
        val figures = app.made.with.figures("slept")
        val full = worked.figure("slept", figures.last { it.valid }.day)!!
        assertTrue("${full.facts}", full.facts.none { it.first.startsWith("Seen by") || it.first == "Mind that" })
        assertEquals(listOf(Page.measure("sleep_hours") to "Sleep"), full.entries.map { it.page to it.title })
        val blank = worked.figure("slept", figures.first { it.value == null && Mark.OPEN !in it.marks }.day)!!
        assertEquals("Mind that" to "something that it is made of was missing", blank.facts.last())
        val streams = register.measure("sleep_hours")!!.ways.single().reads.toList()
        assertEquals(setOf(Page.measure("sleep_hours"), Page.measure("slept")), streams.flatMap { worked.uses().story(it).groups }.flatMap { it.second }.map { it.page }.toSet())
    }

    /** E4: a number that is made of others is kept beside those of the chapters, and is worked out again when they have changed. */
    @Test
    fun numbersMadeOfOthersAreKept() {
        fun measure(id: String, by: String, of: String) = """{ "id": "$id", "title": "The $id", "unit": "1", "high": "much", "low": "little", "ways": [ { "id": "made", "title": "other numbers", "from": "derived", "by": "$by", "of": [$of] } ] }"""
        val entry = """{ "measures": [ ${measure("long", "long_looks", "\"rows:long\"")}, ${measure("slept", "slept", "\"sleep_hours\"")},
            { "id": "sleep_hours", "title": "Sleep", "unit": "h", "high": "much", "low": "little", "ways": [ { "id": "phone", "title": "how the phone lay still", "from": "episodes", "kind": "sleep", "during": "night", "take": "sum", "field": "asleep_min", "seen": ["phone"], "least": 0.8 } ] } ] }"""
        val derivings = mapOf(
            "slept" to Deriving { b -> b.history("sleep_hours").takeLast(3).takeIf { it.size == 3 }?.let { Amount(it.average()) } }, "long_looks" to Deriving { b -> b.rows("long")?.let { Amount(it.size.toDouble()) } },
        )
        // A number may be called what the rows are called that it is made of.
        val listings = mapOf("long" to Listing(setOf("rows:looks")) { b -> b.rows("looks").orEmpty().filter { it.fields.getValue("seconds") > 600 } })
        val register = Register.of(mapOf("sleep" to entry), derivings = derivings, listings = listings)
        assertEquals(emptyList<String>(), register.refused.map { "$it" })
        val ledger = Ledger(app, "phone", "invented", "test", null)
        ledger.fill()
        val both = Both(app, null)
        val scribe = Scribe(app, ledger, both, register) { one.end }
        assertTrue(scribe.write())
        assertEquals("only at night", 0, both.with.figures("slept").size)
        assertEquals(0, scribe.work())
        assertNull(scribe.trouble)
        for (side in Side.entries) {
            val sleep = both.of(side).figures("sleep_hours").filter { it.valid }.associate { it.day to it.value!! }
            val slept = both.of(side).figures("slept")
            assertTrue(slept.count { it.valid } > 50)
            for (f in slept.filter { it.valid }) assertEquals(sleep.filterKeys { it <= f.day }.toSortedMap().values.toList().takeLast(3).average(), f.value!!, 1e-9)
            val day = slept.first { it.valid }.day
            assertEquals("on the page of a day as well", setOf("sleep_hours", "slept", "long"), both.of(side).figures(day).map { it.measure }.toSet())
            val looks = both.known(side).rows("looks").mapValues { (_, some) -> some.count { it.fields.getValue("seconds") > 600 } }
            val long = both.known(side).rows("long")
            assertEquals(looks, long.mapValues { it.value.size }.filterKeys { it in looks })
            assertEquals(looks.toSortedMap(), both.of(side).figures("long").filter { it.valid && it.day in looks }.associate { it.day to it.value!!.toInt() }.toSortedMap())
            assertTrue(looks.values.sum() > 0)
        }
        val before = dump(both.with)
        val changes = both.with.changes()
        assertEquals(0, scribe.work())
        assertEquals("nothing to do", changes, both.with.changes())

        // A night is called wrong, so it counts no more in this version, and all goes back when that is taken back.
        val night = both.with.right(Kind.SLEEP).first { it.episode.length > 5 * HOUR && it.episode.from > one.start + 40 * DAY }
        ledger.append(listOf(entry("said.wrong", one.end - 1, null, "kind" to "SLEEP", "from" to night.episode.from, "wrong" to true)))
        val alone = dump(both.alone)
        assertTrue(scribe.write(maxAge = HOUR) && scribe.work() == 0)
        val gone = both.with.zones().day(night.episode.to)
        val (then, now) = listOf(both.alone, both.with).map { made -> made.figures("slept").associate { it.day to it.value } }
        assertEquals(then.filterKeys { it < gone }, now.filterKeys { it < gone })
        assertNotEquals(then[gone], now[gone])
        assertEquals(alone, dump(both.alone))
        ledger.append(listOf(entry("said.wrong", one.end, null, "kind" to "SLEEP", "from" to night.episode.from, "wrong" to false)))
        assertTrue(scribe.write(maxAge = HOUR) && scribe.work() == 0)
        assertEquals(before, dump(both.with))

        assertEquals(0, Scribe(app, ledger, both, Register.of(mapOf("sleep" to entry), derivings = derivings - "slept", listings = listings)) { one.end }.work())
        assertEquals("one that is gone leaves nothing behind", 0, both.with.figures("slept").size)
        both.clear()
        assertEquals(0, both.with.figures("long").size + both.with.rows("long").size + both.with.derived().size)
    }

    /** Right after installing, the recorder still has much to ask for, so Now comes first only when a whole day is over. */
    @Test
    fun theFirstHoursAreNoDayYet() {
        val ledger = Ledger(app, "phone", "invented", "test", null)
        ledger.fill()
        val both = Both(app, null)
        assertTrue(!both.told())
        assertTrue(Scribe(app, ledger, both) { one.start + HOUR }.write())
        assertTrue("${both.with.dates()}", both.with.dates() != null && !both.told())
        val later = Both(app, null)
        assertTrue(Scribe(app, ledger, later) { one.start + 3 * DAY }.write())
        assertTrue(later.told())
    }

    /** E6: whoever opens the app just before the phone is put on the charger finds the methods worked out all the same. */
    @Test
    fun aLookAtTheAppDoesNotPutTheMethodsOff() {
        val ledger = Ledger(app, "phone", "invented", "test", null)
        ledger.fill()
        val both = Both(app, null)
        val scribe = Scribe(app, ledger, both) { one.end }
        assertTrue(scribe.write())
        assertTrue(both.with.results().isEmpty())
        scribe.onTheCharger(Power(80.0, charging = true, saver = false))
        val patience = System.nanoTime() + 120_000_000_000
        while (Side.entries.any { both.of(it).results().size < Register.own.methods.size } && System.nanoTime() < patience) Thread.sleep(100)
        assertNull(scribe.trouble)
        for (side in Side.entries) assertEquals(Register.own.methods.map { it.id }.toSet(), both.of(side).results().keys)
    }

    /** V9: the night after a sentence was called wrong begins with its method. */
    @Test
    fun theNightBeginsWithWhatWasCalledWrong() {
        val ledger = Ledger(app, "phone", "invented", "test", null)
        ledger.fill()
        val both = Both(app, null)
        val scribe = Scribe(app, ledger, both) { one.end }
        assertTrue(scribe.write())
        assertEquals(0, scribe.work())
        // The one begun last would be the last to have its turn again.
        val last = both.with.begun().filterKeys { id -> Register.own.method(id)!!.view != View.NONE && both.with.results()[id]?.let(Statement::of) != null }.maxBy { it.value }.key
        val says = Statement.of(both.with.results().getValue(last))!!.says
        ledger.append(listOf(Entry.json(Verdict.STREAM, one.end, 120, "of" to last, "says" to says, "verdict" to Verdict.WRONG)))
        val night = both.with.right(Kind.SLEEP).first { it.episode.length > 5 * HOUR && it.episode.from > one.start + 3 * DAY }
        ledger.append(listOf(entry("said.wrong", one.end - 1, null, "kind" to "SLEEP", "from" to night.episode.from, "wrong" to true)))
        assertTrue(scribe.write())
        val before = both.with.begun()
        // Scribe asks once for itself, and the night once for each method.
        var turns = 2
        scribe.work { turns-- > 0 }
        assertEquals(setOf(last), both.with.begun().filter { before[it.key] != it.value }.keys)
    }

    /** V6: each screen can show either, and says where they differ. */
    @Test
    fun theScreensSayWhereTheVersionsDiffer() = runBlocking {
        app.ledger.fill()
        val scribe = Scribe(app, app.ledger, app.made) { one.end }
        scribe.write()
        scribe.work()
        val stories = Side.entries.associateWith { Story(app, Log(app), it) }
        val night = app.made.with.right(Kind.SLEEP).first { it.episode.length > 5 * HOUR && it.episode.from > one.start + 20 * DAY }.episode
        val day = app.made.with.days(night.to + HOUR, night.to + 2 * HOUR).single().number
        for (story in stories.values) assertNull(story.day(day)!!.differs)
        assertEquals(0, stories.getValue(Side.WITH).spread(day + 3, 7)!!.differing)

        app.ledger.append(entered(night.from) + entry("said.mark", night.to + 3 * HOUR, null, "word" to "tired"))
        scribe.write()
        scribe.work()
        for (story in stories.values) assertTrue(story.day(day)!!.differs, story.day(day)!!.differs!!.let { "people" in it && "Asleep at night" in it && "marks" in it })
        assertTrue(stories.getValue(Side.WITH).day(day)!!.lanes.any { it.title == "Marks" } && stories.getValue(Side.ALONE).day(day)!!.lanes.none { it.title == "Marks" })
        assertTrue(stories.getValue(Side.WITH).episode(Kind.SLEEP, night.from, null)!!.wrong && !stories.getValue(Side.ALONE).episode(Kind.SLEEP, night.from, null)!!.wrong)
        val finders = stories.mapValues { Finder(app, it.value, Log(app)) }
        assertTrue(finders.getValue(Side.WITH).find("somebody").isNotEmpty() && finders.getValue(Side.ALONE).find("somebody").isEmpty())

        val worked = stories.mapValues { Worked(app, it.value) }
        val (with, alone) = worked.getValue(Side.WITH) to worked.getValue(Side.ALONE)
        assertEquals("the chapters that have methods, in the order of the register", Register.CHAPTERS.filterKeys { name -> Register.own.methods.any { it.chapter == name } }.values.toList(), with.methods().map { it.title })
        val method = with.method("sleep_usual")!!
        assertEquals("Worked out", method.state)
        assertTrue("${method.about}", method.about.any { it.first == "Days" } && method.rests.single().about.contains("from the watch"))
        assertTrue(with.method("sleep_against_others")!!.about.single { it.first == "Read in" }.second.startsWith("Cappuccio"))
        // What came out is a sentence, whatever the computation, and nothing in it is a name that only the engine knows.
        val told = Register.own.methods.filter { app.made.with.results()[it.id]?.standing == Standing.RUNS }.associate { it.id to with.method(it.id)!! }
        for ((id, story) in told) assertTrue("$id: ${story.words} ${story.says}", story.words!!.endsWith(".") && "null" !in story.words!! && story.says.none { (name, value) -> name == "Apart" || name == "Fullest from" || value.endsWith(".") && value.dropLast(1).toDoubleOrNull() != null })
        assertTrue("${told.getValue("sleep_usual").words}", Regex("Usually \\d+ h( \\d+ min)?\\. Half of the days lie within \\d+ min of that\\.").matches(told.getValue("sleep_usual").words!!))
        assertTrue(told.getValue("home_week").run { "Most on S" in words!! && picture!!.all.size == 7 } && told.getValue("phone_day").picture!!.all.size == 24)
        assertTrue(with.methods().flatMap { it.some }.single { it.page == Page.method("sleep_usual") }.about.startsWith("Worked out. Usually "))
        assertEquals(listOf("1 call", "2 calls", "0 min", "23 min", "31 min", "75.1 beats a minute", "5 apps"), listOf(with.value(1.0, "calls"), with.value(2.0, "calls"), with.value(0.0, "hours"), with.value(23.33, "minutes"), with.value(30.999, "minutes"), with.value(75.11, "beats a minute"), with.value(4.999, "apps")))
        val beside = with.figure("sleep_hours", day)!!.facts.beside(alone.figure("sleep_hours", day)!!.facts).toMap()
        assertTrue("$beside", beside.getValue("How much").startsWith("Blank\nDevices alone: "))
        // T8: from a source to what rests on it, and from a number down to its entries.
        assertTrue(with.uses().story("health.sleep").groups.flatMap { it.second }.map { it.page }.containsAll(listOf(Page.measure("sleep_hours"), Page.method("sleep_usual"))))
        assertTrue(alone.figure("sleep_hours", day)!!.entries.any { "health.sleep" in it.page })
        assertTrue(alone.measure("steps")!!.days.size > 50)
    }
}
