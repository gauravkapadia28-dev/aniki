package app.aniki.engine

import app.aniki.core.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** E6, E8 and E25: what goes into the register, and what doesn't. */
class RegisterTest {
    private val steps = mapOf("id" to "paces", "title" to "Steps", "unit" to "steps", "high" to "much of it", "low" to "little of it", "ways" to listOf(mapOf("id" to "phone", "title" to "the phone", "from" to "steps", "take" to "sum", "seen" to listOf(mapOf("source" to "steps")))))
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
        val files = java.io.File(Register::class.java.getResource("/register/common.json")!!.toURI()).parentFile.listFiles()!!.filter { it.isFile && it.name.endsWith(".json") }.map { it.name.removeSuffix(".json") }
        assertEquals(emptyList<String>(), files - Register.CHAPTERS.keys - setOf("questions"))
        val old = java.io.File(Register::class.java.getResource("/register/old/${Register.OLD}")!!.toURI()).let { all -> all.readLines().filter { it.isNotBlank() }.sorted() to all.parentFile.list()!!.filter { it != Register.OLD }.sorted() }
        assertEquals("all.txt names every old version", old.second, old.first)
        assertEquals(old.first, Register.own.old.map { "${it.id}@${it.version}.json" }.sorted())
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

    /** E10 and S9: a finding is told in the words of its two measures, so no two may sound the same. */
    @Test
    fun everyMeasureSaysHighAndLowInItsOwnWords() {
        val all = Register.own.measures
        assertEquals(emptyList<String>(), all.filter { it.high.isBlank() || it.low.isBlank() }.map { it.id })
        val phrases = all.flatMap { listOf(it.high, it.low) }
        assertEquals(emptyMap<String, Int>(), phrases.groupingBy { it }.eachCount().filterValues { it > 1 })
        for (phrase in listOf("high", "low")) assertTrue(phrase, read(measure = steps - phrase).refused.first().why.contains(phrase))
    }

    /** E10: what rests partly on the same readings is one family. A measure without one is its own. */
    @Test
    fun aMeasureBelongsToItsFamily() {
        assertEquals("paces", read().measures.single().family)
        assertEquals("motion", read(measure = steps + ("family" to "motion")).measures.single().family)
        assertEquals("phone", Register.own.measure("night_screen")!!.family)
        assertEquals("told_mood", Register.own.measure("told_mood")!!.family)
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

    /** E34: an old version is kept, doesn't run at night, and gives its old result when run again. */
    @Test
    fun anOldVersionIsKeptAndStillGivesItsOldResult() {
        val computes = mapOf(
            "mean" to Computation { w -> mapOf("middle" to w.first.map { it.value!! }.average()) },
            "twice" to Computation { w -> mapOf("middle" to w.first.map { it.value!! }.average() * 2) },
        )
        val first = method + ("compute" to "mean")
        val data = listOf(1.0, 2.0, 6.0).mapIndexed { i, v -> Figure("paces", 20_000L + i, v, "phone", 1.0, emptyMap()) }
        fun run(m: Method) = computes.getValue(m.compute).of(Work(m, listOf(data), Kept(emptyList()).known(Side.WITH)))["middle"]

        val before = run(Register.of(mapOf("body" to file(steps, first)), computes.keys).method("my_paces")!!)
        val second = first + ("compute" to "twice") + ("version" to 2)
        val oldFile = Json.write(first + ("chapter" to "body"))
        val register = Register.of(mapOf("body" to file(steps, second)), computes.keys, mapOf("my_paces@1.json" to oldFile))
        assertEquals(emptyList<Refused>(), register.refused)
        assertEquals(listOf("my_paces", 2), register.methods.single().let { listOf(it.id, it.version) })
        assertEquals(listOf("my_paces", "body", 1), register.old.single().let { listOf(it.id, it.chapter, it.version) })
        assertEquals(register.old.single(), register.method("my_paces", 1))
        assertEquals(register.methods.single(), register.method("my_paces", 2))
        assertEquals(before, run(register.method("my_paces", 1)!!))
        assertNotEquals(before, run(register.method("my_paces")!!))

        val duplicate = Register.of(mapOf("body" to file(steps, second)), computes.keys, mapOf("my_paces@2.json" to Json.write(second + ("chapter" to "body"))))
        assertEquals(1, duplicate.refused.size)
        assertTrue(duplicate.old.isEmpty())
        assertTrue(duplicate.methods.single().version == 2)
    }
}
