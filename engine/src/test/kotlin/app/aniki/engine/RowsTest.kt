package app.aniki.engine

import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.core.Life
import app.aniki.core.SeriesBuffer
import app.aniki.core.Streams
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

private const val SECOND = 1_000L
private const val MIN = 60 * SECOND
private const val HOUR = 60 * MIN
private const val DAY = 24 * HOUR

/** Single readings by their days: out of a ledger that is made for each case, where it is always universal time. */
class RowsTest {
    private val d = 20_000L

    /** [hour] o'clock on the date [date]. Nobody sleeps here, so a day goes from four in the morning to four. */
    private fun at(hour: Double, date: Long = d) = date * DAY + (hour * HOUR).toLong()

    private class Small(private val lives: List<Life>) : Book {
        val pages = ArrayList<Page>()
        fun keep(stream: String, from: Long, to: Long, vararg fields: Pair<String, Any?>, key: String? = null) = apply {
            pages += Page(pages.size + 1L, Entry.packed(stream, from, to, 0, 1, Json.obj(*fields), key ?: "k${pages.size}"))
        }

        fun event(stream: String, t: Long, vararg fields: Pair<String, Any?>) = keep(stream, t, t, *fields)

        fun series(stream: String, vararg points: Pair<Long, List<Double>>) = apply {
            val buffer = SeriesBuffer(Streams[stream], { 0 }, maxSpanMs = 12 * HOUR)
            val out = ArrayList<Entry>()
            for ((t, v) in points.sortedBy { it.first }) buffer.add(t, *v.toDoubleArray())?.let { out += it }
            buffer.flush()?.let { out += it }
            for (e in out) pages += Page(pages.size + 1L, e)
        }

        override fun read(stream: String, from: Long, to: Long) = pages.filter { it.entry.stream == stream && it.t0 <= to && it.t1 >= from }.sortedWith(compareBy({ it.t0 }, { it.id }))
        override fun lives() = lives
    }

    /** A recorder that was up from twenty days before to ten days after, or only for [up], and had everything to listen to. */
    private fun book(vararg up: Pair<Long, Long> = arrayOf(at(0.0, d - 20) to at(0.0, d + 10))) = Small(up.map { Life(it.first, it.second, "test") }).also { book ->
        for ((from, _) in up) for (source in SOURCES) book.event("recorder.source", from, "source" to source, "state" to "working")
        // The phone moves all the time, or its owner would be thought to sleep.
        for ((from, to) in up) for (t in from until to step 10 * MIN) book.event("phone.moves", t, "moving" to true, "sign" to "movement")
    }

    private fun chapters(book: Book, names: Set<String>, gathers: Gathers = Gathers(), now: Long = at(0.0, d + 10), began: Long = at(0.0, d - 20)) =
        Chronicle(book, began, emptyList(), gathers.asking(names)).let { c -> (Chronicle.number(began)..Chronicle.number(now - 1)).map { c.write(it, now) } }

    private fun known(book: Book, vararg names: String, gathers: Gathers = Gathers(), now: Long = at(0.0, d + 10)) = Kept(Side.entries.associateWith { chapters(book, names.toSet(), gathers, now) }, book = book).known(Side.WITH)

    /** The rows of one gathering on the date [d]. */
    private fun rows(book: Book, name: String, date: Long = d) = known(book, name).rows(name).getValue(date)

    private fun List<Row>.told() = map { r -> "${(r.at - d * DAY) / SECOND.toDouble() / 3_600} ${r.fields.toSortedMap()} ${r.words.toSortedMap()}" }
    private fun row(hour: Double, vararg fields: Pair<String, Double>, words: Map<String, String> = emptyMap()) = Row(at(hour), fields.toMap(), words)
    private fun check(rows: List<Row>, vararg expected: Row) = assertEquals(expected.toList().told().joinToString("\n"), rows.told().joinToString("\n"))

    // Each gathering of the table on an invented day

    @Test
    fun stepsAreCountedByTheFiveMinutesByEachOfTheTwo() {
        val book = book().series("phone.steps", *listOf(9.0 to 1_000.0, 9.0 + 5 / 60.0 to 1_100.0, 9.0 + 10 / 60.0 to 1_200.0, 9.25 to 1_300.0, 9.5 to 1_300.0).map { at(it.first) to listOf(it.second) }.toTypedArray())
        book.keep("health.steps", at(9.0), at(9.0) + 10 * MIN, "app" to "a.watch", "count" to 200)
        book.keep("health.heart_rate", at(8.5), at(10.0), "app" to "a.watch", "samples" to (0..18).map { listOf(it * 5 * MIN, 70) })
        val rows = rows(book, "steps").filter { it.at in at(9.0) until at(9.5) }
        assertEquals(listOf(100.0, 100.0, 100.0, 0.0, 0.0, 0.0), rows.map { it.fields["phone"] })
        assertEquals(listOf(100.0, 100.0, 0.0, 0.0, 0.0, 0.0), rows.map { it.fields["watch"] })
        assertEquals("by night nobody wore it", null, rows(book, "steps").first { it.at == at(22.0) }.fields["watch"])
    }

    @Test
    fun aPulseHasTheStepsOfTheQuarterOfAnHourBefore() {
        val book = book().series("phone.steps", *listOf(8.75 to 500.0, 8.75 + 5 / 60.0 to 600.0, 8.75 + 10 / 60.0 to 700.0, 9.0 to 800.0, 9.5 to 800.0).map { at(it.first) to listOf(it.second) }.toTypedArray())
        book.keep("health.heart_rate", at(9.0), at(9.1), "app" to "a.watch", "samples" to listOf(listOf(0, 60), listOf(2 * MIN, 64), listOf(5 * MIN, 70)))
        // It is worn for the rest of the day as well, or nobody would know of the day.
        book.keep("health.heart_rate", at(10.0), at(23.75), "app" to "a.watch", "samples" to (0..55).map { listOf(it * 15 * MIN, 80) })
        check(rows(book, "pulse").filter { it.at < at(9.5) }, row(9.0, "beats" to 62.0, "steps" to 300.0), row(9.0 + 5 / 60.0, "beats" to 70.0, "steps" to 200.0))
    }

    @Test
    fun aReadingOfLightSaysWhetherSomethingLayOnThePhone() {
        val book = book().series("phone.light", at(12.0) to listOf(250.0), at(13.0) to listOf(3.0), at(15.0) to listOf(400.0)).series("phone.near", at(11.9) to listOf(5.0), at(12.9) to listOf(0.0))
        check(rows(book, "light"), row(12.0, "lux" to 250.0, "open" to 1.0), row(13.0, "lux" to 3.0, "open" to 0.0), row(15.0, "lux" to 400.0))
    }

