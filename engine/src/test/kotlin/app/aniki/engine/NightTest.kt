package app.aniki.engine

import app.aniki.core.Json
import app.aniki.engine.six.Pieces
import app.aniki.engine.six.Running
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val HOUR = 3_600_000L
private const val DAY = 24 * HOUR

/** E6, E7, E18, E19 and V4. */
class NightTest {
    private fun entry(id: String, compute: String, days: Int = 5, reads: List<Any> = listOf("numbers")) =
        mapOf("id" to id, "title" to id, "question" to "?", "reads" to reads, "compute" to compute, "view" to "day", "days" to days, "expects" to "something", "origin" to "a test")

    private fun measure(id: String) = mapOf("id" to id, "title" to id, "unit" to "1", "high" to "much of it", "low" to "little of it", "ways" to listOf(mapOf("id" to "watch", "title" to "the watch", "from" to "steps", "take" to "sum", "seen" to listOf("phone"))))
    private fun register(vararg entries: Map<String, Any?>, computes: Set<String>) =
        Register.of(mapOf("mind" to Json.write(mapOf("measures" to listOf(measure("numbers"), measure("others")), "methods" to entries.toList()))), computes).also { assertEquals(emptyList<Refused>(), it.refused) }

    private fun kept(vararg days: Pair<String, Int>) =
        Kept(listOf(Chapter(1, 0, 1, true, figures = days.flatMap { (name, n) -> figures(List(n) { it.toDouble() }).map { Figure(name, it.day, it.value, it.way, it.share, it.seen) } })))

    private val mean = Computation { w -> mapOf("mean" to w.first.map { it.value!! }.average()) }

    @Test
    fun oneThatBreaksDoesNotStopTheOthers() {
        val computes = mapOf("mean" to mean, "breaks" to Computation { error("no idea") }, "circles" to Computation { round(1); emptyMap() }, "greedy" to Computation { throw OutOfMemoryError("no room") })
        val kept = kept("numbers" to 10)
        assertEquals(0, Night(register(entry("a", "breaks"), entry("b", "circles"), entry("d", "greedy"), entry("c", "mean"), computes = computes.keys), kept, computes).work())
        assertEquals(Standing.BROKE to "no idea", kept.result("a").let { it.standing to it.trouble })
        assertEquals(Standing.BROKE, kept.result("b").standing)
        assertEquals(Standing.BROKE, kept.result("d").standing)
        assertEquals(4.5, kept.result("c").says["mean"])
    }

    private fun round(n: Int): Int = round(n + 1) + 1

    @Test
    fun aMethodRunsOrSaysWhatItWaitsFor() {
        val computes = mapOf("mean" to mean, "picky" to Computation { throw NotYet(3) })
        val kept = kept("numbers" to 10)
        Night(register(entry("runs", "mean"), entry("waits", "mean", days = 14), entry("lacks", "mean", reads = listOf("others")), entry("second", "mean", reads = listOf(listOf("others", "numbers"))), entry("picky", "picky"), computes = computes.keys), kept, computes).work()
        kept.result("runs").run {
            assertEquals(listOf(Standing.RUNS, 1, 20_000L, 20_009L, mapOf("numbers" to mapOf("watch" to 10))), listOf(standing, version, from, to, used))
        }
        assertEquals(Standing.WAITS to 4, kept.result("waits").let { it.standing to it.more })
        assertEquals(Standing.LACKS to listOf("others"), kept.result("lacks").let { it.standing to it.lacks })
        assertEquals("the second best stands in", Standing.RUNS, kept.result("second").standing)
        assertEquals(Standing.WAITS to 3, kept.result("picky").let { it.standing to it.more })
    }

    /** A method can rest on something else than daily numbers. It is asked at once, and says itself what it lacks. */
    @Test
    fun oneWithoutNumbersRunsWaitsOrLacksSomething() {
        val computes = mapOf(
            "counts" to Computation { w -> w.over(w.today - 6, w.today); mapOf("today" to w.today, "sure" to w.sure) },
            "waits" to Computation { throw NotYet(3) },
            "lacks" to Computation { throw Lacking(listOf("the usual looks")) },
        )
        fun of(compute: String) = entry(compute, compute, days = 5, reads = emptyList()) + ("of" to listOf("rows:looks"))
        val days = List(10) { Day(20_000L + it, 0, 1, true) }
        val kept = Kept(listOf(Chapter(1, 0, 1, true, days = days, rows = listOf(Packed("looks", 20_001L, true, RowCodec.write(listOf(Row(1))))))))
        assertEquals(0, Night(register(of("counts"), of("waits"), of("lacks"), computes = computes.keys), kept, computes).work())
        kept.result("counts").run { assertEquals(listOf(Standing.RUNS, 20_003L, 20_009L, emptyMap<String, Any>(), mapOf("today" to 20_009L, "sure" to 1.0)), listOf(standing, from, to, used, says)) }
        assertEquals(Standing.WAITS to 3, kept.result("waits").let { it.standing to it.more })
        assertEquals(Standing.LACKS to listOf("the usual looks"), kept.result("lacks").let { it.standing to it.lacks })
    }

    @Test
    fun whatIsGunasRunsInOneVersionOnly() {
        val computes = mapOf("mean" to mean)
        val register = register(entry("told", "mean") + ("guna" to true), entry("noticed", "mean"), computes = computes.keys)
        val kept = kept("numbers" to 10)
        val night = Night(register, kept, computes)
        assertEquals(0, night.work())
        assertEquals(setOf("told" to Side.WITH, "noticed" to Side.WITH, "noticed" to Side.ALONE), kept.results.keys)
        assertEquals(listOf("noticed"), night.current(Side.ALONE).map { it.id })
        assertEquals(listOf("told", "noticed"), night.current(Side.WITH).map { it.id })
    }

