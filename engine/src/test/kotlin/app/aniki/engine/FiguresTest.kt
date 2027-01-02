package app.aniki.engine

import app.aniki.core.Enc
import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.core.Life
import app.aniki.core.Series
import app.aniki.core.SeriesCodec
import app.aniki.engine.find.MARKS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

private const val MIN = 60_000L
private const val HOUR = 60 * MIN
private const val DAY = 24 * HOUR

/** E4, E20 and E21 on people whose days are known. */
class FiguresTest {
    private fun chapters(one: Invented, book: Book = one, now: Long = one.end) = Chronicle(book, one.start).let { c -> (Chronicle.number(one.start)..Chronicle.number(now - 1)).map { c.write(it, now) } }
    private fun figures(all: List<Chapter>, measure: String) = all.flatMap { it.figures }.filter { it.measure == measure }
    private fun nights(one: Invented) = one.sleeps.filter { it.length > 3 * HOUR }.associateBy { Math.floorDiv(it.to + one.zone(it.to) * MIN, DAY) }
    private fun List<Double>.typical() = sorted()[size / 2]

    /** With one source after the other taken out, a number comes from the next best, and is blank in the end. It is never zero. */
    @Test
    fun aNumberTakesTheBestSourceThatSawEnough() {
        val one = Invented(601, 40)
        val nights = nights(one)
        fun off(some: List<Figure>) = some.filter { it.valid }.mapNotNull { f -> nights[f.day]?.let { n -> abs(checkNotNull(f.value) - (n.length - one.awakenings.sumOf { Span(it.from, it.to).shared(n) }) / HOUR.toDouble()) } }.typical()

        val all = figures(chapters(one), "sleep_hours").filter { it.value != null }
        assertTrue("${all.size}", all.size > 35 && all.groupingBy { it.way }.eachCount().let { (it["watch"] ?: 0) > 25 && (it["phone"] ?: 0) > 0 })
        assertTrue("${off(all)}", off(all) < 0.5)

        val phone = figures(chapters(one, one.without("health.*")), "sleep_hours").filter { it.value != null }
        assertTrue("${phone.size}", phone.size > 30 && phone.all { it.way == "phone" && it.share >= 0.8 })
        assertTrue("${off(phone)}", off(phone) < 0.8)

        val none = chapters(one, one.without("health.*", "phone.*"))
        for (measure in Register.own.measures) assertTrue(measure.id, figures(none, measure.id).all { it.value == null })
    }

    /** L6: the recorder was up all the time, but what was erased is unknown and not zero. */
    @Test
    fun whatWasErasedIsUnknown() {
        val one = Invented(601, 40)
        val gone = Span(one.start + 15 * DAY, one.start + 20 * DAY)
        fun less(vararg blank: Invented.Said) = one.with(*blank).let { book ->
            object : Book {
                override fun read(stream: String, from: Long, to: Long) = book.read(stream, from, to).filter { stream.startsWith("recorder.") || it.t1 < gone.from || it.t0 >= gone.to }
                override fun lives() = book.lives()
            }
        }
        fun within(book: Book) = chapters(one, book).flatMap { it.figures }.filter { it.day in Math.floorDiv(gone.from, DAY) + 2..Math.floorDiv(gone.to, DAY) - 2 && it.value != null }
        assertTrue("without the note, silence counts", within(less()).any { it.measure == "steps" })
        assertEquals(emptyList<Figure>(), within(less(Invented.Said(BLANK, gone.from, gone.to - 1))))
        val rest = less(Invented.Said(BLANK, gone.from, gone.to - 1))
        assertEquals("the steps of that time aren't put anywhere", 0.0, Steps.of(rest, one.start, one.end).run { (count(gone.from, gone.to) ?: 0.0) }, 0.0)
        assertEquals("no device stays connected through it, and no call goes on", 0L, (Ties.devices(rest, one.start, one.end).map { it.second } + Doings.calls(rest, one.start, one.end).map { Span(it.from, it.to) }).sumOf { it.shared(gone) })
        assertEquals("nobody saw the screen", 0L, Looks.of(rest, one.start, one.end).run { known.sumOf { it.shared(gone) } + all.sumOf { Span(it.from, it.to).shared(gone) } })

        // One source alone: nobody says that there were no walks, and the others tell what they told before.
        val some = within(one.without("phone.steps").let { book ->
            object : Book {
                override fun read(stream: String, from: Long, to: Long) = when (stream) {
                    "recorder.source" -> one.read(stream, from, to)
                    BLANK -> one.with(Invented.Said(BLANK, gone.from, gone.to - 1, "source" to "steps")).read(stream, from, to)
                    else -> book.read(stream, from, to)
                }
                override fun lives() = book.lives()
            }
        })
        assertTrue("$some", some.none { it.measure == "steps" || it.measure == "walk_hours" } && some.any { it.measure == "screen_hours" } && some.any { it.measure == "sleep_hours" })
        val heard = one.with(Invented.Said(BLANK, gone.from, gone.to - 1)).listening("steps", one.start, one.end)
        assertEquals(one.listening("steps", one.start, one.end).sumOf { it.length - it.shared(gone) }, heard.sumOf { it.length })
    }

