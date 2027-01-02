package app.aniki

import app.aniki.engine.Register
import app.aniki.engine.Side
import app.aniki.engine.find.Aside
import app.aniki.engine.find.Changed
import app.aniki.engine.find.Check
import app.aniki.engine.find.Event
import app.aniki.engine.find.Found
import app.aniki.engine.find.FoundCase
import app.aniki.engine.find.FoundLink
import app.aniki.engine.find.Leaning
import app.aniki.engine.find.Note
import app.aniki.engine.find.Origin
import app.aniki.engine.find.Saved
import app.aniki.engine.find.Stand
import app.aniki.engine.find.Told
import app.aniki.engine.find.What
import app.aniki.made.Review
import app.aniki.made.Verdict
import app.aniki.ui.EventPage
import app.aniki.ui.FindingPage
import app.aniki.ui.FindingsStory
import app.aniki.ui.LinkWords
import app.aniki.ui.Page
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** S9: what the tab about findings shows, from what a night left behind. */
class FindingsTabTest {
    private val families = mapOf("sleep_hours" to "sleep", "fell_asleep" to "sleep", "steps" to "steps", "walk_hours" to "steps")

    private fun link(x: String, y: String, state: Stand, sure: Double, lag: Int = 0, held: Boolean = false, moves: List<Pair<Long, Stand>> = emptyList()) =
        FoundLink(x, y, lag, 1, Origin.SEARCH, false, held, 20_000, state, sure, 0.0, 100, moves, null, null, null, emptyList())

