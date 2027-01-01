package app.aniki.engine

import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.engine.six.Before
import app.aniki.engine.six.Deriving
import app.aniki.engine.six.Listing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val HOUR = 3_600_000L
private const val DAY = 24 * HOUR
private const val D = 20_000L
private const val LONG = 400

/** E1, E4 and E24: numbers that are made of other numbers. Everybody's days here go from midnight to midnight, and nobody lived them. */
class DerivedTest {
    private fun plain(id: String, guna: Boolean = false) = mapOf("ways" to listOf(mapOf("id" to "phone", "title" to "the phone", "from" to "steps", "take" to "sum", "seen" to listOf("phone")))) + named(id) + if (guna) mapOf("guna" to true) else emptyMap()
    private fun named(id: String) = mapOf("id" to id, "title" to "the $id", "unit" to "1", "high" to "much", "low" to "little")
    private fun way(by: String, vararg of: String, id: String = "by_$by") = mapOf("id" to id, "title" to by, "from" to "derived", "by" to by, "of" to of.toList())
    private fun made(id: String, vararg ways: Map<String, Any?>) = named(id) + ("ways" to ways.toList())
    private fun method(id: String, reads: List<String>, of: List<String> = emptyList()) =
        mapOf("id" to id, "title" to id, "question" to "?", "reads" to reads, "of" to of, "compute" to "mean", "view" to "day", "days" to 5, "expects" to "something", "origin" to "a test")

    private val mean = Computation { w -> mapOf("mean" to w.inputs.firstOrNull()?.map { it.value!! }?.average(), "rows" to w.method.of.filter { it.startsWith("rows:") }.sumOf { w.known.rows(it.removePrefix("rows:")).values.sumOf(List<Row>::size) }) }

    private fun register(
        measures: List<Map<String, Any?>>, derivings: Map<String, Deriving>, methods: List<Map<String, Any?>> = emptyList(), listings: Map<String, Listing> = emptyMap(), spells: Map<String, (Known) -> List<Spell>> = emptyMap(),
    ) = Register.of(mapOf("mind" to Json.write(mapOf("measures" to measures, "methods" to methods))), setOf("mean"), spells = spells, derivings = derivings, listings = listings)

    private fun List<Refused>.none() = assertEquals(emptyList<String>(), map { "$it" })

    private fun day(i: Int) = Day(D + i, (D + i) * DAY, (D + i + 1) * DAY, true)
    private fun walk(i: Int): Double? = if (i % 17 == 5) null else 1_000.0 + (i * 7_919 % 1_000)
    private fun figure(i: Int, value: Double?, measure: String = "walk", marks: Set<Mark> = emptySet(), sure: Double = 1.0) = Figure(measure, D + i, value, "phone".takeIf { value != null }, if (value == null) 0.0 else 1.0, emptyMap(), marks, sure)

    /** One chapter of four weeks, as it is once [days] are there. The last of them is still going on unless it is [over]. */
    private fun chapter(number: Int, days: Int = LONG, over: Boolean = false, rows: (Int) -> List<Packed> = { emptyList() }, episodes: List<Episode> = emptyList(), figures: (Int) -> List<Figure> = { listOf(figure(it, walk(it))) }): Chapter {
        val own = (number * 28 until minOf(number * 28 + 28, days)).toList()
        val settled = over || days > number * 28 + 28
        val open = if (settled) -1 else own.last()
        return Chapter(
            number.toLong(), day(own.first()).from, day(own.last()).to, settled, days = own.map(::day), episodes = episodes.filter { e -> own.any { e.from in day(it).from until day(it).to } },
            figures = own.flatMap(figures).map { if (it.day == D + open) Figure(it.measure, it.day, it.value, it.way, it.share, it.seen, it.marks + Mark.OPEN, it.sure) else it },
            rows = own.filter { it != open }.flatMap(rows),
        )
    }

    private fun chapters(days: Int = LONG) = (0..(days - 1) / 28).map { chapter(it, days) }
    private fun both(chapters: List<Chapter>) = Side.entries.associateWith { chapters }
    private fun Kept.night(register: Register, may: () -> Boolean = { true }) = Night(register, this, mapOf("mean" to mean)).also { it.work(may) }
    private fun Kept.told(measure: String, side: Side = Side.WITH) = known(side).figures(measure).map { "$it" }
    private fun Kept.values(measure: String, side: Side = Side.WITH) = known(side).figures(measure).associate { (it.day - D).toInt() to it.value }
    private fun Kept.listed(name: String, side: Side = Side.WITH) = known(side).rows(name).mapValues { (_, some) -> some.map { "$it ${it.at} ${it.fields}" } }