    /** L6: a look and a walk on either side of what was erased don't grow together through it. */
    @Test
    fun nothingRunsThroughAnErasedHour() {
        val t = 100 * DAY
        fun at(minute: Int) = t + minute * MIN
        fun page(id: Long, stream: String, minute: Int, vararg fields: Pair<String, Any?>) = Page(id, Entry.packed(stream, at(minute), at(minute), 0, 1, Json.obj(*fields)))
        fun steps(id: Long, vararg some: Pair<Int, Double>) = Series(LongArray(some.size) { at(some[it].first) }, arrayOf(DoubleArray(some.size) { some[it].second }))
            .let { Page(id, Entry("phone.steps", it.times.first(), it.times.last(), 0, it.size, Enc.SERIES, SeriesCodec.encode(it, intArrayOf(0)))) }
        fun told(erased: Boolean) = object : Book {
            private val pages = listOf(
                page(1, "recorder.source", 0, "source" to "screen", "state" to "working"), page(2, "recorder.source", 0, "source" to "steps", "state" to "working"),
                page(3, "phone.screen", 59, "is" to "on"), page(4, "phone.screen", 59, "is" to "unlocked"), page(5, "phone.screen", 185, "is" to "off"),
                steps(6, 58 to 1_000.0, 59 to 1_100.0), steps(7, 180 to 5_000.0, 181 to 5_120.0),
            ) + if (erased) listOf(Page(8, Entry.packed(BLANK, at(60), at(180) - 1, 0, 1, Json.obj()))) else emptyList()

            override fun read(stream: String, from: Long, to: Long) = pages.filter { it.entry.stream == stream && it.t0 <= to && it.t1 >= from }
            override fun lives() = listOf(Life(at(0), at(200)))
        }
        val gone = Span(at(60), at(180))
        assertEquals(listOf(Span(at(59), at(185))), Looks.of(told(false), t, t + DAY).all.map { Span(it.from, it.to) })
        assertEquals(listOf(Span(at(59), at(60))), Looks.of(told(true), t, t + DAY).all.map { Span(it.from, it.to) })
        assertTrue(Steps.of(told(false), t, t + DAY).count(gone.from, gone.to)!! > 3_000)
        assertNull(Steps.of(told(true), t, t + DAY).count(gone.from, gone.to))
        assertEquals(220.0, Steps.of(told(true), t, t + DAY).count(t, at(200))!!, 1e-6)
    }

    /** The weather of a date and Samsung's sums of a day begin at midnight, hours before the day that they belong to. */
    @Test
    fun whatIsToldOfADateBelongsToThatDate() {
        val one = Invented(605, 30)
        val way = Way("file", "the weather", From.ENTRIES, Take.MEAN, listOf(Seen.Value), 0.0, stream = "world.weather", field = "high")
        val dates = Math.floorDiv(one.start, DAY) + 2..Math.floorDiv(one.start, DAY) + 25
        val book = one.with(*dates.map { d -> (d * DAY).let { t -> (t - one.zone(t) * MIN).let { Invented.Said("world.weather", it, it + DAY - 1, "city" to "Somewhere", "high" to d.toDouble()) } } }.toTypedArray())
        val all = Chronicle(book, one.start, listOf(Measure("warm", "Warm", "degrees", listOf(way)))).let { c -> (Chronicle.number(one.start)..Chronicle.number(one.end - 1)).flatMap { c.write(it, one.end).figures } }
        assertEquals(dates.associateWith { it.toDouble() }, all.filter { it.value != null }.associate { it.day to it.value })
    }

    /** The places have one number through all chapters, and it is known where they are. */
    @Test
    fun aPlaceHasOneNumberThroughAllChapters() {
        val known = Kept.of(Invented(605, 90)).known(Side.WITH)
        val home = known.stays(Role.HOME).map { it.what!!.toInt() }.toSet()
        assertEquals(1, home.size)
        assertTrue(home.single() in known.places)
        assertTrue(known.episodes(Kind.STAY).mapNotNull { it.what?.toInt() }.all { it in known.places })
        assertTrue(known.episodes(Kind.TRIP).mapNotNull { (it.detail["to"] as Number?)?.toInt() }.let { some -> some.size > 50 && some.all { it in known.places } })
    }

