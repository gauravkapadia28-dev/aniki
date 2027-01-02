package app.aniki.engine

import app.aniki.core.Json
import app.aniki.core.Streams
import app.aniki.engine.six.Deriving
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** E37 and T8: whoever looks at a stream sees what becomes of it. */
class UsesTest {
    private val own = Uses(Register.own)

    @Test
    fun theScreenIsReadByNumbersAndByWhatIsMadeOfThem() {
        val some = own.of("phone.screen")
        assertTrue(some.any { it.sort == Use.Sort.NUMBER && it.id == "screen_hours" && it.title == Register.own.measure("screen_hours")!!.title })
        // One that reads the number of hours at the screen, and nothing of the stream by itself.
        val method = Register.own.methods.first { "screen_hours" in it.reads.flatten() }
        val use = some.single { it.id == method.id }
        assertEquals(listOf(Use.Sort.METHOD, method.title, null), listOf(use.sort, use.title, use.standing))
        assertEquals("numbers first", some.map { it.sort }.sorted(), some.map { it.sort })
        assertEquals("each once", some.size, some.distinctBy { it.sort to it.id }.size)
    }

    @Test
    fun aMethodSaysHowItStands() {
        val method = Register.own.methods.first { "screen_hours" in it.reads.flatten() }
        for (standing in Standing.entries) assertEquals(standing, Uses(Register.own, mapOf(method.id to Result(method.id, method.version, Side.WITH, standing))).of("phone.screen").single { it.id == method.id }.standing)
    }

    /** Every way in which something can rest on a stream: through rows, a course of the day, texts, another number, and a listing. */
    @Test
    fun whatIsMadeOfOtherThingsIsFollowedDown() {
        fun measure(id: String, vararg way: Pair<String, Any?>) = mapOf("id" to id, "title" to "The $id", "unit" to "1", "high" to "much", "low" to "little", "idea" to "1.1", "ways" to listOf(mapOf("id" to "one", "title" to "one") + way))
        fun method(id: String, reads: List<String>, of: List<String> = emptyList()) =
            mapOf("id" to id, "title" to "The $id", "question" to "?", "reads" to reads, "compute" to "mean", "view" to "day", "days" to 5, "expects" to "something", "origin" to "a test", "of" to of, "idea" to "1.1")
        val six = mapOf(
            "chapter" to "mind",
            "measures" to listOf(
                measure("steps", "from" to "steps", "take" to "sum", "seen" to listOf("phone")), measure("calls", "from" to "entries", "stream" to "phone.calls", "take" to "count", "seen" to listOf("phone")),
                measure("steadiness", "from" to "derived", "by" to "steady", "of" to listOf("steps")), measure("twice", "from" to "derived", "by" to "steady", "of" to listOf("steadiness", "rows:light")),
            ),
            "methods" to listOf(method("plain", listOf("calls")), method("deep", listOf("twice")), method("written", emptyList(), listOf("texts:titles")), method("course", emptyList(), listOf("hours:light"))),
            "questions" to listOf(mapOf("x" to "twice", "y" to "calls", "lag" to 0, "sign" to 0, "origin" to "made up")),
            "cases" to listOf(mapOf("id" to "after", "title" to "After", "shape" to "matched", "mark" to "m", "y" to "steadiness", "lag" to 0, "sign" to 1, "words" to "w", "of" to listOf("rows:phone.calls"), "origin" to "made up")),
            "tools" to listOf(mapOf("id" to "tool", "title" to "Tool", "idea" to "1.1", "of" to listOf("figures:twice"))),
        )
        val register = Register.of(emptyMap(), setOf("mean"), six = mapOf("t.json" to Json.write(six)), derivings = mapOf("steady" to Deriving { null }))
        assertEquals(emptyList<Refused>(), register.refused)
        val uses = Uses(register)
        fun of(stream: String) = uses.of(stream).map { it.id }
        assertEquals(listOf("steps", "steadiness", "twice", "deep", "twice>calls>0", "after", "tool"), of("phone.steps"))
        assertEquals(listOf("calls", "plain", "twice>calls>0", "after"), of("phone.calls"))
        assertEquals(listOf("twice", "deep", "course", "twice>calls>0", "tool"), of("phone.near"))
        assertEquals(listOf("written"), of("phone.playing"))
        assertEquals("The twice, The calls", uses.of("phone.calls").single { it.sort == Use.Sort.QUESTION }.title)
        assertEquals(emptyList<String>(), of("phone.wallpaper"))
        assertEquals(listOf("phone.wallpaper"), uses.without(listOf("phone.wallpaper", "phone.steps", "phone.sensors")))
    }

    @Test
    fun whatIsForTheRecorderSaysSo() {
        for (stream in listOf("phone.device", "phone.sensors", "phone.capacity", "recorder.start")) assertEquals("for the recorder itself", Uses.reason(stream))
        assertNull(Uses.reason("phone.screen"))
        assertTrue("phone.device" !in own.without())
    }

    /** Only told for now. The last task of build 6 makes it fail where the list isn't empty. */
    @Test
    fun whatNothingUsesIsListed() {
        val idle = own.without()
        println("recorded, and used by nothing yet: ${idle.joinToString(", ")}")
        assertTrue(idle.all { name -> Streams.all.any { it.name == name } })
    }
}
