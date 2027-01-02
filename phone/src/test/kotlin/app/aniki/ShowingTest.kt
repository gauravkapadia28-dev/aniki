package app.aniki

import android.app.AppOpsManager
import android.app.KeyguardManager
import android.app.Notification
import android.content.Context
import android.os.PowerManager
import android.os.Process
import androidx.test.core.app.ApplicationProvider
import app.aniki.core.Enc
import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.core.Series
import app.aniki.core.SeriesCodec
import app.aniki.core.Streams
import app.aniki.engine.Chapter
import app.aniki.engine.Chronicle
import app.aniki.engine.Day
import app.aniki.engine.Figure
import app.aniki.engine.Invented
import app.aniki.engine.Register
import app.aniki.engine.Result
import app.aniki.engine.Side
import app.aniki.engine.Standing as ResultStanding
import app.aniki.made.Scribe
import app.aniki.made.Verdict
import app.aniki.record.Board
import app.aniki.record.Notices
import app.aniki.record.PhoneNeed
import app.aniki.record.Standing
import app.aniki.record.State
import app.aniki.ui.Ground
import app.aniki.ui.Learner
import app.aniki.ui.Log
import app.aniki.ui.Noticed
import app.aniki.ui.Page
import app.aniki.ui.Sort
import app.aniki.ui.Story
import app.aniki.ui.Strip
import app.aniki.ui.Tone
import app.aniki.ui.Understood
import app.aniki.ui.Worked
import app.aniki.ui.weekSays
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneOffset

private const val MIN = 60_000L
private const val HOUR = 60 * MIN
private const val DAY = 24 * HOUR