    @Test
    fun onlyWhatIsDueRunsAndTheRestGoesOnTheNextNight() {
        val ran = ArrayList<String>()
        val computes = mapOf("noted" to Computation { ran += it.method.id; emptyMap() })
        val register = register(entry("a", "noted"), entry("b", "noted"), entry("c", "noted"), computes = computes.keys)
        val kept = kept("numbers" to 10)
        var time = 2
        assertEquals("two of six are done", 4, Night(register, kept, computes).work { time-- > 0 })
        assertEquals(0, Night(register, kept, computes).work())
        assertEquals("each once for each version", listOf("a", "a", "b", "b", "c", "c"), ran.sorted())
        assertEquals(0, Night(register, kept, computes).work())
        assertEquals("nothing has changed", 6, ran.size)
        kept.state++
        Night(register, kept, computes).work()
        assertEquals(12, ran.size)
        // An entry that was changed is worked out again, and one that is gone leaves nothing behind.
        Night(register(entry("a", "noted", days = 6), entry("b", "noted"), computes = computes.keys), kept, computes).work()
        assertEquals(14, ran.size)
        assertEquals(setOf("a", "b"), kept.results.keys.map { it.first }.toSet())
    }

    /** V9: what was called wrong goes first, with what the owner enters. The version alone keeps its order and its results. */
    @Test
    fun whatWasCalledWrongGoesFirst() {
        val ran = ArrayList<String>()
        val computes = mapOf("noted" to Computation { ran += it.method.id; mapOf("mean" to it.first.map { f -> f.value!! }.average()) })
        val register = register(entry("a", "noted"), entry("b", "noted"), entry("c", "noted"), computes = computes.keys)
        fun night(first: Set<String>): Pair<List<String>, List<String>> {
            val kept = kept("numbers" to 10)
            val order = ArrayList<String>()
            val noting = object : Results by kept {
                override fun begin(method: String, side: Side) {
                    order += "$side $method"
                    kept.begin(method, side)
                }
            }
            Night(register, noting, computes, first = first).work()
            // The next night, with something new, takes them by how long they waited.
            kept.state++
            Night(register, noting, computes, first = first).work()
            return order to register.methods.map { m -> kept.results.getValue(m.id to Side.ALONE).says.toString() }
        }
        val (plain, alone) = night(emptySet())
        val (order, same) = night(setOf("c"))
        assertEquals("WITH c", order.first())
        assertEquals("WITH c", order[6])
        assertEquals(plain.filter { it != "WITH c" }, order.filter { it != "WITH c" })
        assertEquals(plain.filter { "ALONE" in it }, order.filter { "ALONE" in it })
        assertEquals(alone, same)
    }

    /** One that takes for ever gets its turn, but not before all others had theirs. */
    @Test
    fun aSlowOneHoldsNobodyUp() {
        val ran = ArrayList<String>()
        var time = 0
        val computes = mapOf("noted" to Computation { ran += it.method.id; emptyMap() }, "slow" to Computation { w -> while (true) { time--; w.go() }; @Suppress("UNREACHABLE_CODE") emptyMap() })
        val register = register(entry("a", "slow"), entry("b", "noted"), entry("c", "noted"), computes = computes.keys)
        val kept = kept("numbers" to 10)
        repeat(3) {
            time = 100
            Night(register, kept, computes).work { time > 0 }
        }
        assertEquals(listOf("b", "b", "c", "c"), ran.sorted())
        assertNull("it has no result, and isn't called broken", kept.results["a" to Side.WITH])
    }

    /** E6: a method and what it measures are added with nothing but an entry. */
    @Test
    fun anEntryIsAllThatANewMethodNeeds() {
        val one = Invented(611, 40)
        val light = """{ "measures": [ { "id": "brightest", "title": "Brightest light", "unit": "lux", "high": "much of it", "low": "little of it", "ways": [
            { "id": "phone", "title": "light on the phone", "from": "series", "stream": "phone.light", "field": "light", "during": "awake", "take": "high", "seen": [ { "source": "light" } ] } ] } ],
            "methods": [ { "id": "usual_light", "title": "Light", "question": "How bright are your days?", "reads": ["brightest"], "compute": "usual", "view": "day", "days": 14, "expects": "the same", "origin": "a test" } ] }"""
        val result = Kept.of(one, register = Register.of(mapOf("mind" to light))).result("usual_light")
        assertEquals(Standing.RUNS, result.standing)
        assertTrue("${result.says}", result.says["middle"] as Double > 0)
    }

