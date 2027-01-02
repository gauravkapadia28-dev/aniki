package app.aniki.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.random.Random
import kotlin.random.asJavaRandom

private const val HOUR = 3_600_000L
private const val DAY = 24 * HOUR

/** S7: questions with known answers. */
class QuestionsTest {
    private val kept get() = KEPT
    private val one get() = ONE
    private val known = kept.known(Side.WITH)
    private val questions = Questions(Register.own, known) { named(kept) }
    private val today = known.days.last().number

    private inline fun <reified T : Answer> ask(question: String, of: Questions = questions): T = of.ask(question).let {
        assertTrue("$question: ${it.javaClass.simpleName} ${(it as? Answer.Unknown)?.words.orEmpty()}", it is T)
        it as T
    }

    private fun day(t: Long) = Math.floorDiv(t + one.zone(t) * 60_000L, DAY)

    // How much

    @Test
    fun howMuch() {
        val nights = one.sleeps.filter { it.length > 3 * HOUR }.sortedBy { it.from }
        val answer = ask<Answer.Much>("How long did I sleep in the last 3 weeks?")
        assertEquals("sleep_hours", answer.measure.id)
        assertTrue("${answer.used.size}", answer.used.size in 14..21)
        assertEquals(nights.takeLast(21).map { it.length / HOUR.toDouble() }.median(), answer.middle!!, 0.7)
        assertEquals(answer.used.sumOf { it.value!! }, answer.total!!, 1e-9)
        for ((question, measure) in listOf(
            "how many steps do I walk?" to "steps", "How much time am I at home?" to "home_hours", "how much do I walk" to "steps", "What is my average pulse at night?" to "night_pulse",
            "how many hours do I sleep on weekends" to "sleep_hours", "How long am I on my phone" to "screen_hours", "When do I usually wake up in the morning?" to "woke",
            "what time do I go to bed?" to "fell_asleep", "when do I fall asleep" to "fell_asleep", "sleep last week" to "sleep_hours",
        )) assertEquals(question, measure, ask<Answer.Much>(question).measure.id)
        assertNull("times of day don't add up", ask<Answer.Much>("When do I wake up?").total)
    }

    @Test
    fun oneDayIsAnsweredByItself() {
        val figure = known.figures("sleep_hours").last { it.valid && it.day < today }
        val answer = ask<Answer.Much>("how long did I sleep on ${LocalDate.ofEpochDay(figure.day)}?")
        assertEquals(figure.value, answer.middle)
        assertEquals(listOf(figure.day), answer.used.map { it.day })
        assertEquals(today - 1, ask<Answer.Much>("When did I wake up yesterday?").over.from)
    }

    @Test
    fun itSaysWhatIsMissing() {
        ask<Answer.Much>("how long did I sleep in the last 2 days?").run { assertTrue("$missing", middle == null && missing in 3..5 && closed) }
        ask<Answer.Much>("how long did I sleep on Mondays in the last 2 weeks").run { assertTrue("$missing", middle == null && missing in 3..4) }
        ask<Answer.Much>("how long did I sleep last weekend").run { assertTrue("no more days will come", middle == null && closed) }
        ask<Answer.Differ>("how do the last 2 days differ from the month before").run { assertTrue(all.isNotEmpty() && all.all { it.missing >= 3 && !it.clear && it.middle == null }) }
        val without = Questions(Register.own, Kept.of(Invented(652, 40), Invented(652, 40).without("health.*")).known(Side.WITH))
        ask<Answer.Much>("what is my pulse at night", without).run { assertTrue(middle == null && missing == 5 && used.isEmpty()) }
    }

    @Test
    fun itSaysWhatItDoesNotUnderstand() {
        for ((question, words) in listOf(
            "What is the meaning of it all?" to listOf("meaning"), "how much cheese do I eat?" to listOf("cheese", "eat"), "why do I sleep so badly" to listOf("why", "badly"),
            // An answer that passed over these would be a wrong one.
            "how long do I sleep with the window open" to listOf("window", "open"), "how often did I not walk" to listOf("not"), "how often didn't I sleep" to listOf("not"),
            "how many steps do I walk in the morning" to listOf("morning"), "how many steps did I walk last night" to listOf("steps", "walk", "night"), "When did I last see Friend 3?" to listOf("see"), "how long do I sleep after 10 beers" to null,
        )) ask<Answer.Unknown>(question).let { if (words != null) assertEquals(question, words, it.words) }
        for (nothing in listOf("", "  ?", "how much", "when", "last", "1", "how much in march and in april", "from 2026-02-31 to 2026-99-99", "()[]\\*+", "between")) questions.ask(nothing).let { assertTrue(nothing, it is Answer.Unknown) }
        assertTrue(Questions(Register.own, Nobody).ask("how long do I sleep") is Answer.Unknown)
    }