    private fun looked(book: Small, from: Long, to: Long, unlocked: Long?, vararg apps: Pair<Long, String>) = book.apply {
        event("phone.screen", from, "is" to "on")
        unlocked?.let { event("phone.screen", it, "is" to "unlocked") }
        event("phone.screen", to, "is" to "off")
        if (apps.isEmpty()) return@apply
        // Where Android's log has something to say, it alone is heard. Its numbers: 15 is the screen on, 16 off, 18 unlocked, and 1 an app in front.
        val names = apps.map { it.second }
        val all = listOf(Triple(from, 15, 0)) + listOfNotNull(unlocked?.let { Triple(it, 18, 0) }) + apps.mapIndexed { i, a -> Triple(a.first, 1, i) } + Triple(to, 16, 0)
        keep("phone.apps", from, to, "names" to names, "rows" to all.map { listOf(it.first - from, it.second, it.third) })
    }

    @Test
    fun aLookAtTheScreenSaysHowLongItTookAndWhetherANoticeCameBefore() {
        val book = looked(book(), at(9.0), at(9.0) + 90 * SECOND, at(9.0) + 1_500)
        book.event("phone.notices", at(15.0) - 40 * SECOND, "id" to "n1", "app" to "a.chat", "kind" to "msg")
        looked(book, at(15.0), at(15.0) + 5 * SECOND, null)
        check(
            rows(book, "looks"),
            row(9.0, "seconds" to 90.0, "unlocked" to 1.0, "to_unlock" to 1.5, "by_notice" to 0.0), row(15.0, "seconds" to 5.0, "unlocked" to 0.0, "by_notice" to 1.0),
        )
    }

    @Test
    fun eachUseOfAnAppIsOne() {
        val book = looked(book(), at(9.0), at(9.0) + 100 * SECOND, at(9.0) + SECOND, at(9.0) + 2 * SECOND to "a.chat/.One", at(9.0) + 30 * SECOND to "a.chat/.Two", at(9.0) + 60 * SECOND to "a.reader/.Main", at(9.0) + 80 * SECOND to "a.chat/.One")
        val rows = rows(book, "uses")
        assertEquals(listOf("a.chat" to 58.0, "a.reader" to 20.0, "a.chat" to 20.0), rows.map { it.words["app"] to it.fields["seconds"] })
        assertEquals(at(9.0) + 60 * SECOND, rows[1].at)
    }

    @Test
    fun aNoticeSaysWhatBecameOfIt() {
        val book = book()
        book.event("phone.notices", at(10.0), "id" to "n1", "app" to "a.chat", "kind" to "msg", "from" to "Somebody Invented")
        book.event("phone.notices_gone", at(10.0) + 30 * SECOND, "id" to "n1", "how" to "opened", "app" to "a.chat")
        book.event("phone.notices", at(11.0), "id" to "n2", "app" to "a.mail", "kind" to "email")
        book.event("phone.notices_gone", at(11.0, d + 1), "id" to "n2", "how" to "swiped", "app" to "a.mail")
        book.event("phone.notices", at(12.0), "id" to "n3", "app" to "a.chat", "kind" to "msg", "own" to true)
        val rows = rows(book, "notices")
        assertEquals(listOf(30.0, null, null), rows.map { it.fields["opened_after"] })
        assertEquals(listOf(30.0, 86_400.0, null), rows.map { it.fields["gone_after"] })
        assertEquals(listOf(0.0, 0.0, 1.0), rows.map { it.fields["own"] })
        assertEquals(listOf("a.chat msg opened", "a.mail email swiped", "a.chat msg null"), rows.map { "${it.words["app"]} ${it.words["kind"]} ${it.words["gone"]}" })
        assertEquals("a person is the number that their tie has", numberOf("Somebody Invented"), rows[0].fields.getValue("person"), 0.0)
        assertNull(rows[1].fields["person"])
        assertEquals(listOf(rows[0].fields["person"]), known(book, "notices").ties(Tie.PERSON).map { it.number })
    }

    @Test
    fun aPieceGoesOnAfterAPause() {
        val book = book()
        fun play(t: Long, state: String, title: String, into: Int) = book.event("phone.playing", t, "app" to "a.player", "state" to state, "title" to title, "by" to "A Band", "length_s" to 300, "at_s" to into)
        play(at(9.0), "playing", "One", 0)
        play(at(9.0) + 100 * SECOND, "paused", "One", 100)
        play(at(9.0) + 200 * SECOND, "playing", "One", 100)
        play(at(9.0) + 300 * SECOND, "playing", "Two", 0)
        val rows = rows(book, "pieces")
        assertEquals(listOf(200.0, 300.0), rows.map { it.fields["seconds"] })
        assertEquals(listOf(300.0, 300.0), rows.map { it.fields["length"] })
        assertEquals(numberOf("one\na band"), rows[0].fields.getValue("piece"), 0.0)
        assertEquals(rows[0].fields["maker"], rows[1].fields["maker"])
        assertEquals("a.player", rows[0].words["app"])
        assertEquals("One\nA Band", known(book, "pieces").nameOf("phone.playing", "piece", numberOf("one\na band")))
    }

    @Test
    fun aTimeOnTheChargerGoesFromOneLevelToAnother() {
        val book = book()
        book.event("phone.power", at(22.0), "charger" to true)
        book.event("phone.power", at(6.0, d + 1), "charger" to false)
        val columns = Streams["phone.battery"].columns.map { it.name }
        fun battery(level: Double, plugged: Double) = columns.map { when (it) { "level" -> level; "plugged" -> plugged; else -> Double.NaN } }
        book.series("phone.battery", at(21.75) to battery(31.0, 0.0), at(22.01) to battery(31.0, 2.0), at(5.9, d + 1) to battery(97.0, 2.0))
        check(rows(book, "charging"), row(22.0, "seconds" to 28_800.0, "from" to 31.0, "to" to 97.0, words = mapOf("by" to "usb")))
    }

    @Test
    fun anAngleComesFromTheThreeAxes() {
        fun hold(x: Double, y: Double, z: Double, spread: Double) = listOf(x, y, z, spread, 0.0, 50.0)
        val book = book().series("phone.hold", at(9.0) to hold(0.0, 4.9, 8.5, 0.2), at(10.0) to hold(0.1, 0.0, 9.8, 0.01))
        val rows = rows(book, "angles")
        assertEquals(listOf(30.0, 0.6), rows.map { Math.rint(it.fields.getValue("degrees") * 10) / 10 })
        assertEquals(listOf(0.0, 1.0), rows.map { it.fields["on_table"] })
    }