    /**
     * V4. Everything that can be entered is entered: conversations, words of the owner's, something from Guna. Then it is
     * taken out and everything is worked out anew. The version alone may not differ in a single digit.
     */
    @Test
    fun theVersionAloneKnowsNothingOfWhatIsEntered() {
        val one = Invented(612, 60, Invented.Habit.SHIFTS)
        val night = Chronicle(one, one.start).let { c -> (Chronicle.number(one.start)..Chronicle.number(one.end - 1)).flatMap { c.write(it, one.end).episodes } }.first { it.kind == Kind.SLEEP && it.from > one.start + 20 * DAY && it.length > 5 * HOUR }
        val said = ArrayList<Invented.Said>()
        for (d in 1 until 60) {
            val t = one.start + d * DAY + 13 * HOUR
            said += Invented.Said("guna.sleep", t, t, "payload" to mapOf("hours" to 3 + d % 5), key = "night $d@1")
            said += Invented.Said("file.chat", t, t, "with" to "Someone", "own" to (d % 2 == 0), key = "line $d")
        }
        said += Invented.Said("said.wrong", one.end - HOUR, one.end - HOUR, "kind" to "SLEEP", "from" to night.from, "wrong" to true)
        said += Invented.Said("said.mark", night.to, night.to, "word" to "slept badly")
        // One measure trusts what was entered most, so the two versions differ where they should.
        val diary = Register.of(
            mapOf(
                "common" to Register::class.java.getResource("/register/common.json")!!.readText(), "sleep" to Register::class.java.getResource("/register/sleep.json")!!.readText(),
                "mind" to """{ "measures": [ { "id": "told_sleep", "title": "Sleep as told", "unit": "hours", "high": "much of it", "low": "little of it", "ways": [
                    { "id": "diary", "title": "what you entered", "from": "entries", "stream": "guna.sleep", "field": "hours", "take": "last", "seen": ["value"] },
                    { "id": "watch", "title": "the night", "from": "episodes", "kind": "sleep", "during": "night", "take": "sum", "field": "asleep_min", "times": 0.0167, "seen": ["phone"] } ] } ],
                    "methods": [ { "id": "told", "title": "As told", "question": "?", "reads": ["told_sleep"], "compute": "usual", "view": "day", "days": 14, "expects": "the same", "origin": "a test" } ] }""",
            ),
        )
        assertEquals(emptyList<Refused>(), diary.refused)
        fun told(kept: Kept, side: Side): List<String> = kept.chapters.getValue(side).flatMap { c -> listOf("${c.number} ${c.from} ${c.to} ${c.days.map { it.number to it.from }} ${c.episodes} ${c.roles} ${c.names}") + c.figures.map { "$it" } + c.bonds.map { "${it.tie} ${it.name} ${it.days.size}" } } +
            diary.methods.map { m -> kept.result(m.id, side).run { "$method $standing $says $from $to $used" } }
        // The invented people write to each other in a chat, but nobody has added a file of it yet.
        val with = Kept.of(one, one.with(*said.toTypedArray()), diary)
        val without = Kept.of(one, one, diary)
        assertEquals(told(without, Side.ALONE), told(with, Side.ALONE))
        assertEquals("with nothing entered both are the same", told(without, Side.ALONE), told(without, Side.WITH))
        val a = told(with, Side.ALONE)
        val b = told(with, Side.WITH)
        assertTrue("what was entered does count in the other", a != b && b.any { "diary" in it } && a.none { "diary" in it })
        val day = with.chapters.getValue(Side.ALONE).flatMap { it.figures }.first { it.measure == "sleep_hours" && it.valid && it.day == Math.floorDiv(night.to + one.zone(night.to) * 60_000L, DAY) }.day
        assertTrue("a night that was called wrong counts for nothing", with.chapters.getValue(Side.WITH).flatMap { it.figures }.none { it.measure == "sleep_hours" && it.day == day && it.valid })
    }

    /** A watch that was put away in spring says nothing of this week, and what stands in for it is heard. */
    @Test
    fun whatHasGoneSilentGivesWay() {
        val r = java.util.Random(614)
        fun some(name: String, n: Int, first: Int = 0) = List(n) { Figure(name, 20_000L + first + it, 55 + r.nextGaussian(), "one", 1.0, emptyMap()) }
        fun night(vararg figures: List<Figure>) = Kept(
            listOf(Chapter(1, 0, 1, true, days = List(200) { Day(20_000L + it, (20_000L + it) * DAY, (20_001L + it) * DAY, true) }, zones = mapOf(0L to 0), figures = figures.toList().flatten())),
        ).also { Night(Register.own, it).work() }
        val put = night(some("night_pulse", 100))
        assertEquals("what was before still counts, and this week has to be seen", Standing.WAITS to 3, put.result("pulse_lately").let { it.standing to it.more })
        assertEquals("no advice from last spring", Standing.WAITS, put.result("pulse_raised").standing)
        assertEquals(setOf("resting_pulse"), night(some("night_pulse", 100), some("resting_pulse", 100, 100)).result("pulse_lately").used.keys)
        val both = night(some("night_pulse", 197), some("resting_pulse", 200))
        assertEquals("some days without it are no silence", setOf("night_pulse"), both.result("pulse_lately").used.keys)
    }

    /**
     * E19: five years of days, with a hundred times at the phone in each and an episode of every other kind in every
     * hour, and the last year once more without each source. A phone is some ten times slower than what runs the tests,
     * so a night in six seconds here is one in a minute there.
     */
    @Test
    fun fiveYearsAreNotTooMany() = fiveYears(Register.own)

    @Test
    fun fiveYearsAreNotTooManyWithTwentyWorkedNumbers() {
        fun text(path: String) = Register::class.java.getResourceAsStream("/register/$path")?.use { it.readBytes().toString(Charsets.UTF_8) }
        val ids = (1..20).map { "invented_$it" }
        val more = ids.joinToString(",", """{"chapter":"tools","measures":[""", "]}") {
            """{"id":"$it","title":"Number $it","unit":"number","idea":"1.1","high":"much","low":"little","ways":[{"id":"worked","title":"worked out","from":"worked","by":"$it","seen":["value"]}]}"""
        }
        val files = Register.CHAPTERS.keys.mapNotNull { name -> text("$name.json")?.let { name to it } }.toMap()
        val six = text("six/${Register.SIX}")!!.lines().filter { it.isNotBlank() }.associateWith { text("six/$it")!! } + ("invented.json" to more)
        val old = text("old/${Register.OLD}").orEmpty().lines().filter { it.isNotBlank() }.associateWith { text("old/$it")!! }
        val register = Register.of(files, old = old, six = six, workings = Pieces.workings + ids.associateWith { Reading(setOf("phone.notices")) { null } })
        assertEquals(Register.own.measures.size + 20, register.measures.size)
        fiveYears(register)
    }

    // Old versions (E34)

