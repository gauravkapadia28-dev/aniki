package app.aniki.engine

import app.aniki.core.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** E6, E8 and E25: what goes into the register, and what doesn't. */
class RegisterTest {
    private val steps = mapOf("id" to "paces", "title" to "Steps", "unit" to "steps", "ways" to listOf(mapOf("id" to "phone", "title" to "the phone", "from" to "steps", "take" to "sum", "seen" to listOf(mapOf("source" to "steps")))))
    private val method = mapOf("id" to "my_paces", "title" to "Steps", "question" to "How many?", "reads" to listOf("paces"), "compute" to "usual", "view" to "day", "days" to 14, "expects" to "The next days are alike.", "origin" to "made up")
    private val yardstick = mapOf("source" to "Nobody and others, A study that was never made", "people" to "12 people who don't exist", "year" to 1999, "stands" to "table 1", "numbers" to mapOf("low" to 1, "high" to 2.5))

    private fun file(measure: Map<String, Any?> = steps, method: Map<String, Any?> = this.method) = Json.write(mapOf("measures" to listOf(measure), "methods" to listOf(method)))
    private fun read(method: Map<String, Any?> = this.method, measure: Map<String, Any?> = steps) = Register.of(mapOf("body" to file(measure, method)))

    /** Every entry that comes with the app is in order. */
    @Test
    fun theOneInTheAppIsInOrder() {
        assertEquals(emptyList<String>(), Register.own.refused.map { "$it" })
        assertTrue(Register.own.methods.isNotEmpty())
        for (name in Register.CHAPTERS.keys) assertTrue(name, Register.own.methods.filter { it.chapter == name }.all { it.title.length < 60 })
        // Files that nobody reads would be lost without a word.
        val files = java.io.File(Register::class.java.getResource("/register/common.json")!!.toURI()).parentFile.list()!!.map { it.removeSuffix(".json") }
        assertEquals(emptyList<String>(), files - Register.CHAPTERS.keys)
    }

    @Test
    fun anEntryIsRead() {
        val register = read(method + ("yardstick" to yardstick))
        assertEquals(emptyList<Refused>(), register.refused)
        val it = register.methods.single()
        assertEquals(listOf("my_paces", "body", listOf(listOf("paces")), 14, 1), listOf(it.id, it.chapter, it.reads, it.days, it.version))
        assertEquals(listOf(1999, 2.5), listOf(it.yardstick!!.year, it.yardstick!!.numbers["high"]))
        assertEquals(setOf("phone.steps"), register.streams)
    }

    @Test
    fun anEntryThatIsNotInOrderIsRefusedAndTheOthersGoOn() {
        fun why(method: Map<String, Any?>): String = read(method).let { r -> r.refused.single().why.also { assertTrue(r.methods.isEmpty() && r.measures.size == 1) } }
        assertTrue(why(method - "expects").contains("expects"))
        assertTrue(why(method + ("expects" to " ")).contains("expects"))
        for (part in listOf("source", "people", "year", "stands")) assertTrue(part, why(method + ("yardstick" to yardstick - part)).contains(part))
        assertTrue(why(method + ("compute" to "magic")).contains("magic"))
        assertTrue(why(method + ("reads" to listOf("unheard_of"))).contains("unheard_of"))
        assertTrue(why(method + ("reads" to emptyList<String>())).contains("nothing"))
        assertTrue("a misspelt word isn't passed over", why(method + ("yardstik" to yardstick)).contains("yardstik"))
        assertTrue(why(method - "days").contains("days"))
        assertTrue(why(method - "view").contains("view"))
        assertTrue(why(method + ("view" to "year")).contains("year"))

        val both = Register.of(mapOf("body" to Json.write(mapOf("measures" to listOf(steps), "methods" to listOf(method - "expects", method + ("id" to "another"), method + ("id" to "another")))), "mind" to "{ not a file"))
        assertEquals(listOf("another"), both.methods.map { it.id })
        assertEquals(listOf("my_paces", "another", "the whole file"), both.refused.map { it.id }.sortedBy { listOf("my_paces", "another", "the whole file").indexOf(it) })
    }

    @Test
    fun aMeasureThatCouldNotBeTrustedIsRefused() {
        @Suppress("UNCHECKED_CAST")
        val way = (steps.getValue("ways") as List<Map<String, Any?>>).single()
        fun why(way: Map<String, Any?>) = read(measure = steps + ("ways" to listOf(way))).refused.first().why
        assertTrue(why(way - "seen").contains("how much of the day"))
        assertTrue(why(way + ("least" to 0)).contains("least"))
        assertTrue(why(way + ("from" to "series") + ("stream" to "phone.light") + ("field" to "colour")).contains("colour"))
        assertTrue(why(way + ("from" to "episodes")).contains("kind"))
        assertTrue(why(way + ("take" to "guess")).contains("guess"))
    }

    /** E29: no forecast looks further than next week. */
    @Test
    fun noForecastLooksFurtherThanNextWeek() {
        val longer = listOf("28", "60", "month", "next year", "half year", "four weeks", "eight weeks", "twelve weeks", "twenty weeks", "100 nights")
        for (m in Register.own.methods.filter { it.view != View.NONE }) {
            val text = m.expects.lowercase()
            for (word in longer) assertTrue("${m.id}: $word", word !in text)
        }
    }

    /** P5: no method sends anyone to a doctor. */
    @Test
    fun noMethodMentionsADoctor() {
        val text = Register.own.methods.joinToString(" ") { m ->
            listOf(m.title, m.question, m.with, m.origin, m.expects, m.yardstick?.source, m.yardstick?.people, m.yardstick?.stands, m.yardstick?.numbers).joinToString(" ")
        }.lowercase()
        assertTrue(text, "doctor" !in text)
    }

    /** Whoever keeps results sees by this that they are out of date. */
    @Test
    fun noMeasureReadsAForecast() {
        assertTrue(Register.own.streams.none { it.startsWith("made.") })
    }

    @Test
    fun aChangeShows() {
        assertEquals(read().methods.single().print, read().methods.single().print)
        assertNotEquals(read().methods.single().print, read(method + ("days" to 15)).methods.single().print)
        assertEquals(read().print, read(method + ("days" to 15)).print)
        assertNotEquals(read().print, read(measure = steps + ("unit" to "paces")).print)
    }
}
