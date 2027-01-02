package app.aniki.engine

/** One sentence that can stand on the page of a number (S9). */
interface NumberFact {
    /** That of its tool in the register. What it reads beside the number has to stand there. */
    val id: String

    /** Goes up when it would say something else of the same days. It is then asked again at once. */
    val version: Int get() = 1

    /** What there is to say of a number, or null. [figures] are the days that have a value, the oldest first. */
    fun of(figures: List<Figure>, known: Known): String?
}

/**
 * Asks each fact once a week for each number with at least [LEAST] days that count, on a day of the week that follows from both, so that no night has all
 * of them. What one fact said of one number is a result of its own, so a night that ends too soon loses none that was there.
 */
class Facts internal constructor(facts: List<NumberFact>, private val register: Register, private val results: Results) {
    private inner class Ask(val fact: NumberFact, val side: Side, val measure: String) {
        val name = nameOf(fact.id, measure)
        val key get() = name to side
        val tool = register.tools.firstOrNull { it.id == fact.id }
        val stamp = "${fact.version} ${tool?.print.orEmpty()}"
        val weekday = Turns.of("${fact.id} $measure", fact.version).toLong()
    }

    private val all = Side.entries.flatMap { side -> register.on(side).measures.flatMap { m -> facts.map { Ask(it, side, m.id) } } }
    val names get() = all.map { it.name }

    /**
     * Asks what is due, those first that waited longest. Returns false when the time is up. One that was begun and never ended, and took the night with it,
     * is left for the [end] of the night, but for one night a week: it may only have been cut short.
     */
    internal fun work(end: Boolean, known: (Side) -> Known, may: () -> Boolean): Boolean {
        if (all.isEmpty()) return true
        val dates = results.dates()
        val stamps = results.stamps()
        val tries = results.tries()
        val days = Side.entries.associateWith { known(it).days.lastOrNull()?.number }
        fun isDue(ask: Ask): Boolean {
            val today = days[ask.side] ?: return false
            val on = dates[ask.key]
            return on == null || stamps[ask.key] != ask.stamp || today !in on..on + 6 || today > on && Math.floorMod(today, 7L) == ask.weekday
        }
        fun isStuck(ask: Ask) = (tries[ask.key] ?: 0) > 0 && Math.floorMod(days[ask.side] ?: 1, 7L) != 0L
        return all.filter { isDue(it) && (end || !isStuck(it)) }.sortedWith(compareBy(::isStuck, { dates[it.key] ?: Long.MIN_VALUE })).all { ask ->
            if (!may()) return false
            results.begin(ask.name, ask.side)
            val line = said(ask, known(ask.side))
            results.older(Result(ask.fact.id, ask.fact.version, ask.side, Standing.RUNS, mapOf(LINE to line)), ask.name, ask.stamp)
            results.end(ask.name, ask.side)
            true
        }
    }

    private fun said(ask: Ask, known: Known): String? = try {
        known.figures(ask.measure).filter { it.valid }.takeIf { it.size >= LEAST }?.let { ask.fact.of(it, OnlyNamed(known, ask.tool?.of.orEmpty())) }
    } catch (e: InterruptedException) {
        throw e
    } catch (e: Exception) {
        null
    } catch (e: StackOverflowError) {
        null
    } catch (e: OutOfMemoryError) {
        null
    }

    companion object {
        const val LEAST = 28
        const val LINE = "line"

        /** How the results call what a fact said of a number, so that it can't be taken for a method. */
        fun nameOf(id: String, measure: String) = "$id${on(measure)}"

        /** What such a name ends in. */
        fun on(measure: String) = "@fact@$measure"
    }
}
