package app.aniki

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import app.aniki.core.Entry
import app.aniki.core.Fix
import app.aniki.core.Json
import app.aniki.core.SeriesCodec
import app.aniki.engine.Chronicle
import app.aniki.engine.Invented
import app.aniki.engine.Kind
import app.aniki.engine.Register
import app.aniki.engine.Side
import app.aniki.engine.Tie
import app.aniki.made.Erasure
import app.aniki.made.Both
import app.aniki.made.Meant
import app.aniki.made.Scribe
import app.aniki.record.Backup
import app.aniki.record.Part
import app.aniki.ui.besides
import app.aniki.record.Prefs
import app.aniki.record.Restore
import app.aniki.record.Shelf
import app.aniki.record.sources.AppTotalRow
import app.aniki.record.sources.ScreenTotalRow
import app.aniki.record.sources.appTotals
import app.aniki.record.sources.screenTotals
import app.aniki.store.Erased
import app.aniki.store.Joined
import app.aniki.store.Ledger
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.OutputStream

private const val HOUR = 3_600_000L
private const val DAY = 24 * HOUR

/** L6: what is erased is gone, from the bytes of the file too, and nothing brings it back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EraseTest {
    @get:Rule val folder = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val one = Invented(601, 40)
    private val words = "a passphrase that only the owner knows"
    private lateinit var ledger: Ledger
    private lateinit var both: Both
    private val made get() = both.with
    private lateinit var scribe: Scribe
    private lateinit var prefs: Prefs
    private lateinit var backup: Backup
    private lateinit var erasure: Erasure
    private var clock = one.end

    private inner class Plain : Shelf {
        override fun names() = folder.root.list()!!.toSet()
        override fun add(name: String, fill: (OutputStream) -> Unit) = File(folder.root, name).let { f -> f.outputStream().use(fill); f.length() }
        override fun open(name: String) = File(folder.root, name).inputStream()
        override fun remove(name: String) {
            File(folder.root, name).delete()
        }
    }

    private fun entry(stream: String, t: Long, key: String?, vararg fields: Pair<String, Any?>) = Entry.packed(stream, t, t, 120, 1, Json.obj(*fields), key)

    /** Somebody whose name stands nowhere else, by phone, by text and through an app. */
    private val met by lazy {
        val t = one.start + 20 * DAY + 14 * HOUR
        val id = "0|com.example.chat|1|zebulon-chat|10"
        listOf(
            Entry("phone.calls", t, t + 60_000, 120, 1, 0, Json.obj("seconds" to 60, "type" to 1, "number" to "0555 7654321", "name" to "Quentin Zebulon").toByteArray(), "77@$t"),
            entry("phone.texts", t + HOUR, "501@${t + HOUR}", "way" to "in", "number" to "+995557654321", "length" to 12),
            entry("phone.text_words", t + HOUR, "501@${t + HOUR}", "of" to "501@${t + HOUR}", "text" to "xylophone at nine"),
            entry("phone.contacts", t + HOUR, null, "name" to "Quentin Zebulon", "numbers" to listOf("0555 7654321")),
            entry("phone.notices", t + 2 * HOUR, null, "id" to "$id@${t + 2 * HOUR}", "app" to "com.example.chat", "kind" to "msg", "from" to "Quentin Zebulon"),
            entry("phone.notice_words", t + 2 * HOUR, null, "of" to "$id@${t + 2 * HOUR}", "text" to "bring the xylophone"),
            entry("phone.notices", t + 2 * HOUR + 1, null, "id" to "$id@${t + 2 * HOUR + 1}", "app" to "com.example.chat", "kind" to "msg", "own" to true),
            entry("phone.notice_words", t + 2 * HOUR + 1, null, "of" to "$id@${t + 2 * HOUR + 1}", "text" to "my xylophone is broken"),
            entry("phone.notices_gone", t + 3 * HOUR, null, "id" to id, "app" to "com.example.chat", "how" to "opened"),
            entry("file.chat", t + 4 * HOUR, "a1#1", "with" to "Quentin Zebulon", "from" to "Quentin Zebulon", "length" to 9),
            entry("file.chat_words", t + 4 * HOUR, "a1#1", "of" to "a1#1", "text" to "a xylophone from a file"),
        )
    }

    /** What the phone's own lists would bring again. A file is only added by hand. */
    private val listed get() = met.filter { it.key != null && !it.stream.startsWith("file.") }

    @Before
    fun fill() {
        ledger = Ledger(context, "phone", "invented", "test", "erase.db") { clock }
        for (life in one.lives()) ledger.alive(ledger.begin(life.started, "test"), life.alive)
        ledger.append((Chronicle.READS.flatMap { one.read(it, one.start, one.end) }.sortedBy { it.id }.map { it.entry } + met).sortedBy { it.t1 })
        both = Both(context, "erase-made.db")
        scribe = Scribe(context, ledger, both) { one.end }
        prefs = Prefs(context)
        prefs.backupFolder = Uri.parse("content://com.android.externalstorage.documents/tree/primary%3ADocuments%2FAniki")
        backup = Backup(context, ledger, prefs, cost = 10) { Plain() }
        erasure = Erasure(context, ledger, both, scribe, backup) { 120 }
        assertTrue("${scribe.trouble}", scribe.write())
    }

    @After
    fun close() {
        both.close()
        ledger.close()
    }

    private fun raw(name: String): String = listOf("", "-wal").map { File(context.getDatabasePath(name).path + it) }.filter { it.exists() }.joinToString("") { it.readBytes().toString(Charsets.ISO_8859_1) }
    private fun all() = (1..ledger.newestId).mapNotNull { ledger.record(it) }
    private fun counts() = ledger.totals("phone").filterNot { it.stream.startsWith("recorder.") }.associate { it.stream to it.records }

    /** S20: what was worked out from each source by itself doesn't outlive an erasure either. */
    @Test
    fun whatEachSourceToldByItselfIsMadeAnew() {
        fun work() {
            scribe.write()
            scribe.lessen()
            scribe.leftAlone()
        }
        work()
        assertTrue("${scribe.trouble}", made.alone().isNotEmpty())
        erasure.erase(Meant.Person(listOf("Quentin Zebulon", "0555 7654321")), one.end)
        assertTrue(made.alone().isEmpty() && made.aloneSpan() == null)
        work()
        assertTrue("${scribe.trouble}", made.alone().isNotEmpty())
    }

    @Test
    fun aPersonIsGoneFromEveryByte() {
        val before = all()
        val sums = counts()
        val signs = listOf("Zebulon", "xylophone", "7654321", "zebulon-chat")
        // Small entries are stored as they are, so they can be seen in the file. That is what makes this a test.
        assertTrue(signs.all { it in raw("erase.db") } && "Zebulon" in raw("erase-made.db"))
        val note = erasure.erase(Meant.Person(listOf("Quentin Zebulon", "0555 7654321")), one.end)
        assertEquals(met.size, note.count)
        val left = raw("erase.db")
        assertEquals("nothing of it is in the file any more", emptyList<String>(), signs.filter { it in left })
        assertTrue("nor in what was made of it", listOf("erase-made.db", "alone-erase-made.db").none { context.getDatabasePath(it).exists() })
        val after = all()
        assertEquals("nobody else is missing", before.size - met.size + 1, after.size)
        assertEquals(before.filter { s -> after.any { it.id == s.id } }.map { it.id }, after.dropLast(1).map { it.id })
        for ((stream, n) in sums) assertEquals(stream, n - met.count { it.stream == stream }, counts()[stream] ?: 0)
        val said = Entry.text(after.last().entry.enc, after.last().entry.body)
        assertTrue("the note says that something was erased, and not what", after.last().entry.stream == Erased.STREAM && signs.none { it in said } && "phone" !in said)

        // Read again from the phone's own lists, it stays away. Something new is something else.
        assertEquals(0, ledger.append(listed))
        val t = one.end - HOUR
        assertEquals(1, ledger.append(listOf(entry("phone.texts", t, "502@$t", "way" to "in", "number" to "0555 0000001", "length" to 3))))
        assertThrows("the ledger is as safe as before", android.database.sqlite.SQLiteException::class.java) {
            android.database.sqlite.SQLiteDatabase.openDatabase(context.getDatabasePath("erase.db").path, null, android.database.sqlite.SQLiteDatabase.OPEN_READWRITE).use { it.execSQL("DELETE FROM record WHERE id = 1") }
        }
        assertTrue(scribe.write())
        assertTrue(made.touches(Tie.PERSON, listOf("Quentin Zebulon")).isEmpty() && made.touches(Tie.PERSON, listOf("Friend 1")).isNotEmpty())
        assertEquals("adding the same file by hand is the owner's own doing, and works", 2, ledger.append(met.filter { it.stream.startsWith("file.") }))
    }

    /** P2: the contacts say which number belongs to a name, so the name alone is enough, and a name they had before. */
    @Test
    fun aPersonGoesWithTheNumbersThatTheContactsKnow() {
        val t = one.start + 21 * DAY
        ledger.append(
            listOf(
                entry("phone.contacts", t, null, "name" to "Quokka Marlowe", "numbers" to listOf("0555 7650009")), entry("phone.contacts", t + DAY, null, "name" to "Quokka Numbat", "numbers" to listOf("0555 7650009", "0555 7650008")),
                entry("phone.contacts", t, null, "name" to "Somebody Else", "numbers" to listOf("0555 7650001")), entry("phone.texts", t, "601@$t", "way" to "in", "number" to "+995557650008", "length" to 3),
                entry("phone.texts", t, "602@$t", "way" to "in", "number" to "+995557650001", "length" to 3),
            ),
        )
        val all = erasure.goesBy(listOf("Quokka Marlowe", "0555 7650009"))
        assertEquals("the page names all of it before", listOf("Quokka Numbat", "0555 7650008", "0555 7650009"), besides("Quokka Marlowe", all))
        assertEquals("and no number twice, however it is written", listOf("Quokka Marlowe", "Quokka Numbat", "0555 7650009"), besides("+995557650008", all))
        assertTrue(besides("Nobody Known", erasure.goesBy(listOf("Nobody Known"))).isEmpty())
        // What the page named is what goes, whatever the contacts say by then.
        assertEquals(erasure.picked(Meant.Person(listOf("Quokka Marlowe"))).numbers, erasure.picked(Meant.Person(all, exactly = true)).numbers)
        assertEquals(3, erasure.erase(Meant.Person(all, exactly = true), one.end).count)
        val left = raw("erase.db")
        assertTrue(listOf("Quokka", "Numbat", "7650009", "7650008").none { it in left } && "Somebody Else" in left && "7650001" in left && "Zebulon" in left)
    }

    /** Texts have only a number, so the one that somebody had before is looked up as well. Once it is another person's, it stays. */
    @Test
    fun aPersonGoesWithTheNumbersTheyUsedToHave() {
        val t = one.start + 21 * DAY
        fun contact(at: Long, name: String, vararg numbers: String) = entry("phone.contacts", at, null, "name" to name, "numbers" to numbers.toList())
        fun text(id: Int, number: String) = entry("phone.texts", t, "$id@$t", "way" to "in", "number" to number, "length" to 3)
        ledger.append(
            listOf(
                contact(t, "Quokka Marlowe", "0555 7650009", "0555 7650007"), contact(t + DAY, "Quokka Marlowe", "0555 7650008"), contact(t + 2 * DAY, "Somebody Else", "0555 7650007"),
                text(601, "+995557650009"), text(602, "+995557650008"), text(603, "+995557650007"),
            ),
        )
        // The number that is somebody else's by now comes along, as it does from the person's page.
        assertEquals(4, erasure.erase(Meant.Person(listOf("Quokka Marlowe", "0555 7650009", "0555 7650007")), one.end).count)
        val left = raw("erase.db")
        assertTrue(listOf("Quokka", "557650009", "557650008").none { it in left } && "Somebody Else" in left && "+995557650007" in left)
    }

    /** T5: nobody who is left out stands among the contacts in the ledger, but what they go by was noted beside the choice. */
    @Test
    fun aPersonWhoIsLeftOutGoesWithTheirNumberToo() {
        val t = one.start + 21 * DAY
        ledger.append(listOf(entry("phone.texts", t, "601@$t", "way" to "in", "number" to "+995557650009", "length" to 3)))
        prefs.leave(Part.PERSON, "Quokka Marlowe", true)
        prefs.alike = mapOf("Quokka Marlowe" to setOf("0555 7650009"))
        assertEquals(1, erasure.erase(Meant.Person(listOf("Quokka Marlowe")), one.end).count)
        assertFalse("557650009" in raw("erase.db"))
        // And by the number alone, as a text message writes it.
        ledger.append(listOf(entry("phone.notices", t + 1, null, "id" to "q@1", "app" to "com.example.chat", "kind" to "msg", "from" to "Quokka Marlowe")))
        assertEquals(1, erasure.erase(Meant.Person(listOf("+995557650009")), one.end).count)
        assertFalse("Quokka" in raw("erase.db"))
    }

    @Test
    fun oneKindOfFileGoesByItself() {
        ledger.append(listOf(entry("file.bank", one.start + DAY, "b1#1", "Amount" to 4.2), entry("file.sport", one.start + DAY, "s1#1", "what" to "run")))
        val sums = counts()
        erasure.erase(Meant.Stream("file.bank"), one.end)
        assertEquals(sums - "file.bank", counts())
        erasure.erase(Meant.Stream("file.chat"), one.end)
        assertEquals("a conversation goes with its words", sums - "file.bank" - "file.chat" - "file.chat_words", counts())
    }

    @Test
    fun aStretchIsCutOutOfWhatReachesBeyondIt() {
        val from = one.start + 10 * DAY + 9 * HOUR
        val to = from + 5 * HOUR
        fun points(stream: String) = all().filter { it.entry.stream == stream }.flatMap { s -> SeriesCodec.decode(s.entry.body, s.entry.t0).let { series -> List(series.size) { i -> series.times[i] to series.channels.map { it[i] } } } }.sortedBy { it.first }
        fun used() = all().filter { it.entry.stream == "phone.apps" }.flatMap { s ->
            val o = Json.fields(Entry.text(s.entry.enc, s.entry.body))
            val names = o["names"] as List<*>
            (o["rows"] as List<*>).map { row -> (row as List<*>).let { Triple(s.entry.t0 + (it[0] as Number).toLong(), it[1], names[(it[2] as Number).toInt()]) } }
        }.sortedBy { it.first }
        val steps = points("phone.steps")
        val light = points("phone.light")
        val apps = used()
        erasure.erase(Meant.Stretch(from, to), one.end)
        assertEquals(steps.filter { it.first !in from..to }, points("phone.steps"))
        assertEquals(light.filter { it.first !in from..to }, points("phone.light"))
        assertEquals("app use names what is left and nothing else", apps.filter { it.first !in from..to }, used())
        assertTrue(steps.size > points("phone.steps").size && apps.size > used().size)
        val left = all().filterNot { it.entry.stream.startsWith("recorder.") }.filter { it.entry.t0 <= to && it.entry.t1 >= from }
        assertEquals("nothing else reaches into it", emptyList<String>(), left.map { it.entry.stream })
        assertTrue("the recorder's own words stay", all().any { it.entry.stream == "recorder.source" })
        assertTrue(scribe.write())
        val blank = all().single { it.entry.stream == "recorder.blank" }.entry
        assertEquals("one note says that nothing is known of it", Triple(from, to, emptySet<String>()), Triple(blank.t0, blank.t1, Json.fields(Entry.text(blank.enc, blank.body)).keys))
        assertTrue("nobody was at the phone then", made.episodes(from, to, listOf(Kind.SESSION, Kind.WALK, Kind.CALL)).isEmpty())
    }

    /** The rows that were gathered go with the time that they are about. */
    @Test
    fun theRowsOfAnErasedDayAreGone() {
        val register = Register.of(
            mapOf("people" to """{ "measures": [], "methods": [ { "id": "asks", "title": "Asks", "question": "What is there?", "reads": [], "of": ["rows:looks", "rows:notices"], "compute": "asks", "view": "none", "days": 1, "expects": "Nothing", "origin": "a test" } ] }"""),
            setOf("asks"),
        )
        val asking = Scribe(context, ledger, both, register) { one.end }
        assertTrue(asking.write())
        fun rows(name: String) = both.known(Side.WITH).rows(name)
        val day = made.days(one.start + 10 * DAY, one.start + 11 * DAY).last()
        val before = rows("looks")
        assertTrue(before.getValue(day.number).isNotEmpty())
        Erasure(context, ledger, both, asking, backup) { 120 }.erase(Meant.Stretch(day.from, day.to - 1), one.end)
        assertTrue(asking.write() || rows("looks").isNotEmpty())
        val after = rows("looks")
        assertTrue(after[day.number].orEmpty().none { it.at in day.from until day.to })
        assertEquals(before[day.number + 5].toString(), after[day.number + 5].toString())
    }

    @Test
    fun aPlaceCannotBeFoundAnyMore() {
        val atlas = made.atlas()
        val job = one.stays.map { it.spot }.first { it.name == "work" }
        val spot = Fix(0, job.latitude, job.longitude, 0.0)
        val site = atlas.sites.minByOrNull { it.place.metresTo(spot) }!!
        assertTrue(site.place.metresTo(spot) < 150)
        val t = one.start + 5 * DAY
        ledger.append(listOf(entry("phone.photos", t, "a@$t", "kind" to "photo", "latitude" to spot.latitude, "longitude" to spot.longitude), entry("phone.photos", t + 1, "b@$t", "kind" to "photo", "latitude" to spot.latitude + 1, "longitude" to spot.longitude)))
        erasure.erase(Meant.Place(site.id), one.end)
        val near = all().filter { it.entry.stream == "phone.location" }.flatMap { s -> SeriesCodec.decode(s.entry.body, s.entry.t0).let { series -> List(series.size) { i -> Fix(series.times[i], series.channels[0][i], series.channels[1][i], 0.0) } } }
            .count { site.place.metresTo(it) < 200 }
        assertEquals(0, near)
        assertEquals("a photo from there stays, without the place", listOf(false, true), all().filter { it.entry.stream == "phone.photos" }.sortedBy { it.entry.t0 }.map { "latitude" in Json.fields(Entry.text(it.entry.enc, it.entry.body)) })
        assertTrue(job.wifi == null || job.wifi !in raw("erase.db"))
        assertTrue(scribe.write())
        val then = made.atlas()
        assertTrue("it isn't found again", then.sites.none { it.place.metresTo(spot) < 200 })
        val home = one.stays.map { it.spot }.first { it.name == "home" }
        assertTrue("and home is still there", then.sites.any { it.place.metresTo(Fix(0, home.latitude, home.longitude, 0.0)) < 150 })
    }

    /** A forecast about the time [about], taken in by the ledger at [written]. Its [sign] can be looked for in the file. */
    private fun forecast(sign: String, written: Long, about: Long) {
        clock = written
        assertEquals(1, ledger.append(listOf(entry("made.forecast", about, sign, "view" to sign))))
        clock = one.end
    }

    private fun forecasts() = all().filter { it.entry.stream == "made.forecast" }.map { it.entry.key }.toSet()

    @Test
    fun forecastsWrittenSinceWhatIsErasedGoWithIt() {
        val t = met.minOf { it.t0 }
        forecast("quokka-earlier", t - 1, t + 9 * DAY)
        forecast("numbat-at-once", t, t + DAY)
        // Its date is before all that is erased, and it was written after.
        forecast("bilby-later", t + 5 * DAY, t - 9 * DAY)
        val person = Meant.Person(listOf("Quentin Zebulon", "0555 7654321"))
        val picked = erasure.picked(person)
        assertTrue(picked.forecasts)
        assertEquals("the count told beforehand has them", met.size + 2, picked.numbers.size)
        assertEquals(met.size + 2, erasure.erase(person, one.end).count)
        assertEquals(setOf("quokka-earlier"), forecasts())
        val left = raw("erase.db")
        assertTrue("quokka-earlier" in left)
        assertEquals("not in the file's bytes either", emptyList<String>(), listOf("numbat-at-once", "bilby-later").filter { it in left })
        assertEquals("it may be worked out anew", 1, ledger.append(listOf(entry("made.forecast", t + DAY, "numbat-at-once", "view" to "anew"))))
    }

    @Test
    fun aStretchWithNothingElseInItTakesNoForecast() {
        val about = one.start - 30 * DAY
        forecast("quokka-forecast", one.end, about)
        val empty = Meant.Stretch(about - DAY, about + DAY)
        assertTrue(erasure.picked(empty).numbers.isEmpty())
        erasure.erase(empty, one.end)
        assertEquals(setOf("quokka-forecast"), forecasts())
    }

    @Test
    fun aStretchAndASourceTakeTheForecastsWrittenSince() {
        val from = one.start + 10 * DAY
        for (meant in listOf(Meant.Stretch(from, from + DAY), Meant.Source("calls"))) {
            forecast("numbat-$meant", one.end, one.end + DAY)
            assertTrue(erasure.picked(meant).forecasts)
            erasure.erase(meant, one.end)
            assertEquals(emptySet<String>(), forecasts())
        }
    }

    private fun totals(now: Long, erased: Long?, vararg begins: Pair<String, Long>) =
        appTotals(begins.map { (span, begin) -> AppTotalRow(span, begin, "com.example.app", HOUR) }, now, erased, emptySet()) { 120 }

    private fun kept(stream: String) = all().filter { it.entry.stream == stream }.map { it.entry.key }.toSet()

    @Test
    fun aTotalAroundAnErasedHourGoesAndStaysAway() {
        val from = one.start + 20 * DAY + 14 * HOUR
        val before = one.start - 25 * DAY
        val around = one.start + 5 * DAY
        val listed = arrayOf("month" to before, "month" to around)
        assertEquals(2, ledger.append(totals(one.end, null, *listed)))
        forecast("quokka-forecast", around + 5 * DAY, around + 6 * DAY)
        val hour = Meant.Stretch(from, from + HOUR)
        assertTrue("it was written before anything that was worked with", !erasure.picked(hour).forecasts)
        erasure.erase(hour, one.end)
        assertEquals(setOf("month:$before"), kept("phone.app_totals"))
        assertEquals(setOf("quokka-forecast"), forecasts())
        val erased = ledger.newest("recorder.erased")!!.entry.t0
        assertEquals(0, ledger.append(totals(one.end + DAY, erased, *listed)))
        assertEquals("the ledger knows it too", 0, ledger.append(totals(one.end + DAY, null, *listed)))
    }

    @Test
    fun erasingAStretchTakesEveryTotalOfTheScreenThatTouchesIt() {
        val from = one.start + 20 * DAY + 14 * HOUR
        val listed = listOf("year" to one.start - 40 * DAY, "month" to one.start - 25 * DAY, "month" to one.start + 5 * DAY, "week" to one.start + 18 * DAY, "week" to one.start + 25 * DAY)
        fun totals(now: Long, erased: Long?) = screenTotals(listed.map { (span, begin) -> ScreenTotalRow(span, begin, false, 9, HOUR) }, now, erased) { 120 }
        val now = one.start + 400 * DAY
        assertEquals(5, ledger.append(totals(now, null)))
        erasure.erase(Meant.Stretch(from, from + HOUR), one.end)
        assertEquals(setOf("month:${one.start - 25 * DAY}", "week:${one.start + 25 * DAY}"), kept("phone.screen_totals"))
        assertEquals("the ledger knows them", 0, ledger.append(totals(now + DAY, null)))
    }

    @Test
    fun aStretchStillGoingOnWhileErasingIsNotKept() {
        val going = one.end - 12 * HOUR
        val after = one.end + 12 * HOUR
        erasure.erase(Meant.Stretch(one.end - 2 * HOUR, one.end - HOUR), one.end)
        val erased = ledger.newest("recorder.erased")!!.entry.t0
        assertEquals(1, ledger.append(totals(one.end + 2 * DAY, erased, "day" to going, "day" to after)))
        assertEquals(setOf("day:$after"), kept("phone.app_totals"))
    }

    @Test
    fun dataUseThatTouchesAnErasedTimeGoesWhole() {
        val from = one.start + 10 * DAY + 9 * HOUR
        fun used(begin: Long) = Entry.packed("phone.app_data", begin, begin + 2 * HOUR - 1, 120, 1, Json.obj("rows" to listOf(listOf("com.example.app", "wifi", 10, 20))), "$begin")
        ledger.append(listOf(used(from - 3 * HOUR), used(from - HOUR)))
        forecast("quokka-forecast", from - 30 * DAY, from)
        erasure.erase(Meant.Stretch(from, from + HOUR / 2), one.end)
        assertEquals(setOf("${from - 3 * HOUR}"), kept("phone.app_data"))
    }

    @Test
    fun totalsAndDataUseTakeNoForecast() {
        val begin = one.start - 100 * DAY
        ledger.append(totals(one.end, null, "month" to begin))
        ledger.append(listOf(Entry.packed("phone.app_data", begin, begin + 2 * HOUR - 1, 120, 1, Json.obj("rows" to listOf(listOf("com.example.app", "mobile", 1, 2))), "$begin")))
        forecast("quokka-forecast", one.end, one.end + DAY)
        val meant = Meant.Stretch(begin, begin + HOUR)
        assertEquals(2, erasure.picked(meant).numbers.size)
        assertTrue(!erasure.picked(meant).forecasts)
        erasure.erase(meant, one.end)
        assertEquals(setOf("quokka-forecast"), forecasts())
    }

    @Test
    fun forecastsCanGoByThemselves() {
        forecast("quokka-forecast", one.end, one.end + DAY)
        val sums = counts()
        val meant = Meant.Stream("made.forecast")
        assertTrue("nothing goes along with them", !erasure.picked(meant).forecasts)
        erasure.erase(meant, one.end)
        assertEquals(sums - "made.forecast", counts())
    }

    @Test
    fun aSourceTakesAllItBrought() {
        val sums = counts()
        erasure.erase(Meant.Source("calls"), one.end)
        assertEquals(sums - "phone.calls", counts())
        fun blank(source: String) = all().map { it.entry }.filter { it.stream == "recorder.blank" && Json.fields(Entry.text(it.enc, it.body))["source"] == source }.sortedBy { it.t0 }
        assertEquals(one.end, blank("calls").last().t1)
        assertTrue("one after the other, and none longer than a day", blank("calls").all { it.t1 - it.t0 < DAY } && blank("calls").zipWithNext().all { (a, b) -> b.t0 == a.t1 + 1 })
        assertTrue(scribe.write())
        assertTrue(made.figures("steps").any { it.way == "phone" })
        erasure.erase(Meant.Source("steps"), one.end)
        assertTrue(scribe.write())
        assertEquals("no day says that there were none", emptyList<Any>(), made.figures("steps").filter { it.value != null })
        assertTrue(made.figures("screen_hours").any { it.value != null })
    }

    @Test
    fun backupsAreNamedAndReplacedAndBringNothingBack() {
        backup.lock(words, one.end)
        val t = one.end - 2 * HOUR
        backup.piece(one.end)
        ledger.append(listOf(entry("phone.screen", t, null, "is" to "on")))
        backup.piece(one.end + DAY)
        val old = folder.root.list()!!.filter { "-key" !in it }.sorted()
        assertEquals(2, old.size)
        val note = erasure.erase(Meant.Person(listOf("Quentin Zebulon", "0555 7654321")), one.end)
        assertEquals("only the first file holds it", listOf(old.first { it.endsWith("-1.db.gz.age") }), note.files)
        backup.piece(one.end + 2 * DAY)

        // Whoever puts the three files together gets the ledger as it is now.
        val fresh = Ledger(context, "phone", "New phone", "test", "fresh.db") { one.end + 3 * DAY }
        val restore = Restore(context, fresh) { Plain() }
        restore.bring(prefs.backupFolder!!, restore.sets(prefs.backupFolder!!).single(), words)
        fresh.close()
        assertTrue(Joined.takeOver(context, "fresh.db", one.end))
        val back = Ledger(context, "phone", "New phone", "test", "fresh.db") { one.end + 3 * DAY }
        assertEquals(all().map { it.id to it.entry.stream }, (1..back.newestId).mapNotNull { back.record(it) }.map { it.id to it.entry.stream })
        assertEquals("nor does the new phone read it in again", 0, back.append(listed))
        assertEquals(ledger.totals("phone").map { it.stream to it.records }, back.totals("phone").map { it.stream to it.records })
        back.close()

        erasure.renew(note.files, one.end + 3 * DAY)
        assertEquals("the files that held it are gone, and those that the new one takes the place of", 1, folder.root.list()!!.count { "-key" !in it })
        assertTrue(note.files.single() !in folder.root.list()!!)
        assertEquals("the new one has the whole ledger, as it is now", all().size.toLong(), backup.tryOut(words).entries)
    }
}