    /** What it computes lies in the middle of what comes, or beside it. */
    private val guesses = mapOf("fair" to guess(0.0), "as_fair" to guess(0.0), "beside" to guess(1.5))
    private fun guess(off: Double) = Computation { w ->
        val (middle, spread) = w.first.map { it.value!! }.let { all -> all.average().let { m -> m to kotlin.math.sqrt(all.sumOf { (it - m) * (it - m) } / all.size) } }
        mapOf(Next.KEY to listOf(Next.range("numbers", middle + (off - 1.28) * spread, middle + (off + 1.28) * spread)))
    }

    private fun guessing(compute: String, version: Int, view: String = "day") = entry("guess", compute, days = 14) + mapOf("version" to version, "foretells" to listOf("numbers"), "view" to view)

    private fun replaced(now: Map<String, Any?>, vararg old: Map<String, Any?>) = Register.of(
        mapOf("mind" to Json.write(mapOf("measures" to listOf(measure("numbers"), measure("others")), "methods" to listOf(now)))), guesses.keys,
        old.associate { "${it["id"]}@${it["version"]}.json" to Json.write(it + ("chapter" to "mind")) },
    ).also { assertEquals(emptyList<Refused>(), it.refused) }

    /** One day after the other of somebody invented: each night works, and writes down what it expects of the next date. */
    private inner class Life(seed: Long, private val view: String = Forecasts.DAY, private val computes: Map<String, Computation> = guesses, private val time: () -> (() -> Boolean) = { { true } }) {
        private val random = java.util.Random(seed)
        private val values = ArrayList<Double?>()
        val rows = ArrayList<NightForecasts>()
        val kept = Kept(emptyList())
        var contests = Forecasts.Contests(emptyMap(), emptyMap())
            private set
        val today get() = 20_000L + values.size - 1

        fun day(register: Register, silent: Boolean = false) {
            values += if (silent) null else 50 + 10 * random.nextGaussian()
            val days = values.indices.map { Day(20_000L + it, (20_000L + it) * DAY, (20_001L + it) * DAY, true) }
            val some = figures(values).map { Figure("numbers", it.day, it.value, it.way, it.share, it.seen) }
            kept.chapters = Side.entries.associateWith { listOf(Chapter(1, days.first().from, days.last().to, true, days = days, figures = some)) }
            val leading = contests.outcomes.entries.groupBy({ it.key.side }, { it.value.leader.run { Triple(method, version, choice) } }).mapValues { it.value.toSet() }
            val next = today + 1
            // What is said of a week is written once a week.
            val due = view == Forecasts.DAY || rows.isEmpty() || next - rows.last().from >= 7
            val night = Night(register, kept, computes, leading = leading, weekly = if (due) Side.entries.toSet() else emptySet())
            night.work(time())
            if (due) night.forecasts(Side.WITH, view, { kept.named(Side.WITH, it) }, { some }).takeIf { it.isNotEmpty() }?.let { rows += NightForecasts.of(Side.WITH, view, next, if (view == Forecasts.DAY) next else next + 6, it) }
            if (values.size % 7 == 0) contests = Forecasts.contests(rows, register, { _, _ -> some }, { _, day -> day <= today })
        }

        fun written(version: Int) = rows.filter { night -> night.all.any { it.version == version } }.map { it.from - 1 }
        val versions get() = contests.outcomes.values.single().let { o -> o.leader.version to o.changes.map { it.from.version to it.to.version } }
    }

    @Test
    fun anOldVersionThatDidBetterTakesTheLeadBack() {
        val register = replaced(guessing("beside", 2), guessing("fair", 1))
        for (seed in 1L..5L) {
            val life = Life(seed)
            repeat(365) { life.day(register) }
            assertEquals("version 2 began, and lost it within the year", 1 to listOf(2 to 1), life.versions)
            val (change) = life.contests.outcomes.values.single().changes
            assertTrue("$change", change.days >= Forecasts.DAYS_TO_LEAD)
            assertEquals(mapOf((Side.WITH to "guess") to 1), life.contests.versions)

            // Once a week on its own day, and every night as soon as it leads.
            val nights = life.written(1)
            val (before, after) = nights.partition { it <= change.date - 7 }
            val own = Turns.of("guess", 1)
            assertTrue("$before", before.drop(1).all { Math.floorMod(it, 7L).toInt() == own } && before.size in 25..53)
            assertTrue(after.drop(14).zipWithNext().all { (a, b) -> b == a + 1 })
            assertEquals("the present one writes every night", 365 - 13, life.written(2).size)
            assertEquals(1, life.kept.named(Side.WITH, Forecasts.ALL).getValue("guess@1").version)
            assertEquals(2, life.kept.result("guess").version)
        }
    }

    /** E36: a new version leads only once it has done better on 28 dates, and so never if it is worse. */
    @Test
    fun aNewVersionHasToEarnTheLead() {
        val before = replaced(guessing("fair", 1))
        for ((compute, leads) in listOf("beside" to 1, "as_fair" to 1)) {
            val life = Life(6)
            repeat(60) { life.day(before) }
            assertEquals(1 to emptyList<Any>(), life.versions)
            val register = replaced(guessing(compute, 2), guessing("fair", 1))
            repeat(200) { life.day(register) }
            assertEquals(compute, leads to emptyList<Any>(), life.versions)
        }
        val worse = Life(7)
        repeat(60) { worse.day(replaced(guessing("beside", 1))) }
        repeat(200) { worse.day(replaced(guessing("fair", 2), guessing("beside", 1))) }
        assertEquals(2 to listOf(1 to 2), worse.versions)
        assertEquals("the one of now is no old version", emptyMap<Any, Any>(), worse.contests.versions)
        assertEquals("and the one before it has its turn once a week again", 7L, worse.written(1).takeLast(2).let { (a, b) -> b - a })
    }

