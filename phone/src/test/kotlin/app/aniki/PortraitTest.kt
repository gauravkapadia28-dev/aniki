package app.aniki

import app.aniki.engine.Register
import app.aniki.engine.Result
import app.aniki.engine.Side
import app.aniki.engine.Standing
import app.aniki.made.Verdict
import app.aniki.ui.Portrait
import app.aniki.ui.Results
import app.aniki.ui.Said
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** S6 and V6: how the statements are put into words. */
class PortraitTest {
    private fun result(says: String, sure: Double, vararg more: Pair<String, Any?>) =
        mapOf("short_nights" to Result("short_nights", 1, Side.WITH, Standing.RUNS, mapOf("says" to says, "sure" to sure, "days" to 90, "rests" to 0.97, "rival" to "It is changing", "rival_sure" to 0.2, "change" to 12) + more))

    private fun portrait(here: Map<String, Result>, there: Map<String, Result>? = null) = Portrait.of(here, there, Side.WITH, Register.own, { "day $it" }, { "\"$it\"" })

    @Test
    fun aStatementSaysHowSureItIsHowThatMovedAndHowItKept() {
        val kept = listOf(listOf(100L, 0.4, 5.0, 7L), listOf(107L, 0.8, 5.0, 7L), listOf(114L, 0.9, 1.0, 2L))
        val portrait = portrait(result("Short nights", 0.88, "kept" to kept, "without" to listOf(listOf("health", null, 0.86, 0.0, 0L), listOf("apps", 0.3, 0.86, 1.0, 3L), listOf("steps", 0.7, 0.86, 2.5, 3L), listOf("light", 0.861, 0.86, 3.0, 3L))))
        val chapter = portrait.chapters.single()
        assertEquals("Sleep and rhythm", chapter.title)
        val one = chapter.said.single()
        assertEquals("88% sure, from 90 days, right 1.5 of 3 times", one.about)
        val facts = one.facts.toMap()
        assertEquals("90% on day 114, 88% now", facts["How that moved"])
        assertEquals("1 of 2 were like that", facts["In the seven days after day 114"])
        assertEquals("Most of the next seven days will be like that", facts["What it expects"])
        val tomorrow = portrait(result("Short nights", 0.88, "tomorrow" to 0.7)).chapters.single().said.single().facts.toMap()
        assertEquals("Most of the next seven days will be like that. Tomorrow: 70% likely to be like that", tomorrow["What it expects"])
        val dated = portrait(result("Short nights", 0.88, "tomorrow" to 0.7, "tomorrow_is" to 121L)).chapters.single().said.single().facts.toMap()
        assertEquals("a result can be read the day after", "Most of the next seven days will be like that. Day 121: 70% likely to be like that", dated["What it expects"])
        assertEquals("90 days. Aniki is 97% sure of what happened on them", facts["What it rests on"])
        assertEquals("12 days in a row that go the other way", facts["What would change it"])
        assertEquals("Aniki couldn't tell", facts["Without \"health\""])
        assertEquals("It would say the opposite, 70% sure, and right 1 of 3 times", facts["Without \"apps\""])
        assertEquals("It would be 70% sure after the same days, not 86%, and right 2.5 of 3 times", facts["Without \"steps\""])
        assertEquals("It would be as sure, and right 3 of 3 times", facts["Without \"light\""])
        assertEquals(4, one.moved!!.all.size)
        assertEquals("So far 1.5 of 3 were right. As sure as they were, it should have been about 2. Where the days were split evenly it counts as half.", portrait.score)
        assertNull("a rival that is far behind waits in the details", one.doubt)
    }

    @Test
    fun aCloseRivalAndACloseCallAreSaidAtOnce() {
        val one = portrait(result("Short nights", 0.55, "rival_sure" to 0.8)).chapters.single().said.single()
        assertEquals("But maybe: It is changing", one.doubt)
        assertTrue(one.about, "may well be the other way" in one.about)
    }

