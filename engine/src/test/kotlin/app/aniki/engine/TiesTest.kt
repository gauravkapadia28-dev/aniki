package app.aniki.engine

import app.aniki.core.Entry
import app.aniki.core.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

private const val MIN = 60_000L
private const val HOUR = 60 * MIN

/** What S4 and S12 rest on: with whom and with what there was how much. */
class TiesTest {
    private val people = Invented.Habit.entries.flatMap { habit -> (501L..502L).map { Invented(it, 60, habit) } }
    private fun chapters(one: Invented) = (Chronicle.number(one.start)..Chronicle.number(one.end - 1)).map { Chronicle(one, one.start).write(it, one.end) }

    /** As the screens show them, by who they are and not by what a chapter calls them. */
    private fun persons(chapters: List<Chapter>): Map<String, List<Bond>> {
        val bonds = chapters.flatMap { it.bonds }.filter { it.tie == Tie.PERSON }
        val directory = Directory(chapters.reversed().map { it.names }, bonds.map { it.name })
        return bonds.groupBy { directory.name(it.name) }
    }

    @Test
    fun everybodyIsCountedAsOften() {
        var right = 0
        var off = 0
        for (one in people) {
            val all = chapters(one)
            val bonds = persons(all) + all.flatMap { it.bonds }.filter { it.tie == Tie.GROUP }.groupBy { it.name }
            val real = one.met.filter { it.at < one.end }.groupBy { it.who }
            assertEquals("nobody is missing, and nobody else is there", real.keys, bonds.filter { (_, some) -> some.any { b -> b.days.any { it.often > 0 } } }.keys)
            for ((who, some) in real) for ((way, n) in some.groupingBy { it.way }.eachCount()) {
                val said = bonds[who].orEmpty().sumOf { it.ways[way] ?: 0 }.toInt()
                right += minOf(n, said)
                off += abs(n - said)
            }
            for (b in bonds.values.flatten()) assertEquals("the days and the hours say the same", b.days.sumOf { it.often }.toLong(), b.hours.sum())
        }
        println("contacts: $right right, $off off")
        assertTrue("$right right, $off off", off < right * 0.01)
    }

    /** Nobody gave this number a name in the list of calls. The app that shows the texts did. */
    @Test
    fun aNumberGetsTheNameThatItsTextsCarry() {
        for (one in people) {
            val names = persons(chapters(one)).keys
            assertTrue("$names", "Friend 11" in names && names.none(Numbers::isOne))
            assertTrue("a shop is nobody", names.none { "SHOP" in it })
        }
    }

    @Test
    fun numbersAreTheSameWithAndWithoutTheirCountry() {
        val n = Numbers(listOf("+99 555 0101" to "Robin", "0 612 34 56 78" to "Kim"))
        assertEquals("Robin", n.name("5550101"))
        assertEquals("Robin", n.name("0099-5550101"))
        assertEquals("Kim", n.name("+99612345678"))
        assertEquals(null, n.name("5550102"))
        assertEquals("a short number is a service", null, n.name("0101"))
        assertTrue(!Numbers.isOne("AB-1234567") && !Numbers.isOne("50505"))
    }

    @Test
    fun appsAndDevicesAreCountedByTheirTime() {
        for (one in people) {
            val all = chapters(one)
            val apps = all.flatMap { it.bonds }.filter { it.tie == Tie.APP }
            val real = one.sessions.sumOf { it.length }
            val said = apps.sumOf { b -> b.days.sumOf { it.long } }
            assertTrue("${said / HOUR} hours of ${real / HOUR}", abs(said - real) < real * 0.05)
            assertTrue("an app that only sends notifications is there too", "com.example.shop" in apps.map { it.name })
            val devices = all.flatMap { it.bonds }.filter { it.tie == Tie.DEVICE }
            for ((name, some) in one.connected.groupBy({ it.first }, { it.second })) {
                val long = some.filter { s -> one.lives().any { it.started < s.from && it.alive > s.to } }.sumOf { it.length }
                val heard = devices.filter { it.name == name }.sumOf { b -> b.days.sumOf { it.long } }
                assertTrue("$name: ${heard / MIN} of ${long / MIN} min", heard >= long * 0.98 && heard <= some.sumOf { it.length } * 1.05)
                // Over the sea the phone knows nothing of where it is.
                val way = devices.filter { it.name == name }.sumOf { it.places[Ties.WAY] ?: 0 }
                val known = devices.filter { it.name == name }.sumOf { it.places.values.sum() }
                assertTrue("$name is there on the way: ${way / MIN} of ${known / MIN} min", known > 0 && way > known * 0.9)
            }
            val placed = apps.sumOf { it.places.values.sum() }
            assertTrue("mostly it is known where: ${placed / HOUR} of ${said / HOUR}", placed > said * 0.85)
        }
    }