    private val derivings = mapOf(
        "week" to Deriving { b -> b.history("walk").takeLast(7).takeIf { it.size == 7 }?.let { Amount(it.average()) } },
        "above" to Deriving { b -> b.value("walk")?.let { now -> b.value("week", 1)?.let { Amount(now - it) } } },
        "streak" to Deriving { b -> (0 until 30).sumOf { b.rows("good", it)?.size ?: 0 }.let { Amount(it.toDouble()) } },
        "habit" to Deriving { b -> b.weekly("habit") { known -> known.figures("walk").filter { it.valid }.map { it.value!! }.takeIf { it.isNotEmpty() }?.average() }?.let { Amount(it) } },
    )
    private val listings = mapOf("good" to Listing(setOf("walk", "week")) { b -> if ((b.value("walk") ?: 0.0) > (b.value("week") ?: Double.MAX_VALUE)) listOf(Row(b.day * DAY + 20 * HOUR, mapOf("walk" to b.value("walk")!!))) else emptyList() })

    // The one that needs the others stands first.
    private val measures = listOf(made("streak", way("streak", "rows:good")), made("above", way("above", "walk", "week")), made("habit", way("habit", "walk")), made("week", way("week", "walk")), plain("walk"))
    private val register = register(measures, derivings, listings = listings).also { it.refused.none() }
    private val all = measures.map { "${it["id"]}" } - "walk"

    @Test
    fun theyAreWorkedOutInTheOrderInWhichTheyNeedEachOther() {
        val order = register.derived.map { it.name }
        assertEquals(setOf("streak", "rows:good", "above", "habit", "week"), order.toSet())
        for ((first, second) in listOf("week" to "rows:good", "rows:good" to "streak", "week" to "above")) assertTrue("$order", order.indexOf(first) < order.indexOf(second))
    }

    @Test
    fun theValuesAreThoseOfTheDaysBefore() {
        val kept = Kept(chapters(60)).apply { night(register) }
        val walks = (0 until 59).mapNotNull { i -> walk(i)?.let { i to it } }.toMap()
        fun week(i: Int) = walks.filterKeys { it <= i }.values.toList().takeLast(7).average()
        val week = kept.values("week")
        assertEquals("the days before there was a week of them aren't missing any", 7, week.keys.min())
        assertEquals(week(7), week.getValue(7)!!, 1e-9)
        assertEquals(week(58), week.getValue(58)!!, 1e-9)
        assertEquals(walks.getValue(40) - week(39), kept.values("above").getValue(40)!!, 1e-9)
        assertNull("no walk, so nothing above it", kept.values("above").getValue(39))
        assertEquals((1..30).count { i -> walks[i + 20]?.let { it > week(i + 20) } == true }.toDouble(), kept.values("streak").getValue(50)!!, 0.0)
        assertEquals("a Sunday", 6, Rhythms.weekday(D + 30))
        assertEquals(walks.filterKeys { it <= 30 }.values.average(), kept.values("habit").getValue(32)!!, 1e-9)
        assertEquals("the way is its own", setOf("by_week"), kept.known(Side.WITH).figures("week").mapNotNull { it.way }.toSet())
        assertEquals(Mark.OPEN, kept.known(Side.WITH).figures("week").last().marks.single())
        assertNull("today isn't over", week.getValue(59))
        assertFalse(D + 59 in kept.known(Side.WITH).rows("good"))
    }

    @Test
    fun atOnceOrDayByDayTheyComeOutTheSame() {
        val once = Kept(chapters()).apply { night(register) }
        val finished = ArrayList<Chapter>()
        val slowly = Kept(emptyList())
        for (days in 1..LONG) {
            while (finished.size < (days - 1) / 28) finished += chapter(finished.size, days)
            slowly.chapters = both(finished + chapter(finished.size, days))
            slowly.night(register)
        }
        for (name in all) assertEquals(name, once.told(name), slowly.told(name))
        assertEquals(once.listed("good"), slowly.listed("good"))
        assertTrue(once.listed("good").values.sumOf { it.size } > 100)
    }

