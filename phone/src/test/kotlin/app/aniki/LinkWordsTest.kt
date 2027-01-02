package app.aniki

import app.aniki.engine.Register
import app.aniki.engine.find.Aside
import app.aniki.engine.find.Changed
import app.aniki.engine.find.Event
import app.aniki.engine.find.FoundCondition
import app.aniki.engine.find.FoundCase
import app.aniki.engine.find.FoundLink
import app.aniki.engine.find.Note
import app.aniki.engine.find.Origin
import app.aniki.engine.find.Other
import app.aniki.engine.find.Rival
import app.aniki.engine.find.Size
import app.aniki.engine.find.Stand
import app.aniki.engine.find.Thirds
import app.aniki.engine.find.Told
import app.aniki.engine.find.What
import app.aniki.ui.LinkWords
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private val banned = Regex("(?i)\\bbecause\\b|\\bmakes\\b|\\bleads to\\b|\\beffect\\b")

/** A register with cases of each shape, about invented habits. */
internal val withCases: Register = Register.of(
    mapOf("common" to Register::class.java.getResource("/register/common.json")!!.readText()),
    six = mapOf(
        "invented" to listOf(
            case("same", "matched", "screen_hours", "\"lag\": 0", -1), case("night", "matched", "sleep_hours", "\"lag\": 1"), case("next", "matched", "steps", "\"lag\": 1"), case("later", "matched", "steps", "\"lag\": 2"),
            case("since", "after", "steps", "\"begin\": 0, \"end\": 3", 0), case("since_night", "after", "sleep_hours", "\"begin\": 0, \"end\": 3"), case("until", "before", "steps", "\"begin\": 7, \"end\": 1", -1),
        ).joinToString(",", """{ "chapter": "tools", "measures": [], "methods": [], "questions": [], "tools": [], "cases": [""", "] }"),
    ),
)

private fun case(id: String, shape: String, measure: String, when_: String, sign: Int = 1) =
    """{ "id": "$id", "title": "A question", "shape": "$shape", "mark": "invented", "${if (shape == "before") "x" else "y"}": "$measure", $when_, "sign": $sign, "words": "days with a long swim", "origin": "invented" }"""

internal fun foundCase(id: String, outcome: String, sign: Int = 1, state: Stand = Stand.STANDS, sure: Double = 0.97, cases: Int = 9, middle: Double? = 0.5, moves: List<Pair<Long, Stand>> = emptyList()) =
    FoundCase(id, "A question", outcome, sign, state, sure, 0.0, cases, moves, middle)

/** 5c.28: what Aniki found, said in plain words. */
class LinkWordsTest {
    private val register = Register.own
    private val words = LinkWords(register, { "day $it" }, { x, unit -> "${if (x == x.toLong().toDouble()) x.toLong().toString() else x.toString()} $unit" })

    private fun link(
        x: String, y: String, lag: Int, sign: Int,
        origin: Origin = Origin.SEARCH, yours: Boolean = false, held: Boolean = false, named: Long? = null,
        state: Stand = Stand.STANDS, sure: Double = 0.8, days: Int = 30,
        size: Size? = null, thirds: Thirds? = null, rival: Rival? = null,
        conditions: List<FoundCondition> = emptyList(), aside: Aside = Aside.NONE,
    ) = FoundLink(x, y, lag, sign, origin, yours, held, named, state, sure, 0.0, days, emptyList(), size, thirds, rival, conditions, aside)

    private fun factsOf(link: FoundLink, asked: Int = 20) = words.facts(link, asked)

    private fun fact(link: FoundLink, name: String, asked: Int = 20): String? = factsOf(link, asked).firstOrNull { it.first == name }?.second

