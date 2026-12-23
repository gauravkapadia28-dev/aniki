package app.aniki

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.engine.Chronicle
import app.aniki.engine.Invented
import app.aniki.engine.Side
import app.aniki.made.Scribe
import app.aniki.ui.Log
import app.aniki.ui.NowStory
import app.aniki.ui.Nows
import app.aniki.ui.Page
import app.aniki.ui.Story
import app.aniki.ui.Worked
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

private const val HOUR = 3_600_000L
private const val DAY = 24 * HOUR

/** S5 and P3: what *Now* says of invented days, ordinary and odd. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NowTest {
    private val app = ApplicationProvider.getApplicationContext<Context>() as Aniki

    /** The screen as it is [after] so many days of a life, late in the evening, with [pulse] in the last nights. */
    private fun now(one: Invented, after: Int, pulse: Map<Int, Int> = emptyMap()): NowStory {
        val now = one.start + after * DAY - HOUR
        for (life in one.lives().filter { it.started < now }) app.ledger.alive(app.ledger.begin(life.started, "test"), minOf(life.alive, now))
        val entries = Chronicle.READS.flatMap { one.read(it, one.start, now) }.filter { it.t1 <= now }.sortedBy { it.id }.map { it.entry }.filterNot { e -> e.stream == "health.heart_rate" && pulse.keys.any { e.t0 >= one.start + it * DAY - 4 * HOUR } }
        app.ledger.append(entries)
        for ((day, beats) in pulse) {
            val from = one.start + day * DAY - 3 * HOUR
            app.ledger.append(listOf(Entry.packed("health.heart_rate", from, from + 14 * HOUR, 120, 1, Json.obj("app" to "com.example.watch", "samples" to (0..84).map { listOf(it * HOUR / 6, beats) }), "odd#$day")))
        }
        val scribe = Scribe(app, app.ledger, app.made) { now }
        assertTrue("${scribe.trouble}", scribe.write())
        return runBlocking { Story(app, Log(app), Side.WITH).let { Nows(app, it, Worked(app, it)).now(LocalDate.of(2026, 3, 2).toEpochDay() + after - 1) } }
    }

    @Test
    fun beforeThereIsAnythingItSaysSo() {
        val story = runBlocking { Story(app, Log(app), Side.WITH).let { Nows(app, it, Worked(app, it)).now() } }
        assertTrue(story.says, story.says.startsWith("Nothing yet") && story.lines.isEmpty())
    }

    @Test
    fun theFirstDaysSayWhatIsMissing() {
        val story = now(Invented(720, 40), 8)
        assertTrue(story.says, story.says.startsWith("Nothing yet") && story.days.isEmpty())
        assertTrue("${story.waiting.map { it.about }}", story.waiting.size >= 4 && story.waiting.all { "until it can be compared" in it.about })
    }

    @Test
    fun anOrdinaryDayIsCalledOne() {
        val story = now(Invented(ORDINARY, 40, gaps = 0.0), 35)
        assertEquals("Nothing is unusual.", story.says)
        assertTrue("${story.days.map { it.first }}", story.days.first().first == "Today" && story.days.map { it.first }.all { it in setOf("Today", "Yesterday") })
        val night = story.lines.single { it.title == "Asleep at night" }
        assertTrue(night.about, "\nUsually " in night.about && story.lines.single { it.title == "Pulse at night" }.about.contains(Regex("\nUsually 5\\d to 5\\d beats a minute$")) && night.page.startsWith(Page.figure("sleep_hours", 0).dropLast(1)))
        assertTrue(story.days.flatMap { it.second }.all { line -> line.gauge!!.let { it.from in 0f..1f && it.to in it.from..1f && it.at in 0f..1f } && !line.far })
    }

    @Test
    fun anOddNightIsNamedAndADoctorOnlyWhenItLasts() {
        val once = now(Invented(ORDINARY, 40, gaps = 0.0), 35, mapOf(34 to 110))
        assertTrue(once.says, once.says.startsWith("Unusual today: Pulse at night, 110 beats a minute, far above usual"))
        assertTrue(once.about, "doctor" !in once.about)
        assertTrue(once.days.first().second.first().far)
    }

    @Test
    fun whatLastsComesWithAdvice() {
        val story = now(Invented(ORDINARY, 40, gaps = 0.0), 35, mapOf(31 to 111, 32 to 108, 33 to 112, 34 to 110))
        assertTrue(story.about, "Pulse at night: far from usual several times in a row. If it stays like that and you don't know why, show it to a doctor." in story.about)
    }

    private companion object {
        /** The seed of somebody whose 35th day is an ordinary one. */
        const val ORDINARY = 721L
    }
}