    /** A watch tells deep sleep and dreams apart, and the phone can't. */
    @Test
    fun aNightHasItsPartsAndItsMiddle() {
        val one = Invented(602, 40)
        fun night(id: String, take: Take, field: String?) = Measure(id, id, "min", listOf(Way("night", "the night", From.EPISODES, take, listOf(Seen.Value), 0.0, kind = Kind.SLEEP, during = During.NIGHT, field = field)))
        fun all(book: Book) = Chronicle(book, one.start, listOf(night("deep", Take.SUM, "deep_min"), night("rem", Take.SUM, "rem_min"), night("awake", Take.SUM, "awake_min"), night("asleep", Take.SUM, "asleep_min"), night("middle", Take.MIDDLE, null)))
            .let { c -> (Chronicle.number(one.start)..Chronicle.number(one.end - 1)).flatMap { c.write(it, one.end).figures } }.filter { it.value != null }.groupBy { it.measure }
        val with = all(one)
        val share = with.getValue("deep").map { d -> d.value!! / with.getValue("asleep").single { it.day == d.day }.value!! }.typical()
        assertTrue("$share", with.getValue("deep").size > 20 && share in 0.17..0.23 && with.getValue("rem").size == with.getValue("deep").size)
        val nights = nights(one)
        val off = with.getValue("middle").mapNotNull { f -> nights[f.day]?.let { n -> abs(f.value!! - ((n.from + n.to) / 2 + one.zone(n.to) * MIN - f.day * DAY) / HOUR.toDouble()) } }
        assertTrue("${off.typical()}", off.size > 30 && off.typical() < 0.35)
        // The watch doesn't notice all of it.
        val truth = with.getValue("awake").mapNotNull { f -> nights[f.day]?.let { n -> f.value!! to one.awakenings.sumOf { Span(it.from, it.to).shared(n) } / MIN.toDouble() } }
        assertTrue("${truth.map { it.first }.average()} ${truth.map { it.second }.average()}", truth.size > 20 && truth.all { it.first <= it.second + 1 } && truth.sumOf { it.first } > truth.sumOf { it.second } * 0.4)
        assertTrue("awake" !in all(one.without("health.*")) && "deep" !in all(one.without("health.*")))
    }

    /** Samsung keeps some values in files of their own beside a row. A file that is damaged leaves the day blank. */
    @Test
    fun theFilesBesideARowAreRead() {
        val one = Invented(605, 20)
        val night = one.sleeps.filter { it.length > 5 * HOUR }.sortedBy { it.from }
        fun row(n: Span, file: String) = Invented.Said("samsung.health.hrv", n.from + HOUR, n.from + 2 * HOUR, "columns" to mapOf("binning_data" to "x.json"), "detail" to mapOf("binning_data" to file))
        val book = one.with(row(night[5], """[{"start_time":${night[5].from + HOUR},"rmssd":30.5},{"start_time":${night[5].from + HOUR + 10 * MIN},"rmssd":40.5},{"start_time":${night[5].to + 5 * HOUR},"rmssd":99}]"""), row(night[8], "[{"))
        val way = Way("export", "the export", From.ENTRIES, Take.MEAN, listOf(Seen.Value), 0.0, stream = "samsung.health.hrv", field = "binning_data.rmssd", during = During.NIGHT)
        val all = Chronicle(book, one.start, listOf(Measure("hrv", "Variation", "ms", listOf(way)))).let { c -> (Chronicle.number(one.start)..Chronicle.number(one.end - 1)).flatMap { c.write(it, one.end).figures } }
        assertEquals(listOf(35.5), all.mapNotNull { it.value })
    }

    /** E27, S13: how far a day had come at the same hour. */
    @Test
    fun thePartsOfADayNeverFall() {
        val all = chapters(Invented(605, 60))
        val figures = all.flatMap { it.figures }.associateBy { it.measure to it.day }
        val parts = all.flatMap { it.parts }
        assertEquals(setOf("steps", "screen_hours", "pickups", "notifications", "messages", "home_hours", "work_hours", "walk_hours"), parts.map { it.measure }.toSet())
        for (p in parts) {
            val whole = figures.getValue(p.measure to p.day)
            assertTrue("$whole", whole.valid)
            assertTrue("$whole ${p.values.toList()}", p.values.size == MARKS.size && p.values.toList().zipWithNext().all { (a, b) -> a <= b + 1e-9 } && p.values.last() <= whole.value!!)
        }
        val last = all.last().days.last().number
        assertTrue("the day that isn't over has none", parts.none { it.day == last })
    }