    /** 6a.27 */
    @Test
    fun aCaseHasASentenceForEachShape() {
        assertEquals(emptyList<String>(), withCases.refused.map { "$it" })
        val words = LinkWords(withCases, { "day $it" }) { x, _ -> "$x" }
        val said = listOf(
            foundCase("same", "screen_hours", -1) to "On days with a long swim, there are mostly few hours at the screen.",
            foundCase("night", "sleep_hours") to "After days with a long swim, the next night mostly brings a long night.",
            foundCase("next", "steps") to "The day after days with a long swim, there are mostly many steps.",
            foundCase("later", "steps") to "Two days after days with a long swim, there are mostly many steps.",
            foundCase("since>down", "steps", -1) to "In the days after days with a long swim, there are mostly few steps.",
            foundCase("until", "steps", -1) to "In the days before days with a long swim, there are mostly few steps.",
        )
        for ((case, sentence) in said) assertEquals(sentence, words.sentence(case))
        assertEquals("one that the register no longer has keeps its title", "A question", words.sentence(foundCase("gone", "steps")))
        assertEquals(
            listOf("How sure" to "97% sure", "How strong" to "Modest", "Rests on" to "9 times", "Asked since" to "Before Aniki looked, so all your days count", "What else could explain it" to "Chance, with 3%", "What would change it" to "Times on which it doesn't hold. Below 50% it counts as faded"),
            words.facts(foundCase("same", "screen_hours"), 20),
        )
        fun strong(middle: Double?) = words.facts(foundCase("same", "screen_hours", -1, middle = middle), 20).firstOrNull { it.first == "How strong" }?.second
        assertEquals("the other way than the sentence says counts as weak", listOf("Strong", "Strong", "Modest", "Weak", "Weak", null), listOf(-0.8, -1.2, -0.4, -0.39, 1.2, null).map(::strong))
        assertEquals("97% sure, which isn't enough yet among 20 questions", words.facts(foundCase("same", "screen_hours", state = Stand.TRIAL), 20).first().second)
        for (m in withCases.measures) for (sign in listOf(1, -1)) words.sentence(foundCase("since", m.id, sign)).let { assertFalse(it, banned.containsMatchIn(it)) }
    }

    /** 6a.27 */
    @Test
    fun severalThingsAreAndOneIs() {
        val several = listOf("many steps", "few measures done", "slow replies", "many hours at work", "cravings for heavy food", "fewer racing thoughts", "long times awake in the night", "only short times at the phone")
        val single = listOf("a long night", "less weakness", "less fog in the head", "much time outdoors", "a lower stress score", "one very long time at the phone")
        assertEquals(several to emptyList<String>(), several.filter { LinkWords.several(it) } to single.filter { LinkWords.several(it) })
    }

    // The sentence of a link, one per row of the table

    @Test
    fun bothNightOrNeitherMostlyComeTogether() {
        assertEquals(
            "A warm night outside and a short night mostly come together.",
            words.sentence("night_outside", "sleep_hours", 0, -1),
        )
        assertEquals(
            "Many hours at the screen and one very long time at the phone mostly come together.",
            words.sentence("screen_hours", "longest_look", 0, 1),
        )
    }

    @Test
    fun aNightAndADayAfterIt() {
        assertEquals(
            "After a long night, the day mostly brings only short times at the phone.",
            words.sentence("sleep_hours", "longest_look", 0, -1),
        )
    }

    @Test
    fun aDayBeforeTheNightAfterIt() {
        assertEquals(
            "After a late bedtime, the day mostly brings many hours at the screen.",
            words.sentence("screen_hours", "fell_asleep", 0, 1),
        )
        assertEquals(
            "After a late bedtime, the day mostly brings few hours at the screen.",
            words.sentence("screen_hours", "fell_asleep", 0, -1),
        )
    }

    @Test
    fun lagOneWithANightAfterwards() {
        assertEquals(
            "After a day with many hours at the screen, the next night mostly brings a late bedtime.",
            words.sentence("screen_hours", "fell_asleep", 1, 1),
        )
        assertEquals(
            "After a long night, the next night mostly brings an early bedtime.",
            words.sentence("sleep_hours", "fell_asleep", 1, -1),
        )
    }

    @Test
    fun lagOneWithoutANight() {
        assertEquals(
            "The day after a long night mostly brings one very long time at the phone.",
            words.sentence("sleep_hours", "longest_look", 1, 1),
        )
    }

    @Test
    fun twoAndThreeDaysAfterWithANight() {
        assertEquals(
            "Two days after many hours at the screen, the night mostly brings a late bedtime.",
            words.sentence("screen_hours", "fell_asleep", 2, 1),
        )
        assertEquals(
            "Three days after a long night, the night mostly brings an early bedtime.",
            words.sentence("sleep_hours", "fell_asleep", 3, -1),
        )
    }

    @Test
    fun twoAndThreeDaysAfterWithoutANight() {
        assertEquals(
            "Two days after many hours at the screen, there is mostly only short times at the phone.",
            words.sentence("screen_hours", "longest_look", 2, -1),
        )
        assertEquals(
            "Three days after a long night, there is mostly one very long time at the phone.",
            words.sentence("sleep_hours", "longest_look", 3, 1),
        )
    }

    // The facts of a link

    @Test
    fun howSureIsRoundedAndHeldAt99() {
        assertEquals("80% sure", fact(link("sleep_hours", "screen_hours", 0, 1, sure = 0.8), "How sure"))
        assertEquals("99% sure", fact(link("sleep_hours", "screen_hours", 0, 1, sure = 0.999), "How sure"))
    }