/** What build 4.1 is for: everything that is stored can be seen, and what is missing says so. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ShowingTest {
    private val app = ApplicationProvider.getApplicationContext<Context>() as Aniki
    private val story by lazy { Story(app, Log(app)) }

    /** A Tuesday evening in the calendar of the test, which has no summer time. */
    private val midnight = LocalDate.of(2026, 3, 3).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
    private val now = midnight + 20 * HOUR
    private fun entry(stream: String, t: Long, vararg fields: Pair<String, Any?>, long: Long = 0, key: String? = null) = Entry.packed(stream, t, t + long, 0, 1, Json.obj(*fields), key)
    private fun series(stream: String, t: Long) = Streams.describe(stream).columns.size.let { n -> Entry(stream, t, t + MIN, 0, 2, Enc.SERIES, SeriesCodec.encode(Series(longArrayOf(t, t + MIN), Array(n) { doubleArrayOf(50.0, 52.0) }), IntArray(n) { 1 })) }
    private fun day() = runBlocking { story.day(story.today(now)!!, now) }!!

    @Test
    fun aWeekHasSevenLabelsAndTheMeanOfItsFigures() {
        assertNull("an empty ledger has no spread", runBlocking { story.spread(20_000, 7) })
        val monday = LocalDate.of(2026, 3, 2).toEpochDay()
        val numbers = (0L until 40L).map { monday + it }
        val sleep = numbers.take(7).mapIndexed { i, n -> Figure("sleep_hours", n, 6.0 + i * 0.5, "phone", 1.0, emptyMap()) }
        val steps = numbers.take(7).mapIndexedNotNull { i, n -> if (i == 0) Figure("steps", n, null, "phone", 1.0, emptyMap()) else Figure("steps", n, 1000.0 * i, "phone", 1.0, emptyMap()) }
        val chapter = Chapter(
            1, numbers.first() * DAY, (numbers.last() + 1) * DAY, true,
            days = numbers.map { Day(it, it * DAY, (it + 1) * DAY, false) }, figures = sleep + steps,
        )
        app.made.with.put(chapter, 1, "test")
        val week = runBlocking { story.spread(numbers[6], 7) }!!
        assertEquals(7, week.strips.size)
        assertTrue(week.strips.all { s -> s.label != null && s.label!!.any(Char::isDigit) })
        assertEquals(listOf("sleep_hours", "steps"), week.means.map { it.first })
        assertEquals(7.5, week.means.first { it.first == "sleep_hours" }.second, 1e-9)
        assertEquals(3500.0, week.means.first { it.first == "steps" }.second, 1e-9)
        val month = runBlocking { story.spread(numbers[29], 30) }!!
        assertEquals(30, month.strips.size)
        assertTrue("a month of thirty has no means", month.means.isEmpty())
    }

    @Test
    fun theHoursOfANightAreNotCountedAtHomeOnceMore() {
        fun part(from: Int, to: Int, tone: Tone) = Triple(from / 24.0, to / 24.0, tone)
        assertEquals("Mon 1: Asleep 7 h, At home 9 h, At work 8 h", weekSays(Strip(1, "Mon 1", listOf(part(0, 8, Tone.HOME), part(8, 16, Tone.WORK), part(16, 24, Tone.HOME), part(0, 7, Tone.ASLEEP)))))
        assertEquals("Tue 2: nothing recorded", weekSays(Strip(2, "Tue 2", emptyList())))
    }

    @Test
    fun everythingThatIsStoredCanBeSeen() {
        app.ledger.begin(midnight + 7 * HOUR, "test").let { app.ledger.alive(it, now) }
        val words = setOf("phone.notice_words", "phone.text_words", "file.chat_words", "screen.text")
        val offDays = setOf("made.forecast", "made.review", "made.looked", "said.question")
        val streams = Streams.all.map { it.name } + listOf("health.weight", "health.something_new", "samsung.health.something_new", "guna.food", "guna.something_new", "file.my_bank") - "said.name" - "said.wrong"
        streams.distinct().forEachIndexed { i, stream ->
            val t = midnight + 9 * HOUR + i * MIN
            app.ledger.append(listOf(if (Streams.describe(stream).columns.isNotEmpty()) series(stream, t) else if (stream == "phone.apps") entry(stream, t, "names" to listOf("com.example.reader"), "rows" to listOf(listOf(0, 1, 0), listOf(9000, 2, 0)), long = 9000) else entry(stream, t, "app" to "com.example.some", "kind" to "photo", key = "$stream#1")))
        }
        val day = day()
        val shown = day.moments.flatMap { it.streams }.toSet() + day.files.map { it.page.substringAfter(':') } + if (day.weather != null) setOf("world.weather") else emptySet()
        assertEquals("all but the words of messages and pages, which stand behind them, and what stays off the timeline", emptySet<String>(), streams.toSet() - words - shown - "world.weather" - "said.mark" - offDays)
        assertEquals(emptySet<String>(), shown.intersect(offDays))
        for (stream in offDays) assertTrue("$stream is still found among the raw entries", runBlocking { Log(app).between(stream, midnight, now) }.isNotEmpty())
        assertEquals(emptyList<String>(), day.moments.filter { it.title.isBlank() || "null" in it.title || '{' in it.title + it.about }.map { "${it.streams}: ${it.title}, ${it.about}" })
        // Each line opens on something.
        for (m in day.moments) runBlocking {
            val (what, id) = m.page.split(':', limit = 2)
            val some = when (what) {
                "entry" -> listOfNotNull(Log(app).entry(id.toLong()))
                "these" -> Log(app).these(id.split(',').map(String::toLong))
                "entries" -> id.split(':', limit = 3).let { (from, to, all) -> Log(app).between(all, from.toLong(), to.toLong()) }
                else -> null
            }
            assertTrue("${m.title}: ${m.page}", some == null || some.isNotEmpty())
        }
    }

    /** S19: from the first pieces on, and without any the page only says so. */
    @Test
    fun whatPlayedHasASentenceItsHoursAndItsApps() {
        assertNull(runBlocking { story.listening(now) })
        fun play(day: Int, hour: Int, player: String, title: String, minutes: Int) {
            val t = midnight - day * DAY + hour * HOUR
            app.ledger.append(listOf(0 to "playing", minutes to "paused").map { (after, state) -> entry("phone.playing", t + after * MIN, "app" to "com.example.$player", "state" to state, "title" to title, "length_s" to minutes * 60, "at_s" to after * 60) })
        }
        for (day in 0..2) play(day, 8, "talks", "Morning Talk", 30)
        play(1, 19, "music", "Slow Rivers", 60)
        val heard = runBlocking { story.listening(now) }!!
        assertEquals("2 h 30 min in 7 days.", heard.told.says)
        assertEquals(24, heard.told.hours.size)
        assertEquals(listOf(8 to 90 * MIN, 19 to 60 * MIN), heard.told.hours.withIndex().filter { it.value > 0 }.map { it.index to it.value })
        assertEquals(24, heard.hours!!.all.size)
        assertEquals(listOf("com.example.talks" to 90 * MIN, "com.example.music" to 60 * MIN), heard.told.apps)
        assertEquals(listOf("Morning Talk" to 3), heard.told.back.map { it.name to it.times })
        assertTrue(heard.since, heard.since.startsWith("Since "))
        val (from, to, stream) = heard.page.substringAfter(':').split(':', limit = 3)
        assertEquals(8, runBlocking { Log(app).between(stream, from.toLong(), to.toLong()) }.size)
    }

    @Test
    fun whatWasReadOrTypedStandsInNoLine() {
        app.ledger.begin(midnight + 7 * HOUR, "test").let { app.ledger.alive(it, now) }
        val nine = midnight + 9 * HOUR
        app.ledger.append(
            listOf(
                entry("screen.pages", nine, "app" to "com.example.chat", "title" to "Trains"),
                entry("screen.text", nine, "app" to "com.example.chat", "of" to nine, "lines" to listOf(listOf(0, "quartz on the page"))),
                entry("screen.typed", nine + MIN, "app" to "com.example.chat", "of" to nine, "text" to "quartz in a field", "into" to "Message"),
                entry("screen.typed", nine + 2 * MIN, "app" to "com.example.chat", "of" to nine, "text" to "more quartz"),
                entry("screen.keys", nine + MIN, "app" to "com.example.chat", "changes" to listOf(listOf(0, 1, 0))),
            ),
        )
        val day = day()
        val lines = day.moments.filter { m -> m.streams.any { it.startsWith("screen.") } }.map { it.title }
        assertEquals(listOf("How you typed in com.example.chat", "Trains in com.example.chat", "You typed in com.example.chat"), lines.sorted())
        assertTrue(day.moments.none { "quartz" in it.title + it.about })
    }

    @Test
    fun whatBelongsTogetherIsFoldedAndSaysWhatItHolds() {
        app.ledger.begin(midnight + 7 * HOUR, "test").let { app.ledger.alive(it, midnight + 12 * HOUR); app.ledger.ended(it, "the device restarted") }
        app.ledger.begin(midnight + 14 * HOUR, "test").let { app.ledger.alive(it, now) }
        val nine = midnight + 9 * HOUR
        fun message(t: Long, who: String, place: String) = entry("phone.notices", t, "id" to "$place@$t", "app" to "com.example.chat", "kind" to "msg", "from" to who, key = "$place@$t")
        app.ledger.append(
            listOf(message(nine + 4 * HOUR, "555 0100", "t"), entry("phone.texts", nine + 4 * HOUR + 5_000, "number" to "555 0100", "way" to "in")) + listOf(message(nine, "Robin", "a"), message(nine + MIN, "Robin", "a"), message(nine + 5 * MIN, "Kim", "b"), message(nine + 6 * MIN, "Sam", "c"), message(nine + 3 * HOUR, "Kim", "b")) +
                entry("phone.notice_words", nine + 3 * HOUR, "of" to "b@${nine + 3 * HOUR}", "text" to "See you there") +
                entry("phone.notices_gone", nine + 2 * MIN, "id" to "a", "app" to "com.example.chat", "how" to "opened", "after_s" to 60) +
                (0..5).map { entry("phone.notices", nine + it * MIN, "id" to "n$it@$nine", "app" to "com.example.app${it % 2}", "kind" to "status", key = "n$it") } +
                listOf("playing", "paused").mapIndexed { i, state -> entry("phone.playing", nine + i * 30 * MIN, "app" to "com.example.player", "state" to state, "title" to "A Song", "by" to "A Band", "elsewhere" to true) } +
                listOf(true, false).mapIndexed { i, on -> entry("phone.bluetooth", nine + i * HOUR, "address" to "1", "name" to "Speaker One", "connected" to on, "charge" to if (on) 90 else 60) } +
                entry("phone.calendar", now + HOUR, "title" to "Plan A", "end" to now + 2 * HOUR, long = HOUR, key = "1#1") + entry("phone.calendar", now + 5 * DAY, "title" to "Plan B", key = "2#1"),
        )
        val day = day()
        fun of(sort: Sort) = day.moments.filter { it.sort == sort }
        val (four, one, text) = of(Sort.PEOPLE)
        assertEquals("one that also rang is one", "A text message from 555 0100", text.title)
        assertEquals("Four messages from three people" to "A message from Kim", four.title to one.title)
        assertTrue(four.about, "2 opened" in four.about && four.about.startsWith("Robin, Kim and Sam") || "Robin, Sam" in four.about)
        assertTrue(four.names.containsAll(listOf("Robin", "Kim", "Sam")))
        assertEquals("6 notifications", of(Sort.NOTICES).single().title.substringBefore(':'))
        assertEquals("A Song, by A Band", of(Sort.SOUND).single().title)
        assertTrue(of(Sort.SOUND).single().about, "on another device, 30 min" in of(Sort.SOUND).single().about)
        assertEquals("Speaker One connected, 1 h", of(Sort.DEVICES).single().title)
        assertTrue(of(Sort.DEVICES).single().about, of(Sort.DEVICES).single().about.endsWith(", from 90% to 60% charged"))
        // Hours that are missing look like it, and say why.
        assertEquals("Not recorded, 2 h" to "The phone was off or starting up.", of(Sort.GAP).single().let { it.title to it.about })
        assertEquals(1, day.missed.size)
        assertTrue(day.open && day.ahead.map { it.title } == listOf("Plan A"))
        // The calendar can be looked at before its days come.
        val open = runBlocking { story.range() }!!
        assertTrue("$open", LocalDate.of(2026, 3, 8).toEpochDay() in open)
        // The words are one tap deeper.
        assertTrue(day.moments.none { "See you" in it.title + it.about })
        val told = runBlocking { Log(app).entry(one.page.substringAfter(':').toLong()) }!!
        assertEquals("See you there", told.words)
        assertTrue(runBlocking { Log(app).between("phone.notices,phone.notices_gone", nine, now) }.let { some -> some.size == 13 && some.all { it.words == null } })
        // And one moment holds everything at once.
        val at = runBlocking { story.at(nine + 10 * MIN, now) }!!
        assertTrue("${at.on.map { it.title }}", at.on.map { it.title }.containsAll(listOf("A Song, by A Band", "Speaker One connected, 1 h")) && at.near.any { "messages" in it.title })
        assertNull(runBlocking { story.at(midnight - 30 * DAY, now) })
    }

    @Test
    fun withNothingAllowedItSaysWhatIsMissingAndWhy() {
        shadowOf(app.getSystemService(AppOpsManager::class.java)).setMode(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), app.packageName, AppOpsManager.MODE_ERRORED)
        app.recorder.start("test")
        shadowOf(app.recorder.handler.looper).idle()
        val board = app.recorder.state.value
        val told = runBlocking { Noticed(app, story).story(board) }
        val lacks = told.lacks.associate { it.title to it }
        assertTrue("${lacks.keys}", "No app use, because you haven't allowed it" in lacks && "No notifications, because the companion app isn't installed" in lacks)
        assertTrue("what can be allowed has its button", lacks.getValue("No app use, because you haven't allowed it").need != null)
        assertTrue(told.lacks.none { "null" in it.title + it.why })
        assertTrue("what needs no permission is there from the first minute: ${told.things.map { it.title }}", told.things.isNotEmpty() && told.things.none { it.title == "Connected devices" })
        // Even now the page of what Aniki understands isn't empty.
        val all = understood(System.currentTimeMillis())
        val everything = all.areas.flatMap { it.some } + all.nothing + all.open
        assertTrue(everything.map { it.part.title }.toSet().containsAll(listOf("Home and places", "Sleep", "People", "The phone", "Body", "Habits")))
        assertTrue(all.open.any { it.ground == Ground.OPEN } && all.news.isEmpty())
    }

    @Test
    fun aDayWithNothingInItIsNotABrokenSource() {
        val calls = app.recorder.state.value.sources.first { it.source.id == "calls" }.source
        fun lack(state: State = State.WORKING, detail: String? = null) = Noticed(app).lacks(Board(true, 0, now, listOf(Standing(calls, state, null, detail))), now)
        assertTrue("nothing has ever come", lack().single().let { !it.loud && it.title == "No calls yet today" })
        fun call(day: Int) = app.ledger.append(listOf(entry("phone.calls", midnight - day * DAY + 10 * HOUR, "type" to 1)))
        for (day in 8 downTo 2) call(day)
        assertTrue("it came every day, and then it stopped", lack().single().let { it.loud && it.title.startsWith("No calls since ") && "most days before" in it.why })
        call(1)
        assertTrue("one quiet day says nothing", !lack().single().loud)
        assertTrue(lack(detail = "it broke").single().let { it.loud && "it broke" in it.why })
        assertTrue(lack(State.FAILING, "it broke").single().let { it.loud && it.title == "No calls for the moment" })
        call(0)
        assertTrue("it came", lack().isEmpty() && lack(State.OFF).isEmpty())
    }

    @Test
    fun withoutTheCompanionOneCardNamesAllThatItWouldBring() {
        app.recorder.start("test")
        shadowOf(app.recorder.handler.looper).idle()
        val told = runBlocking { Noticed(app, story).story(app.recorder.state.value) }
        val cause = told.causes.single { it.title == "The companion app isn't installed." }
        assertTrue(cause.about, listOf("notifications", "music", "text messages").all { it in cause.about.substringBefore(". It is a small app") })
        assertTrue(cause.about, ", and " in cause.about)
        assertTrue(cause.about.startsWith("It would bring ") && cause.about.endsWith("The install script puts it on the phone."))
        assertEquals(3, cause.holds)
        assertTrue(cause.loud && cause.need == null)
        assertEquals("no two cards alike", told.causes.size, told.causes.map { it.title }.toSet().size)
    }

    @Test
    fun whatWaitsForTheSameRightStandsOnOneCard() {
        val sources = app.recorder.state.value.sources.associate { it.source.id to it.source }
        fun causes() = Noticed.causes(Noticed(app).lacks(Board(true, 0, now, listOf("calls", "calendar").map { Standing(sources.getValue(it), State.WAITING, PhoneNeed.CALLS) }), now))
        val one = causes().single()
        assertEquals("You haven't allowed the call list." to "It would bring calls and plans.", one.title to one.about)
        assertTrue(one.loud && one.need == PhoneNeed.CALLS && one.holds == 2 && one.page == Page.source("calls"))
        // What was asked for already isn't brought up again.
        app.prefs.asked = setOf(PhoneNeed.CALLS.id)
        assertTrue(causes().single().let { !it.loud && it.need == null })
    }

    @Test
    fun anOrdinaryMorningHasNoCardAndOneQuietLine() {
        val sources = app.recorder.state.value.sources.map { Standing(it.source, State.WORKING) }
        val told = runBlocking { Noticed(app, story).story(Board(true, 0, midnight, sources), midnight + 8 * HOUR) }
        assertEquals(emptyList<String>(), told.causes.map { it.title })
        assertEquals("Nothing yet today: places, music, podcasts and videos, devices, notifications, text messages, calls, app use, Android's totals and the data of each app, steps, sleep, pulse and steps from the watch and health apps, plans, photos, and entries from Guna.", told.quiet)
    }

    /** What stands on a locked phone can be read by anybody. */
    @Test
    fun theNoticeSaysMoreOnlyOnceThePhoneIsUnlocked() {
        val text = { n: Notification -> n.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() }
        val keyguard = shadowOf(app.getSystemService(KeyguardManager::class.java))
        shadowOf(app.getSystemService(PowerManager::class.java)).turnScreenOn(true)
        app.ledger.append(listOf(entry("phone.notices", System.currentTimeMillis() - MIN, "app" to "com.example.chat", "kind" to "msg", "from" to "Robin")))
        keyguard.setKeyguardLocked(true)
        assertNull(text(Notices.running(app)))
        keyguard.setKeyguardLocked(false)
        val open = Notices.running(app)
        assertTrue(text(open)!!.startsWith("Last noticed: a notification, "))
        assertTrue("and nobody by name", "Robin" !in open.extras.toString())
        assertEquals(Notification.VISIBILITY_PRIVATE, open.visibility)
        assertNull(text(open.publicVersion))
        shadowOf(app.getSystemService(PowerManager::class.java)).turnScreenOn(false)
        assertNull(text(Notices.running(app)))
    }

    private fun understood(at: Long): Understood = runBlocking { Learner(app, story, Worked(app, story), { it }).tell(at) }

    @Test
    fun whatFoundNothingAndWhatIsStillOpenStandApart() {
        val made = app.made.with
        fun ran(id: String, says: Map<String, Any?>, standing: ResultStanding = ResultStanding.RUNS, more: Int = 0) =
            made.put(Result(id, 1, Side.WITH, standing, says, used = mapOf("sleep_hours" to mapOf("watch" to 90)), more = more), "test")
        fun week(sure: Double) = mapOf("apart" to 0.5, "sure" to sure, "highest" to "Saturday", "lowest" to "Sunday", "days" to 90)
        ran("sleep_by_weekday", week(0.69))
        ran("phone_week", week(0.7) + ("highest" to "Saturday") + ("lowest" to "Sunday"))
        ran("sleep_phases", mapOf("says" to "There are phases: long and short", "sure" to 0.9, "days" to 100))
        ran("short_nights", emptyMap(), standing = ResultStanding.WAITS, more = 3)
        val all = understood(now)
        assertTrue(all.nothing.any { it.id == "sleep_by_weekday" })
        assertTrue(all.nothing.any { it.id == "sleep_phases" && it.says == Register.own.method("sleep_phases")!!.question && "%" !in it.about })
        val found = all.areas.flatMap { it.some }.single { it.id == "phone_week" }
        assertTrue(found.says, "%" !in found.says)
        assertEquals("From 90 days, 70% sure", found.about)
        assertTrue(all.open.any { it.id == "short_nights" && it.ground == Ground.OPEN })
        assertEquals("The next one in about 3 days", all.next)
        val parts = (all.areas.flatMap { it.some } + all.nothing + all.open + all.left).map { it.id }
        assertEquals("nothing is in two lists", parts.size, parts.toSet().size)
        assertEquals(Register.own.methods.size, parts.size)
        ran("short_nights", emptyMap(), standing = ResultStanding.WAITS, more = 1)
        assertEquals("The next one in 1 day", understood(now).next)
    }

    @Test
    fun whatIsUnderstoodSaysHowAndWhatIsNew() {
        val one = Invented(731, 60)
        fun until(day: Int): Long {
            val t = one.start + day * DAY - HOUR
            val before = app.ledger.newestId
            app.ledger.append(Chronicle.READS.flatMap { one.read(it, one.start, t) }.filter { it.t1 <= t }.distinctBy { it.id }.sortedBy { it.id }.map { it.entry }.let { all -> if (before == 0L) all else all.filter { it.t1 > one.start + 4 * DAY - HOUR } })
            for (life in one.lives().filter { it.started < t }) app.ledger.alive(app.ledger.begin(life.started, "test"), minOf(life.alive, t))
            val scribe = Scribe(app, app.ledger, app.made) { t }
            scribe.write()
            if (day > 10) scribe.work()
            assertNull(scribe.trouble)
            return t
        }
        val early = understood(until(4))
        val facts = early.areas.flatMap { it.some }.filter { it.ground == Ground.SEEN }
        assertTrue("${facts.map { it.says }}", facts.any { Regex("You slept at the same place on \\w+ nights? out of \\w+, so Aniki calls it home\\.").matches(it.says) } && facts.size >= 8)
        assertTrue(facts.all { it.by != null && "null" !in it.says + it.about })
        assertTrue("${facts.map { it.says }}", facts.single { it.id == "seen:athome" }.let { "the charger can't tell" in it.says && "can't say yet how sure" in it.about })
        assertTrue("nothing is new the first time", early.news.isEmpty())
        assertTrue(early.areas.all { a -> a.some.map { it.ground } == a.some.map { it.ground }.sorted() })

        val t = until(50)
        val later = understood(t)
        val thinks = later.areas.flatMap { it.some }.filter { it.ground == Ground.THINKS }
        assertTrue("${thinks.map { it.says to it.about }}", thinks.any { it.said != null && "sure" in it.about && "change that" in it.about } && thinks.all { it.by != null })
        assertTrue("${later.news.size}", later.news.isNotEmpty() && later.news.any { it.one.ground == Ground.THINKS } && later.news.none { it.one.id == "seen:home" })
        assertTrue("it stays for as long as they look", understood(t + MIN).news.size == later.news.size)

        // "That's wrong" stays with the sentence, and "don't look into this" takes it away, until it is taken back.
        val some = thinks.first { it.said != null }
        runBlocking { story.verdict(some, Verdict.WRONG) }
        assertEquals(Verdict.WRONG, understood(t + 2 * MIN).areas.flatMap { it.some }.first { it.id == some.id }.verdict)
        runBlocking { story.verdict(some, Verdict.LEAVE) }
        Scribe(app, app.ledger, app.made) { t }.work()
        assertTrue(some.id !in app.made.with.results() && some.id !in app.made.alone.results())
        understood(t + 3 * MIN).run { assertTrue(left.single().id == some.id && areas.flatMap { it.some }.none { it.id == some.id }) }
        runBlocking { story.verdict(some, null) }
        Scribe(app, app.ledger, app.made) { t }.work()
        understood(t + 4 * MIN).run { assertTrue(left.isEmpty() && areas.flatMap { it.some }.single { it.id == some.id }.said != null) }
        assertEquals(Side.WITH, story.side)
    }
}
