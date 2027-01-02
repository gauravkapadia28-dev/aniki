package app.aniki.engine

import app.aniki.core.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/** E36 on ten invented people: who leads the question of their steps, night after night for 500 days. */
class ContestPeopleTest {
    private val days = 500
    private val changed = 250
    private val question = Question(Side.WITH, "day", "steps")
    private val moved = "one_spread_up"
    private val random = (1..10).map { "a_little_off_$it" }

    private fun entry(id: String, compute: String, version: Int, expects: String) = mapOf(
        "id" to id, "title" to id, "question" to "?", "reads" to listOf("steps"), "compute" to compute, "view" to "day", "days" to 14, "expects" to expects, "origin" to "a test", "version" to version,
    )

    /** The usual range with all its choices of days, as the night works it out, and eleven more that are made of it. After a while it gets a new version that does the same. */
    private fun register(version: Int): Register {
        val measure = mapOf("id" to "steps", "title" to "Steps", "unit" to "number", "high" to "many", "low" to "few", "ways" to listOf(mapOf("id" to "watch", "title" to "the watch", "from" to "steps", "take" to "sum", "seen" to listOf("phone"))))
        val methods = listOf(entry("usual", "usual", version, "version $version")) + (random + moved).map { entry(it, "made", 1, "something") }
        return Register.of(
            mapOf("mind" to Json.write(mapOf("measures" to listOf(measure), "methods" to methods))), Computations.all.keys + "made",
            if (version == 1) emptyMap() else mapOf("usual@1.json" to Json.write(entry("usual", "usual", 1, "version 1") + ("chapter" to "mind"))),
        ).also { assertEquals(emptyList<Refused>(), it.refused) }
    }

    private val registers = listOf(1, 2).map(::register)

    private fun person(seed: Long): Contest.Outcome {
        val r = Random(seed)
        // More on working days than on free ones, and each day a little like the one before.
        var last = 0.0
        val all = figures(List(days) { i ->
            last = 0.3 * last + r.nextGaussian()
            (7_000 + 2_000 * last - if (i % 7 >= 5) 1_500 else 0).coerceAtLeast(0.0)
        }).map { Figure("steps", it.day, it.value, it.way, it.share, it.seen) }
        val offs = random.associateWith { 0.4 * r.nextDouble() - 0.2 }
        val kept = Kept(emptyList())
        val written = ArrayList<NightForecasts>()
        fun contest(register: Register) = Forecasts.contests(written, register, { _, _ -> all }, { _, _ -> true }).outcomes[question]
        var leading = emptySet<Triple<String, Int, String>>()
        for (n in 13 until days - 1) {
            val register = registers[if (n < changed) 0 else 1]
            val known = all.subList(0, n + 1)
            val date = known.last().day
            kept.chapters = mapOf(Side.WITH to listOf(Chapter(1, 0, 1, true, days = known.map { Day(it.day, it.day * DAY, (it.day + 1) * DAY, true) }, figures = known)), Side.ALONE to emptyList())
            val night = Night(register, kept, without = (random + moved).toSet(), leading = mapOf(Side.WITH to leading))
            night.work()
            val rows = night.forecasts(Side.WITH, "day", { kept.named(Side.WITH, it) }, { known })
            val usual = rows.single { it.choice == Forecasts.ALL && it.version == register.method("usual")!!.version }
            // 8 of 10 days lie within 1.28 spreads on either side.
            val spread = (usual.high!! - usual.low!!) / 2.56
            fun off(method: String, by: Double) = Forecast(usual.fields + mapOf("method" to method, "version" to 1, "low" to usual.low!! + by * spread, "high" to usual.high!! + by * spread))
            written += NightForecasts.of(Side.WITH, "day", date + 1, date + 1, rows + off(moved, 1.0) + offs.map { (method, by) -> off(method, by) })
            if (n % 7 == 0) leading = contest(register)?.leader?.let { setOf(Triple(it.method, it.version, it.choice)) }.orEmpty()
        }
        return contest(registers[1])!!
    }

    @Test
    fun luckHardlyEverLeads() {
        val outcomes = (1L..10L).toList().parallelStream().map(::person).toList()
        val dates = (20_014L until 20_000L + days)
        fun led(outcome: Contest.Outcome, date: Long) = outcome.changes.lastOrNull { it.date < date }?.to ?: outcome.changes.firstOrNull()?.from ?: outcome.leader
        fun daysOf(which: (Rival) -> Boolean) = outcomes.sumOf { o -> dates.count { which(led(o, it)) } }
        val all = outcomes.size * dates.count()
        val lucky = daysOf { it.method in random }
        val newer = outcomes.count { o -> o.changes.any { it.to.method == "usual" && it.to.version == 2 } }
        println("of $all days a random one led on $lucky, one that is a spread off on ${daysOf { it.method == moved }}, another choice of days on ${daysOf { it.method == "usual" && it.choice != Forecasts.ALL }}, and a new version of the same for $newer of 10 people")
        assertTrue("$lucky of $all", lucky * 10 <= all)
        assertEquals(0, daysOf { it.method == moved })
        assertTrue("$newer", newer <= 1)
        // All of them took part: five choices of days, a new version, and eleven others.
        for (o in outcomes) assertEquals(setOf(moved, "usual") + random, o.rivals.keys.map { it.method }.toSet())
        assertTrue(outcomes.all { o -> o.rivals.keys.any { it.method == "usual" && it.version == 2 } && o.rivals.keys.any { it.choice == Forecasts.LAST28 } })
    }

    private companion object {
        const val DAY = 86_400_000L
    }
}