    /** A week is foretold by all on the same night, or they could never be held against each other. */
    @Test
    fun anOldVersionForetellsTheSameWeeks() {
        val life = Life(9, Forecasts.WEEK)
        val register = replaced(guessing("beside", 2, "week"), guessing("fair", 1, "week"))
        repeat(500) { life.day(register) }
        assertTrue(life.written(2).size > 60)
        assertEquals(life.written(2), life.written(1))
        assertEquals(1, life.versions.first)
    }

    /** One that uses up every night keeps neither a leader nor an old version from its turn. */
    @Test
    fun oneThatNeverEndsKeepsNoOldVersionFromItsTurn() {
        var left = 0
        val computes = guesses + ("endless" to Computation { w ->
            left = 0
            w.go()
            emptyMap()
        })
        val register = Register.of(
            mapOf("mind" to Json.write(mapOf("measures" to listOf(measure("numbers"), measure("others")), "methods" to listOf(guessing("beside", 2), entry("endless", "endless"))))), computes.keys,
            mapOf("guess@1.json" to Json.write(guessing("fair", 1) + ("chapter" to "mind"))),
        )
        assertEquals(emptyList<Refused>(), register.refused)
        val life = Life(10, computes = computes) { left = 1_000; { left-- > 0 } }
        // Each has its turn every other night or so, and only the nights count on which both had it.
        repeat(700) { life.day(register) }
        assertEquals(1 to listOf(2 to 1), life.versions)
        assertTrue("${life.written(1).takeLast(40)}", life.written(1).takeLast(40).let { it.last() - it.first() } < 120)
    }

    @Test
    fun aTurnFallsOnADayThatCounts() {
        fun method(on: String?) = replaced(guessing("fair", 1) + ("with" to if (on == null) emptyMap() else mapOf("on" to on))).methods.single()
        fun turn(on: String?) = Turns.last(method(on), 20_000).also { assertTrue(it in 19_994L..20_000L) }
        assertEquals(Turns.of("guess", 1), Math.floorMod(turn(null), 7L).toInt())
        assertTrue("before a day of the weekend", Rhythms.weekday(turn("weekends") + 1) >= 5)
        assertTrue(Rhythms.weekday(turn("weekdays") + 1) < 5)
        assertEquals("of 700 methods each day has its part", true, (0 until 700).groupingBy { Turns.of("m$it", 1) }.eachCount().let { all -> all.size == 7 && all.values.all { it in 70..130 } })
    }

    /** Whoever has nothing new to go by says nothing, and begins again by itself. */
    @Test
    fun aSourceThatFellSilentWritesNoMoreRows() {
        val register = replaced(guessing("fair", 1))
        val life = Life(8)
        repeat(50) { life.day(register) }
        val last = life.today
        repeat(60) { life.day(register, silent = true) }
        assertEquals("for 28 days it may be away", last + 27, life.written(1).last())
        life.day(register)
        assertEquals(life.today, life.written(1).last())
    }

    /** The same for one that goes by single readings. Days on which somebody listened in vain aren't silent. */
    @Test
    fun aSourceOfRowsThatFellSilentWritesNoMoreRows() {
        val computes = mapOf("rows" to Computation { w -> w.over(w.today - 59, w.today); mapOf(Next.KEY to listOf(Next.range("numbers", 1.0, 5.0))) })
        val register = register(entry("rows", "rows", reads = emptyList()) + mapOf("of" to listOf("rows:phone.screen"), "foretells" to listOf("numbers")), computes = computes.keys)
        for ((ago, writes) in listOf(27 to true, 28 to false)) {
            val days = List(60) { Day(20_000L + it, (20_000L + it) * DAY, (20_001L + it) * DAY, true) }
            val some = figures(List(60) { 3.0 + it % 3 }).map { Figure("numbers", it.day, it.value, it.way, it.share, it.seen) }
            val rows = days.dropLast(ago).map { Packed("phone.screen", it.number, true, RowCodec.write(if (it.number < 20_010) listOf(Row(it.from)) else emptyList())) }
            val kept = Kept(listOf(Chapter(1, 0, days.last().to, true, days = days, figures = some, rows = rows)))
            val night = Night(register, kept, computes).also { it.work() }
            assertEquals("$ago", writes, night.forecasts(Side.WITH, Forecasts.DAY, { kept.named(Side.WITH, it) }, { some }).isNotEmpty())
        }
    }

    /** Five years of somebody who is measured all day long, and as many days [more]. */
    private fun years(register: Register, more: Int = 0): List<Chapter> {
        val r = java.util.Random(613)
        val dates = 20_000L until 20_000L + 5 * 365 + more
        return listOf(Chapter(
            1, 0, 1, true, days = dates.map { Day(it, it * DAY + 7 * HOUR, (it + 1) * DAY + 7 * HOUR, true) }, zones = mapOf(0L to 0),
            episodes = dates.flatMap { d ->
                (0 until 24).flatMap { h -> (Kind.entries - Kind.SESSION).map { Episode(it, d * DAY + h * HOUR, d * DAY + h * HOUR + HOUR / 4, 0.9, "1") } } +
                    (0 until 100).map { Episode(Kind.SESSION, d * DAY + it * DAY / 100, d * DAY + it * DAY / 100 + 30_000 * (1 + it % 4), 0.9, "1") }
            }.sortedBy { it.from },
            figures = register.measures.flatMap { m -> figures(List(5 * 365 + more) { 7 + r.nextGaussian() }).map { Figure(m.id, it.day, it.value, m.ways.first().id, it.share, it.seen) } },
        ))
    }

    private fun kept(register: Register, years: List<Chapter>): Kept {
        val last = years.single().days.last().number
        val less = Chapter(1, 0, 1, true, figures = years.single().figures.filter { it.day > last - Less.CHAPTERS * 28 }.map { Figure(it.measure, it.day, it.value!! + 0.1, it.way, it.share, it.seen) })
        return Kept(Side.entries.associateWith { years }, Less.sources(register.measures)) { _, _ -> listOf(less) }
    }

