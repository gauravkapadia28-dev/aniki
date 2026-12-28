package app.aniki

import app.aniki.ui.circle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** S18, P2 and P5: who is in the owner's life, and how contact with them has changed. */
class PeopleTest {
    private val today = 10_000L
    private val since = today - 181

    /** A date in [week] of the 26, counted from the newest week, and the offset in its seven days. */
    private fun week(week: Int, offset: Int = 0): Long = today - 7L * (week - 1) - 6 + offset
    private fun person(name: String, vararg dates: Long) = (name to false) to dates.toSet()
    private fun group(name: String, vararg dates: Long) = (name to true) to dates.toSet()
    private fun allWeeks() = (1..26).map { week(it) }.toLongArray()

    @Test
    fun aNewPersonAndWhatFallsShortOfIt() {
        val fresh = circle(mapOf(person("New", week(1, 0), week(1, 2), week(1, 4))), today, since)
        assertEquals(listOf("New"), fresh.fresh.map { it.name })
        assertEquals("for 1 week now", fresh.fresh.single().about)
        assertTrue(fresh.most.isEmpty() && fresh.rarer.isEmpty())

        val inWeek8 = circle(mapOf(person("New", week(8, 0), week(1, 0), week(1, 2))), today, since)
        assertEquals("for 8 weeks now", inWeek8.fresh.single().about)

        val twoDates = circle(mapOf(person("New", week(1, 0), week(1, 1))), today, since)
        assertTrue(twoDates.fresh.isEmpty())
        assertEquals(listOf("New"), twoDates.most.map { it.name })

        val fifteenWeeks = circle(mapOf(person("New", week(1, 0), week(1, 2), week(1, 4))), today, today - 104)
        assertTrue(fifteenWeeks.fresh.isEmpty())

        val seenBefore = circle(mapOf(person("New", week(9, 0), week(1, 0), week(1, 2), week(1, 4))), today, since)
        assertTrue(seenBefore.fresh.isEmpty())
    }

    @Test
    fun comingBackAndWhatFallsShortOfIt() {
        val before = week(21, 3)
        val back = week(8, 0)
        val returned = circle(mapOf(person("Back", before, back, week(2, 0))), today, since)
        assertEquals(listOf("Back"), returned.fresh.map { it.name })
        assertEquals("back after 12 weeks", returned.fresh.single().about)

        val shortGap = circle(mapOf(person("Back", today - 132, back, week(2, 0))), today, since)
        assertTrue(shortGap.fresh.isEmpty())

        val oneLate = circle(mapOf(person("Back", before, back)), today, since)
        assertTrue(oneLate.fresh.isEmpty())

        val noBefore = circle(mapOf(person("Back", back, week(2, 0))), today, since)
        assertTrue(noBefore.fresh.isEmpty())
    }

    private val earlyFourteen = longArrayOf(
        week(14, 0), week(14, 2),
        week(15, 0), week(15, 2), week(15, 4),
        week(16, 0), week(16, 2), week(16, 4),
        week(17, 0), week(17, 2),
        week(18, 0), week(18, 2),
        week(19, 0), week(19, 2),
    )

    @Test
    fun aRarerContactAndWhatFallsShortOfIt() {
        val rarer = circle(mapOf(person("Rare", *earlyFourteen, today)), today, since)
        assertEquals(listOf("Rare"), rarer.rarer.map { it.name })
        assertEquals("Before, about once a week. In the last 8 weeks, rarely", rarer.rarer.single().about)

        val noneLate = circle(mapOf(person("Rare", *earlyFourteen)), today, since)
        assertEquals("Before, about once a week. Last 13 weeks ago", noneLate.rarer.single().about)

        val groupRare = circle(mapOf(group("Squad", *earlyFourteen)), today, since)
        assertEquals("A group. Before, about once a week. Last 13 weeks ago", groupRare.rarer.single().about)

        val fifteenWeeks = circle(
            mapOf(person("Rare", week(10), week(11), week(12), week(13), week(14), week(15))),
            today, today - 104,
        )
        assertTrue(fifteenWeeks.rarer.isEmpty())

        val fiveEarlyWeeks = circle(
            mapOf(person(
                "Rare", week(9, 0), week(9, 2), week(9, 6), week(10, 0), week(10, 2), week(10, 6),
                week(11, 0), week(11, 2), week(11, 6), week(12, 0), week(12, 2), week(12, 6), week(13, 0), week(13, 2), today,
            )),
            today, since,
        )
        assertTrue(fiveEarlyWeeks.rarer.isEmpty())

        val justShortExpected = circle(
            mapOf(person(
                "Rare", week(9, 0), week(9, 2), week(9, 6), week(10, 0), week(10, 2), week(10, 6),
                week(11, 0), week(11, 2), week(12, 0), week(12, 2), week(13, 0), week(13, 2), week(14, 0),
            )),
            today, since,
        )
        assertTrue(justShortExpected.rarer.isEmpty())

        val justShort = circle(mapOf(person("Rare", *earlyFourteen, week(9, 0), week(1, 5), week(1, 6))), today, since)
        assertTrue(justShort.rarer.isEmpty())
    }