    @Test
    fun soundSaysWhereItGoesAndWhetherAnAlarmRings() {
        val book = book().event("phone.audio", at(7.0), "volume" to 5, "volume_max" to 15, "ringer" to 1, "playing" to listOf("4/4"), "to" to listOf("headphones: Buds of Somebody"))
        val row = rows(book, "sound").single()
        assertEquals(mapOf("volume" to 5.0, "volume_max" to 15.0, "playing" to 1.0, "alarm" to 1.0, "headphones" to numberOf("Buds of Somebody")).toSortedMap(), row.fields.toSortedMap())
        assertEquals(mapOf("ringer" to "vibrate"), row.words)
    }

    private fun plan(book: Small, id: Int, from: Long, to: Long, version: String, vararg more: Pair<String, Any?>) =
        book.keep("phone.calendar", from, to, *(mapOf<String, Any?>("all_day" to false, "title" to "A secret plan", "status" to 1, "answer" to 1, "calendar" to "Work") + more).toList().toTypedArray(), key = "$id@$from#$version")

    @Test
    fun aPlanCountsInItsNewestVersion() {
        val book = book()
        plan(book, 1, at(10.0), at(11.0), "a", "guests" to 2, "place" to "Room Invented")
        plan(book, 1, at(10.0), at(11.5), "b", "guests" to 3, "place" to "Room Invented")
        // The same event a week later is another plan.
        plan(book, 1, at(10.0, d + 7), at(11.0, d + 7), "a")
        plan(book, 2, at(14.0), at(15.0), "a")
        book.keep("phone.calendar", at(14.0), at(15.0), "gone" to true, key = "2@${at(14.0)}#gone")
        plan(book, 3, at(0.0), at(0.0, d + 2), "a", "all_day" to true, "calendar" to "Holidays of the land")
        val known = known(book, "plans")
        val rows = known.rows("plans").getValue(d)
        assertEquals(3, rows.size)
        val (whole, first, gone) = rows
        assertEquals(mapOf("minutes" to 90.0, "all_day" to 0.0, "holiday" to 0.0, "gone" to 0.0, "guests" to 3.0, "place" to numberOf("Room Invented")).toSortedMap(), first.fields.toSortedMap())
        assertEquals(mapOf("answer" to "accepted", "status" to "confirmed"), first.words)
        assertEquals(listOf(1.0, 1.0, 0.0), listOf(whole.fields["holiday"], whole.fields["all_day"], whole.fields["gone"]))
        assertEquals("what was taken out is still told as it was", listOf(1.0, 60.0), listOf(gone.fields["gone"], gone.fields["minutes"]))
        assertEquals(1, known.rows("plans").getValue(d + 7).size)
        assertEquals(setOf(d, d + 1), known.holidays)
    }

    @Test
    fun stagesComeFromTheOneThatHasThem() {
        val book = book()
        book.keep("health.sleep", at(5.0), at(7.0), "app" to "a.watch", "stages" to listOf(listOf(0, 30 * MIN, 4), listOf(30 * MIN, 60 * MIN, 5), listOf(60 * MIN, 70 * MIN, 1), listOf(70 * MIN, 80 * MIN, 2), listOf(80 * MIN, 120 * MIN, 6)))
        // The same night in the other store, and one that only that one has.
        fun samsung(from: Double, to: Double, stage: Int) = book.keep("samsung.health.sleep_stage", at(from), at(to), "columns" to mapOf("com.samsung.health.sleep_stage.stage" to "$stage"))
        samsung(5.0, 6.0, 40002)
        samsung(14.0, 14.5, 40003)
        assertEquals(listOf("light" to 30.0, "deep" to 30.0, "awake" to 10.0, "rem" to 40.0, "deep" to 30.0), rows(book, "stages").map { it.words["stage"] to it.fields["minutes"] })
    }

    @Test
    fun theLightOfADayHasItsSteps() {
        val book = book().keep("phone.light_day", at(0.0), at(0.0), "bounds" to listOf(0, 10, 100), "seconds" to listOf(3_600, 1_800, 60), key = LocalDate.ofEpochDay(d).toString())
        val rows = rows(book, "light_steps").map { listOf(it.fields["from"], it.fields["to"], it.fields["seconds"]) }
        assertEquals(listOf(listOf(0.0, 10.0, 3_600.0), listOf(10.0, 100.0, 1_800.0), listOf(100.0, null, 60.0)), rows)
    }

    @Test
    fun thePairedDevicesAreThoseOfTheNewestList() {
        fun device(name: String) = mapOf("name" to name, "address" to "02:00:00:00:00:01", "class" to 1_028)
        val book = book().event("phone.paired", at(9.0), "devices" to listOf(device("Old"))).event("phone.paired", at(12.0), "devices" to listOf(device("Buds of Somebody"), device("Car")))
        assertEquals(listOf(numberOf("Buds of Somebody"), numberOf("Car")), rows(book, "devices").map { it.fields["name"] })
        assertEquals(1_028.0, rows(book, "devices")[0].fields.getValue("class"), 0.0)
        assertEquals("Car", known(book, "devices").nameOf("phone.paired", "name", numberOf("car")))
    }

    @Test
    fun theDataOfAnAppIsToldByTheWayItCame() {
        val book = book().keep("phone.app_data", at(8.0), at(10.0), "rows" to listOf(listOf("a.chat", "wifi", 5_000, 300), listOf("a.chat", "mobile", 70, 8)))
        check(
            rows(book, "app_data"),
            row(8.0, "received" to 5_000.0, "sent" to 300.0, words = mapOf("app" to "a.chat", "over" to "wifi")), row(8.0, "received" to 70.0, "sent" to 8.0, words = mapOf("app" to "a.chat", "over" to "mobile")),
        )
    }

    @Test
    fun aCostIsAShareOfTheBattery() {
        val book = book().event("recorder.cost", at(9.0), "mAh" to mapOf("places" to 8.0, "light" to 2.0), "capacity_mAh" to 4_000)
        assertEquals(mapOf("places" to 0.2, "light" to 0.05), rows(book, "costs").associate { it.words["source"] to it.fields["percent"] })
    }

    // What a name of a stream gives