    /** The processor time of this thread's own work in seconds, so a machine that is busy with something else makes no difference. */
    private fun timed(what: () -> Unit): Double {
        val clock = java.lang.management.ManagementFactory.getThreadMXBean()
        val began = clock.currentThreadCpuTime
        what()
        return (clock.currentThreadCpuTime - began) / 1e9
    }

    private fun fiveYears(register: Register) {
        val years = kept(register, years(register))
        val seconds = timed {
            repeat(3) {
                years.state++
                assertEquals(0, Night(register, years).work())
            }
        }
        println("three nights' work took %.1f s".format(seconds))
        // Fifteen minutes on the phone are ninety seconds here, and the phone has other work in them.
        assertTrue("$seconds", seconds < 3 * 30)
        // Some wait: nobody misses a walk or a night in these years.
        assertEquals(emptyList<String>(), years.results.values.filter { it.standing != Standing.RUNS && it.standing != Standing.WAITS }.map { "${it.method}: ${it.trouble}" })
        assertTrue("most have something to say", years.results.values.count { it.standing == Standing.RUNS } > years.results.size * 2 / 3)
    }

    // Everything within a night

    private fun days(n: Int) = List(n) { Day(20_000L + it, (20_000L + it) * DAY, (20_001L + it) * DAY, true) }

    /** What was there after so many days. */
    private fun Kept.after(n: Int) {
        chapters = Side.entries.associateWith { listOf(Chapter(1, 20_000 * DAY, (20_000L + n) * DAY, true, days = days(n), figures = figures(List(n) { 50.0 + it % 5 }).map { Figure("numbers", it.day, it.value, it.way, it.share, it.seen) })) }
    }

    /** What is worked out once a month, and what is fitted once a month and told anew every night. */
    @Test
    fun whatRunsOnceAMonthRunsOnTheFirstAndTheTwentyNinthNight() {
        val ran = ArrayList<Pair<String, Int>>()
        var night = 0
        val computes = mapOf(
            "seldom" to Computation { ran += "seldom" to night; mapOf("mean" to 1.0) },
            "waits" to Computation { ran += "waits" to night; throw NotYet(3) },
            "fitted" to Computation { w ->
                val fit = w.fit { ran += "fit" to night; mapOf("middle" to w.first.map { it.value!! }.average(), "of" to listOf(1, 2)) }
                ran += "fitted" to night
                mapOf("at" to w.today, Next.KEY to listOf(Next.range("numbers", (fit.getValue("middle") as Number).toDouble() - 1, (fit.getValue("middle") as Number).toDouble() + 1)))
            },
        )
        val tools = mapOf("counter" to Running { known, _ -> ran += "counter" to night; mapOf("days" to known.days.size) })
        val register = Register.of(
            mapOf("mind" to Json.write(mapOf("measures" to listOf(measure("numbers")), "methods" to listOf(entry("seldom", "seldom") + ("every" to 28), entry("waits", "waits") + ("every" to 28), entry("fitted", "fitted") + mapOf("every" to 28, "foretells" to listOf("numbers")), entry("heavy", "fitted") + mapOf("heavy" to true, "foretells" to listOf("numbers")))))),
            computes.keys, six = mapOf("t.json" to Json.write(mapOf("chapter" to "tools", "tools" to listOf(mapOf("id" to "counter", "title" to "Counter", "idea" to "1.1", "every" to 28))))), running = tools.keys,
        )
        assertEquals(emptyList<Refused>(), register.refused)
        val kept = Kept(emptyList())
        for (n in 1..60) {
            night = n
            kept.after(20 + n)
            assertEquals(0, Night(register, kept, computes, tools = tools).work())
            assertEquals("the last result stands", 1.0, kept.result("seldom").says["mean"])
            assertEquals(20_019L + n, kept.result("fitted").says["at"])
            assertEquals(20 + n - (n - 1) % 28, kept.known(Side.WITH).let { (kept.last("counter@tool", Side.WITH)!!.says["days"] as Number).toInt() })
        }
        fun nights(what: String) = ran.filter { it.first == what }.map { it.second }
        assertEquals(listOf(1, 1, 29, 29, 57, 57), nights("seldom"))
        assertEquals(listOf(1, 1, 29, 29, 57, 57), nights("counter"))
        assertEquals("what isn't there yet is asked for every night", (1..60).flatMap { listOf(it, it) }, nights("waits"))
        assertEquals("two methods on two sides, every night", 240, nights("fitted").size)
        // Of the two, one is fitted once a month, and the heavy one once a week.
        assertEquals((listOf(1, 29, 57) + (1..60 step 7)).sorted().flatMap { listOf(it, it) }, nights("fit"))
        // A changed entry doesn't wait.
        night = 61
        val changed = register(entry("seldom", "seldom", days = 6) + ("every" to 28), computes = computes.keys)
        Night(changed, kept, computes).work()
        assertEquals(listOf(61, 61), nights("seldom").takeLast(2))
    }