    // What goes with what

    @Test
    fun whatGoesWithOneMeasure() {
        for ((question, measure) in listOf(
            "What goes with my sleep?" to "sleep_hours", "what goes with sleep" to "sleep_hours", "What comes with my steps?" to "steps", "What depends on how long I am on my phone?" to "screen_hours",
            "what affects when I wake up" to "woke", "What affects my pulse at night?" to "night_pulse", "What goes with my deep sleep?" to "deep_sleep",
        )) assertEquals(question, measure, ask<Answer.Goes>(question).measure.id)
        assertEquals(listOf("xyz"), ask<Answer.Unknown>("What goes with xyz?").words)
        assertEquals("no word is passed over", listOf("badly"), ask<Answer.Unknown>("what affects my sleep badly").words)
        for (nothing in listOf("what goes with", "what goes with it", "what affects", "does it go with my sleep")) assertTrue(nothing, questions.ask(nothing) is Answer.Unknown)
    }

    @Test
    fun whetherTwoMeasuresGoTogether() {
        for ((question, one, other) in listOf(
            Triple("Does my sleep go with my steps?", "sleep_hours", "steps"), Triple("does sleep go with steps", "sleep_hours", "steps"), Triple("Do my steps go with my sleep?", "steps", "sleep_hours"),
            Triple("Is my pulse at night linked to my bedtime?", "night_pulse", "fell_asleep"), Triple("are steps linked to sleep", "steps", "sleep_hours"),
            Triple("What does my phone have to do with my sleep?", "screen_hours", "sleep_hours"), Triple("what do steps have to do with when I wake up", "steps", "woke"),
        )) ask<Answer.Two>(question).let { assertEquals(question, one to other, it.one.id to it.other.id) }
        assertEquals(listOf("cheese"), ask<Answer.Unknown>("Does my sleep go with cheese?").words)
        assertEquals(listOf("cheese", "wine"), ask<Answer.Unknown>("does cheese go with wine").words)
        assertEquals("two names of one measure", "steps", ask<Answer.Goes>("do my steps go with how much I walk").measure.id)
    }

    // When, and how often

    @Test
    fun whenItLastHappened() {
        val call = (one.calls + one.spoken).maxOf { it.from }
        ask<Answer.Times>("When did I last call somebody?").run {
            assertEquals(Kind.CALL, theme.kind)
            assertTrue(last && ever)
            assertEquals(call.toDouble(), times.first().from.toDouble(), 10.0 * 60_000)
            assertEquals("the newest first", times.map { it.from }.sortedDescending(), times.map { it.from })
        }
        val workout = one.workouts.maxOf { it.from }
        for (question in listOf("when did I last work out", "how long ago was my last workout?", "When was the last time I exercised?", "last workout"))
            assertEquals(question, workout.toDouble(), ask<Answer.Times>(question).times.first().from.toDouble(), 10.0 * 60_000)
        val work = one.stays.filter { it.spot.name == "work" }.maxOf { it.from }
        ask<Answer.Times>("When was I last at work?").run {
            assertEquals(Role.WORK, theme.role)
            assertEquals(work.toDouble(), times.first().from.toDouble(), 30.0 * 60_000)
        }
        // Nobody flew, and that is no reason to name a day.
        ask<Answer.Times>("when did I last fly").run { assertTrue(times.isEmpty() && !ever) }
    }

    @Test
    fun whenItWasLastSoMuch() {
        val figures = known.figures("sleep_hours").filter { it.valid && Mark.THIN !in it.marks }
        val limit = figures.map { it.value!! }.sorted()[figures.size / 4]
        ask<Answer.Days>("When did I last sleep less than %.2f hours?".format(java.util.Locale.ROOT, limit)).run {
            assertTrue(last)
            assertEquals(figures.last { it.value!! < bound.value }.day, days.first().day)
        }
        ask<Answer.Days>("how often did I sleep less than 7 hours in the last 40 days").run {
            assertTrue(!last && among.size in 20..40)
            assertEquals(among.count { it.value!! < 7 }, days.size)
        }
        assertEquals(6.5, ask<Answer.Days>("how many nights did I sleep under 6 h 30 min").bound.value, 1e-9)
        assertEquals("steps", ask<Answer.Days>("when did I last walk more than 5,000 steps").measure.id)
        // Before midnight is a time below zero, because the date begins there.
        assertEquals(-1.0, ask<Answer.Days>("how often did I fall asleep before 11 pm").bound.value, 1e-9)
        assertEquals(-0.5, ask<Answer.Days>("how often did I go to bed after 23:30").bound.value, 1e-9)
        assertEquals(7.0, ask<Answer.Days>("when did I last wake up before 7").bound.value, 1e-9)
        ask<Answer.Times>("how often did I walk longer than 20 minutes").run { assertTrue(theme.kind == Kind.WALK && times.all { it.long > 20 * 60_000 }) }
        ask<Answer.Unknown>("when did I last sleep before 40 steps")
    }