    @Test
    fun theVersionsSayWhereTheyDiffer() {
        fun about(there: Map<String, Result>) = portrait(result("Short nights", 0.88), there).chapters.single().said.single().about.substringAfter('\n', "")
        assertEquals("", about(result("Short nights", 0.86)))
        assertEquals("Devices alone: 70% sure", about(result("Short nights", 0.70)))
        assertEquals("Devices alone: Long nights, 70% sure", about(result("Long nights", 0.70)))
        assertEquals("Devices alone: nothing yet", about(emptyMap()))
        assertEquals("Nothing yet" to "Devices alone: Long nights, 70% sure", portrait(emptyMap(), result("Long nights", 0.70)).chapters.single().said.single().let { it.says to it.about })
    }

    /** What was entered is unknown on the other days, a scale has points and no unit, and all days are not today. */
    @Test
    fun theSentencesFitWhatTheyAreAbout() {
        val results = Results(Register.own) { x, unit -> "$x $unit" }
        fun said(id: String, vararg says: Pair<String, Any?>) = results.sentence(Register.own.method(id)!!, Result(id, 1, Side.WITH, Standing.RUNS, mapOf(*says)))
        assertEquals("On the days with an entry it is usually 2.0 times. Half of the days lie within 1.0 times of that.", said("told_meals_usual", "middle" to 2.0, "spread" to 1.5))
        assertEquals("On the days with an entry it is usually 1.0 of 3. Half of the days lie within 0.5 of that.", said("told_heaviness_usual", "middle" to 1.0, "spread" to 0.75))
        assertEquals("On the days with an entry it is usually 1.0 on a scale from -3 to 3. Half of the days lie within 0.5 of that.", said("told_mood_usual", "middle" to 1.0, "spread" to 0.75))
        assertEquals("Over all your days, you sleep 7 hours.", said("sleep_against_others", "in_words" to "You sleep 7 hours"))
        assertEquals("Over your last 7 days it was 118.", said("upper_pressure_week", "in_words" to "Over your last 7 days it was 118"))
    }

    /** What makes no statement stands in its chapter as well, and phases say in words whether there are any. */
    @Test
    fun whatElseWasWorkedOutStandsInItsChapter() {
        val results = Results(Register.own) { x, unit -> "$x $unit" }
        fun ran(id: String, vararg says: Pair<String, Any?>) = id to Result(id, 1, Side.WITH, Standing.RUNS, mapOf(*says))
        val here = mapOf(
            ran("sleep_usual", "middle" to 7.5, "spread" to 0.75, "days" to 60),
            ran("sleep_phases", "says" to "There are phases that last", "sure" to 0.9, "days" to 200, "phases" to 2, "now" to 1, "now_for_days" to 12, "now_usually_lasts" to 30.2, "middles" to listOf(listOf(6.0), listOf(8.0))),
            ran("pulse_against_others", "in_words" to "It is high", "lasts" to "It lay below 40 over the last 14 days."),
        )
        fun told(there: Map<String, Result>?) = Portrait.of(here, there, Side.WITH, Register.own, { "day $it" }, { it }) { m, r -> results.sentence(m, r)?.let { listOfNotNull(it, results.lasts(r)).joinToString(" ") } }
        val (sleep, averages) = told(null).chapters
        assertEquals("Usually 7.5 hours. Half of the days lie within 0.5 hours of that.", sleep.also.single().about)
        assertEquals("Phases of long and short nights: there are 2 phases that last. You are in the lowest, for 12 days now. In this one, \"Asleep at night\" is usually 6.0 hours. It usually lasts about 30 days", sleep.said.single().says)
        assertEquals("P3", "It is high. It lay below 40 over the last 14 days.", averages.also.single().about)
        assertTrue(told(emptyMap()).chapters[0].also.single().about.endsWith("\nDevices alone: nothing yet"))
    }