    @Test
    fun aLinkThatWaitsSaysSoAmongTheQuestions() {
        val waiting = link("sleep_hours", "screen_hours", 0, 1, origin = Origin.ADVANCE, state = Stand.TRIAL, sure = 0.97)
        assertEquals("97% sure, which isn't enough yet among 20 questions", fact(waiting, "How sure", asked = 20))
        assertEquals("97% so far, which isn't enough yet among 20 questions", words.soFar(waiting, 20))
        val searching = link("sleep_hours", "screen_hours", 0, 1, origin = Origin.SEARCH, state = Stand.TRIAL, sure = 0.97)
        assertEquals("97% sure", fact(searching, "How sure", asked = 20))
        assertEquals("97% so far", words.soFar(searching, 20))
        val unsure = link("sleep_hours", "screen_hours", 0, 1, origin = Origin.ADVANCE, state = Stand.TRIAL, sure = 0.90)
        assertEquals("90% so far", words.soFar(unsure, 20))

        fun case(state: Stand, sure: Double) = FoundCase("a_habit", "A habit", "sleep_hours", 1, state, sure, 0.0, 9, emptyList(), 0.5)
        assertEquals("97% so far, which isn't enough yet among 1 question", words.soFar(case(Stand.TRIAL, 0.97), 1))
        assertEquals("90% so far", words.soFar(case(Stand.TRIAL, 0.90), 20))
        assertEquals("", words.soFar(case(Stand.STANDS, 0.97), 20))
    }

    @Test
    fun howStrongNamesTheSizeAndItsShare() {
        assertEquals(
            "Strong, it accounts for about 18% of the day-to-day difference",
            fact(link("sleep_hours", "screen_hours", 0, 1, size = Size(0.42, 0.3, 0.5, 100)), "How strong"),
        )
        assertEquals(
            "Modest, it accounts for about 9% of the day-to-day difference",
            fact(link("sleep_hours", "screen_hours", 0, 1, size = Size(-0.30, -0.4, -0.2, 100)), "How strong"),
        )
        assertEquals(
            "Weak, it accounts for about 1% of the day-to-day difference",
            fact(link("sleep_hours", "screen_hours", 0, 1, size = Size(0.05, 0.0, 0.1, 100)), "How strong"),
        )
        assertEquals(null, fact(link("sleep_hours", "screen_hours", 0, 1), "How strong"))
    }

    @Test
    fun thirdsAreSaidInTheUnitOfTheSecondMeasure() {
        val one = link("screen_hours", "sleep_hours", 1, 1, thirds = Thirds(6.0, 9.0))
        assertEquals("9 hours in the middle", fact(one, "After many hours at the screen"))
        assertEquals("6 hours in the middle", fact(one, "After few hours at the screen"))
        val sameDay = link("screen_hours", "sleep_hours", 0, 1, thirds = Thirds(6.0, 9.0))
        assertEquals("9 hours in the middle", fact(sameDay, "With many hours at the screen"))
        assertEquals("6 hours in the middle", fact(sameDay, "With few hours at the screen"))
        assertEquals(null, fact(link("screen_hours", "sleep_hours", 1, 1), "After many hours at the screen"))
    }

    @Test
    fun restsOnCountsTheDays() {
        assertEquals("30 days", fact(link("sleep_hours", "screen_hours", 0, 1, days = 30), "Rests on"))
        assertEquals("1 day", fact(link("sleep_hours", "screen_hours", 0, 1, days = 1), "Rests on"))
    }

    @Test
    fun askedSinceTellsHowTheLinkCameAbout() {
        assertEquals(
            "Before Aniki looked, so all your days count",
            fact(link("sleep_hours", "screen_hours", 0, 1, origin = Origin.ADVANCE), "Asked since"),
        )
        assertEquals(
            "You saved it on day 100",
            fact(link("sleep_hours", "screen_hours", 0, 1, origin = Origin.YOURS, named = 100), "Asked since"),
        )
        assertEquals(
            "day 100",
            fact(link("sleep_hours", "screen_hours", 0, 1, origin = Origin.SEARCH, named = 100), "Asked since"),
        )
    }

    /** A tool that says it is less sure says nothing about chance. */
    @Test
    fun aLimitChangesHowSureItIsAndNotHowLikelyChanceIs() {
        val link = link("sleep_hours", "screen_hours", 0, 1, state = Stand.TRIAL, sure = 0.97, rival = Rival(Other.CHANCE, null), aside = Aside(listOf(Told("a", 1, Note("no", most = 0.6)))))
        assertEquals("60% sure", fact(link, "How sure")!!.substringBefore(','))
        assertEquals("Chance, with 3%", fact(link, "What else could explain it"))
    }