    @Test
    fun anErasedDayChangesAllThatRestOnItAndNoneBefore() {
        val kept = Kept(FIRST.values.toList()).apply { night(register) }
        val before = (all + "walk").associateWith { kept.values(it) }
        val good = kept.listed("good")
        kept.derived.clear()
        val gone = 200
        // Only the one chapter was written anew, the others stand as they did.
        kept.chapters = both(FIRST.values.map { c -> if (c.number == gone / 28L) chapter(gone / 28, figures = { listOf(figure(it, if (it == gone) null else walk(it))) }) else c })
        kept.night(register)
        val after = all.associateWith { kept.values(it) }
        for (name in all) assertEquals("$name before it", before.getValue(name).filterKeys { it < gone }, after.getValue(name).filterKeys { it < gone })
        assertEquals(good.filterKeys { it < D + gone }, kept.listed("good").filterKeys { it < D + gone })
        assertNotEquals(before.getValue("week")[gone], after.getValue("week")[gone])
        assertTrue("the habit rests on all that was before", after.getValue("habit").filterKeys { it in gone + 7 until LONG - 1 }.all { (i, value) -> value != before.getValue("habit")[i] })
        val anew = Kept(kept.chapters).apply { night(register) }
        for (name in all) assertEquals(name, anew.told(name), kept.told(name))
        assertEquals(anew.listed("good"), kept.listed("good"))
    }

    @Test
    fun onlyWhatHasChangedIsWorkedOutAgain() {
        val kept = Kept(FIRST.values.toList()).apply { night(register) }
        val order = register.derived.map { it.name }.toSet()
        assertEquals(order, kept.derived.map { it.second }.toSet())
        kept.derived.clear()
        kept.night(register)
        assertEquals("nothing has changed", emptyList<Any>(), kept.derived)
        kept.chapters = both(FIRST.values.map { if (it.number == 10L) chapter(10) else it })
        kept.night(register)
        assertEquals(order, kept.derived.map { it.second }.toSet())
        assertEquals("from the first day of that chapter on", D + 280, kept.derived.minOf { it.third.first })
        kept.derived.clear()
        // Another entry for one of them works it out from the first day, with what is made of it, and the rest stays.
        val other = register(measures.map { if (it["id"] == "week") made("week", way("week", "walk") + ("times" to 2)) else it }, derivings, listings = listings)
        val habit = kept.told("habit")
        kept.night(other)
        assertEquals(order - "habit", kept.derived.map { it.second }.toSet())
        assertEquals(D, kept.derived.minOf { it.third.first })
        assertEquals(habit, kept.told("habit"))
        kept.night(register(listOf(plain("walk"), made("week", way("week", "walk"))), derivings))
        assertEquals("what nobody names any more is gone", emptyList<String>(), kept.told("habit"))
        kept.chapters = both(emptyList())
        kept.night(register)
        assertEquals("nothing outlives what it was made of", emptyList<String>(), kept.told("week"))
    }

    @Test
    fun aNightThatIsCutShortGoesOnWhereItWas() {
        val whole = Kept(FIRST.values.toList()).apply { night(register) }
        val kept = Kept(FIRST.values.toList())
        var nights = 0
        do {
            var left = 7
            val done = kept.derived.size
            val more = Night(register, kept, mapOf("mean" to mean)).work { left-- > 0 }
            nights++
            assertTrue("it goes on", more == 0 || kept.derived.size > done)
        } while (more > 0)
        assertTrue("$nights", nights > 10)
        assertEquals("no chapter is worked out twice", whole.derived.size, kept.derived.size)
        for (name in all) assertEquals(name, whole.told(name), kept.told(name))
    }

    @Test
    fun noMethodRunsBeforeTheyAreThere() {
        val register = register(measures, derivings, listOf(method("rests", listOf("week"), listOf("rows:good"))), listings)
        register.refused.none()
        val kept = Kept(chapters(100))
        assertTrue(Night(register, kept, mapOf("mean" to mean)).work { false } > 0)
        assertTrue(kept.results.isEmpty())
        kept.night(register)
        val says = kept.result("rests").also { assertEquals(Standing.RUNS, it.standing) }.says
        assertEquals(kept.values("week").values.filterNotNull().average(), says["mean"] as Double, 1e-9)
        assertEquals(kept.listed("good").values.sumOf { it.size }, says["rows"])
    }

    // What is refused