    @Test
    fun aStreamGivesItsRowsAlsoWhereAGatheringReadsIt() {
        val book = book().series("phone.light", at(12.0) to listOf(250.0))
        book.event("phone.calls", at(13.0), "seconds" to 60, "type" to 1, "number" to "05550101", "name" to "Friend Invented")
        book.event("phone.network", at(14.0), "over" to "wifi", "wifi" to "Net of Somebody", "metered" to true)
        val known = known(book, "phone.light", "light", "phone.calls", "phone.network", "recorder.source")
        assertEquals(listOf(mapOf("light" to 250.0)), known.rows("phone.light").getValue(d).map { it.fields })
        assertEquals(listOf(mapOf("lux" to 250.0)), known.rows("light").getValue(d).map { it.fields })
        val call = known.rows("phone.calls").getValue(d).single()
        assertEquals(mapOf("seconds" to 60.0, "type" to 1.0, "person" to numberOf("Friend Invented")), call.fields)
        val network = known.rows("phone.network").getValue(d).single()
        assertEquals(mapOf("wifi" to numberOf("Net of Somebody"), "metered" to 1.0) to mapOf("over" to "wifi"), network.fields to network.words)
        assertEquals("Net of Somebody", known.nameOf("phone.network", "wifi", numberOf("net of somebody")))
        assertNull(known.nameOf("phone.network", "wifi", 1.0))
        assertEquals("what nobody asked for was never made", emptyMap<Long, Any>(), known.rows("looks"))
    }

    @Test
    fun whatIsEnteredInGunaComesInNumbersAndFixedWords() {
        val book = book()
        book.keep("guna.food", at(13.0), at(13.0), "payload" to mapOf("name" to "Stew of Somebody", "portion" to "half", "tags" to listOf("sweet", "hot"), "protein" to 12.5, "note" to "A secret thought"), "precision" to "minute", key = "f@1")
        val row = known(book, "guna.food").rows("guna.food").getValue(d).single()
        assertEquals(mapOf("protein" to 12.5, "name" to numberOf("Stew of Somebody")).toSortedMap(), row.fields.toSortedMap())
        assertEquals(mapOf("portion" to "half", "tags" to "sweet hot", "precision" to "minute").toSortedMap(), row.words.toSortedMap())
    }

    // Days

    @Test
    fun aStretchAcrossMidnightBelongsToTheDayOnWhichItBegan() {
        val book = looked(book(), at(23.9), at(0.2, d + 1), at(23.9) + SECOND, at(23.9) + 2 * SECOND to "a.reader/.Main")
        val known = known(book, "looks", "uses")
        assertEquals(listOf(1, 0), listOf(d, d + 1).map { known.rows("looks").getValue(it).size })
        assertEquals(listOf(1, 0), listOf(d, d + 1).map { known.rows("uses").getValue(it).size })
        assertEquals(0.3 * 3_600, known.rows("looks").getValue(d).single().fields.getValue("seconds"), 0.1)
    }

    /** Down for most of one day, up for the next, on which nothing happened. */
    @Test
    fun aDayWithoutListeningIsMissingAndAQuietOneIsEmpty() {
        val book = looked(book(at(0.0, d - 20) to at(9.5), at(22.0) to at(0.0, d + 10)), at(9.0), at(9.1), null)
        val rows = known(book, "looks").rows("looks")
        assertFalse(d in rows)
        assertEquals(emptyList<Row>(), rows.getValue(d + 1))
        // Today isn't over, so nobody can say that nothing happens.
        val now = at(20.0, d + 1)
        assertEquals(setOf(d - 1), known(book, "looks", now = now).rows("looks").keys.filter { it >= d - 1 }.toSet())
    }

    @Test
    fun whatIsErasedTakesItsRowsAway() {
        val whole = looked(looked(book(), at(9.0), at(9.1), null), at(9.0, d + 1), at(9.1, d + 1), null)
        assertEquals(listOf(1, 1), listOf(d, d + 1).map { rows(whole, "looks", it).size })
        val rest = Small(whole.lives()).also { it.pages += whole.pages.filterNot { p -> p.entry.stream == "phone.screen" && p.t0 in at(4.0) until at(4.0, d + 1) } }
        assertEquals(listOf(0, 1), listOf(d, d + 1).map { rows(rest, "looks", it).size })
    }

    // What holds until something else is said

    @Test
    fun aSettingThatWasChangedOnceTenDaysAgoStillHolds() {
        val book = book().event("phone.settings", at(9.0, d - 10), "dark" to true, "brightness" to 40).event("phone.audio", at(9.0, d - 10), "volume" to 3, "volume_max" to 15, "ringer" to 0)
        val seen = ArrayList<Double?>()
        val reading = Reading(setOf("phone.notices", "rows:phone.settings", "rows:sound")) { day ->
            if (day.day.number == d + 8) seen += listOf(day.stateAt("phone.settings", day.day.to)?.fields?.get("brightness"), day.stateAt("sound", day.day.to)?.fields?.get("volume"))
            if (day.day.number == d - 12) seen += day.stateAt("phone.settings", day.day.to)?.fields?.get("brightness")
            Amount(1.0)
        }
        val known = known(book, "phone.settings", "sound")
        assertEquals(40.0, known.stateAt("phone.settings", at(12.0))!!.fields.getValue("brightness"), 0.0)
        assertEquals("silent", known.stateAt("sound", at(12.0))!!.words["ringer"])
        assertNull(known.stateAt("phone.settings", at(8.0, d - 10)))
        assertEquals(at(9.0, d - 10), known.stateAt("phone.settings", at(9.0, d - 10))!!.at)
        val measure = Measure("one", "One", "times", listOf(Way("w", "worked", From.WORKED, Take.LAST, listOf(Seen.Value), 0.5, by = "w", working = reading.with(Gathers()))))
        val all = Chronicle(book, at(0.0, d - 20), listOf(measure), Gathers()).let { c -> (Chronicle.number(at(0.0, d - 20))..Chronicle.number(at(0.0, d + 10))).map { c.write(it, at(0.0, d + 10)) } }
        assertEquals(emptyList<String>(), all.flatMap { it.trouble })
        assertEquals(listOf(null, 40.0, 3.0), seen)
    }

    @Test
    fun everyAppIsKnownHoweverLongAgoItCame() {
        val book = book()
        fun app(name: String, t: Long, version: Int) = book.keep("phone.installed", t, t, "app" to name, "version" to "$version", "installed" to at(0.0, d - 900), "category" to 4, key = "$name@$version")
        app("a.chat", at(0.0, d - 400), 1)
        app("a.chat", at(9.0), 2)
        app("a.reader", at(0.0, d - 600), 7)
        val seen = java.util.TreeMap<Long, Set<String>>()
        val reading = Reading(setOf("phone.installed")) { day -> seen[day.day.number] = day.apps.filterValues { it.updates.isNotEmpty() || it.category == "social" }.keys; Amount(1.0) }
        val measure = Measure("one", "One", "times", listOf(Way("w", "worked", From.WORKED, Take.LAST, listOf(Seen.Value), 0.5, by = "w", working = reading)))
        app("a.new", at(9.0, d + 2), 1)
        Chronicle(book, at(0.0, d - 20), listOf(measure), Gathers()).let { c -> (Chronicle.number(at(0.0, d - 20))..Chronicle.number(at(0.0, d + 10))).forEach { c.write(it, at(0.0, d + 10)) } }
        assertEquals("it had long come when its first entry did", setOf("a.chat", "a.reader", "a.new"), seen[d - 10])
        val apps = known(book, "plans").apps - "a.new"
        assertEquals(setOf("a.chat", "a.reader"), apps.keys)
        apps.getValue("a.chat").run { assertEquals(listOf("social", at(0.0, d - 900), listOf(at(0.0, d - 400), at(9.0))), listOf(category, installed, updates)) }
    }