    @Test
    fun whatElseCouldExplainIt() {
        assertEquals(
            "Chance, with 20%",
            fact(link("sleep_hours", "screen_hours", 0, 1, sure = 0.8, rival = Rival(Other.CHANCE, null)), "What else could explain it"),
        )
        assertEquals(
            "Chance, with 1%",
            fact(link("sleep_hours", "screen_hours", 0, 1, sure = 0.999, rival = Rival(Other.CHANCE, null)), "What else could explain it"),
        )
        assertEquals(
            "\"At the screen\", which goes with both",
            fact(link("sleep_hours", "screen_hours", 0, 1, rival = Rival(Other.THIRD, "screen_hours")), "What else could explain it"),
        )
        assertEquals(
            "The other way round: the second may come first",
            fact(link("sleep_hours", "screen_hours", 0, 1, rival = Rival(Other.REVERSE, null)), "What else could explain it"),
        )
        assertEquals(null, fact(link("sleep_hours", "screen_hours", 0, 1), "What else could explain it"))
    }

    @Test
    fun strongerConditionsThatStand() {
        val one = link(
            "sleep_hours", "screen_hours", 0, 1,
            conditions = listOf(
                FoundCondition("sleep_hours", true, Stand.STANDS, 0.98, 10),
                FoundCondition("screen_hours", false, Stand.STANDS, 0.98, 11),
                FoundCondition("weekend", true, Stand.STANDS, 0.98, 12),
                FoundCondition("weekend", false, Stand.STANDS, 0.98, 13),
                FoundCondition("steps", true, Stand.TRIAL, 0.9, 14),
            ),
        )
        assertEquals(
            listOf(
                "while there is a long night",
                "while there is few hours at the screen",
                "on weekends",
                "on weekdays",
            ),
            factsOf(one).filter { it.first == "Stronger" }.map { it.second },
        )
    }

    @Test
    fun whatWouldChangeItIsAlwaysThere() {
        val facts = factsOf(link("sleep_hours", "screen_hours", 0, 1))
        assertEquals("Days on which it doesn't hold. Below 50% it counts as faded", facts.last().let { if (it.first == "What would change it") it.second else null })
        assertTrue(facts.any { it.first == "What would change it" })
    }

    @Test
    fun everyTextStaysClearOfWordsThatClaimCause() {
        val ids = register.measures.map { it.id }
        for (x in ids) {
            for (y in ids) {
                if (x == y) continue
                for (lag in 0..3) {
                    for (sign in listOf(1, -1)) {
                        val said = words.sentence(x, y, lag, sign)
                        assertFalse("$x, $y, $lag, $sign: $said", banned.containsMatchIn(said))
                    }
                }
            }
        }
        assertFalse(banned.containsMatchIn(LinkWords.NOT_WHY))
    }

    @Test
    fun theLineBelowEveryList() {
        assertEquals("It says what goes together, not why.", LinkWords.NOT_WHY)
    }

    // Events

    @Test
    fun eventTitles() {
        val changed = emptyList<Changed>()
        assertEquals(
            "After the trip from day 101 to day 104",
            words.title(Event(What.TRIP, 100, 105, changed, emptyMap())),
        )
        assertEquals(
            "After you moved home around day 200",
            words.title(Event(What.HOME, 190, 200, changed, emptyMap())),
        )
        assertEquals(
            "After your place of work changed around day 200",
            words.title(Event(What.WORK, 190, 200, changed, emptyMap())),
        )
    }

    @Test
    fun eventLinesTellWhatChanged() {
        val changed = listOf(
            Changed("sleep_hours", 0.01, 0.5, lasted = true),
            Changed("screen_hours", 0.02, -0.4, lasted = false),
        )
        assertEquals(
            listOf(
                "Asleep at night: higher than before, and it stayed so",
                "At the screen: lower than before, at first",
            ),
            words.lines(Event(What.TRIP, 100, 105, changed, emptyMap())),
        )
    }

    @Test
    fun eventLineWithAnExplanation() {
        val changed = listOf(Changed("sleep_hours", 0.01, 0.5, lasted = true))
        assertEquals(
            listOf("Asleep at night: higher than before, and it stayed so, but there was a new kind of reading at that time"),
            words.lines(Event(What.TRIP, 100, 105, changed, mapOf("sleep_hours" to "a new kind of reading"))),
        )
    }

    @Test
    fun eventWithNothingChanged() {
        assertEquals(
            listOf("Nothing was clearly different afterwards"),
            words.lines(Event(What.TRIP, 100, 105, emptyList(), emptyMap())),
        )
    }
}