    @Test
    fun stepsByAnHourAreThoseOfTheEntriesUpToIt() {
        val one = Invented(605, 40)
        val way = Way("watch", "the watch", From.ENTRIES, Take.SUM, listOf(Seen.Value), 0.0, stream = "health.steps", field = "count")
        // Something to count every fifty minutes, day and night, and more the later it is in the period.
        val counted = (one.start until one.end step 50 * MIN).mapIndexed { i, t -> Invented.Said("health.steps", t, t + 5 * MIN, "app" to "com.example.watch", "count" to 1 + i % 97, key = "$i") }
        val book = one.with(*counted.toTypedArray())
        val chronicle = Chronicle(book, one.start, listOf(Measure("steps", "Steps", "steps", listOf(way))))
        val all = (Chronicle.number(one.start)..Chronicle.number(one.end - 1)).map { chronicle.write(it, one.end) }
        val days = all.flatMap { it.days }.associateBy { it.number }
        val parts = all.flatMap { it.parts }
        assertTrue("${parts.size}", parts.size > 25)
        for (p in parts) {
            val day = days.getValue(p.day)
            val told = MARKS.map { h -> counted.filter { it.from >= day.from && it.from < minOf(day.to, day.from + h * HOUR) }.sumOf { (it.fields.toMap().getValue("count") as Int).toDouble() } }
            assertEquals("${p.day}", told, p.values.toList())
        }
    }

    @Test
    fun aDayWithoutAValueHasNoParts() {
        val one = Invented(605, 30)
        assertTrue(chapters(one, one.without("health.*", "phone.*")).all { it.parts.isEmpty() })
    }

    /** A plan that was called off stands in the calendar still. */
    @Test
    fun whatProbablyDidNotHappenIsNotCounted() {
        val one = Invented(605, 60)
        val way = Way("plans", "the calendar", From.EPISODES, Take.COUNT, listOf(Seen.Phone), 0.0, kind = Kind.MEETING, none = 0.0)
        val all = Chronicle(one, one.start, listOf(Measure("met", "Met", "times", listOf(way)))).let { c -> (Chronicle.number(one.start)..Chronicle.number(one.end - 1)).map { c.write(it, one.end) } }
        val planned = all.flatMap { it.episodes }.filter { it.kind == Kind.MEETING }
        assertTrue(planned.any { it.certainty < 0.5 })
        assertEquals(planned.count { it.certainty >= 0.5 }.toDouble(), figures(all, "met").sumOf { it.value ?: 0.0 }, 2.0)
    }

    /** E24: a figure is as sure as what it comes from. */
    @Test
    fun aFigureTakesOverTheDoubtOfItsEpisodes() {
        val one = Invented(605, 60)
        val all = chapters(one)
        val sleeps = all.flatMap { it.episodes }.filter { it.kind == Kind.SLEEP }
        val woke = figures(all, "woke").filter { it.valid }
        assertTrue(woke.size > 40 && woke.all { f -> sleeps.any { abs(it.certainty - f.sure) < 1e-9 } } && woke.any { it.sure < 1 })
        val home = all.last { c -> c.roles.values.any { it.first == Role.HOME } }
        val known = home.roles.values.first { it.first == Role.HOME }.second
        assertTrue(home.figures.filter { it.measure == "home_hours" && it.value != null && it.value!! > 0 }.let { some -> some.isNotEmpty() && some.all { it.sure <= known + 1e-9 } })
        assertTrue(figures(all, "steps").filter { it.way == "phone" }.all { it.sure == 1.0 })
        val nights = figures(all, "sleep_hours").associateBy { it.day }
        assertTrue("a pulse at night needs a night", figures(all, "night_pulse").filter { it.valid }.let { some -> some.size > 20 && some.all { abs(it.sure - nights.getValue(it.day).sure) < 1e-9 } })
    }

    /** A sleep that is called wrong stays wrong when it begins some minutes later without one of the sources, until that is taken back. */
    @Test
    fun aWrongSleepIsKnownAgain() {
        val one = Invented(605, 5)
        val t = one.start + 2 * DAY
        fun said(vararg some: Pair<Long, Boolean>) = Wrong.of(one.with(*some.mapIndexed { i, (from, wrong) -> Invented.Said("said.wrong", t + DAY + i, t + DAY + i, "kind" to "SLEEP", "from" to from, "wrong" to wrong) }.toTypedArray()))
        fun sleep(from: Long) = Episode(Kind.SLEEP, from, from + 7 * HOUR, 0.9)
        assertTrue(said(t to true).let { it.holds(sleep(t)) && it.holds(sleep(t + 20 * MIN)) && !it.holds(sleep(t + 3 * HOUR)) && !it.holds(Episode(Kind.WALK, t, t + HOUR, 0.9)) })
        assertTrue(!said(t to true, t + 20 * MIN to false).holds(sleep(t + 20 * MIN)))
    }

