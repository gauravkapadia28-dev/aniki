package app.aniki.engine

import app.aniki.core.Json
import app.aniki.engine.six.Pieces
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
        assertEquals(emptyList<String>(), files - Register.CHAPTERS.keys - setOf("questions", "ideas", "causes"))
        val old = java.io.File(Register::class.java.getResource("/register/old/${Register.OLD}")!!.toURI()).let { all -> all.readLines().filter { it.isNotBlank() }.sorted() to all.parentFile.list()!!.filter { it != Register.OLD }.sorted() }
        assertEquals("all.txt names every old version", old.second, old.first)
        assertEquals(old.first, (Register.own.old.map { "${it.id}@${it.version}.json" } + Register.own.past.map { "${it.id}.json" }).sorted())
        assertEquals("whoever changes a computation keeps the old one under a new name", emptyList<String>(), Register.own.lost.map { "${it.title}, version ${it.version}, can’t be run any more" })
        // All of build 5's were put there when the code below them changed under its old name. The next one brings its old code along.
        assertTrue("${Register.own.twins.map { "${it.id}@${it.version}" }}", Register.own.twins.all { it.version < 5 } && Register.own.twins.size <= 41)
    }

    private val six = mapOf("chapter" to "sleep", "measures" to listOf(steps + mapOf("id" to "leaps", "search" to false, "guna" to true, "idea" to "1.1")), "methods" to emptyList<Any>())
    private fun six(vararg more: Pair<String, Any?>) = Register.of(mapOf("body" to file()), six = mapOf("r6z01.json" to Json.write(six + more)))

    /** Files and list can't drift apart, and no two parts bring the same name. */
    @Test
    fun everyTaskHasItsFilesAndItsNames() {
        val list = java.io.File(Register::class.java.getResource("/register/six/${Register.SIX}")!!.toURI())
        val named = list.readLines().filter { it.isNotBlank() }
        assertEquals(list.parentFile.listFiles()!!.map { it.name }.filter { it.startsWith("r6") }.sorted(), named.sorted())
        assertEquals(named.map { it.removeSuffix(".json").replaceFirstChar(Char::uppercase) }, Pieces.all.map { it.javaClass.simpleName })
        val computes = listOf(Usual.computes, Rhythms.computes, Formulas.computes, Statements.computes, Trends.computes, Heart.computes, Habits.computes, Signs.computes, People.computes, Haunts.computes) + Pieces.all.map { it.computes }
        for (some in listOf(computes, Pieces.all.map { it.workings }, Pieces.all.map { it.derivings }, Pieces.all.map { it.markings })) {
            assertEquals("a name that two bring", emptyList<String>(), some.flatMap { it.keys }.groupBy { it }.filterValues { it.size > 1 }.keys.toList())
        }
        assertEquals(Computations.all.size, computes.sumOf { it.size })
    }

    @Test
    fun aTaskHasAFileOfItsOwn() {
        val case = mapOf("id" to "after_leaps", "title" to "After leaps", "mark" to "leapt", "sign" to 0, "words" to "a day with leaps", "of" to listOf("figures:leaps"), "origin" to "made up", "idea" to "1.1")
        val register = six(
            "methods" to listOf(method + mapOf("id" to "my_leaps", "reads" to emptyList<String>(), "of" to listOf("rows:looks"), "says" to "{n} leaps.", "foretells" to listOf("leaps", "*"), "guna" to true, "idea" to "1.3")),
            "questions" to listOf(mapOf("x" to "leaps", "y" to "paces", "lag" to 1, "sign" to 0, "by" to "week", "origin" to "made up", "idea" to "1.4"), mapOf("x" to "paces", "y" to "leaps", "lag" to 0, "sign" to -1, "origin" to "made up", "guna" to true)),
            "cases" to listOf(case + mapOf("shape" to "matched", "y" to "paces", "lag" to 1), case + mapOf("id" to "before_leaps", "shape" to "before", "x" to "paces", "begin" to 7, "end" to 1, "guna" to true)),
            "tools" to listOf(mapOf("id" to "counter", "title" to "Counter", "question" to "How many?", "idea" to "1.2")),
        )
        assertEquals(emptyList<String>(), register.refused.map { "$it" })
        val it = register.method("my_leaps")!!
        assertEquals(listOf("sleep", emptyList<Any>(), listOf("rows:looks"), "{n} leaps.", listOf("leaps", "*"), true), listOf(it.chapter, it.reads, it.of, it.says, it.foretells, it.guna))
        assertEquals(listOf(true to false, false to true), listOf("paces", "leaps").map { id -> register.measure(id)!!.let { it.search to it.guna } })
        assertEquals(listOf(listOf("leaps", 0, Pace.WEEK, false), listOf("paces", -1, Pace.DAY, true)), register.questions.map { listOf(it.x, it.sign, it.by, it.guna) })
        assertEquals(listOf(listOf(Shape.MATCHED, "paces", 1, null), listOf(Shape.BEFORE, "paces", 0, 7)), register.cases.map { listOf(it.shape, it.measure, it.lag, it.begin) })
        assertEquals("1.2", register.tools.single().idea)
        assertEquals(listOf("1.1", "1.3", "1.4"), listOf(register.measure("leaps")!!.idea, it.idea, register.questions.first().idea))
        // The version alone knows nothing of what is Guna's.
        val alone = register.on(Side.ALONE)
        assertEquals(listOf(listOf("paces"), listOf("my_paces"), listOf("leaps"), listOf("after_leaps")), listOf(alone.measures.map { it.id }, alone.methods.map { it.id }, alone.questions.map { it.x }, alone.cases.map { it.id }))
        assertTrue(register.on(Side.WITH) === register)
    }

    @Test
    fun aTasksFileThatIsNotInOrderIsRefused() {
        fun why(vararg more: Pair<String, Any?>) = six(*more).refused.single().let { "${it.id}: ${it.why}" }
        assertEquals("the whole file: there is no chapter \"magic\"", why("chapter" to "magic"))
        assertTrue(why("chapter" to null).contains("chapter"))
        assertTrue(why("spells" to emptyList<Any>()).contains("spells"))
        val link = mapOf("x" to "leaps", "y" to "paces", "lag" to 1, "sign" to 1, "origin" to "made up")
        for ((name, wrong) in listOf("x" to "unheard_of", "y" to "leaps", "lag" to -1, "lag" to 0.5, "sign" to 2, "by" to "year", "origin" to "", "guna" to "yes", "logic" to 1)) {
            assertTrue("$name", why("questions" to listOf(link + (name to wrong))).let { name in it || "$wrong" in it })
        }
        val case = mapOf("id" to "after_leaps", "title" to "After leaps", "shape" to "after", "mark" to "leapt", "y" to "paces", "begin" to 0, "end" to 3, "sign" to 1, "words" to "leaps", "origin" to "made up")
        assertEquals(emptyList<Refused>(), six("cases" to listOf(case)).refused)
        for (name in listOf("mark", "y", "begin", "end", "sign", "words", "shape")) assertTrue(name, name in why("cases" to listOf(case - name)))
        assertTrue(why("cases" to listOf(case, case)).contains("another case"))
        assertTrue(why("cases" to listOf(case + mapOf("begin" to 3, "end" to 0))).contains("wrong way round"))
        assertTrue(why("cases" to listOf(case - "y" + mapOf("shape" to "before", "x" to "paces", "begin" to 1, "end" to 7))).contains("wrong way round"))
        assertTrue(why("tools" to listOf(mapOf("id" to "a", "title" to "A", "idea" to "1.1"), mapOf("id" to "a", "title" to "A", "idea" to "1.1"))).contains("another tool"))
        assertTrue(why("methods" to listOf(method + mapOf("id" to "b", "foretells" to listOf("unheard_of"), "idea" to "1.1"))).contains("unheard_of"))
        // A method, measure or tool of a file of six needs its idea; an old chapter doesn't, and questions and cases don't.
        assertEquals(emptyList<Refused>(), six("methods" to listOf(method + mapOf("id" to "b", "idea" to "1.1"))).refused)
        assertTrue("measure", why("measures" to listOf(steps + mapOf("id" to "leaps"))).contains("idea"))
        assertTrue("method", why("methods" to listOf(method)).contains("idea"))
        assertTrue("tool", why("tools" to listOf(mapOf("id" to "a", "title" to "A"))).contains("idea"))
        assertEquals(emptyList<Refused>(), six("questions" to listOf(link), "cases" to listOf(case)).refused)
        for (bad in listOf("", "1", "1.2 ", " 1.2", "1.2,3.4", "a.1")) assertTrue(bad, why("tools" to listOf(mapOf("id" to "a", "title" to "A", "idea" to bad))).contains("idea"))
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

    /** E34: what an old version reads can be gone from the register of now. */
    @Test
    fun anOldVersionFindsTheMeasuresOfItsTime() {
        val leaps = steps + mapOf("id" to "leaps", "title" to "Leaps", "high" to "many leaps", "low" to "few leaps")
        val first = method + ("reads" to listOf("leaps"))
        val twin = Register.of(mapOf("body" to file(steps, method + ("version" to 3))), old = mapOf("my_paces@1.json" to Json.write(method + mapOf("chapter" to "body", "days" to 20)), "my_paces@2.json" to Json.write(method + mapOf("chapter" to "body", "version" to 2))))
        assertEquals("version 2 says what version 3 says, so its code is gone", listOf(2) to listOf(1), twin.twins.map { it.version } to twin.rivals.map { it.version })
        fun read(vararg old: Pair<String, Any?>, now: Map<String, Any?> = method + ("version" to 2)) = Register.of(mapOf("body" to file(steps, now)), old = old.associate { (name, entry) -> name to Json.write(entry) })
        val register = read("leaps.json" to leaps, "my_paces@1.json" to first + ("chapter" to "body"))
        assertEquals(emptyList<String>(), register.refused.map { "$it" })
        assertEquals(listOf("paces") to listOf("leaps"), register.measures.map { it.id } to register.past.map { it.id })
        assertEquals("its numbers are worked out like all others", listOf("paces", "leaps"), register.worked.map { it.id })
        assertEquals("Leaps", register.measure("leaps")!!.title)
        assertEquals(listOf(listOf("leaps")), register.rivals.single().reads)
        assertEquals("my_paces@1" to "my_paces", register.nameOf(register.old.single()) to register.nameOf(register.methods.single()))
        assertNotEquals("the chapters are written anew for it", read().print, register.print)
        assertEquals(listOf("leaps"), register.on(Side.ALONE).past.map { it.id })

        fun why(register: Register) = register.refused.single().let { "${it.id}: ${it.why}" }
        assertEquals("my_paces: nobody measures \"leaps\"", why(read("leaps.json" to leaps, now = method + ("reads" to listOf("leaps")))))
        assertEquals("my_paces: nobody measures \"leaps\"", why(read("my_paces@1.json" to first + ("chapter" to "body"))))
        assertEquals("paces: a measure of now has this name", why(read("paces.json" to steps)))
        assertEquals("jumps: the file is named jumps.json, not leaps.json", why(read("jumps.json" to leaps)))

        // One whose computation is gone is told apart from one that is out of order.
        val lost = read("my_paces@1.json" to method + mapOf("chapter" to "body", "compute" to "magic"))
        assertEquals(emptyList<Refused>(), lost.refused)
        assertEquals(listOf(1) to emptyList<Method>(), lost.lost.map { it.version } to lost.old)
        assertEquals("one that looks no way ahead has no rival", emptyList<Method>(), read("my_paces@1.json" to method + mapOf("chapter" to "body", "view" to "none")).rivals)
    }
}