    private fun refused(vararg measures: Map<String, Any?>, listings: Map<String, Listing> = emptyMap(), methods: List<Map<String, Any?>> = emptyList()): Map<String, String> {
        val any = Deriving { null }
        return register(listOf(plain("walk")) + measures, mapOf("any" to any), methods, listings).refused.associate { it.id to it.why }
    }

    @Test
    fun aCircleIsRefused() {
        assertEquals(setOf("a", "b"), refused(made("a", way("any", "b")), made("b", way("any", "walk", "a"))).keys)
        assertTrue(refused(made("a", way("any", "a"))).getValue("a").contains("goes round in a circle"))
        val through = refused(made("a", way("any", "rows:some")), made("b", way("any", "walk")), listings = mapOf("some" to Listing(setOf("b", "rows:more")) { emptyList() }, "more" to Listing(setOf("a")) { emptyList() }))
        assertEquals(setOf("a"), through.keys)
        assertTrue(through.getValue("a").contains("goes round in a circle"))
        val two = refused(made("a", way("any", "walk"), way("any", "walk", "a", id = "other")))
        assertEquals("through its second way", setOf("a"), two.keys)
    }

    @Test
    fun whatNobodyKnowsIsRefusedWithAllThatRestsOnIt() {
        val gone = refused(made("a", way("any", "b")), made("b", way("any", "nothing")), made("c", way("any", "walk")), methods = listOf(method("m", listOf("a")), method("n", listOf("c"))))
        assertEquals(setOf("a", "b", "m"), gone.keys)
        for (of in listOf("rows:nothing", "hours:nothing", "spells:nothing")) assertEquals(of, setOf("a"), refused(made("a", way("any", of))).keys)
        assertEquals(setOf("a"), refused(made("a", way("any", "rows:some")), listings = mapOf("some" to Listing(setOf("nothing")) { emptyList() })).keys)
        assertEquals(setOf("a"), refused(made("a", way("other", "walk"))).keys)
        assertEquals(setOf("a"), refused(made("a", way("any"))).keys)
        assertEquals("nothing of the other kinds", setOf("a"), refused(made("a", way("any", "walk") + ("least" to 0.5))).keys)
        @Suppress("UNCHECKED_CAST")
        assertEquals(setOf("a"), refused(made("a", way("any", "walk"), (plain("walk").getValue("ways") as List<Map<String, Any?>>).single())).keys)
    }

    // What can be seen on a day

    /** Runs [look] on one day, among 60 days that have everything. */
    private fun on(day: Int, of: List<String>, spells: Map<String, (Known) -> List<Spell>> = emptyMap(), episodes: List<Episode> = emptyList(), roles: Map<Int, Pair<Role, Double>> = emptyMap(), look: (Before) -> Unit): List<String> {
        var looked = false
        val register = register(listOf(plain("walk"), plain("sleep"), made("seen", way("look", *of.toTypedArray()))), mapOf("look" to Deriving { b -> if (b.day == D + day) { looked = true; look(b) }; Amount(1.0) }), spells = spells)
        register.refused.none()
        val rows = { i: Int -> listOf(Packed("phone.screen", D + i, true, RowCodec.write(listOf(Row((D + i) * DAY + HOUR, mapOf("on" to 1.0)))))) }
        val some = (0..2).map { chapter(it, 84, over = true, rows = rows, episodes = episodes) }.map { c -> Chapter(c.number, c.from, c.to, true, c.days, c.episodes, roles = if (c.number == 2L) roles else emptyMap(), places = listOf(Place(1, 0.0, 0.0, setOf("a"), 1)), figures = c.figures, rows = c.rows) }
        val night = Kept(some).night(register)
        assertTrue(looked)
        return night.trouble
    }

    private fun refuses(look: (Before) -> Unit) = { b: Before ->
        val e = runCatching { look(b) }.exceptionOrNull()
        assertTrue("$e", e is IllegalArgumentException)
    }