    /** S19: the picture shows one day at full strength only where the sentence says that the days differ. */
    @Test
    fun aDayStandsOutOnlyWhereTheSentenceSaysSo() {
        val results = Results(Register.own) { x, unit -> "$x $unit" }
        val method = Register.own.method("phone_week")!!
        fun meant(sure: Double) = results.picture(method, Result(method.id, 1, Side.WITH, Standing.RUNS, mapOf("weekdays" to listOf(2.0, 2.0, 3.0, 2.0, 2.0, 2.5, 2.0), "sure" to sure)))!!.meant
        assertEquals(2, meant(0.9))
        assertNull(meant(0.5))
    }

    /** V9: the last word on each sentence is counted with Guna only, and never moves a certainty or a score. */
    @Test
    fun howOftenWeAgreeIsCountedWithGunaOnly() {
        val some = listOf(Verdict("a", Verdict.RIGHT), Verdict("b", Verdict.RIGHT), Verdict("c", Verdict.WRONG), Verdict("d", Verdict.LEAVE))
        fun agreed(side: Side, verdicts: List<Verdict> = some) = Portrait.of(result("Short nights", 0.88), null, side, Register.own, { "day $it" }, { it }, verdicts).agreed
        assertEquals("You called 2 of 3 sentences right.", agreed(Side.WITH))
        assertNull(agreed(Side.ALONE))
        assertNull(agreed(Side.WITH, listOf(Verdict("a", Verdict.LEAVE))))
        assertNull(agreed(Side.WITH, emptyList()))
    }

    @Test
    fun aVerdictNeverMovesACertaintyOrAScore() {
        val before = portrait(result("Short nights", 0.88))
        for (word in listOf(Verdict.RIGHT, Verdict.WRONG)) {
            val after = Portrait.of(result("Short nights", 0.88), null, Side.WITH, Register.own, { "day $it" }, { it }, listOf(Verdict("short_nights", word)))
            assertEquals(before.chapters.single().said.single().about, after.chapters.single().said.single().about)
            assertEquals(before.chapters.single().said.single().says, after.chapters.single().said.single().says)
            assertEquals(before.score, after.score)
            assertEquals(before.scores, after.scores)
        }
    }

    /** V9 and E25: what else it could be stands at once beside a sentence called wrong, and only beside that very sentence. */
    @Test
    fun aSentenceCalledWrongShowsItsRivalAtOnce() {
        val rival = "It depends on the day: it holds on 92 in 100 from Monday to Friday, and on 60 in 100 on Saturdays and Sundays"
        val said = mapOf("short_nights" to Verdict("Short nights", Verdict.WRONG))
        fun one(says: String = "Short nights", side: Side = Side.WITH, verdicts: Map<String, Verdict> = said): Said {
            val here = result(says, 0.88, "rival" to rival)
            return Portrait.of(here, null, side, Register.own, { "day $it" }, { it }, verdicts.values, Verdict.wrong(verdicts, here, Register.own)).chapters.single().said.single()
        }
        val before = one(verdicts = emptyMap())
        assertNull("it is only 20% likely", before.doubt)
        val after = one()
        assertEquals("But maybe: $rival", after.doubt)
        assertEquals(listOf(before.says, before.about, before.facts), listOf(after.says, after.about, after.facts))
        assertNull("it says something else now", one("Long nights").doubt)
        assertNull("the version alone", one(side = Side.ALONE).doubt)
        for (word in listOf(Verdict.RIGHT, Verdict.LEAVE)) assertNull(one(verdicts = mapOf("short_nights" to Verdict("Short nights", word))).doubt)
    }