    /** Y2: a conversation from a file reaches back to before the recorder. What was heard at the time is in it again, and counts once. */
    @Test
    fun aConversationFromAFileCountsOnce() {
        for (one in people.take(6)) {
            val early = (0 until 200).map { Invented.Contact("Friend 1", one.start - 90 * 24 * HOUR + it * 7 * HOUR, if (it % 3 == 0) "out_messages" else "in_messages") }
            val said = early + one.met.filter { it.who == "Friend 1" && it.way.endsWith("_messages") && it.at < one.end }
            // While the conversation was open on the screen, nothing was announced.
            val unheard = said.filter { it.at > one.start }.take(40).map { Invented.Contact(it.who, it.at + 20_000, it.way) }
            val file = (said + unheard).sortedBy { it.at }.mapIndexed { i, m ->
                val t = m.at - Math.floorMod(m.at, MIN)
                Page(10_000_000L + i, Entry.packed("file.chat", t, t, 120, 1, Json.obj("with" to "Friend 1", "from" to "Friend 1".takeIf { m.way == "in_messages" }, "own" to true.takeIf { m.way == "out_messages" }), "m$i"))
            }
            val book = object : Book by one {
                override fun read(stream: String, from: Long, to: Long) = if (stream == "file.chat") file.filter { it.t0 in from..to } else one.read(stream, from, to)
            }
            val began = file.first().t0
            val all = (Chronicle.number(began)..Chronicle.number(one.end - 1)).map { Chronicle(book, began).write(it, one.end) }
            val ways = persons(all).getValue("Friend 1").map { it.ways }
            for (way in listOf("in_messages", "out_messages")) {
                val real = (said + unheard).count { it.way == way }
                val counted = ways.sumOf { it[way] ?: 0 }
                assertTrue("$way: $counted of $real", abs(counted - real) <= real * 0.03)
            }
            val before = all.filter { it.to < one.start }
            assertTrue("nothing else is made up for the time before", before.isNotEmpty() && before.all { it.episodes.isEmpty() })
            assertEquals("the clock is the one that the file was read by", 120, before.first().zones.values.first())
        }
    }

    /** A call through an app is with the one whose name its notification shows, if that name is known. */
    @Test
    fun callsThroughAppsGetTheirNames() {
        var named = 0
        var wrong = 0
        var all = 0
        for (one in people) {
            val calls = chapters(one).flatMap { it.episodes }.filter { it.kind == Kind.CALL && it.detail["way"] == null }
            for ((i, s) in one.spoken.withIndex()) {
                val said = calls.firstOrNull { Span(it.from, it.to).shared(s) > s.length / 2 } ?: continue
                all++
                if (said.what == "Friend ${1 + i % 8}") named++ else if (said.what != null) wrong++
            }
        }
        println("calls through apps: $named of $all named, three in four can be, $wrong wrong")
        // While the recorder is down, one call can seem to go on into the next.
        assertTrue("$named of $all, $wrong wrong", named > all * 0.65 && wrong <= all * 0.02)
    }

    /** Friend 1 waits from the first word without an answer, and only for a day. What the owner says unasked is no reply. */
    @Test
    fun aReplyIsCountedFromTheFirstWord() {
        val one = Invented(505, 20)
        val t = one.start + 5 * 24 * HOUR
        val number = "0555010199"
        fun page(id: Int, stream: String, minute: Int, vararg said: Pair<String, Any?>) = Page(20_000_000L + id, Entry.packed(stream, t + minute * MIN, t + minute * MIN, 0, 1, Json.obj(*said), "r$id"))
        fun text(id: Int, minute: Int, way: String) = page(id, "phone.texts", minute, "way" to way, "number" to number)
        fun call(id: Int, minute: Int, type: Int, seconds: Int) = page(id, "phone.calls", minute, "type" to type, "seconds" to seconds, "number" to number)
        val day = 24 * 60
        val some = listOf(
            text(1, 0, "out"), text(2, 10, "in"), text(3, 15, "in"), text(4, 40, "out"), text(5, 41, "out"),
            call(6, 100, 3, 0), call(7, 190, 2, 0),
            call(8, 300, 3, 0), call(9, 310, 1, 60), text(10, 320, "out"),
            text(11, 400, "in"), text(12, 400 + day + 1, "out"),
            page(13, "file.chat", 2000, "with" to number), page(14, "file.chat", 2005, "with" to number, "own" to true),
        )
        val book = object : Book by one {
            override fun read(stream: String, from: Long, to: Long) = when (stream) {
                "phone.texts", "phone.calls", "file.chat" -> some.filter { it.entry.stream == stream && it.t0 in from..to }
                else -> one.read(stream, from, to)
            }
        }
        val replies = (Chronicle.number(one.start)..Chronicle.number(one.end - 1)).flatMap { Chronicle(book, one.start).write(it, one.end).bonds }.flatMap { it.replies }.sortedBy { it.from }
        assertEquals(listOf(10L to 30L, 100L to 90L, 2000L to 5L), replies.map { (it.from - t) / MIN to it.length / MIN })
    }
}
