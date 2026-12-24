package app.aniki

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.engine.Chronicle
import app.aniki.engine.Invented
import app.aniki.engine.Side
import app.aniki.made.Scribe
import app.aniki.ui.Asker
import app.aniki.ui.Log
import app.aniki.ui.Offer
import app.aniki.ui.Reply
import app.aniki.ui.Story
import app.aniki.ui.Worked
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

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
}