    private fun found(vararg links: FoundLink, events: List<Event> = emptyList(), check: Check? = null, finished: Long = 20_400) = Found(20_000, finished, links.toList(), events, check, 20)
    private fun trip(lastBefore: Long) = Event(What.TRIP, lastBefore, lastBefore + 4, listOf(Changed("steps", 0.99, 1.0, false)), emptyMap())
    private fun review(date: Long) = Review(Side.WITH, date, date - 27, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), 0.0, null, emptyList(), emptyList())
    private fun of(found: Found?, alone: Found? = null, reviews: List<Review> = emptyList(), left: Set<String> = emptySet()) = FindingsStory.of(found, alone, reviews, left, families)

    @Test
    fun eachPartHasItsRowsOnce() {
        val story = of(
            found(
                link("sleep_hours", "steps", Stand.STANDS, 0.97), link("fell_asleep", "walk_hours", Stand.STANDS, 0.96), link("sleep_hours", "steps", Stand.STANDS, 0.5, lag = 1),
                link("steps", "pickups", Stand.TRIAL, 0.3), link("steps", "screen_hours", Stand.TRIAL, 0.7), link("steps", "app_openings", Stand.TRIAL, 0.09),
                link("walk_hours", "sleep_hours", Stand.FADED, 0.4, lag = 1, moves = listOf(20_100L to Stand.STANDS, 20_200L to Stand.FADED)),
                events = listOf(trip(20_010), trip(20_050), trip(20_300)), check = Check(20_390, 1, null),
            ),
            reviews = listOf(review(20_300), review(20_356)),
        )
        assertNull(story.none)
        assertEquals("what says nearly the same has one row", listOf("sleep_hours>steps>0", "sleep_hours>steps>1"), story.groups.map { it.first.id })
        assertEquals("Also: Walk hours", FindingsStory.also(story.groups[0]) { it.replace('_', ' ').replaceFirstChar(Char::uppercase) })
        assertNull(FindingsStory.also(story.groups[1]) { it })
        assertEquals(listOf("screen_hours", "pickups"), story.trial.map { it.y })
        assertEquals(1, story.less)
        assertEquals(listOf("walk_hours>sleep_hours>1"), story.faded.map { it.id })
        assertEquals("Stood from 20100 to 20200", FindingsStory.stood(story.faded[0], Long::toString))
        assertEquals("a year back, the newest first", listOf(20_300L, 20_050L), story.events.map { it.lastBefore })
        assertEquals(listOf(20_356L, 20_300L), story.reviews.map { it.date })
        assertEquals("On shuffled copies of your days, the same search found something in 1 of 20.", story.fooled)
    }

    @Test
    fun whatIsHeldBackOrSetAsideIsNowhere() {
        val all = Stand.entries.flatMap { state -> listOf(link("steps", "sleep_hours", state, 0.96, lag = state.ordinal, held = true), link("steps", "fell_asleep", state, 0.96, lag = state.ordinal)) }
        val story = of(found(*all.toTypedArray()), left = Stand.entries.map { "link:steps>fell_asleep>${it.ordinal}" }.toSet())
        assertTrue(story.links.isEmpty() && story.groups.isEmpty() && story.trial.isEmpty() && story.less == 0 && story.faded.isEmpty())
        assertTrue(story.none!!.startsWith("Nothing stands yet."))
    }

    @Test
    fun eachCaseWithoutAStandingOneHasItsWords() {
        assertEquals("Not worked out yet. That happens while the phone is on the charger.", of(null).none)
        assertEquals("Nothing yet. Aniki needs at least four weeks of days before it can ask.", of(found()).none)
        assertEquals("Nothing yet. Aniki needs at least four weeks of days before it can ask.", of(found(link("steps", "pickups", Stand.TRIAL, 0.3), finished = -1)).none)
        assertTrue(of(found(link("steps", "pickups", Stand.TRIAL, 0.3))).none!!.startsWith("Nothing stands yet."))
        val empty = of(null)
        assertTrue(empty.events.isEmpty() && empty.reviews.isEmpty() && empty.trial.isEmpty() && empty.less == 0 && !empty.apart)
        assertEquals("Aniki tests itself on shuffled days once there are 12 weeks.", empty.fooled)
    }

    @Test
    fun whenTheTestFailsTooOftenItSaysSo() {
        assertTrue("That is too often" in FindingsStory.fooled(4) && "in 4 of 20" in FindingsStory.fooled(4))
        assertFalse("That is too often" in FindingsStory.fooled(3))
    }

    @Test
    fun theVersionsDifferByWhatStandsInThem() {
        val here = found(link("steps", "sleep_hours", Stand.STANDS, 0.96), link("steps", "pickups", Stand.STANDS, 0.96))
        assertFalse(of(here, found(link("steps", "pickups", Stand.STANDS, 0.99), link("steps", "sleep_hours", Stand.STANDS, 0.98))).apart)
        val without = found(link("steps", "pickups", Stand.STANDS, 0.99), link("steps", "sleep_hours", Stand.TRIAL, 0.5))
        assertTrue(of(here, without).apart)
        assertFalse("what was set aside makes no difference", of(here, without, left = setOf("link:steps>sleep_hours>0")).apart)
    }

    @Test
    fun aSavedQuestionTellsHowItIsDoing() {
        val saved = listOf(Saved("steps", "sleep_hours", 1, 1, 20_300), Saved("pickups", "steps", 0, 1, 20_310), Saved("steps", "woke", 1, -1, 20_320), Saved("steps", "fell_asleep", 2, 1, 20_330), Saved("home_hours", "steps", 1, 1, 20_400))
        val found = found(
            link("steps", "sleep_hours", Stand.TRIAL, 0.35, lag = 1), link("steps", "pickups", Stand.STANDS, 0.96), link("steps", "woke", Stand.FADED, 0.3, lag = 1), link("steps", "fell_asleep", Stand.TRIAL, 0.2, lag = 2, held = true),
            link("steps", "home_hours", Stand.TRIAL, 0.5, lag = 1),
        )
        val story = FindingsStory.of(found, null, emptyList(), emptySet(), families, saved)
        assertEquals("on the same day the order says nothing, and on later ones it does", listOf("steps>sleep_hours>1", "steps>pickups>0", "steps>woke>1", "steps>fell_asleep>2", null), story.yours.map { it.second?.id })
        assertEquals(listOf("100 days, 35% so far", "Standing", "Faded", "100 days, 20% sure", "Its first day comes tonight"), story.yours.map { FindingsStory.doing(it.second, 20, words) })
        assertTrue("without any the fold isn't there", of(found).yours.isEmpty())
        assertEquals("before the first night", listOf(null), FindingsStory.of(null, null, emptyList(), emptySet(), families, saved.take(1)).yours.map { it.second })
    }

    /** 6a.27: cases stand in the same lists, those about the same days in one row, and one with too few times nowhere. */
    @Test
    fun casesStandAmongTheLinks() {
        val words = LinkWords(withCases, { "day $it" }) { x, _ -> "$x" }
        val night = foundCase("since_night", "sleep_hours", sure = 0.96, moves = listOf(20_100L to Stand.STANDS))
        val all = listOf(
            night, foundCase("since>up", "steps", sure = 0.98), foundCase("same", "screen_hours", -1, sure = 0.99),
            foundCase("later", "steps", state = Stand.TRIAL, sure = 0.5), foundCase("next", "steps", state = Stand.TRIAL, sure = 0.6, cases = 2), foundCase("since>down", "steps", -1, state = Stand.TRIAL, sure = 0.05),
            foundCase("night", "sleep_hours", state = Stand.FADED, sure = 0.3, moves = listOf(20_100L to Stand.STANDS, 20_200L to Stand.FADED)),
        )
        val found = Found(20_000, 20_400, emptyList(), emptyList(), null, 20, all)
        fun of(found: Found, alone: Found? = null, left: Set<String> = emptySet()) = FindingsStory.of(found, alone, emptyList(), left, families, entry = words::case)
        val story = of(found)
        assertNull(story.none)
        assertEquals(listOf("same" to emptyList(), "since>up" to listOf("since_night")), story.habits.map { group -> group.first.id to group.also.map { it.id } })
        assertEquals(listOf(null, "Also: sleep_hours"), story.habits.map { group -> FindingsStory.also(group) { it } })
        assertEquals("one seen twice says nothing yet, and neither does the other direction of one that stands", listOf("later") to 0, story.tried.map { it.id } to story.less)
        assertEquals(listOf("night"), story.past.map { it.id })
        assertTrue("what was set aside is gone", of(found, left = setOf("link:same")).habits.none { it.first.id == "same" })
        val one = { state: Stand, sure: Double -> foundCase("since>up", "steps", state = state, sure = sure) }
        val two = { state: Stand -> of(Found(20_000, 20_400, emptyList(), emptyList(), null, 20, listOf(one(state, 0.4), foundCase("since>down", "steps", -1, state = Stand.TRIAL, sure = 0.9)))) }
        assertEquals("once one direction has faded, the other may be told", listOf("since>down"), two(Stand.FADED).tried.map { it.id })
        assertEquals("while it stands the other says nothing new", emptyList<String>() to 0, two(Stand.STANDS).let { s -> s.tried.map { it.id } to s.less })
        val aside = of(Found(20_000, 20_400, emptyList(), emptyList(), null, 20, listOf(one(Stand.TRIAL, 0.9), foundCase("since>down", "steps", -1, state = Stand.TRIAL, sure = 0.2))), left = setOf("link:since>up"))
        assertEquals("setting one aside doesn't bring up the other", emptyList<String>() to 0, aside.tried.map { it.id } to aside.less)
        assertFalse(of(found, found).apart)
        assertTrue("one that stands only here is said to", of(found, Found(20_000, 20_400, emptyList(), emptyList(), null, 20, all.drop(1))).apart)

        fun page(id: String, alone: Found? = null, verdicts: Map<String, Verdict> = emptyMap()) = FindingPage.of(id, found, alone, verdicts, withCases.measures, words)!!
        val page = page("since_night", Found(20_000, 20_400, emptyList(), emptyList(), null, 20))
        assertEquals("In the days after days with a long swim, there is mostly a long night." to "Standing since day 20100", page.sentence to page.state)
        assertEquals(listOf("day 20100: it came to stand"), page.went)
        assertEquals(listOf("measure:sleep_hours"), page.measures.map { it.page })
        assertEquals(listOf("finding:since>up"), page.others.map { it.page })
        assertEquals("From the devices alone it can't be seen", page.alone)
        assertNull(page("since_night", found).alone)
        assertTrue(page("same", verdicts = mapOf("link:same" to Verdict("", Verdict.LEAVE))).hidden)
        assertNull(FindingPage.of("gone", found, null, emptyMap(), withCases.measures, words))
    }

    /** 6a.35: what stands beside a finding, each line with the title of its tool as the way to its page. */
    @Test
    fun moreAboutAFinding() {
        val aside = Aside(listOf(Told("wallpaper", 20_390, Note("It holds on weekends as well.")), Told("gone", 20_391, Note("A third line.")), Told("operator", 20_390, null), Told("car", 20_389, Note("A hidden cause would have to be strong.", most = 0.6))))
        val link = FoundLink("steps", "sleep_hours", 1, 1, Origin.SEARCH, false, false, 20_000, Stand.TRIAL, 0.99, 0.0, 100, emptyList(), null, null, null, emptyList(), aside)
        fun more(id: String, found: Found) = FindingPage.of(id, found, null, emptyMap(), Register.own.measures, words)!!.more.map { Triple(it.title, it.about, it.page) }
        val title = { id: String -> Register.own.tools.first { it.id == id }.title }
        assertEquals(
            "in the order of the tools, and without the one that had nothing to say",
            listOf(Triple("A hidden cause would have to be strong.", title("car"), Page.tool("car")), Triple("A third line.", null, null), Triple("It holds on weekends as well.", title("wallpaper"), Page.tool("wallpaper"))),
            more(link.id, found(link)),
        )
        assertTrue("none, none", more("steps>sleep_hours>1", found(link("steps", "sleep_hours", Stand.STANDS, 0.97, lag = 1))).isEmpty())
        val case = FoundCase("swim", "A question", "steps", 1, Stand.TRIAL, 0.99, 0.0, 9, emptyList(), 0.5, aside)
        assertEquals(3, more("swim", Found(20_000, 20_400, emptyList(), emptyList(), null, 20, listOf(case))).size)
        assertEquals("what chance could do goes by what is believed", "Chance, with 1%", words.facts(case, 20).toMap()["What else could explain it"])
        assertEquals("60% sure", words.facts(case, 20).toMap()["How sure"])
    }

    private val words = LinkWords(Register.own, { "day $it" }) { x, _ -> "$x" }
    private fun page(id: String, found: Found?, alone: Found? = null, verdicts: Map<String, Verdict> = emptyMap()) = FindingPage.of(id, found, alone, verdicts, Register.own.measures, words)

    @Test
    fun thePageOfALinkHasEachPartOrDoesWithout() {
        val moves = listOf(20_100L to Stand.STANDS, 20_200L to Stand.FADED, 20_300L to Stand.STANDS)
        val one = link("steps", "sleep_hours", Stand.STANDS, 0.96, lag = 1, moves = moves)
        val full = page("steps>sleep_hours>1", found(one, link("walk_hours", "sleep_hours", Stand.STANDS, 0.97, lag = 1)), found(link("steps", "sleep_hours", Stand.TRIAL, 0.41, lag = 1)))!!
        assertEquals(words.sentence("steps", "sleep_hours", 1, 1), full.sentence)
        assertEquals("the last time it came to stand", "Standing since day 20300", full.state)
        assertEquals("How sure" to "96% sure", full.facts.first())
        assertEquals(listOf("day 20100: it came to stand", "day 20200: it faded", "day 20300: it came to stand"), full.went)
        assertEquals(listOf("measure:steps", "measure:sleep_hours"), full.measures.map { it.page })
        assertEquals("From the devices alone: on trial, 41% sure", full.alone)
        assertTrue(full.word == null && !full.hidden)

        val bare = page("steps>pickups>0", found(link("steps", "pickups", Stand.TRIAL, 0.3)), found(link("steps", "pickups", Stand.TRIAL, 0.3)))!!
        assertEquals("On trial since day 20000", bare.state)
        assertTrue(bare.went.isEmpty() && bare.others.isEmpty() && bare.alone == null)
        assertEquals("From the devices alone it can't be seen", page("steps>pickups>0", found(link("steps", "pickups", Stand.TRIAL, 0.3)), found())!!.alone)
        assertNull("while the other version hasn't been worked out, nothing is said of it", page("steps>pickups>0", found(link("steps", "pickups", Stand.TRIAL, 0.3)), null)!!.alone)
        assertNull("a finding that is gone", page("steps>pickups>1", found(link("steps", "pickups", Stand.TRIAL, 0.3))))
        assertNull(page("steps>pickups>1", null))
    }

    @Test
    fun thePageSaysWhatEachSourceIsWorth() {
        val id = "steps>sleep_hours>1"
        val one = link("steps", "sleep_hours", Stand.STANDS, 0.96, lag = 1)
        fun review(sign: Int, vararg without: Leaning) = Review(Side.WITH, 20_328, 20_301, listOf(Review.Standing(id, sign, 0.97)), emptyList(), emptyList(), emptyList(), emptyList(), 0.0, null, emptyList(), emptyList(), without.toList())
        val told = arrayOf(Leaning(id, "phone.steps", 0.97, 0.9499), Leaning("steps>pickups>0", "phone.steps", 0.97, 0.2), Leaning(id, "health", 0.97, 0.3), Leaning(id, "phone.screen", 0.97, 0.95))
        fun page(link: FoundLink, review: Review?) = FindingPage.of(id, found(link), null, emptyMap(), Register.own.measures, words, review)!!.without.map { FindingPage.without(it.less, it.source) }
        assertEquals(listOf("Without phone.steps: only 94% sure", "Without health: it can't be seen", "Without phone.screen: it still stands"), page(one, review(1, *told)))
        assertTrue("an older review has none", page(one, Review.read(review(1).json().replace(Regex(",\\s*\"without\":\\s*\\[]"), ""))).isEmpty())
        assertTrue("no review yet", page(one, null).isEmpty())
        assertTrue("it said the opposite then", page(one, review(-1, *told)).isEmpty())
        assertTrue("it stands no more", page(link("steps", "sleep_hours", Stand.FADED, 0.3, lag = 1), review(1, *told)).isEmpty())
    }

    @Test
    fun whatSaysNearlyTheSameIsNamedUnlessItIsHidden() {
        val family = Register.own.measures.groupBy { it.family }.values.first { it.size > 1 }.map { it.id }
        val other = Register.own.measures.first { it.family != Register.own.measure(family[0])!!.family }.id
        fun one(x: String, held: Boolean = false) = link(x, other, Stand.STANDS, 0.96, held = held)
        assertEquals(listOf("finding:${family[1]}>$other>0"), page("${family[0]}>$other>0", found(one(family[0]), one(family[1])))!!.others.map { it.page })
        assertTrue(page("${family[0]}>$other>0", found(one(family[0]), one(family[1], held = true)))!!.others.isEmpty())
        assertTrue(page("${family[0]}>$other>0", found(one(family[0]), one(family[1])), verdicts = mapOf("link:${family[1]}>$other>0" to Verdict("", Verdict.LEAVE)))!!.others.isEmpty())
    }

    @Test
    fun aWordBelongsToItsSentenceAndHidingHoldsAlways() {
        val here = found(link("steps", "pickups", Stand.STANDS, 0.96))
        val said = words.sentence("steps", "pickups", 0, 1)
        fun with(says: String, word: String) = page("steps>pickups>0", here, verdicts = mapOf("link:steps>pickups>0" to Verdict(says, word)))!!
        assertEquals(Verdict.RIGHT, with(said, Verdict.RIGHT).word)
        assertNull("it said the opposite then", with(words.sentence("steps", "pickups", 0, -1), Verdict.WRONG).word)
        assertTrue(with("something else", Verdict.LEAVE).hidden && !with(said, Verdict.WRONG).hidden)
    }

    @Test
    fun thePageOfAnEventNamesWhatChanged() {
        val page = EventPage.of(What.TRIP, 20_050, found(events = listOf(trip(20_050))), Register.own.measures, words)!!
        assertEquals("After the trip from day 20051 to day 20053", page.title)
        assertEquals(listOf("Steps: higher than before, at first"), page.lines)
        assertEquals(listOf("measure:steps"), page.measures.map { it.page })
        val quiet = EventPage.of(What.HOME, 20_050, found(events = listOf(Event(What.HOME, 20_050, 20_051, emptyList(), emptyMap()))), Register.own.measures, words)!!
        assertTrue(quiet.lines == listOf("Nothing was clearly different afterwards") && quiet.measures.isEmpty())
        assertNull(EventPage.of(What.WORK, 20_050, found(events = listOf(trip(20_050))), Register.own.measures, words))
    }
}