    @Test
    fun nothingOfALaterDayCanBeSeen() {
        val asleep = Episode(Kind.SLEEP, (D + 29) * DAY + 23 * HOUR, (D + 30) * DAY + 31 * HOUR, 0.9, null, mapOf("deep" to 3))
        val early = Episode(Kind.SLEEP, (D + 28) * DAY, (D + 28) * DAY + 7 * HOUR, 0.9, null, mapOf("deep" to 2))
        val spells = mapOf("off" to { _: Known -> listOf(Spell((D + 31) * DAY, null), Spell((D + 20) * DAY, (D + 40) * DAY, mapOf("deep" to 4.0)), Spell((D + 3) * DAY, (D + 5) * DAY, mapOf("deep" to 1.0))) })
        on(30, listOf("walk", "rows:phone.screen", "spells:off"), spells, listOf(early, asleep)) { b ->
            assertEquals(walk(30), b.value("walk"))
            assertEquals(walk(28), b.value("walk", 2))
            assertEquals((0..30).mapNotNull(::walk), b.history("walk").toList())
            for (look in listOf<(Before) -> Unit>({ it.value("walk", -1) }, { it.rows("phone.screen", -1) }, { it.episodes(Kind.SLEEP, -1) })) refuses(look)(b)
            assertEquals(D..D + 30, b.days.first().number..b.days.last().number)
            assertEquals(1, b.rows("phone.screen")!!.size)
            b.episodes(Kind.SLEEP, 1).single().run { assertEquals("its end isn't known yet, nor what came of it", (D + 31) * DAY to 0, to to detail.size) }
            b.episodes(Kind.SLEEP, 2).single().run { assertEquals((D + 28) * DAY + 7 * HOUR to 1, to to detail.size) }
            val (first, second) = b.spells("off").also { assertEquals(2, it.size) }
            assertEquals((D + 5) * DAY to mapOf("deep" to 1.0), first.end to first.more)
            assertEquals(null to emptyMap<String, Double>(), second.end to second.more)
        }.let { assertEquals(emptyList<String>(), it) }
    }

    @Test
    fun whatItsEntryDoesNotNameCanNotBeRead() {
        val spells = mapOf("off" to { _: Known -> emptyList<Spell>() }, "greedy" to { k: Known -> k.rows("phone.apps"); emptyList() })
        on(30, listOf("walk", "spells:greedy"), spells) { b ->
            for (look in listOf<(Before) -> Unit>(
                { it.value("sleep") }, { it.history("sleep") }, { it.rows("phone.screen") }, { it.hours("pulse") }, { it.spells("off") }, { it.spells("greedy") }, { it.weekly("a") { k -> k.figures("sleep") } },
                { it.weekly("b") { k -> k.rows("phone.screen") } }, { it.weekly("c") { k -> k.stateAt("phone.screen", Long.MAX_VALUE) } }, { it.weekly("d") { k -> k.hours("pulse") } }, { it.weekly("e") { k -> k.spells("off") } },
            )) refuses(look)(b)
        }
    }

    @Test
    fun aWeeklyFunctionNeverSeesADayAfterItsSunday() {
        val sleep = (0 until 80).map { Episode(Kind.SLEEP, (D + it) * DAY + 20 * HOUR, (D + it) * DAY + 28 * HOUR, 0.9, null) }
        val spells = mapOf("off" to { k: Known -> k.days.map { Spell(it.from, null) } })
        val seen = HashMap<Long, Long>()
        var times = 0
        val of = listOf("walk", "rows:phone.screen", "spells:off")
        fun look(b: Before) {
            val sunday = b.weekly("all") { k ->
                times++
                val last = k.days.last()
                assertEquals("it is a Sunday", 6, Rhythms.weekday(last.number))
                assertEquals(last.number, k.figures("walk").maxOf { it.day })
                assertEquals(last.number, k.rows("phone.screen").keys.max())
                assertEquals(last.from + HOUR, k.stateAt("phone.screen", Long.MAX_VALUE)!!.at)
                assertEquals(last.to, k.episodes(Kind.SLEEP).maxOf { it.to })
                assertEquals(last.from, k.spells("off").last().begin)
                assertTrue(k.kinds.keys.all { it <= last.number } && k.workingHours(last.number + 1) == null)
                last.number
            }
            seen[b.day] = sunday
        }
        val register = register(listOf(plain("walk"), made("seen", way("look", *of.toTypedArray()))), mapOf("look" to Deriving { b -> if (b.day >= D + 5) look(b); Amount(1.0) }), spells = spells)
        val rows = { i: Int -> listOf(Packed("phone.screen", D + i, true, RowCodec.write(listOf(Row((D + i) * DAY + HOUR, mapOf("on" to 1.0)))))) }
        val kept = Kept(mapOf(Side.WITH to (0..2).map { c -> chapter(c, 84, over = true, rows = rows, episodes = sleep, figures = { listOf(figure(it, 1.0)) }) }, Side.ALONE to emptyList()))
        assertEquals(emptyList<String>(), kept.night(register).trouble)
        assertEquals(79, seen.size)
        assertTrue(seen.all { (day, sunday) -> day - sunday in 1..7 })
        assertEquals("once for each week", seen.values.toSet().size, times)
    }