    @Test
    fun howOften() {
        val from = today - 27
        val truth = one.workouts.count { day(it.from) >= from }
        ask<Answer.Times>("How often do I work out?").run {
            assertTrue(!last && over.from == from)
            assertEquals(truth.toDouble(), times.size.toDouble(), 1.0)
        }
        assertEquals(Kind.WALK, ask<Answer.Times>("how many walks did I take last week").theme.kind)
        assertEquals(Kind.WALK, ask<Answer.Times>("how long did I walk yesterday").theme.kind)
        assertEquals("a question can't reach back before the first day", known.days.first().number, ask<Answer.Times>("how many calls in the last 10 years").over.from)
    }

    @Test
    fun namesOfPeoplePlacesAndApps() {
        val truth = one.met.filter { it.who == "Friend 3" }
        ask<Answer.Times>("when did I last hear from Friend 3?").run {
            assertEquals(Tie.PERSON, theme.named?.tie)
            assertEquals(truth.maxOf { day(it.at) }.toDouble(), times.first().day.toDouble(), 1.0)
        }
        ask<Answer.Times>("when did I last call friend 3?").run { assertTrue(times.isNotEmpty() && times.all { it.long > 0 }) }
        assertEquals(Tie.APP, ask<Answer.Times>("how long do I use com.example.reader").theme.named?.tie)
        assertTrue("several are called that", ask<Answer.Which>("when did I last call friend").some.size > 3)
        // A word that is a kind of time is that, whatever somebody may be called.
        val odd = Questions(Register.own, known) { listOf("Sleep", "June", "Will Last", "Zoë Müller").map { n -> Named(Tie.PERSON, n) { listOf(Once(today, 0, HOUR)) } } }
        assertEquals("sleep_hours", ask<Answer.Much>("how much do I sleep", odd).measure.id)
        assertEquals("June", ask<Answer.Times>("when did I last call June", odd).theme.title)
        assertEquals("Zoë Müller", ask<Answer.Times>("when did I last talk to zoe", odd).theme.title)
        assertEquals(Kind.CALL, ask<Answer.Times>("when was my last call", odd).theme.kind)
    }

    // Which days

