package app.aniki

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.aniki.core.Entry
import app.aniki.engine.Chronicle
import app.aniki.engine.Invented
import app.aniki.engine.Register
import app.aniki.engine.Side
import app.aniki.engine.Tie
import app.aniki.engine.find.Stand
import app.aniki.made.Meant
import app.aniki.ui.FindingsStory
import app.aniki.ui.Log
import app.aniki.ui.MainModel
import app.aniki.ui.Nows
import app.aniki.ui.Story
import app.aniki.ui.gives
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Modifier
import java.util.IdentityHashMap

private const val HOUR = 3_600_000L
private const val DAY = 24 * HOUR

/** One invented life goes through the whole app: what each page is made of is there with nothing recorded, after ten days, a hundred and a year (G3, P5). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class YearTest {
    private val app = ApplicationProvider.getApplicationContext<Context>() as Aniki
    private val now = System.currentTimeMillis()

    /** [days] of a life that ended last midnight. */
    private fun live(days: Int): LongRange {
        val one = Invented(507, days)
        val ms = Math.floorDiv(now + 2 * HOUR, DAY) * DAY - 2 * HOUR - one.end
        for (life in one.lives()) app.ledger.alive(app.ledger.begin(life.started + ms, "test"), life.alive + ms)
        app.ledger.append(Chronicle.READS.flatMap { one.read(it, one.start, one.end) }.sortedBy { it.id }.map { it.entry }.map { e -> Entry(e.stream, e.t0 + ms, e.t1 + ms, e.zone, e.n, e.enc, e.body, e.key) })
        return one.start + ms..one.end + ms
    }

    private fun night() {
        // It says whether anything changed, and a saved question changes no chapter. So what is asked here is that nothing went wrong.
        app.scribe.write()
        assertEquals(null, app.scribe.trouble)
        assertTrue("${app.scribe.trouble}", app.scribe.find())
        app.tonight.write(now)
    }

    /** What every page is made of. */
    private fun pages(): Map<String, Any?> = runBlocking {
        val model = MainModel(app)
        val (story, worked) = model.story to model.worked(Side.WITH)
        val today = story.today(now) ?: Math.floorDiv(now, DAY)
        val out = LinkedHashMap<String, Any?>()
        out["now"] = Nows(app, story, worked).now(today)
        out["band"] = story.band(now)
        out["noticed"] = model.noticed.story(model.board.value, now)
        for ((name, ahead) in listOf("today" to model.aheads.today(now), "tomorrow" to model.aheads.tomorrow(now), "next week" to model.aheads.week(now))) out[name] = ahead
        for (day in listOf(today - 1, today - 9)) out["day $day"] = story.day(day, now)
        out["week"] = story.spread(today - 1, 7)
        out["month"] = story.spread(today - 1, 28)
        out["portrait"] = model.understood()
        out["people"] = story.circle(now)
        out["everybody"] = story.everybody()
        out["listening"] = story.listening(now)
        out["gives"] = gives(app.made.with.alone(), Register.own.measures, model::sourceName)
        out["months"] = story.months()
        val findings = model.findings()
        out["findings"] = findings
        for (link in findings.links.filter { it.state != Stand.TRIAL }.take(40)) out["finding ${link.id}"] = model.finding(link.id)
        for (event in findings.found?.events.orEmpty()) out["event ${event.lastBefore}"] = model.event(event.kind, event.lastBefore)
        for (review in findings.reviews) out["review ${review.date}"] = model.review(review.date)
        val weeks = model.weeks()
        out["weeks"] = weeks
        for (week in weeks.take(4)) out["week $week"] = model.week(week)
        out["methods"] = worked.methods()
        for (tie in Tie.entries) app.made.with.known().firstOrNull { it.tie == tie }?.let { out["tie $tie"] = model.finder(Side.WITH).tie(tie, it.name) }
        out["versions"] = story.apart()
        out["report"] = model.report()
        out
    }

    /** Every text that is somewhere in [one]. */
    private fun texts(one: Any?, seen: IdentityHashMap<Any, Unit> = IdentityHashMap(), out: MutableList<String> = mutableListOf()): List<String> {
        if (one == null || one is Number || one is Boolean || one is Enum<*> || one is ByteArray) return out
        if (one is String) return out.also { it += one }
        if (seen.put(one, Unit) != null) return out
        when {
            one is Map<*, *> -> one.forEach { (k, v) -> texts(k, seen, out); texts(v, seen, out) }
            one is Iterable<*> -> one.forEach { texts(it, seen, out) }
            one is Array<*> -> one.forEach { texts(it, seen, out) }
            one is Pair<*, *> -> listOf(one.first, one.second).forEach { texts(it, seen, out) }
            one is Triple<*, *, *> -> one.toList().forEach { texts(it, seen, out) }
            SHOWN.any(one.javaClass.name::startsWith) -> generateSequence<Class<*>>(one.javaClass) { it.superclass }.takeWhile { it.name.startsWith("app.aniki.") }.flatMap { it.declaredFields.asSequence() }
                .filter { !Modifier.isStatic(it.modifiers) }.forEach { it.isAccessible = true; texts(it.get(one), seen, out) }
        }
        return out
    }

    private fun check(when_: String, pages: Map<String, Any?>) {
        for ((name, page) in pages) for (text in texts(page)) {
            assertTrue("$when_, $name: $text", !BROKEN.containsMatchIn(text))
            assertTrue("$when_, $name gives advice: $text", !ADVICE.containsMatchIn(text))
        }
    }

    @Test
    fun withNothingRecorded() {
        night()
        check("with nothing", pages())
    }

    @Test
    fun afterTenDays() {
        live(10)
        night()
        check("after ten days", pages())
    }

    @Test
    fun afterAHundredDays() {
        live(100)
        night()
        val pages = pages()
        check("after a hundred days", pages)
        assertTrue("there are weeks to look back at", (pages["weeks"] as List<*>).size > 10)
    }

    /** With a question that was saved, and a month that was erased. */
    @Test
    fun afterAYear() {
        val life = live(365)
        night()
        val story = Story(app, Log(app))
        runBlocking { story.question("steps", "sleep_hours", 1, 1) }
        night()
        val before = pages()
        check("after a year", before)
        assertTrue("a review was written", before.keys.any { it.startsWith("review ") })
        assertEquals("the question is there", 1, (before["findings"] as FindingsStory).saved.size)

        val month = life.first + 180 * DAY until life.first + 210 * DAY
        val note = app.erasure.erase(Meant.Stretch(month.first, month.last), now)
        assertTrue("${note.count}", note.count > 100)
        night()
        check("without that month", pages())
        val dates = month.first / DAY + 2..month.last / DAY - 2
        assertTrue("nothing of it is left", app.made.with.figures("steps").none { it.day in dates && it.value != null })
    }

    private companion object {
        /** What pages are made of. The register of methods has sentences with gaps to fill. */
        val SHOWN = listOf("app.aniki.ui.", "app.aniki.made.")
        val BROKEN = Regex("\\bnull\\b|\\bNaN\\b|Infinity|app\\.aniki\\.[a-z]+\\.[A-Z]|\\{[a-z_]+}")
        val ADVICE = Regex("\\byou should\\b|\\bought to\\b|\\bsee a doctor\\b|\\btry to\\b|\\bremember to\\b|\\bdon't forget\\b|\\bwe recommend\\b", RegexOption.IGNORE_CASE)
    }
}
