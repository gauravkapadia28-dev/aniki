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
 * of them. What a fact said of every number is kept as one result: for each number the date, the version and the sentence, or null.
 */
internal class Facts(private val facts: List<NumberFact>, private val register: Register, private val results: Results) {
    val names get() = facts.map { nameOf(it.id) }

    /** Goes through those that came to their end the last time, or through the others. Returns false when the time is up. What was asked until then is kept. */
    fun work(late: Boolean, known: (Side) -> Known, tries: Map<Pair<String, Side>, Int>, may: () -> Boolean): Boolean = Side.entries.all { side ->
        facts.filter { (tries[nameOf(it.id) to side] ?: 0) > 0 == late }.all { ask(it, side, known(side), may) }
    }

    private fun ask(fact: NumberFact, side: Side, known: Known, may: () -> Boolean): Boolean {
        val today = known.days.lastOrNull()?.number ?: return true
        val name = nameOf(fact.id)
        val before = results.last(name, side)?.says.orEmpty()
        val measures = register.on(side).measures.map { it.id }
        fun isDue(measure: String): Boolean {
            val (on, version) = (before[measure] as? List<*>)?.map { (it as? Number)?.toLong() } ?: return true
            return on == null || version != fact.version.toLong() || today !in on..on + 6 || today > on && Math.floorMod(today, 7L) == Turns.of("${fact.id} $measure", fact.version).toLong()
        }
        val due = measures.filter(::isDue).sortedBy { measure -> ((before[measure] as? List<*>)?.first() as? Number)?.toLong() ?: Long.MIN_VALUE }
        if (due.isEmpty()) return true
        if (!may()) return false
        // One that never ends, and takes the night with it, waits behind everything else the next time.
        results.begin(name, side)
        val says = before.filterKeys { it in measures }.toMutableMap()
        val sees = OnlyNamed(known, register.tools.firstOrNull { it.id == fact.id }?.of.orEmpty())
        val all = due.all { measure -> may().also { if (it) says[measure] = listOf(today, fact.version, said(fact, known.figures(measure).filter { f -> f.valid }, sees)) } }
        results.older(Result(fact.id, fact.version, side, Standing.RUNS, says), name, "$today")
        results.end(name, side)
        return all
    }

    private fun said(fact: NumberFact, figures: List<Figure>, known: Known): String? = if (figures.size < LEAST) null else try {
        fact.of(figures, known)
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

        /** How the results call what a fact said, so that it can't be taken for a method. */
        const val MARK = "@fact"
        fun nameOf(id: String) = "$id$MARK"

        /** The sentence on a [measure] in what a fact [says] of all of them. */
        fun on(measure: String, says: Map<String, Any?>): String? = (says[measure] as? List<*>)?.getOrNull(2) as String?
    }
}