    // What was written

    @Test
    fun whatWasWrittenIsReadAndNeverKept() {
        val secrets = listOf("Quince under the stairs", "Marmalade at noon", "Thought about herons", "Song of the ferry")
        val book = book()
        book.keep("phone.notices", at(10.0), at(10.0), "id" to "n1", "app" to "a.chat", "kind" to "msg", "from" to "Friend Invented", key = "n1")
        book.event("phone.notice_words", at(10.0), "of" to "n1", "text" to secrets[0])
        book.keep("phone.texts", at(11.0), at(11.0), "way" to "out", "number" to "05550101", key = "t1")
        book.event("phone.text_words", at(11.0), "of" to "t1", "text" to secrets[1])
        book.keep("guna.note", at(12.0), at(12.0), "payload" to mapOf("text" to secrets[2]), key = "w@1")
        book.event("phone.playing", at(13.0), "app" to "a.player", "state" to "playing", "title" to secrets[3], "by" to "A Band")
        plan(book, 1, at(10.0), at(11.0), "a", "title" to secrets[0])
        val names = Rows.own.keys + Streams.all.map { it.name } + listOf("guna.note", "guna.food", "health.nutrition")
        val chapters = chapters(book, names)
        val known = Kept(Side.entries.associateWith { chapters }, book = book).known(Side.WITH)
        fun texts(name: String) = known.texts(name, at(0.0), at(0.0, d + 1)).map { it.words }.toList()
        assertEquals(listOf(listOf(secrets[0]), listOf(secrets[1]), listOf(secrets[2]), listOf("${secrets[3]}\nA Band")), listOf("others_words", "own_words", "notes", "titles").map(::texts))
        assertEquals("only what lies between", emptyList<String>(), known.texts("notes", at(12.5), at(20.0)).map { it.words }.toList())
        val rows = chapters.flatMap { it.rows }
        assertTrue(rows.map { it.name }.toSet().size > 10)
        val told = rows.flatMap { p -> p.rows.map { "$it" } }.joinToString("\n") + chapters.flatMap { c -> c.bonds.map { "${it.name} ${it.ways}" } }.joinToString("\n")
        for (secret in secrets) for (word in secret.split(' ').filter { it.length > 4 }) assertFalse("$word is kept", word in told)
        // The version alone doesn't know that there are notes.
        assertEquals(0, Kept(chapters, book).known(Side.ALONE).texts("notes", at(0.0), at(0.0, d + 1)).count())
    }

    private fun Kept(chapters: List<Chapter>, book: Book) = Kept(Side.entries.associateWith { chapters }, book = book)

    /** Nobody has written anything of their own, and whoever asks for all of time gets an answer all the same. */
    @Test(timeout = 20_000)
    fun askingForAllThatWasEverWrittenComesToAnEnd() {
        val book = book()
        book.event("phone.notices", at(10.0), "id" to "n1", "app" to "a.chat", "kind" to "msg", "from" to "Friend Invented")
        book.event("phone.notice_words", at(10.0), "of" to "n1", "text" to "Marmalade")
        val known = known(book, "plans")
        assertEquals(0, known.texts("own_words", Long.MIN_VALUE, Long.MAX_VALUE).count())
        assertEquals(1, known.texts("others_words", Long.MIN_VALUE, Long.MAX_VALUE).count())
    }

    /** What the watch says holds for as long as it is worn, and a phone that counts for an hour doesn't know the day. */
    @Test
    fun aDayThatWasHardlyHeardIsMissingAlsoWhereAnotherAppKeepsIt() {
        val book = book(at(0.0, d - 20) to at(5.0), at(0.0, d + 2) to at(0.0, d + 10)).series("phone.steps", at(4.2) to listOf(10.0), at(4.3) to listOf(60.0))
        book.keep("health.heart_rate", at(12.0), at(12.0), "app" to "a.watch", "samples" to listOf(listOf(0, 60)))
        book.keep("phone.calls", at(13.0), at(13.5), "seconds" to 60, "type" to 1, "number" to "05550101", key = "c1@1")
        val known = known(book, "steps", "pulse", "phone.calls")
        assertFalse(d in known.rows("steps") || d in known.rows("pulse"))
        assertTrue("the phone's own list of calls was read later", d in known.rows("phone.calls"))
    }

    @Test
    fun aStateIsFoundHoweverLongAgoItBegan() {
        val book = book(at(0.0, d - 100) to at(0.0, d + 10))
        book.event("phone.power", at(9.0, d - 90), "charger" to true).event("phone.power", at(10.0, d - 90), "charger" to false)
        fun food(t: Long, version: Int, vararg more: Pair<String, Any?>) = book.keep("guna.food", t, t, "payload" to mapOf("protein" to version), *more, key = "f$t@$version")
        food(at(9.0, d - 95), 1)
        food(at(9.0, d - 80), 1)
        food(at(9.0, d - 80), 2, "withdrawn" to true)
        val seen = java.util.TreeMap<Long, List<Long?>>()
        val gathers = Gathers(Rows.own)
        val reading = Reading(setOf("rows:charging", "rows:guna.food")) { day ->
            seen[day.day.number] = listOf("charging", "guna.food").map { day.stateAt(it, day.day.to)?.at }
            Amount(1.0)
        }
        val measure = Measure("one", "One", "times", listOf(Way("w", "worked", From.WORKED, Take.LAST, listOf(Seen.Value), 0.5, by = "w", working = reading.with(gathers))))
        val began = at(0.0, d - 100)
        val all = Chronicle(book, began, listOf(measure), gathers.asking(setOf("charging"))).let { c -> (Chronicle.number(began)..Chronicle.number(at(0.0, d + 10))).map { c.write(it, at(0.0, d + 10)) } }
        assertEquals(emptyList<String>(), all.flatMap { it.trouble })
        assertEquals(setOf(listOf(at(9.0, d - 90), at(9.0, d - 95))), seen.tailMap(d - 78).values.toSet())
        assertTrue(seen.tailMap(d - 78).size > 80)
        assertEquals(listOf(null, null), seen.getValue(d - 97))
        val known = known(book, "charging")
        assertEquals(null, known.stateAt("charging", at(9.0, d - 91)))
    }