    /** E9: the figures as they would be without one of the sources. */
    @Test
    fun aSourceCanBeTakenOutAfterwards() {
        val one = Invented(606, 90)
        val kept = Kept.of(one)
        val known = kept.known(Side.WITH)
        assertTrue("${known.sources}", known.sources.containsAll(listOf("health", "steps", "screen", "apps", "places")) && "photos" !in known.sources)
        val settled = kept.chapters.getValue(Side.WITH).filter { it.settled }
        val other = settled.flatMap { c -> Chronicle(one.without("health.*"), one.start).write(c.number, one.end).figures }
        val without = known.without("health", "sleep_hours")
        assertEquals(other.filter { it.measure == "sleep_hours" }.map { "$it" }, without.map { "$it" })
        assertTrue(without.any { it.valid } && without.none { it.way == "watch" })
        val all = settled.flatMap { it.figures }
        val differing = Less.differing(all, other)
        assertTrue(differing.size < all.size)
        val merged = (all.associateBy { it.measure to it.day } + differing.associateBy { it.measure to it.day }).values.filter { it.value != null }
        assertEquals(other.filter { it.value != null }.map { "$it" }.sorted(), merged.map { "$it" }.sorted())
    }

    @Test
    fun hoursOfTheClockAreThoseOfTheNight() {
        val one = Invented(602, 40, Invented.Habit.STUDENT)
        val nights = nights(one)
        fun check(measure: String, of: (Span) -> Long) {
            val off = figures(chapters(one), measure).filter { it.valid }.mapNotNull { f -> nights[f.day]?.let { n -> abs(checkNotNull(f.value) - (of(n) + one.zone(n.to) * MIN - f.day * DAY) / HOUR.toDouble()) } }
            assertTrue("$measure ${off.typical()} on ${off.size} days", off.size > 30 && off.typical() < 0.35)
        }
        check("woke") { it.to }
        check("fell_asleep") { it.from }
    }

    @Test
    fun aDayThatWasHardlySeenStaysBlank() {
        val one = Invented(603, 30, gaps = 0.0)
        val before = figures(chapters(one), "steps")
        val day = before[15].day
        val noon = day * DAY + 12 * HOUR - one.zone(one.start) * MIN
        fun off(from: Long, to: Long) = one.with(
            Invented.Said("recorder.source", from, from, "source" to "steps", "state" to "off"), Invented.Said("recorder.source", to, to, "source" to "steps", "state" to "working"),
        )
        // The watch would step in, but nobody counted steps on it.
        val thin = figures(chapters(one, off(noon, noon + 5 * HOUR)), "steps").single { it.day == day }
        assertTrue("$thin", thin.value != null && Mark.THIN in thin.marks && thin.share in 0.6..0.8)
        val blank = figures(chapters(one, off(noon, noon + 11 * HOUR)), "steps").single { it.day == day }
        assertNull(blank.value)
        assertTrue("and it says what was seen: $blank", blank.seen.getValue("phone") in 0.1..0.6)
        assertTrue(before.single { it.day == day }.marks.isEmpty())
    }

    /** A recorder that is silent for weeks doesn't say that nobody went anywhere. */
    @Test
    fun silentWeeksAreNotDaysWithoutTrips() {
        val one = Invented(609, 56)
        val end = Math.floorDiv(one.end, DAY)
        val all = chapters(one, now = one.end + 40 * DAY)
        for (measure in listOf("trips", "trip_km", "travel_hours", "home_hours")) figures(all, measure).let { some ->
            assertTrue(measure, some.count { it.day < end && it.valid } > 45)
            assertTrue("$measure ${some.filter { it.day > end + 1 && it.value != null }}", some.none { it.day > end + 1 && it.value != null })
        }
    }

    @Test
    fun savingTheBatteryIsMarked() {
        val one = Invented(604, 30, gaps = 0.0)
        val t = one.start + 10 * DAY
        val some = figures(chapters(one, one.with(Invented.Said("recorder.pace", t, t, "pace" to "sparing"), Invented.Said("recorder.pace", t + 5 * DAY, t + 5 * DAY, "pace" to "full"))), "steps").filter { it.valid }
        val marked = some.filter { Mark.SPARING in it.marks }
        assertTrue("${marked.size}", marked.size in 4..6)
        assertEquals("the change to it and the change back", 2, Figures.breaks(some.filter { Mark.THIN !in it.marks }).size)
        assertNull("sparing days aren't compared with the others", Usual.of(some.take(16), marked.first()))
    }