    /** E29: a method whose view is none tells what was seen, without a certainty, a rival or a score. */
    @Test
    fun whatIsOnlySeenHasNoCertainty() {
        val results = Results(Register.own) { x, unit -> "$x $unit" }
        val method = Register.own.method("steps_year")!!
        val says = mapOf("highest" to "October", "lowest" to "April", "swing" to 2000.0, "drift" to 100.0, "sure" to 0.88, "days" to 730, "years" to 2.0)
        val one = Result("steps_year", 2, Side.WITH, Standing.RUNS, says)
        val sentence = "Most in October, least in April, and 2000.0 steps apart. From year to year it goes up by 100.0 steps."
        assertEquals(sentence, results.sentence(method, one))
        assertTrue(sentence.none { it == '%' } && "sure" !in sentence)
        assertEquals("Nothing. This is something seen, and too slow for a week to show it wrong.", Results.expects(method))
        val claims = Result("steps_year", 2, Side.WITH, Standing.RUNS, says + mapOf("says" to "The seasons turn", "rival" to "It drifts", "rival_sure" to 0.4, "score" to 0.1, "scored" to 5.0, "kept" to listOf(listOf(100L, 0.9, 5.0, 7L))))
        val numbers = results.numbers(method, claims) { it?.toString() }.map { it.first }
        assertTrue("$numbers", "How sure" !in numbers && "What else it could be" !in numbers && "How likely that is" !in numbers)
        val portrait = Portrait.of(mapOf("steps_year" to claims), null, Side.WITH, Register.own, { "day $it" }, { it }) { m, r -> results.sentence(m, r) }
        val also = portrait.chapters.first { it.title == "Body and movement" }.also.single()
        assertEquals("Your steps through the year" to sentence, also.title to also.about)
        assertTrue(portrait.chapters.none { it.said.isNotEmpty() } && portrait.score.startsWith("No score yet"))
    }

    /** S15: a result that ran and found no difference or no phases is not a finding, and a bare sentence has no percentage. */
    @Test
    fun whatFoundNothingIsSaidBare() {
        val results = Results(Register.own) { x, unit -> "$x $unit" }
        fun ran(id: String, vararg says: Pair<String, Any?>) = Result(id, 1, Side.WITH, Standing.RUNS, mapOf(*says))
        val week = Register.own.method("sleep_by_weekday")!!
        val days = arrayOf("apart" to 0.5, "highest" to "Saturday", "lowest" to "Sunday")
        assertFalse("below 70%", results.found(week, ran("sleep_by_weekday", *days, "sure" to 0.69)))
        assertTrue("70%", results.found(week, ran("sleep_by_weekday", *days, "sure" to 0.7)))
        assertFalse("without a certainty", results.found(week, ran("sleep_by_weekday", *days)))
        val phases = Register.own.method("sleep_phases")!!
        assertFalse("no phases", results.found(phases, ran("sleep_phases", "says" to "There are phases: long and short")))
        assertTrue("phases", results.found(phases, ran("sleep_phases", "says" to "There are phases", "phases" to 2, "now" to 1)))
        val year = Register.own.method("sleep_through_the_year")!!
        assertFalse("no clear season", results.found(year, ran("sleep_through_the_year", "swing" to 1.0, "sure" to 0.5, "highest" to "July", "lowest" to "January")))
        assertTrue("a drift is still found", results.found(year, ran("sleep_through_the_year", "swing" to 1.0, "sure" to 0.5, "drift" to 0.2, "highest" to "July", "lowest" to "January")))
        assertTrue("one that waits", results.found(week, Result("sleep_by_weekday", 1, Side.WITH, Standing.WAITS, more = 3)))
        val sure = mapOf("apart" to 0.5, "sure" to 0.7, "highest" to "Saturday", "lowest" to "Sunday")
        assertTrue(results.sentence(week, Result("sleep_by_weekday", 1, Side.WITH, Standing.RUNS, sure))!!.contains(", 70% sure"))
        assertFalse("bare leaves the percentage out", "%" in results.sentence(week, Result("sleep_by_weekday", 1, Side.WITH, Standing.RUNS, sure), bare = true)!!)
    }

    @Test
    fun atTheBeginningNothingIsClaimed() {
        val waits = Result("short_nights", 1, Side.WITH, Standing.WAITS, more = 9)
        for (here in listOf(emptyMap(), mapOf("short_nights" to waits))) portrait(here).run {
            assertTrue(chapters.isEmpty() && scores.isEmpty() && score.startsWith("No score yet"))
            assertEquals(Register.own.methods.count { it.compute == "tendency" }, waiting)
        }
    }
}