    @Test
    fun whatSomebodyNamedIsNoFieldAndNoWord() {
        val book = book().event("phone.notices", at(9.0), "id" to "n", "app" to "a.chat", "kind" to "Order for Quince Lane")
        book.keep("guna.food", at(9.0), at(9.0), "payload" to mapOf("nutrients" to mapOf("fat" to 3, "Quince jam" to 4), "portion" to "A Quince or two"), key = "f@1")
        val known = known(book, "phone.notices", "guna.food")
        assertEquals(setOf("app"), known.rows("phone.notices").getValue(d).single().words.keys)
        known.rows("guna.food").getValue(d).single().run { assertEquals(setOf("nutrients.fat", "portion") to emptySet<String>(), fields.keys to words.keys) }
    }

    @Test
    fun aPieceThatIsPlayedTwiceIsTwo() {
        val book = book()
        for (i in 0 until 3) book.event("phone.playing", at(9.0) + i * 180 * SECOND, "app" to "a.player", "state" to "playing", "title" to "One", "by" to "A Band", "length_s" to 180, "at_s" to 0)
        assertEquals(listOf(180.0, 180.0, 180.0), rows(book, "pieces").map { it.fields["seconds"] })
    }

    @Test
    fun theDayBeginsWhereItBegins() {
        val one = Invented(618, 20)
        val chapters = Chronicle(one, one.start, emptyList(), Gathers().asking(setOf("steps"))).let { c -> (Chronicle.number(one.start)..Chronicle.number(one.end - 1)).map { c.write(it, one.end) } }
        val begins = chapters.flatMap { it.days }.associate { it.number to it.from }
        val rows = chapters.flatMap { it.rows }.filter { it.name == "steps" }
        assertTrue(rows.count { p -> p.rows.first().at == begins[p.day] } > 15)
        assertTrue(rows.all { p -> p.rows.drop(1).all { it.at % (5 * MIN) == 0L } })
    }

    /** Days that somebody leaves out are never opened. */
    @Test
    fun aChoiceOfDaysOpensOnlyItsOwn() {
        val opened = ArrayList<Long>()
        val all = object : Known by Kept(emptyList()).known(Side.WITH) {
            override fun rows(name: String): Map<Long, List<Row>> = Dated(listOf(1L, 2L, 3L, 4L)) { opened += it; listOf(Row(it)) }
        }
        val some = Chosen(all) { it % 2 == 0L }.rows("looks")
        assertEquals(setOf(2L, 4L), some.keys)
        assertEquals(emptyList<Long>(), opened)
        assertEquals(listOf(2L, 4L), some.values.flatten().map { it.at })
        assertEquals(listOf(2L, 4L), opened)
        assertNull(some[3])
    }

    // One reads what another has gathered
    // One reads what another has gathered

    @Test
    fun aWorkingAndAGatheringReadTheRowsOfAnother() {
        val more = mapOf(
            "long_looks" to Gathering(setOf("rows:looks"), before = 1) { day -> day.rows("looks").getValue(day.day.number).filter { it.fields.getValue("seconds") > 60 } },
            "longest" to Gathering(setOf("rows:long_looks")) { day -> listOfNotNull(day.rows("long_looks").values.flatten().maxByOrNull { it.fields.getValue("seconds") }) },
        )
        val gathers = Gathers(Rows.own + more)
        val book = looked(looked(looked(book(), at(9.0), at(9.1), null), at(10.0), at(10.5), null), at(11.0), at(11.0) + SECOND, null)
        val known = known(book, "longest", gathers = gathers)
        assertEquals(listOf(at(10.0)), known.rows("longest").getValue(d).map { it.at })
        assertEquals(setOf("phone.screen", "phone.apps", "phone.notices"), gathers.reach("longest").streams)
        assertEquals("the days before add up", 2, gathers.reach("longest").before)

        val reading = Reading(setOf("rows:long_looks"), before = 2) { day -> Amount(day.rows("long_looks").values.sumOf { it.size }.toDouble()) }
        fun values(working: Reading) = Measure("some", "Some", "times", listOf(Way("w", "worked", From.WORKED, Take.LAST, listOf(Seen.Value), 0.5, by = "w", working = working.with(gathers)))).let { m ->
            Chronicle(book, at(0.0, d - 20), listOf(m), gathers).let { c -> (Chronicle.number(at(0.0, d - 20))..Chronicle.number(at(0.0, d + 9))).flatMap { c.write(it, at(0.0, d + 10)).figures } }.filter { it.measure == "some" }.associate { it.day to it.value }
        }
        assertEquals(listOf(2.0, 2.0, 2.0, 0.0), (d..d + 3).map { values(reading)[it] })
        assertTrue("phone.screen" in Way("w", "worked", From.WORKED, Take.LAST, listOf(Seen.Value), 0.5, by = "w", working = reading.with(gathers)).reads)
        // One that it doesn't name it can't read.
        assertNull(values(Reading(setOf("phone.screen")) { day -> Amount(day.rows("looks").size.toDouble()) })[d])
    }

    @Test
    fun aCircleIsRefused() {
        val round = Gathers(mapOf("a" to Gathering(setOf("rows:b")) { emptyList() }, "b" to Gathering(setOf("rows:a")) { emptyList() }, "c" to Gathering(setOf("rows:c", "phone.light")) { emptyList() }))
        for (name in listOf("a", "b", "c")) assertThrows(IllegalArgumentException::class.java) { round.reach(name) }
        assertThrows(IllegalArgumentException::class.java) { round.reach("nobody") }
        val refused = Register.of(mapOf("body" to file(method("rows:a"))), setOf("noted"), gathers = round).refused.single()
        assertEquals("\"a\" goes round in a circle", refused.why)
    }

    // The register

    private val steps = mapOf("id" to "paces", "title" to "Paces", "unit" to "steps", "high" to "many", "low" to "few", "ways" to listOf(mapOf("id" to "phone", "title" to "by the phone", "from" to "steps", "take" to "sum", "seen" to listOf(mapOf("source" to "steps")))))

    private fun method(vararg of: String, id: String = "looks_at_it", version: Boolean = false) =
        mapOf("id" to id, "title" to "Looks", "question" to "Q?", "days" to 1, "reads" to emptyList<String>(), "of" to of.toList(), "compute" to "noted", "view" to "none", "expects" to "nothing", "origin" to "made up") + if (version) mapOf("guna" to true) else emptyMap()

    private fun file(vararg methods: Map<String, Any>) = Json.write(mapOf("measures" to listOf(steps), "methods" to methods.toList()))

