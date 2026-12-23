package app.aniki.engine

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

/** How often a witness was right so far: when it was so, and when it wasn't. */
class Record(val hits: Int, val misses: Int, val falseAlarms: Int, val quiet: Int) {
    /** How much a yes or a no speaks for it, as a logarithm. Somebody who was hardly ever tried says little either way. */
    fun weight(yes: Boolean): Double {
        val hit = (hits + 1.0) / (hits + misses + 2.0)
        val alarm = (falseAlarms + 1.0) / (falseAlarms + quiet + 2.0)
        return if (yes) ln(hit / alarm) else ln((1 - hit) / (1 - alarm))
    }
}

/** Something that tells whether a thing is so. [rests] are the streams that it looks at. */
class Witness(val id: String, val rests: Set<String>, val record: Record)

/** Something that an inference rests on, and how sure that is. */
class Ground(val id: String, val sure: Double)

/** How several sources make one certainty (E23), and how doubt is handed on (E24). */
object Witnesses {
    /** Two that err together more often than this rate of agreement count as one. */
    private const val TOGETHER = 0.3

    /**
     * How sure it is after everybody was heard, if it was [before] sure. Those that look at the same streams, or are
     * known to err [together], count as one: the one that says most.
     */
    fun weigh(before: Double, said: Map<Witness, Boolean>, together: Set<Set<String>> = emptySet()): Double {
        val sum = groups(said.keys.toList(), together).sumOf { group ->
            val weights = group.map { it.record.weight(said.getValue(it)) }
            // When those of one group contradict each other they take away from each other as well.
            (weights.filter { it > 0 }.maxOrNull() ?: 0.0) + (weights.filter { it < 0 }.minOrNull() ?: 0.0)
        }
        return 1 / (1 + exp(-(ln(before / (1 - before)) + sum)))
    }

    fun groups(all: List<Witness>, together: Set<Set<String>> = emptySet()): List<List<Witness>> {
        val out = ArrayList<List<Witness>>()
        for (one in all.sortedBy { it.id }) {
            val (same, others) = out.partition { group -> group.any { w -> w.rests.any { it in one.rests } || setOf(w.id, one.id) in together } }
            out.clear()
            out += others
            out += same.flatten() + one
        }
        return out
    }

    /** Whether two witnesses err together. [a] and [b] say for each day whether they were wrong. */
    fun errTogether(a: List<Boolean>, b: List<Boolean>): Boolean {
        val n = a.size.toDouble()
        val x = a.count { it } / n
        val y = b.count { it } / n
        val both = a.indices.count { a[it] && b[it] } / n
        val size = sqrt(x * (1 - x) * y * (1 - y))
        return size > 0 && (both - x * y) / size > TOGETHER
    }

    /**
     * How sure an inference is that would be [sure] if all its [grounds] held. Where one of them falls, nothing is left
     * of it but what was thought [before]. So nothing can be surer than what it rests on.
     */
    fun handOn(sure: Double, before: Double, grounds: List<Ground>): Double = grounds.fold(1.0) { all, g -> all * g.sure }.let { hold -> sure * hold + before * (1 - hold) }
}