    /** E21, and nothing else moves. How sure a sleep is may shift a little, because it is seen beside the pulse of the days around it. */
    @Test
    fun whatArrivesLateLandsOnItsOwnDay() {
        val one = Invented(605, 60)
        val t = one.start + 30 * DAY + 15 * HOUR
        fun said(f: Figure) = "$f".substringBeforeLast(' ')
        val before = chapters(one).flatMap { it.figures }.map(::said).toSet()
        val then = chapters(one, one.with(Invented.Said("health.heart_rate", t - 6 * HOUR, t + 6 * HOUR, "app" to "com.example.watch", "samples" to (0..72).map { listOf(it * 10 * MIN, 70) }, key = "late"), Invented.Said("health.steps", t, t + 5 * MIN, "app" to "com.example.watch", "count" to 12_345, key = "late"))).flatMap { it.figures }
        val changed = then.filter { said(it) !in before }
        // The pulse that came with them belongs to that day as well, and so many steps in five minutes are a walk.
        val touched = Register.own.measures.filter { m -> m.ways.any { way -> way.reads.any { it == "health.heart_rate" || it == "health.steps" } } }.map { it.id }.toSet()
        assertEquals(1, changed.map { it.day }.toSet().size)
        assertEquals(emptySet<String>(), changed.map { it.measure }.toSet() - touched)
        assertEquals("watch" to 12_345.0, changed.single { it.measure == "steps" }.let { it.way to it.value })
    }

    /** Whether nobody was at home or nobody knows where that is are two things. */
    @Test
    fun withoutAHomeNobodyWasAway() {
        val one = Invented(606, 4)
        assertTrue(figures(chapters(one, one.without("phone.location", "phone.network")), "home_hours").all { it.value == null })
        val known = figures(chapters(Invented(606, 30)), "home_hours").filter { it.valid }
        assertTrue("${known.size}", known.size > 20 && known.all { checkNotNull(it.value) in 0.0..30.0 })
    }

    @Test
    fun todayIsOpenAndLastNightIsNot() {
        val one = Invented(607, 30)
        val now = one.start + 25 * DAY + 15 * HOUR
        val book = object : Book {
            override fun read(stream: String, from: Long, to: Long) = one.read(stream, from, minOf(to, now)).filter { it.t0 <= now }
            override fun lives() = one.lives().filter { it.started < now }
        }
        val last = chapters(one, book, now).last()
        val today = last.figures.filter { it.day == last.days.last().number }.associateBy { it.measure }
        assertTrue("${today["screen_hours"]}", Mark.OPEN in today.getValue("screen_hours").marks)
        assertTrue("${today["woke"]}", today.getValue("woke").valid)
    }


    /** In spring the clocks go forward and in autumn back. Each date still has one day, and nights are told by the clock on the wall. */
    @Test
    fun whenTheClocksAreMoved() {
        for (first in listOf(60, -60)) {
            val one = Invented(631, 70, clocks = mapOf(27 to first, 55 to -first))
            val known = Kept.of(one).known(Side.WITH)
            assertTrue(known.days.zipWithNext().all { (a, b) -> b.number == a.number + 1 && b.from == a.to })
            val woke = known.figures("woke").filter { it.valid }.associateBy { it.day }
            val slept = known.figures("sleep_hours").filter { it.valid }.associateBy { it.day }
            val begun = Math.floorDiv(one.start + one.zone(one.start) * 60_000L, 86_400_000L)
            for (night in one.sleeps.filter { it.length > 3 * 3_600_000L && it.to < one.end }) {
                val wall = night.to + one.zone(night.to) * 60_000L
                val day = Math.floorDiv(wall, 86_400_000L)
                if (day - begun !in 26L..29L && day - begun !in 54L..57L) continue
                assertEquals("$first, day ${day - begun}", Math.floorMod(wall, 86_400_000L) / 3_600_000.0, woke.getValue(day).value!!, 0.5)
                assertEquals("$first, day ${day - begun}", (night.length - one.awakenings.sumOf { it.shared(night) }) / 3_600_000.0, slept.getValue(day).value!!, 0.8)
            }
        }
    }

    private fun wronged(one: Invented, kind: Kind, from: Long) = one.with(Invented.Said(Wrong.STREAM, one.end - HOUR, one.end - HOUR, "kind" to kind.name, "from" to from, "wrong" to true))