    @Test
    fun anEntryCanOnlyNameWhatThereIs() {
        fun why(of: String) = Register.of(mapOf("body" to file(method(of))), setOf("noted"), spells = mapOf("off" to { _ -> emptyList() })).refused.singleOrNull()?.why
        for (fine in listOf("rows:looks", "rows:phone.settings", "rows:guna.food", "rows:health.nutrition", "hours:pulse", "spells:off", "texts:titles", "figures:*", "figures:paces", "known:stays", "known:kinds")) assertNull(fine, why(fine))
        for (bad in listOf("rows:nothing", "rows:", "hours:looks", "spells:on", "texts:secrets", "figures:leaps", "known:everything", "looks", "screen:looks")) assertTrue(bad, why(bad) != null)
    }

    /** The names under `known:` are those of the interface, so that neither list can be forgotten. */
    @Test
    fun whatIsKnownIsWhatCanBeNamed() {
        val members = Known::class.java.methods.filter { it.declaringClass == Known::class.java && !java.lang.reflect.Modifier.isStatic(it.modifiers) }
            .map { it.name.substringBefore('$').let { n -> if (n.startsWith("get") && n.length > 3 && n[3].isUpperCase()) n[3].lowercase() + n.drop(4) else n } }.toSet()
        assertEquals(members.sorted(), Register.KNOWN.sorted())
    }

    @Test
    fun onlyWhatIsAskedForIsEverMade() {
        val register = Register.of(mapOf("body" to file(method("rows:looks"), method("rows:guna.food", "rows:uses", id = "eats", version = true))), setOf("noted"))
        assertEquals(emptyList<String>(), register.refused.map { "$it" })
        assertEquals(setOf("plans", "looks", "uses", "guna.food"), register.gathers.asked)
        // One that rests on entries can't be asked for by the version alone, whoever asks.
        assertEquals(setOf("plans", "looks"), register.on(Side.ALONE).gathers.asked)
        val sly = Register.of(mapOf("body" to file(method("rows:looks", "rows:guna.food"))), setOf("noted"))
        assertEquals(setOf("plans", "looks"), sly.on(Side.ALONE).gathers.asked)
        assertEquals(setOf("plans"), Register.of(mapOf("body" to file()), setOf("noted")).gathers.asked)
        // The chapters are written anew when something else is asked for.
        assertTrue(register.print != Register.of(mapOf("body" to file(method("rows:uses"))), setOf("noted")).print)
    }

    // Through a night

    /** What a method asks reaches it, and what its entry doesn't name does not. */
    @Test
    fun aMethodReadsThroughTheNight() {
        val book = looked(book(), at(9.0), at(9.1), null).event("phone.settings", at(9.0, d - 10), "brightness" to 40)
        book.event("phone.playing", at(13.0), "app" to "a.player", "state" to "playing", "title" to "One", "by" to "A Band")
        book.keep("phone.installed", at(9.0), at(9.0), "app" to "a.chat", "installed" to at(9.0), key = "a.chat@1")
        val computes = mapOf(
            "noted" to Computation { w ->
                val known = w.known
                mapOf(
                    "looks" to known.rows("looks").values.sumOf { it.size }, "bright" to known.stateAt("phone.settings", at(9.0))?.fields?.get("brightness"), "titles" to known.texts("titles", at(0.0), at(0.0, d + 1)).count(),
                    "apps" to known.apps.size, "spells" to known.spells("offs").map { it.begin }, "still" to known.spells("offs").last().let { it.end == null }, "name" to (known.nameOf("phone.playing", "maker", numberOf("a band")) == "A Band"),
                )
            },
            "sly" to Computation { w -> mapOf("looks" to w.known.rows("looks").size) },
            "slyer" to Computation { w -> mapOf("texts" to w.known.texts("titles", 0, Long.MAX_VALUE).count()) },
        )
        val spells = mapOf("offs" to { known: Known -> known.rows("looks").values.flatten().map { Spell(it.at, null) } + Spell(at(1.0), at(2.0)) }, "none" to { _: Known -> emptyList() }, "hidden" to { known: Known -> known.rows("charging").keys.map { Spell(it, null) } })
        val asks = method("rows:looks", "rows:phone.settings", "texts:titles", "spells:offs", "known:apps", "known:nameOf")
        val register = Register.of(
            mapOf("body" to file(asks, method("rows:uses", id = "sly") + ("compute" to "sly"), method("rows:looks", id = "slyer") + ("compute" to "slyer"), method("rows:sound", "spells:none", "texts:notes", id = "lacks"), method("rows:sound", "rows:looks", id = "some") + ("compute" to "sly"), method("spells:hidden", id = "hides"))),
            computes.keys, spells = spells,
        )
        assertEquals(emptyList<String>(), register.refused.map { "$it" })
        looked(book, at(9.0, d + 1), at(9.2, d + 1), at(9.0, d + 1) + SECOND, at(9.0, d + 1) + 2 * SECOND to "a.chat/.One")
        val kept = Kept(Side.entries.associateWith { side -> chapters(side.of(book), register.on(side).gathers.asked) }, book = book)
        Night(register, kept, computes).work()
        for (side in Side.entries) {
            val all = kept.results.filterKeys { it.second == side }.mapKeys { it.key.first }
            all.getValue("looks_at_it").run {
                assertEquals("$trouble", Standing.RUNS, standing)
                assertEquals(mapOf("looks" to 2, "bright" to 40.0, "titles" to 1, "apps" to 1, "spells" to listOf(at(1.0), at(9.0), at(9.0, d + 1)), "still" to true, "name" to true), says)
            }
            for (name in listOf("sly", "slyer")) assertEquals(name, Standing.BROKE, all.getValue(name).standing)
            assertEquals("an entry that reads these spells has to name \"rows:charging\" too", all.getValue("hides").trouble)
            assertEquals("one of them is enough", Standing.RUNS, all.getValue("some").standing)
            all.getValue("lacks").run { assertEquals(Standing.LACKS to listOf("Where sound goes", "None", "Your notes"), standing to lacks) }
        }
    }

    // How they are kept

    @Test
    fun rowsComeBackAsTheyWere() {
        val r = java.util.Random(4)
        val some = List(500) { i ->
            Row(
                at(0.0) + i * 7_919L * r.nextInt(50), listOfNotNull("whole" to r.nextInt(1_000).toDouble() - 500, ("tenth" to r.nextInt(1_000) / 10.0).takeIf { r.nextInt(3) > 0 }, "wild" to r.nextGaussian(), "number" to numberOf("$i")).toMap(),
                if (r.nextInt(4) == 0) emptyMap() else mapOf("app" to "a.${r.nextInt(5)}", "odd" to "ü ñ 語"),
            )
        }
        for (rows in listOf(some, some.take(1), some.reversed(), emptyList())) {
            val back = RowCodec.read(RowCodec.write(rows))
            assertEquals(rows.map { Triple(it.at, it.fields, it.words) }, back.map { Triple(it.at, it.fields, it.words) })
        }
    }