    /** A method may ask what a tool said that runs by itself. */
    @Test
    fun aMethodReadsWhatAToolSaid() {
        val tools = mapOf("counter" to Running { known, _ -> mapOf("days" to known.days.size) }, "broken" to Running { _, _ -> error("no") })
        val computes = mapOf("asks" to Computation { w -> mapOf("days" to w.known.kept("counter")?.get("days"), "broken" to w.known.kept("broken")?.size) })
        fun tool(id: String) = mapOf("id" to id, "title" to id, "idea" to "1.1", "every" to 7)
        val register = Register.of(
            mapOf("mind" to Json.write(mapOf("measures" to listOf(measure("numbers")), "methods" to listOf(entry("asks", "asks"))))), computes.keys,
            six = mapOf("t.json" to Json.write(mapOf("chapter" to "tools", "tools" to listOf(tool("counter"), tool("broken"), tool("nobody"))))), running = tools.keys,
        )
        assertEquals(listOf("nobody"), register.refused.map { it.id })
        val kept = Kept(emptyList()).also { it.after(20) }
        assertEquals(0, Night(register, kept, computes, tools = tools).work())
        assertEquals(mapOf("days" to 20, "broken" to 0), kept.result("asks").says)
        assertEquals(Standing.BROKE, kept.last("broken@tool", Side.WITH)!!.standing)
    }

    /** E35: each method, each old version and each choice of days writes something in each week. */
    @Test
    fun eachWayHasARowInEachOfTenWeeks() {
        val method = mapOf("id" to "most_days", "title" to "Most days", "question" to "?", "reads" to listOf("numbers"), "compute" to "tendency", "view" to "day", "days" to 14, "expects" to "something", "origin" to "a test", "with" to mapOf("below" to 52, "yes" to "yes", "no" to "no"))
        val others = (1..20).map { method + mapOf("id" to "most_days_$it", "with" to mapOf("below" to 50 + it / 10.0, "yes" to "yes", "no" to "no")) }
        val register = Register.of(
            mapOf("mind" to Json.write(mapOf("measures" to listOf(measure("numbers")), "methods" to others + (method + ("version" to 2))))), Computations.all.keys,
            mapOf("most_days@1.json" to Json.write(method + mapOf("chapter" to "mind", "expects" to "something else"))),
        )
        assertEquals(emptyList<Refused>(), register.refused)
        val kept = Kept(emptyList())
        val written = HashMap<List<Any?>, MutableSet<Int>>()
        for (n in 0 until 77) {
            kept.after(200 + n)
            val night = Night(register, kept, leading = mapOf(Side.WITH to setOf(Triple("most_days", 2, Forecasts.LAST28))), weekly = if (n % 7 == 3) Side.entries.toSet() else emptySet())
            assertEquals(0, night.work())
            val all = kept.known(Side.WITH).figures("numbers")
            for (view in listOf(Forecasts.DAY, Forecasts.WEEK)) if (view == Forecasts.DAY || n % 7 == 3) {
                for (row in night.forecasts(Side.WITH, view, { kept.named(Side.WITH, it) }, { all })) written.getOrPut(listOf(view, row.method, row.version, row.choice)) { HashSet() } += n / 7
                if (n > 0 && view == Forecasts.DAY) assertTrue("the one that leads is there every night", night.forecasts(Side.WITH, view, { kept.named(Side.WITH, it) }, { all }).any { it.method == "most_days" && it.version == 2 && it.choice == Forecasts.LAST28 })
            }
        }
        // 21 methods and an old version, each with all days, a stretch and the last 28 days, for a day and a week.
        assertEquals(22 * 3 * 2, written.size)
        for ((way, weeks) in written) assertTrue("$way: $weeks", weeks.containsAll((1..10).toList()))
    }

    /** What nobody sees every night has one of the seven days, and the days share it evenly. */
    @Test
    fun whatIsNotShownIsSpreadOverTheWeek() {
        val ran = ArrayList<String>()
        val kept = Kept(emptyList()).also { it.after(100) }
        val method = mapOf("title" to "Most days", "question" to "?", "reads" to listOf("numbers"), "compute" to "noted", "view" to "day", "days" to 14, "expects" to "something", "origin" to "a test", "foretells" to listOf("numbers"))
        val register = Register.of(
            mapOf("mind" to Json.write(mapOf("measures" to listOf(measure("numbers")), "methods" to (1..70).map { method + mapOf("id" to "m$it", "version" to 2) }))), setOf("noted"),
            (1..70).associate { "m$it@1.json" to Json.write(method + mapOf("id" to "m$it", "chapter" to "mind", "days" to 13)) },
        )
        val computes = mapOf("noted" to Computation { ran += "${it.method.id} ${it.method.version}"; emptyMap() })
        Night(register, kept, computes).work()
        assertEquals(280, ran.size)
        val old = (1..7).map { n ->
            kept.after(100 + n)
            ran.clear()
            val night = Night(register, kept, computes)
            assertEquals(0, night.workShown())
            assertEquals("those that are shown go first", 140 to true, ran.size to ran.all { it.endsWith(" 2") })
            assertEquals(0, night.work())
            assertEquals(ran.size, night.ran)
            ran.drop(140)
        }
        assertEquals((1..70).flatMap { listOf("m$it 1", "m$it 1") }.sorted(), old.flatten().sorted())
        assertTrue("${old.map { it.size }}", old.all { it.size in 4..40 })
    }

    /** E18, E19: one that never ends, and is shown every night, keeps nobody from their turn for longer than two nights. */
    @Test
    fun oneThatNeverEndsGoesBehindAllTheOthers() {
        val ran = ArrayList<String>()
        var left = 0
        val computes = mapOf("noted" to Computation { ran += "${it.method.id} ${it.method.version}"; emptyMap() }, "endless" to Computation { w -> while (true) { left--; w.go() }; @Suppress("UNREACHABLE_CODE") emptyMap() })
        val register = Register.of(
            mapOf("mind" to Json.write(mapOf("measures" to listOf(measure("numbers")), "methods" to listOf(entry("a", "endless"), entry("b", "noted") + ("version" to 2), entry("c", "noted"))))), computes.keys,
            mapOf("b@1.json" to Json.write(entry("b", "noted", days = 4) + ("chapter" to "mind"))),
        )
        val kept = Kept(emptyList())
        val nights = (1..30).map { n ->
            kept.after(20 + n)
            ran.clear()
            left = 50
            assertTrue(Night(register, kept, computes).work { left > 0 } > 0)
            ran.toList()
        }
        // Once a week it gets a night of its own, because it might only need a whole one.
        assertTrue("$nights", nights.drop(2).count { some -> some.count { it == "b 2" } == 2 && some.count { it == "c 1" } == 2 } >= 24)
        assertTrue("$nights", nights.drop(2).chunked(7).take(3).all { week -> week.flatten().count { it == "b 1" } >= 2 })
    }