    @Test
    fun whichDays() {
        fun over(words: String) = ask<Answer.Much>("how long did I sleep $words").over
        fun date(year: Int, month: Int, day: Int) = LocalDate.of(year, month, day).toEpochDay()
        val now = LocalDate.ofEpochDay(today)
        val monday = today - (now.dayOfWeek.value - 1)
        assertEquals(Stretch(today - 27, today), over(""))
        assertEquals(Stretch(today - 6, today), over("in the last week"))
        assertEquals(Stretch(monday - 7, monday - 1), over("last week"))
        assertEquals(Stretch(monday, today), over("this week"))
        assertEquals(Stretch(today - 13, today), over("over the past two weeks"))
        assertEquals(Stretch(date(2026, 3, 1), date(2026, 3, 31)), over("in March"))
        assertEquals(Stretch(date(2026, 4, 5), today), over("since 5 April"))
        assertEquals(Stretch(date(2026, 4, 5), date(2026, 4, 12)), over("between April 5 and April 12th, 2026"))
        assertEquals(Stretch(today - 1, today - 1), over("yesterday"))
        assertEquals(Stretch(today - 2, today - 2), over("the day before yesterday"))
        assertEquals(Stretch(today, today), over("last night"))
        assertEquals(Stretch(today, today), over("yesterday night"))
        assertTrue("that night ended on a Tuesday", over("on Monday night").let { it.single && Stretch.weekday(it.from) == DayOfWeek.TUESDAY && it.from < today })
        assertEquals(setOf(DayOfWeek.SATURDAY), over("on Friday nights").on)
        assertEquals(setOf(DayOfWeek.MONDAY), over("on Mondays").on)
        assertEquals(Stretch(date(2026, 3, 1), date(2026, 3, 31), setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)), over("on weekends in March"))
        assertTrue(over("on Monday").let { it.single && Stretch.weekday(it.from) == DayOfWeek.MONDAY && it.from < today })
    }

    // How these days differ from those

    @Test
    fun whichDaysAreCompared() {
        fun pair(question: String) = ask<Answer.Differ>(question).run { one to other }
        val monday = today - (LocalDate.ofEpochDay(today).dayOfWeek.value - 1)
        val weekend = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)
        assertEquals(Stretch(today - 6, today) to Stretch(today - 34, today - 7), pair("How do these days differ from those before?"))
        assertEquals(Stretch(today - 6, today) to Stretch(today - 34, today - 7), pair("what is different these days"))
        assertEquals(Stretch(monday - 7, monday - 1) to Stretch(monday - 14, monday - 8), pair("how did last week differ from the week before"))
        assertEquals(Stretch(today - 1, today) to Stretch(today - 31, today - 2), pair("how do the last 2 days differ from the month before"))
        assertEquals("2026-02-01", pair("how did March differ from the month before").second.let { "${LocalDate.ofEpochDay(it.from)}" })
        assertEquals(Stretch(monday, today) to Stretch(monday - 7, monday - 1), pair("compare this week with last week"))
        assertEquals("2026-03-01" to "2026-04-01", pair("compare March and April").let { (a, b) -> "${LocalDate.ofEpochDay(a.from)}" to "${LocalDate.ofEpochDay(b.from)}" })
        pair("how do weekends differ from weekdays").let { (a, b) -> assertTrue(a.on == weekend && b.on == DayOfWeek.entries.toSet() - weekend && a.from == b.from) }
        pair("do I sleep longer on Sundays than on Mondays").let { (a, b) -> assertTrue(a.on == setOf(DayOfWeek.SUNDAY) && b.on == setOf(DayOfWeek.MONDAY)) }
        assertEquals(listOf("sleep_hours"), ask<Answer.Differ>("how does my sleep differ on weekends").all.map { it.measure.id })
        assertEquals(listOf("cheese"), ask<Answer.Unknown>("how does my cheese differ on weekends").words)
    }

    /** People in an office get up later at the weekend, and that is found. The days of both sides are recorded alike (E20). */
    @Test
    fun whatDiffersIsFound() {
        val all = ask<Answer.Differ>("How do weekends differ from weekdays?").all
        val woke = all.first { it.measure.id == "woke" }
        assertTrue("${woke.middle} ${woke.against}", woke.clear && woke.middle!! > woke.against!! + 0.7)
        assertTrue(all.filter { it.missing == 0 }.all { d -> d.one.size >= 5 && d.other.size >= 5 && (d.one + d.other).all { it.alike(d.one[0]) } })
        assertTrue("what is clear comes first", all.map { it.clear }.let { it == it.sortedDescending() })
    }

    /** Where nothing differs, a comparison of seven measures finds something in no more than one of twenty, also when each day is like the one before. */
    @Test
    fun chanceIsNotTakenForADifference() {
        val ids = Register.own.measures.map { it.id }
        fun wrong(alike: Double, question: String, shift: Double = 0.0): Double = (1..600).count { seed ->
            val r = Random(seed).asJavaRandom()
            val figures = ids.associateWith { id ->
                var x = r.nextGaussian()
                (0 until 60L).map { d ->
                    x = alike * x + kotlin.math.sqrt(1 - alike * alike) * r.nextGaussian()
                    Figure(id, 20_000 + d, 10 + x + if (d >= 32) shift else 0.0, "watch", 1.0, emptyMap())
                }
            }
            val some = object : Known by Nobody {
                override val days = (0 until 60L).map { Day(20_000 + it, 0, 0, true) }
                override fun figures(measure: String) = figures.getValue(measure)
            }
            ask<Answer.Differ>(question, Questions(Register.own, some)).all.any { it.clear }
        } / 600.0
        for (alike in listOf(0.0, 0.3)) for (question in listOf("how do these days differ from those", "how do the last 28 days differ from the 28 days before", "how do weekends differ from weekdays"))
            wrong(alike, question).let { assertTrue("$alike $question: $it", it <= 0.05) }
        wrong(0.3, "how do the last 28 days differ from the 28 days before", shift = 2.0).let { assertTrue("a large difference is found: $it", it > 0.9) }
    }

    private object Nobody : Known {
        override val days = emptyList<Day>()
        override val zones = Zones(java.util.TreeMap())
        override fun figures(measure: String) = emptyList<Figure>()
        override fun episodes(kind: Kind) = emptyList<Episode>()
        override fun stays(role: Role) = emptyList<Episode>()
    }

    private companion object {
        val ONE = Invented(651, 60)
        val KEPT = Kept.of(ONE)

        fun named(kept: Kept): List<Named> = kept.chapters.getValue(Side.WITH).flatMap { it.bonds }.groupBy { it.tie to it.name }.map { (key, some) ->
            Named(key.first, key.second) { talks -> some.flatMap { it.days }.filter { if (talks) it.long > 0 else it.often > 0 }.map { Once(it.day, it.from, it.to, it.often, it.long) } }
        }
    }
}
