package app.aniki

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.engine.Chapter
import app.aniki.engine.Chronicle
import app.aniki.engine.Day
import app.aniki.engine.Figure
import app.aniki.engine.Invented
import app.aniki.engine.Register
import app.aniki.engine.Side
import app.aniki.engine.find.Found
import app.aniki.engine.find.FoundLink
import app.aniki.engine.find.Origin
import app.aniki.engine.find.Stand
import app.aniki.made.Scribe
import app.aniki.made.saved
import app.aniki.ui.Asker
import app.aniki.ui.Log
import app.aniki.ui.Look
import app.aniki.ui.Offer
import app.aniki.ui.Reply
import app.aniki.ui.Story
import app.aniki.ui.Worked
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Random

private const val HOUR = 3_600_000L

/** S7: what the question bar says, from a ledger to the words on the screen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AskTest {
    private val app = ApplicationProvider.getApplicationContext<Context>() as Aniki

    private fun asker(side: Side) = Story(app, Log(app), side).let { Asker(app, it, Worked(app, it)) }
    private fun Reply.opens(page: String) = rests.flatMap { it.some }.any { it.page.startsWith(page) }

    @Test
    fun nothingRecordedIsNoError() = runBlocking {
        for (question in listOf("how long did I sleep last week", "when did I last work out", "how do weekends differ from weekdays")) assertEquals("Nothing to answer from yet", asker(Side.WITH).ask(question).title)
    }

    @Test
    fun answersOpenDownToWhatTheyRestOn() = runBlocking {
        val one = Invented(731, 50)
        for (life in one.lives()) app.ledger.alive(app.ledger.begin(life.started, "test"), life.alive)
        val chats = (1L..5).map { d -> (one.start + d * 24 * HOUR + 15 * HOUR).let { t -> Entry.packed("file.chat", t, t, 120, 1, Json.obj("with" to "Robin Invented", "from" to "Robin Invented", "length" to 9), "c#$d") } }
        app.ledger.append(Chronicle.READS.flatMap { one.read(it, one.start, one.end) }.sortedBy { it.id }.map { it.entry } + chats)
        assertTrue("${app.scribe.trouble}", Scribe(app, app.ledger, app.made) { one.end }.write())
        val asker = asker(Side.WITH)
        suspend fun ask(question: String) = asker.ask(question)

        ask("How long did I sleep in the last 4 weeks?").run { assertTrue(title, Regex("\\d+ h( \\d+ min)?").matches(title) && "the middle of" in about && opens("figure:sleep_hours:") && opens("measure:sleep_hours")) }
        ask("When did I last call somebody?").run { assertTrue(about, "the last that Aniki knows of" in about && opens("episode:CALL:")) }
        ask("How often did I sleep less than 7 hours?").run { assertTrue(title, Regex("\\d+ of \\d+ days").matches(title) && opens("figure:sleep_hours:")) }
        ask("When did I last wake up after 8 am?").run { assertTrue(about, "Woke up after" in about) }
        ask("When did I last call Friend 3?").run { assertTrue(about, about.startsWith("Calls with Friend 3") && opens("episode:CALL:")) }
        ask("How often was I at work last month?").run { assertTrue(about, " on " in title && "At work" in about) }
        ask("how do weekends differ from weekdays").run { assertTrue(title, title.endsWith("clearly") && opens("measure:woke")) }
        ask("how do the last 2 days differ from the month before").run { assertEquals("Too few days to compare", title) }
        ask("how long did I sleep in the last 3 days").run { assertEquals("Too few days", title) }
        ask("how often did I use reader").run { assertTrue(title, " on " in title && opens("tie:APP:")) }
        ask("how much cheese did I eat").run { assertTrue(about, "\"cheese\"" in about) }
        ask("when was I last in Place 3").run { assertTrue(about, opens("place:")) }
        // V4: whoever is only in a file isn't known to the version from the devices alone.
        assertTrue(ask("when did I last hear from Robin").opens("tie:PERSON:Robin Invented"))
        assertTrue("\"robin\"" in asker(Side.ALONE).ask("when did I last hear from Robin").about)
        // Only such questions are offered as have an answer.
        val offered = asker.ready(Offer.LONG.questions + "how much cheese did I eat")
        assertTrue("$offered", offered.size == 3 && offered.all { asker.ask(it).well } && asker.ready(listOf("how much cheese did I eat", "how long did I sleep in the last 3 days")).isEmpty())
    }

    // S8: what goes with what

    /** Days as if the chapters had been written, with the figures of each measure by position. */
    private fun days(vararg values: Pair<String, DoubleArray>) {
        val figures = values.flatMap { (id, some) -> Register.own.measure(id)!!.ways.first().id.let { way -> some.indices.filter { !some[it].isNaN() }.map { Figure(id, FIRST + it, some[it], way, 1.0, emptyMap()) } } }
        val size = values.first().second.size
        val chapter = Chapter(1, FIRST * DAY, (FIRST + size) * DAY, false, days = List(size) { Day(FIRST + it, (FIRST + it) * DAY, (FIRST + it + 1) * DAY, true) }, zones = mapOf(0L to 0), figures = figures)
        for (side in Side.entries) app.made.of(side).put(chapter, 0, Register.own.on(side).print)
    }

    private fun noise(seed: Long, size: Int = 160) = Random(seed).let { r -> DoubleArray(size) { r.nextGaussian() } }

    private fun link(x: String, y: String, state: Stand, sure: Double, lag: Int = 1, held: Boolean = false, sign: Int = 1) = FoundLink(x, y, lag, sign, Origin.SEARCH, false, held, FIRST, state, sure, 0.0, 120, emptyList(), null, null, null, emptyList())
    private fun found(vararg links: FoundLink) = app.made.with.put(Found(FIRST, FIRST + 158, links.toList(), emptyList(), null, 12), "stamp")

    @Test
    fun whatGoesWithOneMeasureComesFromTheFindings() = runBlocking {
        days("steps" to noise(1), "sleep_hours" to noise(2))
        val asker = asker(Side.WITH)
        asker.ask("What goes with my sleep?").run { assertTrue(about, title == "Nothing stands yet" && "hasn't looked" in about && !well) }
        found(
            link("steps", "sleep_hours", Stand.STANDS, 0.97), link("sleep_hours", "screen_hours", Stand.TRIAL, 0.4, sign = -1), link("sleep_hours", "pickups", Stand.TRIAL, 0.09),
            link("sleep_hours", "woke", Stand.FADED, 0.3), link("home_hours", "sleep_hours", Stand.STANDS, 0.99, held = true), link("steps", "screen_hours", Stand.STANDS, 0.98),
        )
        asker.ask("What goes with my sleep?").run {
            assertEquals("1 finding stands", title)
            assertEquals(listOf("finding:steps>sleep_hours>1", "finding:sleep_hours>screen_hours>1", "measure:sleep_hours"), rests.flatMap { it.some }.map { it.page })
            assertEquals(listOf("97% sure", "40% so far"), rests.take(2).map { it.some.single().about })
            assertTrue(well && look == null)
        }
        asker.ask("what goes with my steps").run { assertEquals("2 findings stand", title) }
        asker.ask("what goes with my pulse at night").run { assertTrue(about, title == "Nothing stands yet" && "10%" in about && !well) }
        assertEquals("the other version has findings of its own", "Nothing stands yet", asker(Side.ALONE).ask("What goes with my sleep?").title)
        assertEquals(listOf("What goes with my sleep?"), asker.ready(listOf("What goes with xyz?", "What goes with my sleep?")))
    }

    @Test
    fun aLinkBetweenTwoIsFoundInEitherOrder() = runBlocking {
        days("steps" to noise(1), "sleep_hours" to noise(2))
        found(link("steps", "sleep_hours", Stand.TRIAL, 0.35), link("steps", "sleep_hours", Stand.FADED, 0.2, lag = 2), link("steps", "home_hours", Stand.FADED, 0.2))
        val replies = listOf("Does my sleep go with my steps?", "Are my steps linked to my sleep?").map { asker(Side.WITH).ask(it) }
        for (reply in replies) reply.run {
            assertEquals("After a day with many steps, the next night mostly brings a long night.", title)
            assertTrue(about, about.startsWith("On trial, 35% so far. It rests on 120 days.") && about.endsWith("not why."))
            assertTrue(well && look == null && opens("finding:steps>sleep_hours>1") && opens("finding:steps>sleep_hours>2"))
        }
        asker(Side.WITH).ask("Do my steps go with my time at home?").run { assertTrue(about, about.startsWith("Faded, 20% sure.")) }
    }

    @Test
    fun whatNothingAskedAboutIsLookedUpOnTheSpot() = runBlocking {
        val screen = noise(3)
        val other = noise(4)
        // The night after many hours at the screen is short.
        days(
            "screen_hours" to screen, "sleep_hours" to DoubleArray(160) { if (it == 0) 0.0 else -screen[it - 1] + 0.3 * other[it] }, "steps" to noise(5), "home_hours" to noise(8), "woke" to noise(9),
            // One that came late doesn't take the days away from the others.
            "night_pulse" to DoubleArray(160) { if (it < 130) Double.NaN else other[it] },
        )
        val asker = asker(Side.WITH)
        val seen = asker.ask("Is my sleep linked to my phone?")
        assertEquals("It looks as if they go together", seen.title)
        assertEquals(Look("screen_hours", "sleep_hours", 1, -1), seen.look)
        assertTrue(seen.about, seen.about.startsWith("After a day with many hours at the screen, the next night mostly brings a short night.") && seen.about.endsWith("so it proves little.") && seen.well)
        found(link("screen_hours", "sleep_hours", Stand.STANDS, 0.97, held = true, sign = -1))
        asker.ask("Is my sleep linked to my phone?").run {
            assertEquals("what is held back isn't told as a finding", "It looks as if they go together", title)
            assertNull("and not offered a second time", look)
        }
        val none = asker.ask("Do my steps go with my sleep?")
        assertEquals("No link can be seen between them so far", none.title)
        assertTrue(none.about, "proves little" in none.about && !none.well)
        assertNull("what can't be seen is nothing to test", none.look)
        asker.ask("Does my sleep go with my pulse at night?").run {
            assertTrue(title, Regex("That takes \\d+ more days with both").matches(title))
            assertTrue(about, "on which Aniki knows both" in about && !well && look == null)
        }
        asker.ask("Does my sleep go with my weight?").run { assertTrue(about, title == "That takes 49 more days with both" && "there are no days" in about) }
        assertFalse("nothing is said to be shared by different families", "same readings" in seen.about)
    }

    @Test
    fun aQuestionIsSavedAndTakenBack() = runBlocking {
        val story = Story(app, Log(app), Side.WITH)
        assertTrue(saved(app.ledger).isEmpty())
        story.question("screen_hours", "sleep_hours", 1, -1)
        story.question("steps", "woke", 0, 1)
        val first = saved(app.ledger)
        assertEquals(listOf("screen_hours>sleep_hours>1>-1", "steps>woke>0>1"), first.map { "${it.x}>${it.y}>${it.lag}>${it.sign}" })
        assertTrue("on today's date", first.all { it.on in listOf(0, 1).map { back -> java.time.LocalDate.now().toEpochDay() - back } })
        Thread.sleep(2)
        story.question("screen_hours", "sleep_hours", 1, -1, gone = true)
        assertEquals(listOf("steps"), saved(app.ledger).map { it.x })
        Thread.sleep(2)
        story.question("screen_hours", "sleep_hours", 1, -1)
        assertEquals("said again, it is there again", setOf("steps", "screen_hours"), saved(app.ledger).map { it.x }.toSet())
        assertEquals("the ledger keeps every word", 4, app.ledger.read("said.question", 0, Long.MAX_VALUE / 2).size)
    }

    @Test
    fun measuresOfOneFamilySayWhyTheyGoTogether() = runBlocking {
        val steps = noise(6)
        val other = noise(7)
        days("steps" to steps, "walk_hours" to DoubleArray(160) { steps[it] + 0.2 * other[it] })
        asker(Side.WITH).ask("What do my steps have to do with my time on foot?").run {
            assertEquals(Look("steps", "walk_hours", 0, 1), look)
            assertTrue(about, "Both rest partly on the same readings, so they go together anyway." in about)
        }
    }

    private companion object {
        const val DAY = 24 * HOUR
        const val FIRST = 20_000L
    }
}