    @Test
    fun contactBeforeSinceStillCountsAsContact() {
        val since16 = today - 111
        val blockedNew = circle(
            mapOf(person("Old", today - 112, week(8, 0), week(8, 2), week(8, 4))),
            today, since16,
        )
        assertTrue(blockedNew.fresh.isEmpty())
        assertEquals(listOf("Old"), blockedNew.most.map { it.name })

        val cameBack = circle(mapOf(person("Old", today - 150, week(8, 0), week(2, 0))), today, since16)
        assertEquals(listOf("Old"), cameBack.fresh.map { it.name })
        assertEquals("back after 13 weeks", cameBack.fresh.single().about)

        val oldDates = longArrayOf(
            today - 102, today - 150, today - 149, today - 148, today - 147, today - 146,
            today - 145, today - 144, today - 143, today - 142, today - 141,
        )
        val oldOnly = circle(mapOf(person("Old", *oldDates)), today, today - 100)
        assertEquals(listOf("Old"), oldOnly.most.map { it.name })
        assertEquals("rarely", oldOnly.most.single().about)
        assertEquals(1, oldOnly.most.single().weeks[11])
        assertEquals(0, oldOnly.most.single().weeks[25])
    }

    @Test
    fun mostAndGroups() {
        val ordinary = circle(mapOf(person("Most", week(20, 0), week(1, 0))), today, since)
        assertEquals(listOf("Most"), ordinary.most.map { it.name })
        assertEquals("rarely", ordinary.most.single().about)

        val oneGroup = circle(mapOf(group("Team", week(20, 0), week(1, 0))), today, since)
        assertEquals("a group, rarely", oneGroup.most.single().about)
        assertEquals(0, oneGroup.people)
        assertEquals(1, oneGroup.groups)
        assertNull(oneGroup.says)
    }

    @Test
    fun saysWhoIsThereAndWithWhomMostOften() {
        val two = circle(mapOf(person("A", *allWeeks()), person("B", *allWeeks())), today, since)
        assertEquals(2, two.usual)
        assertEquals("You are in touch with 2 people in a usual week, and A most often.", two.says)

        val one = circle(mapOf(person("A", *allWeeks())), today, since)
        assertEquals(1, one.usual)
        assertEquals("You are in touch with 1 person in a usual week, and A most often.", one.says)

        val short = circle(mapOf(person("A", today)), today, today - 20)
        assertNull(short.usual)
        assertEquals("A is the one you are in touch with most often so far.", short.says)

        val withGroup = circle(
            mapOf(group("Team", week(1, 0), week(2, 0), week(3, 0)), person("A", week(1, 0), week(1, 1))),
            today, since,
        )
        assertTrue(withGroup.says!!.endsWith("and A most often."))
    }

    @Test
    fun withNobodyEverythingIsEmpty() {
        val none = circle(emptyMap(), today, since)
        assertTrue(none.most.isEmpty() && none.rarer.isEmpty() && none.fresh.isEmpty())
        assertNull(none.says)
        assertEquals(0, none.people)
        assertEquals(0, none.groups)
    }

    @Test
    fun tenRecordedWeeksHaveNeitherFreshNorRarer() {
        val ten = today - 69
        val dates = longArrayOf(week(10), week(9), week(1, 0), week(1, 2), week(1, 4))
        val c = circle(mapOf(person("Ten", *dates)), today, ten)
        assertTrue(c.fresh.isEmpty())
        assertTrue(c.rarer.isEmpty())
        assertEquals(listOf("Ten"), c.most.map { it.name })
    }

    @Test
    fun weeksRunFromOldestToNewestAndUnknownWeeksAreNull() {
        val full = circle(mapOf(person("A", week(26, 0), week(1, 0))), today, since)
        val weeks = full.most.single().weeks
        assertEquals(26, weeks.size)
        assertEquals(1, weeks[0])
        assertEquals(1, weeks[25])
        assertEquals(0, weeks[1])

        val short = circle(mapOf(person("A", today)), today, today - 100)
        val fewer = short.most.single().weeks
        assertTrue(fewer.take(11).all { it == null })
        assertEquals(0, fewer[11])
        assertEquals(1, fewer[25])
    }

    @Test
    fun aListHoldsFiveAtMostAndTheMostFirst() {
        val map = (3..8).associate { n ->
            ("P$n" to false) to (0 until n).map { today - it }.toSet()
        }
        val c = circle(map, today, since)
        assertEquals(listOf("P8", "P7", "P6", "P5", "P4"), c.fresh.map { it.name })
    }

    @Test
    fun peopleAndGroupsCountHoweverLongAgo() {
        val old = today - 250
        val c = circle(mapOf(person("Old", old), group("Old Group", old)), today, today - 300)
        assertEquals(1, c.people)
        assertEquals(1, c.groups)
        assertTrue(c.most.isEmpty() && c.rarer.isEmpty() && c.fresh.isEmpty())
        assertNull(c.says)
    }

    @Test
    fun chanceAloneHardlyGrowsRarer() {
        val random = Random(4242L)
        val many = (0 until 1_000).map { i ->
            ("P$i" to false) to (since..today).filter { random.nextDouble() < 0.2 }.toSet()
        }
        val rarer = many.count { one -> circle(mapOf(one), today, since).rarer.isNotEmpty() }
        assertTrue("$rarer of 1,000", rarer < 50)
    }
}