    /** E24: a number lists what it rests on, and is as sure as that. A sleep called wrong takes its numbers with it and leaves the others exactly as they were. */
    @Test
    fun aSleepCalledWrongTakesItsNumbersWithIt() {
        val one = Invented(605, 60)
        val before = chapters(one)
        val sleeps = before.flatMap { it.episodes }.filter { it.kind == Kind.SLEEP && it.length > 3 * HOUR }
        val night = sleeps[30]
        val slept = "SLEEP ${night.from}"
        fun day(f: Figure) = f.measure to f.day
        val had = before.flatMap { it.figures }
        val on = had.filter { slept in it.rests }
        assertTrue("${on.map { it.measure }}", on.map { it.measure }.containsAll(listOf("sleep_hours", "woke", "night_pulse")))
        for (f in on.filter { it.measure == "sleep_hours" }) assertEquals(night.certainty, f.rests.getValue(slept), 0.0006)
        val after = chapters(one, wronged(one, Kind.SLEEP, night.from))
        assertTrue(after.flatMap { it.figures }.none { slept in it.rests })
        val now = after.flatMap { it.figures }.associateBy(::day)
        // The day before ends where this sleep began, and home is judged again with one night fewer.
        val others = had.filter { f -> on.none { f.day in it.day - 1..it.day } && f.rests.keys.none { it.startsWith("HOME") } }
        assertTrue("${others.size}", others.size > 500)
        for (f in others) assertEquals("$f", "$f", "${now.getValue(day(f))}")
        fun alone(book: Book) = chapters(one, Side.ALONE.of(book)).flatMap { it.figures }.map { "$it ${it.rests}" }
        assertEquals("the version alone takes nobody's word", alone(one), alone(wronged(one, Kind.SLEEP, night.from)))
    }

    /** E24: a number about home rests on the stay and on the place being home, and both are judged again. */
    @Test
    fun whichPlaceIsHomeIsJudgedAgain() {
        val one = Invented(605, 28)
        val before = chapters(one)
        val chapter = before.maxBy { it.roles.size }
        val home = chapter.roles.entries.single { it.value.first == Role.HOME }
        val number = before.flatMap { it.figures }.first { it.measure == "home_hours" && it.valid && it.rests.isNotEmpty() }
        assertTrue("$number ${number.rests}", number.rests.keys.any { it.startsWith("STAY ") } && number.rests.keys.any { it.startsWith("HOME ") })
        val (stay, sure) = number.rests.entries.first { it.key.startsWith("STAY ") }.toPair()
        val from = stay.substringAfter(' ').toLong()
        val there = before.flatMap { it.episodes }.filter { it.kind == Kind.STAY }.single { it.from == from }
        assertEquals(there.certainty, sure, 0.0006)
        assertTrue(chapters(one, wronged(one, Kind.STAY, from)).flatMap { it.figures }.none { stay in it.rests })
        // Nights that were called wrong no longer say where home is.
        val nights = chapter.episodes.filter { it.kind == Kind.SLEEP && it.length > 3 * HOUR }.take(8)
        val book = one.with(*nights.map { Invented.Said(Wrong.STREAM, one.end - HOUR, one.end - HOUR, "kind" to it.kind.name, "from" to it.from, "wrong" to true) }.toTypedArray())
        val then = Chronicle(book, one.start).write(chapter.number, one.end).roles.getValue(home.key)
        assertTrue("${home.value.second} ${then.second}", then.first == Role.HOME && then.second < home.value.second)
    }

    private fun entered(one: Invented, book: Book, stream: String, take: Take, field: String? = null, unless: Map<String, String> = emptyMap(), where: Map<String, String> = emptyMap()): Map<Long, Double> {
        val way = Way("guna", "what you entered", From.ENTRIES, take, listOf(Seen.Value), 0.0, stream = stream, field = field, where = where, unless = unless)
        return Chronicle(book, one.start, listOf(Measure("told", "Told", "times", listOf(way)))).let { c -> (Chronicle.number(one.start)..Chronicle.number(one.end - 1)).flatMap { c.write(it, one.end).figures } }
            .filter { it.value != null }.associate { it.day to it.value!! }
    }

    /** When the clock on the wall showed [hour] on date [day]. */
    private fun wall(one: Invented, day: Long, hour: Int) = (day * DAY + hour * HOUR).let { it - one.zone(it - one.zone(it) * MIN) * MIN }

    private fun told(stream: String, from: Long, to: Long, precision: String, vararg payload: Pair<String, Any?>) =
        Invented.Said(stream, from, to, "precision" to precision, "payload" to mapOf(*payload), key = "$stream $from@1")

    /** V8: by its beginning a sleep would belong to the day before. */
    @Test
    fun anEnteredSleepCountsOnTheDateOnWhichItEnds() {
        val one = Invented(605, 30)
        val d = Math.floorDiv(one.start, DAY) + 10
        val night = wall(one, d, 23) to wall(one, d + 1, 7)
        fun said(stream: String, to: Long) = entered(one, one.with(told(stream, night.first, to, "exact", "quality" to 4)), stream, Take.MEAN, "quality")
        assertEquals(mapOf(d + 1 to 4.0), said("guna.sleep", night.second))
        assertEquals(mapOf(d to 4.0), said("guna.mood_moment", night.second))
        assertEquals("one without an end counts on the date of its only time", mapOf(d to 4.0), said("guna.sleep", night.first))
    }