    @Test
    fun aPlaceOfWorkThatWasFoundLaterSaysNothingOfADay() {
        // There is work from the third chapter on. Before that an ordinary Monday counts as a working day, as it did at the time.
        val work = (0 until 20).map { Episode(Kind.STAY, (D + 60 + it) * DAY + 9 * HOUR, (D + 60 + it) * DAY + 17 * HOUR, 0.9, "1") }
        val monday = (30..40).first { Rhythms.weekday(D + it) == 0 }
        on(monday, listOf("walk"), episodes = work, roles = mapOf(1 to (Role.WORK to 0.9))) { b -> assertEquals(DayKind.WORK, b.kind) }.let { assertEquals(emptyList<String>(), it) }
        on(83, listOf("walk"), episodes = work, roles = mapOf(1 to (Role.WORK to 0.9))) { b -> assertNull(b.endOfWork) }.let { assertEquals(emptyList<String>(), it) }
        on(70, listOf("walk"), episodes = work, roles = mapOf(1 to (Role.WORK to 0.9))) { b -> assertEquals((D + 70) * DAY + 17 * HOUR, b.endOfWork) }.let { assertEquals(emptyList<String>(), it) }
    }

    // How sure it is

    @Test
    fun itIsAsSureAsTheMostDoubtfulThatItReadAndBearsItsMarks() {
        val figures = { i: Int ->
            listOf(figure(i, 1.0, marks = if (i == 3) setOf(Mark.THIN) else if (i == 20) setOf(Mark.SPARING) else emptySet(), sure = if (i == 3) 0.2 else if (i == 10) 0.6 else 0.9))
        }
        val register = register(listOf(plain("walk"), made("week", way("week", "walk")), made("doubt", way("doubt", "week"))), derivings + ("doubt" to Deriving { b -> b.value("week")?.let { Amount(it, sure = 0.5) } }))
        val week = Kept(listOf(chapter(0, 28, over = true, figures = figures))).apply { night(register) }.known(Side.WITH).run { figures("week") + figures("doubt") }.associateBy { it.measure to (it.day - D).toInt() }
        fun told(measure: String, i: Int) = week.getValue(measure to i).let { it.sure to it.marks }
        assertEquals(0.2 to setOf(Mark.THIN), told("week", 9))
        assertEquals("the third day isn't among the last seven any more", 0.6 to emptySet<Mark>(), told("week", 10))
        assertEquals(0.6 to emptySet<Mark>(), told("week", 16))
        assertEquals(0.9 to emptySet<Mark>(), told("week", 17))
        assertEquals(0.9 to setOf(Mark.SPARING), told("week", 20))
        assertEquals(0.5 to setOf(Mark.SPARING), told("doubt", 20))
        assertEquals(0.2 to setOf(Mark.THIN), told("doubt", 9))
    }

    @Test
    fun oneThatBreaksSaysSoAndStopsNobody() {
        val register = register(
            listOf(plain("walk"), made("breaks", way("breaks", "walk")), made("circles", way("circles", "walk")), made("week", way("week", "walk")), made("rests", way("rests", "breaks"))),
            derivings + mapOf("breaks" to Deriving { b -> if (b.day == D + 9) error("no idea") else Amount(1.0) }, "circles" to Deriving { Amount(round(1).toDouble()) }, "rests" to Deriving { b -> b.value("breaks")?.let { Amount(it) } }),
        )
        val kept = Kept(chapters(40))
        val trouble = kept.night(register).trouble
        assertEquals(2, trouble.size)
        assertTrue("$trouble", trouble.any { "the breaks" in it && "no idea" in it })
        assertEquals(setOf(9, 39), kept.values("breaks").filterValues { it == null }.keys)
        assertEquals(setOf(9, 39), kept.values("rests").filterValues { it == null }.keys)
        assertTrue(kept.values("circles").isEmpty())
        assertTrue(kept.values("week").values.any { it != null })
    }

    private fun round(n: Int): Int = round(n + 1) + 1

    // The two versions

    private val twice = mapOf("one" to Deriving { b -> b.value("eaten")?.let { Amount(it) } }, "two" to Deriving { b -> b.value("walk")?.let { Amount(it) } }, "twice" to Deriving { b -> b.value("full")?.let { Amount(2 * it) } })