    /** All sixteen for twelve weeks of somebody who uses their phone a lot, reckoned up to five years. */
    @Test
    fun fiveYearsOfRowsTakeLittleRoom() {
        val days = 84
        val one = Invented(620, days, watch = 1.0)
        val r = java.util.Random(6)
        val more = ArrayList<Entry>()
        fun event(stream: String, t: Long, vararg fields: Pair<String, Any?>, key: String? = null, until: Long = t) { more += Entry.packed(stream, t, until, one.zone(t), 1, Json.obj(*fields), key) }
        val hold = SeriesBuffer(Streams["phone.hold"], one::zone, maxSpanMs = 12 * HOUR)
        val light = SeriesBuffer(Streams["phone.light"], one::zone, maxSpanMs = 12 * HOUR)
        val battery = SeriesBuffer(Streams["phone.battery"], one::zone, maxSpanMs = 12 * HOUR)
        fun Entry?.keep() { this?.let { more += it } }
        for (minute in 0 until days * 1_440) {
            val t = one.start + minute * MIN
            if (one.asleep(t)) continue
            // Five hours a day at the screen, and light every twenty seconds of it.
            if (r.nextInt(16) < 5) {
                hold.add(t, 3 * r.nextGaussian(), 6 + r.nextGaussian(), 6 + r.nextGaussian(), r.nextDouble(), r.nextDouble(), 50.0).keep()
                repeat(3) { light.add(t + it * 20 * SECOND, Math.rint(3_000 * r.nextDouble()) / 10).keep() }
            }
            if (minute % 10 == 0) battery.add(t, *Streams["phone.battery"].columns.map { if (it.name == "level") 100.0 - minute % 1_440 / 15 else 1.0 }.toDoubleArray()).keep()
            if (r.nextInt(16) == 0) event("phone.audio", t, "volume" to r.nextInt(15), "volume_max" to 15, "ringer" to r.nextInt(3), "playing" to listOf("1/2"), "to" to listOf("headphones: Buds ${r.nextInt(3)}"))
            if (r.nextInt(16) == 0) event("phone.playing", t + 7, "app" to "com.example.player", "state" to "playing", "title" to "Piece ${r.nextInt(900)}", "by" to "Band ${r.nextInt(90)}", "length_s" to 180 + r.nextInt(100), "at_s" to 0)
            if (r.nextInt(7) == 0) {
                event("phone.notices", t + 9, "id" to "n$minute", "app" to "com.example.app${r.nextInt(20)}", "kind" to listOf("msg", "email", "promo")[r.nextInt(3)], "from" to "Friend ${r.nextInt(30)}")
                event("phone.notices_gone", t + r.nextInt(9_000) * SECOND, "id" to "n$minute", "how" to listOf("opened", "swiped", "app")[r.nextInt(3)])
            }
        }
        for (buffer in listOf(hold, light, battery)) buffer.flush().keep()
        for (day in 0 until days) {
            val t = one.start + day * DAY
            repeat(12) { i -> event("phone.app_data", t + i * 2 * HOUR, "rows" to List(30) { listOf("com.example.app$it", if (it % 2 == 0) "wifi" else "mobile", r.nextInt(5_000_000), r.nextInt(500_000)) }, until = t + (i + 1) * 2 * HOUR) }
            repeat(8) { i -> event("recorder.cost", t + i * 3 * HOUR, "capacity_mAh" to 4_800, "mAh" to List(25) { "source$it" to r.nextInt(3_000) / 1_000.0 }.toMap()) }
            event("phone.paired", t + 10 * HOUR, "devices" to List(6) { mapOf("name" to "Device $it", "address" to "02:00:00:00:00:0$it", "class" to 1_028) })
            event("phone.light_day", t, "bounds" to List(10) { it * it * 10 }, "seconds" to List(10) { r.nextInt(9_000) }, key = LocalDate.ofEpochDay(Math.floorDiv(t, DAY) + 1).toString())
            repeat(5) { i -> (t + (9 + i) * HOUR).let { event("phone.calendar", it, "all_day" to false, "title" to "Plan", "status" to 1, "answer" to 1, "calendar" to "Work", "guests" to i, key = "$i$day@$it#a", until = it + HOUR) } }
        }
        val said = more.withIndex().groupBy({ it.value.stream }) { (i, e) -> Page(20_000_000L + i, e) }.mapValues { (_, some) -> some.sortedBy { it.t0 } }
        val book = object : Book {
            override fun read(stream: String, from: Long, to: Long) = said[stream]?.let { some -> (one.read(stream, from, to) + some.filter { it.t0 <= to && it.t1 >= from }).sortedBy { it.t0 } } ?: one.read(stream, from, to)
            override fun lives() = one.lives()
        }
        val rows = Chronicle(book, one.start, emptyList(), Gathers().asking(Rows.own.keys)).let { c -> (Chronicle.number(one.start)..Chronicle.number(one.end - 1)).flatMap { c.write(it, one.end).rows } }
        // Thirty bytes are what the table needs beside for each of them.
        val sizes = Rows.own.keys.associateWith { name -> rows.filter { it.name == name }.sumOf { it.says.size + 30L } * 5 * 365 / days }
        println("rows of five years, in kilobytes: " + sizes.entries.sortedByDescending { it.value }.joinToString { "${it.key} ${it.value / 1_000}" })
        for (name in sizes.keys) assertTrue(name, rows.filter { it.name == name }.any { it.rows.isNotEmpty() })
        assertTrue("${sizes.values.sum()} bytes, of which $sizes", sizes.values.sum() < 150_000_000)
    }

    @Test
    fun aPersonWhoIsKnownByNameLaterHasOneNumber() {
        val book = book()
        book.event("phone.calls", at(9.0, d - 19), "seconds" to 60, "type" to 1, "number" to "05550101")
        book.event("phone.calls", at(9.0, d + 9), "seconds" to 60, "type" to 1, "number" to "05550101", "name" to "Friend Invented")
        val known = known(book, "phone.calls")
        assertEquals(known.ties(Tie.PERSON).map { it.number }.distinct(), known.rows("phone.calls").values.flatten().map { it.fields.getValue("person") }.distinct())
    }

    private companion object {
        val SOURCES = listOf("screen", "apps", "steps", "light", "near", "places", "network", "battery", "calls", "notices", "health", "playing", "audio", "hold", "settings", "bluetooth", "texts", "calendar", "app_data", "installed", "paired", "light_day")
    }
}
