package app.aniki

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.aniki.core.Entry
import app.aniki.engine.Chapter
import app.aniki.engine.Contest
import app.aniki.engine.Day
import app.aniki.engine.Figure
import app.aniki.engine.Forecast
import app.aniki.engine.Forecasts
import app.aniki.engine.NightForecasts
import app.aniki.engine.Question
import app.aniki.engine.Register
import app.aniki.engine.Result
import app.aniki.engine.Rival
import app.aniki.engine.Side
import app.aniki.engine.Standing
import app.aniki.made.Both
import app.aniki.made.Scribe
import app.aniki.store.Ledger
import app.aniki.ui.Portrait
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val DAY = 24 * 3_600_000L

/** E31: the lead is read from the forecasts in the ledger, and the screens get the result that leads. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ChoiceKeptTest {
    private val app = ApplicationProvider.getApplicationContext<Context>()
    private val register = Register.own
    private val first = 20_000L
    private val days = 5 * 365
    private var clock = (first + days + 2) * DAY

    private fun result(id: String, side: Side, says: String, more: Map<String, Any?> = emptyMap()) =
        Result(id, register.method(id)!!.version, side, Standing.RUNS, mapOf("says" to says, "sure" to 0.8, "days" to 100) + more, first, first + days - 1)

    @Test
    fun theStoredForecastsDecideWhichResultIsShown() {
        val methods = register.methods.filter { it.compute in Forecasts.FORMS }
        val ledger = Ledger(app, "phone", "invented", "test", "choice.db") { clock }
        val both = Both(app, null)
        val scribe = Scribe(app, ledger, both) { clock }
        val figures = methods.map { it.reads.first().first() }.distinct().flatMap { m -> (0 until days).map { Figure(m, first + it, 6.0 + it % 2, "watch", 1.0, emptyMap()) } }
        for (side in Side.entries) {
            both.of(side).put(Chapter(1, first * DAY, (first + days) * DAY, true, days = (0 until days).map { Day(first + it, (first + it) * DAY, (first + it + 1) * DAY, true) }, zones = mapOf(0L to 0), figures = figures), 0, register.print)
        }
        // Each method asks a question of its own, or they would compete with each other as well.
        fun limit(id: String) = 6 + (methods.indexOfFirst { it.id == id } + 1.0) / (methods.size + 1)
        // With the days of the phase the forecasts were better, on every night of five years.
        val entries = (0 until days).flatMap { d ->
            Side.entries.map { side ->
                val rows = methods.flatMap { m ->
                    Forecasts.CHOICES.map { choice ->
                        val p = if (choice == "phase") 0.4 else 0.9
                        Forecast(linkedMapOf("method" to m.id, "version" to m.version, "choice" to choice, "measure" to m.reads.first().first(), "yes" to p, "below" to limit(m.id), "base" to 0.5))
                    }
                }
                val t = (first + d) * DAY - DAY / 12
                Entry.packed(Forecasts.STREAM, t, t, 0, 1, NightForecasts.of(side, "day", first + d, first + d, rows).json(), "${side.name.lowercase()}/day/${first + d}/1")
            }
        }
        ledger.append(entries)
        println("${entries.size} entries of ${methods.size * 3} rows: ${entries.sumOf { it.body.size } / 1024} KiB stored")
        for (side in Side.entries) {
            val made = both.of(side)
            made.put(result("short_nights", side, "over all"), "s")
            made.other("short_nights", "phase", result("short_nights", side, "of the phase", mapOf("of_days" to "since 3 March")), "s")
        }
        assertEquals("over all", both.with.results().getValue("short_nights").says["says"])

        val began = System.nanoTime()
        // No time for the methods: the lead alone is worked out.
        scribe.work { false }
        println("the lead of five years took ${(System.nanoTime() - began) / 1_000_000} ms")
        assertNull(scribe.trouble)

        // The whole of the contest is kept: who leads, since when, and how the others did.
        for (side in Side.entries) {
            val contests = both.of(side).contests()
            assertEquals(methods.size, contests.size)
            val outcome = contests.getValue(Question(side, "day", register.method("short_nights")!!.reads.first().first(), below = limit("short_nights")))
            val version = register.method("short_nights")!!.version
            assertEquals(Rival("short_nights", version, "phase"), outcome.leader)
            val change = outcome.changes.single()
            assertEquals(listOf(Rival("short_nights", version, "all"), outcome.leader, Forecasts.CHOICES.size - 1), listOf(change.from, change.to, change.attempts))
            assertTrue("$change", change.days >= 28 && change.errors > 2.5)
            assertEquals(Forecasts.CHOICES, outcome.rivals.keys.map { it.choice }.toSet())
            assertEquals(days, outcome.rivals.getValue(outcome.leader).days)
            assertEquals((0.4 * 0.4 + 0.6 * 0.6) / 2, outcome.rivals.getValue(outcome.leader).mean, 0.001)
        }

        // A night drops what came of methods that are gone, and keeps the rest.
        for (side in Side.entries) {
            val made = both.of(side)
            assertEquals("of the phase", made.results().getValue("short_nights").says["says"])
            assertEquals("over all", made.all().getValue("short_nights").says["says"])
        }
        val shown = Portrait.of(both.with.results(), null, Side.WITH, register, { "" }, { it })
        val facts = shown.chapters.flatMap { it.said }.single { it.method == "short_nights" }.facts.toMap()
        assertEquals("100 days, since 3 March", facts["What it rests on"])

        // Without the other result, all days are shown again.
        both.with.other("short_nights", "phase", null, "s")
        assertEquals("over all", both.with.results().getValue("short_nights").says["says"])
        assertTrue(both.with.others("phase").isEmpty())
    }

    /** E34: what an old version says is kept beside the present one, and is shown where it leads. */
    @Test
    fun anOldVersionIsShownWhereItLeads() {
        val both = Both(app, null)
        val made = both.with
        val key = Side.WITH to "short_nights"
        fun of(version: Int, says: String) = result("short_nights", Side.WITH, says).let { Result(it.method, version, it.side, it.standing, it.says, it.from, it.to, it.used) }
        both.begin("short_nights", Side.WITH)
        both.begin("short_nights@1", Side.WITH)
        both.put(of(2, "now"), "s2")
        both.older(of(1, "earlier"), "short_nights@1", "s1")
        both.other("short_nights", Side.WITH, "phase", of(2, "now, of the phase"), "s3")
        both.other("short_nights@1", Side.WITH, "phase", of(1, "earlier, of the phase"), "s3")
        fun shown() = made.results().mapValues { (_, it) -> it.version to it.says["says"] }
        assertEquals(mapOf("short_nights" to (2 to "now")), shown())
        assertEquals(setOf("short_nights", "short_nights@1"), made.named("all").keys)
        assertEquals(listOf("s2", "s1"), listOf("short_nights", "short_nights@1").map { both.stamps()[it to Side.WITH] })
        assertEquals("another choice has a stamp of its own", listOf("s3", "s3"), listOf("short_nights@phase", "short_nights@1@phase").map { both.stamps()[it to Side.WITH] })
        assertEquals("a page hears of the present one alone", setOf("short_nights"), made.begun().keys)
        assertEquals(2, both.begun().size)

        val question = Question(Side.WITH, "day", "sleep_hours", below = 6.0)
        fun lead(version: Int, choice: String, versions: Map<Pair<Side, String>, Int>, choices: Map<Pair<Side, String>, String>) =
            made.lead(Forecasts.Contests(mapOf(question to Contest.Outcome(Rival("short_nights", version, choice), emptyList(), listOf(1, 2).associate { Rival("short_nights", it, "all") to Contest.Stand(30, 0.1, 20_000) })), choices, versions))
        lead(1, "all", mapOf(key to 1), emptyMap())
        assertEquals(mapOf("short_nights" to (1 to "earlier")), shown())
        assertEquals("as it leads, and as it is shown", setOf(Triple("short_nights", 1, "all")), made.leaders())
        lead(1, "phase", mapOf(key to 1), mapOf(key to "phase"))
        assertEquals(mapOf("short_nights" to (1 to "earlier, of the phase")), shown())
        both.other("short_nights@1", Side.WITH, "phase", null, "s3")
        assertEquals("with nothing for that choice tonight it is still the one that leads", mapOf("short_nights" to (1 to "earlier")), shown())
        both.other("short_nights@1", Side.WITH, "phase", of(1, "earlier, of the phase"), "s3")
        lead(2, "phase", emptyMap(), mapOf(key to "phase"))
        assertEquals(mapOf("short_nights" to (2 to "now, of the phase")), shown())
        assertEquals(setOf(Triple("short_nights", 2, "phase")), made.leaders())

        // A version that is no longer in the register goes, and the present one stays.
        both.keep(setOf("short_nights"))
        assertEquals(setOf("short_nights"), made.named("all").keys + made.named("phase").keys)
        assertEquals(setOf("short_nights" to Side.WITH), both.begun().keys)
    }
}