    private fun noted(ran: MutableList<String>) = mapOf("noted" to Computation { ran += it.method.id; emptyMap() })

    /** What a screen shows is there before anything else, also when everything is new. */
    @Test
    fun theFirstNightsBeginWithWhatIsShown() {
        val method = mapOf("title" to "Most days", "question" to "?", "reads" to listOf("numbers"), "compute" to "tendency", "view" to "day", "days" to 14, "expects" to "something", "origin" to "a test", "with" to mapOf("below" to 52, "yes" to "yes", "no" to "no"))
        val register = Register.of(mapOf("mind" to Json.write(mapOf("measures" to listOf(measure("numbers")), "methods" to (1..30).map { method + ("id" to "m$it") }))))
        assertEquals(emptyList<Refused>(), register.refused)
        val kept = Kept(emptyList()).also { it.after(200) }
        val order = ArrayList<String>()
        val noting = object : Results by kept {
            override fun begin(method: String, side: Side) = kept.begin(method, side).also { order += method }
        }
        assertEquals(0, Night(register, noting).work())
        assertEquals(60 to 240, order.take(60).count { '@' !in it } to order.drop(60).count { '@' in it })
    }

    /** A night that is always too short, and a method that takes half of it: it comes to its end every now and then all the same. */
    @Test
    fun aLongOneComesToItsEndInNightsThatAreTooShort() {
        val ran = ArrayList<String>()
        var left = 0
        val computes = mapOf("noted" to Computation { ran += it.method.id; left -= 10; emptyMap() }, "long" to Computation { w -> repeat(50) { left--; w.go() }; ran += w.method.id; emptyMap() })
        val register = register(entry("a", "long"), *(1..10).map { entry("b$it", "noted") }.toTypedArray(), computes = computes.keys)
        val kept = Kept(emptyList())
        val nights = (1..90).map { n ->
            kept.after(20 + n)
            ran.clear()
            left = 100
            Night(register, kept, computes).work { left > 0 }
            ran.toList()
        }
        for (id in listOf("a") + (1..10).map { "b$it" }) assertTrue("$id: ${nights.map { id in it }}", nights.map { id in it }.chunked(15).all { it.any { ran -> ran } })
    }

    /** E35: a night that ends before the forecasts are written has to be made up for. A clock that was ahead for a night stops nothing. */
    @Test
    fun aTurnCountsOnlyOnceItsForecastsAreWritten() {
        val ran = ArrayList<String>()
        val computes = noted(ran)
        val register = Register.of(
            mapOf("mind" to Json.write(mapOf("measures" to listOf(measure("numbers")), "methods" to listOf(entry("a", "noted") + ("version" to 2))))), computes.keys,
            mapOf("a@1.json" to Json.write(entry("a", "noted", days = 4) + ("chapter" to "mind"))),
        )
        val kept = Kept(emptyList()).also { it.telling = true }
        fun night(n: Int, told: Boolean): Int {
            kept.after(20 + n)
            ran.clear()
            val night = Night(register, kept, computes)
            night.work()
            if (told) Side.entries.forEach(night::told)
            return ran.size
        }
        assertEquals("killed every night, the old version goes again", List(10) { 4 }, (1..10).map { night(it, false) })
        assertEquals(4, night(11, true))
        assertEquals("once a week", 1, (12..18).count { night(it, true) == 4 })
        night(78, true)
        assertTrue("after a clock that was ahead", (19..26).count { night(it, true) == 4 } in 1..3)
    }

    /** E19: as many methods as build 6 will bring. They are those of build 5, five times over and each time with other names. */
    @Test
    fun sixHundredMethodsOverFiveYearsHaveTheirNight() {
        fun text(name: String) = Register::class.java.getResourceAsStream("/register/$name.json")?.use { Json.fields(it.readBytes().toString(Charsets.UTF_8)) }
        val files = Register.CHAPTERS.keys.mapNotNull { name -> text(name)?.let { name to it } }.associate { (name, all) ->
            val methods = all["methods"] as List<*>? ?: emptyList<Any>()
            val more = (1..4).flatMap { n -> methods.map { one -> (one as Map<*, *>) + ("id" to "${one["id"]}_$n") } }
            name to Json.write(all.mapKeys { it.key } + ("methods" to methods + more))
        }
        val register = Register.of(files)
        assertEquals(emptyList<Refused>(), register.refused)
        assertTrue("${register.methods.size}", register.methods.size >= 600)
        val kept = kept(register, years(register))
        // All had their turn before. The first time takes more than a night, and goes on in the next ones.
        for (side in Side.entries) for (m in register.on(side).methods) {
            kept.put(Result(m.id, m.version, side, Standing.RUNS), "${m.print} before")
            if (m.compute in Forecasts.FORMS) for (choice in Forecasts.CHOICES - Forecasts.ALL) kept.other(m.id, side, choice, null, "${m.print} before")
        }
        kept.chapters = years(register, 1).let { all -> Side.entries.associateWith { all } }
        val night = Night(register, kept)
        val seconds = timed { assertEquals(0, night.work()) }
        println("a night with ${night.ran} ways took %.1f s".format(seconds))
        assertTrue("${night.ran}", night.ran > 1300)
        assertTrue("$seconds", seconds < 120)
    }
}