    @Test
    fun aSummaryOfSeveralDaysIsNotReadAndThatOfOneDateCountsOnIt() {
        val one = Invented(605, 30)
        val d = Math.floorDiv(one.start, DAY) + 10
        fun dates(first: Long, many: Int) = told("guna.exercise", wall(one, first, 0), wall(one, first + many, 0), "day_span", "minutes" to 30)
        assertEquals(mapOf(d + 9 to 30.0), entered(one, one.with(dates(d, 2), dates(d + 4, 5), dates(d + 9, 1)), "guna.exercise", Take.SUM, "minutes"))
        // A meal for which only the date is known reaches from the hour at which the days of Guna begin.
        assertEquals(mapOf(d to 1.0), entered(one, one.with(told("guna.food", wall(one, d, 4), wall(one, d + 1, 4), "part_of_day")), "guna.food", Take.COUNT))
    }

    @Test
    fun whatFitsUnlessIsLeftOut() {
        val one = Invented(605, 30)
        val d = Math.floorDiv(one.start, DAY) + 10
        fun dose(hour: Int, vararg payload: Pair<String, Any?>) = told("guna.medicine_dose", wall(one, d, hour), wall(one, d, hour), "exact", *payload)
        val book = one.with(dose(10, "taken" to true), dose(11, "taken" to false), dose(12))
        fun doses(where: Map<String, String> = emptyMap(), unless: Map<String, String> = emptyMap()) = entered(one, book, "guna.medicine_dose", Take.COUNT, where = where, unless = unless)[d]
        assertEquals(2.0, doses(unless = mapOf("taken" to "false")))
        assertEquals(1.0, doses(where = mapOf("taken" to "true")))
        assertEquals(1.0, doses(where = mapOf("taken" to "false")))
        assertEquals("only what fits all of it", 3.0, doses(unless = mapOf("taken" to "false", "unit" to "drops")))

        fun meetings(unless: Map<String, String>): Pair<List<Episode>, Double> {
            val way = Way("plans", "the calendar", From.EPISODES, Take.COUNT, listOf(Seen.Phone), 0.0, kind = Kind.MEETING, unless = unless, none = 0.0)
            val all = Chronicle(one, one.start, listOf(Measure("met", "Met", "times", listOf(way)))).let { c -> (Chronicle.number(one.start)..Chronicle.number(one.end - 1)).map { c.write(it, one.end) } }
            return all.flatMap { it.episodes }.filter { it.kind == Kind.MEETING && it.certainty >= 0.5 } to figures(all, "met").sumOf { it.value ?: 0.0 }
        }
        val (met, every) = meetings(emptyMap())
        val title = met.first().what!!
        assertTrue(met.any { it.what != title })
        assertEquals(every - met.count { it.what == title }, meetings(mapOf("what" to title)).second, 2.0)
        assertTrue(meetings(mapOf("what" to title)).second < every)
        assertEquals("a field that isn't there leaves nothing out", every, meetings(mapOf("kind_of_nothing" to "null")).second, 0.0)
    }

    @Test
    fun unlessIsReadFromTheRegisterLikeWhere() {
        val way = """"id": "guna", "title": "Guna", "from": "entries", "stream": "guna.medicine_dose", "take": "count", "seen": ["value"]"""
        fun read(inWay: String = "", inMeasure: String = "") = Register.of(mapOf("body" to """{ "measures": [ { "id": "doses", "title": "Doses", "unit": "times", "high": "much of it", "low": "little of it", $inMeasure "ways": [ { $way $inWay } ] } ], "methods": [] }"""))
        val with = read(""", "unless": { "taken": false }""")
        assertEquals(mapOf("taken" to "false"), with.measures.single().ways.single().unless)
        assertTrue(with.print != read().print)
        assertTrue(read(inMeasure = """"unless": { "taken": "false" },""").refused.single().why.contains("unless"))
    }

    /** A date on which the clocks are moved has 23 or 25 hours, and is still one date. */
    @Test
    fun enteredDatesHoldWhenTheClocksAreMoved() {
        for (by in listOf(60, -60)) {
            val one = Invented(631, 50, clocks = mapOf(27 to by))
            val base = Math.floorDiv(one.start, DAY)
            val moved = (base + 20..base + 35).first { wall(one, it + 1, 0) - wall(one, it, 0) != DAY }
            fun dates(first: Long, many: Int) = told("guna.exercise", wall(one, first, 0), wall(one, first + many, 0), "day_span", "minutes" to many)
            assertEquals("$by", mapOf(moved to 1.0), entered(one, one.with(dates(moved, 1), dates(moved - 1, 2)), "guna.exercise", Take.SUM, "minutes"))
            val night = told("guna.sleep", wall(one, moved - 1, 23), wall(one, moved, 7), "exact", "quality" to 3)
            assertEquals("$by", mapOf(moved to 3.0), entered(one, one.with(night), "guna.sleep", Take.MEAN, "quality"))
        }
    }
}