    @Test
    fun aNumberWithTwoWaysHasTheSecondInTheVersionAlone() {
        val register = register(listOf(plain("walk"), plain("eaten", guna = true), made("full", way("one", "eaten") + ("guna" to true), way("two", "walk")), made("twice", way("twice", "full")), made("only", way("one", "eaten"))), twice)
        register.refused.none()
        assertEquals("what reads only what is entered is entered itself", setOf("eaten", "only"), register.measures.filter { it.guna }.map { it.id }.toSet())
        assertEquals(setOf("walk", "full", "twice"), register.on(Side.ALONE).measures.map { it.id }.toSet())
        val figures = { i: Int -> listOf(figure(i, 5.0), figure(i, 3.0.takeIf { i != 4 }, "eaten")) }
        val with = listOf(chapter(0, 28, over = true, figures = figures))
        val kept = Kept(mapOf(Side.WITH to with, Side.ALONE to with.map { it.without(setOf("eaten")) })).apply { night(register) }
        assertEquals(3.0 to 6.0, kept.values("full")[5] to kept.values("twice")[5])
        assertEquals("nothing was eaten, so the second way tells", 5.0 to 10.0, kept.values("full")[4] to kept.values("twice")[4])
        assertEquals(List(28) { 5.0 }, kept.values("full", Side.ALONE).values.toList())
        assertEquals(List(28) { 10.0 }, kept.values("twice", Side.ALONE).values.toList())
        assertEquals(setOf("by_two"), kept.known(Side.ALONE).figures("full").map { it.way }.toSet())
        assertEquals(emptyList<String>(), kept.told("only", Side.ALONE))
    }

    /** V3: with entries and without them the version alone says the same. */
    @Test
    fun entriesChangeNothingInTheVersionAlone() {
        val one = Invented(5_322, 45)
        val eaten = (1L..40L).map { i -> Page(1_000_000 + i, Entry.packed("guna.food", one.start + i * DAY, one.start + i * DAY, 0, 1, Json.obj("name" to "soup", "amount" to 2), "food/$i")) }
        val told = object : Book by one {
            override fun read(stream: String, from: Long, to: Long) = if (stream == "guna.food") eaten.filter { it.t0 in from..to } else one.read(stream, from, to)
        }
        val derivings = mapOf(
            "meals" to Deriving { b -> b.rows("guna.food")?.let { Amount(it.size.toDouble()) } }, "looks" to Deriving { b -> b.rows("looks")?.let { Amount(it.size.toDouble()) } },
            "sum" to Deriving { b -> b.value("full")?.let { now -> Amount(now + (b.rows("big")?.size ?: 0)) } },
        )
        val listings = mapOf(
            "big" to Listing(setOf("rows:looks")) { b -> b.rows("looks").orEmpty().take(1).map { Row(it.at) } },
            "fed" to Listing(setOf("rows:guna.food")) { b -> b.rows("guna.food").orEmpty() },
        )
        val register = register(
            listOf(made("full", way("meals", "rows:guna.food"), way("looks", "rows:looks")), made("sum", way("sum", "full", "rows:big")), made("fed", way("meals", "rows:guna.food"))), derivings,
            listOf(method("reads", emptyList(), listOf("rows:fed"))), listings,
        )
        register.refused.none()
        val without = Kept.of(one, register = register)
        val with = Kept.of(one, told, register)
        for (name in listOf("full", "sum")) assertEquals(name, without.told(name, Side.ALONE), with.told(name, Side.ALONE))
        assertEquals(without.listed("big", Side.ALONE), with.listed("big", Side.ALONE))
        assertTrue(with.values("sum", Side.ALONE).values.filterNotNull().size > 30)
        assertNotEquals(with.told("sum"), with.told("sum", Side.ALONE))
        assertEquals(setOf("by_looks"), with.known(Side.ALONE).figures("full").mapNotNull { it.way }.toSet())
        assertTrue(with.listed("fed").isNotEmpty())
        assertEquals("the version alone doesn't know what was listed out of it", emptyMap<Long, Any>(), with.listed("fed", Side.ALONE))
        assertNull(register.on(Side.ALONE).measure("fed"))
    }

    private companion object {
        /** The chapters of the same 400 days, each of them once. */
        val FIRST by lazy { DerivedTest().chapters().associateBy { it.number } }
    }
}
