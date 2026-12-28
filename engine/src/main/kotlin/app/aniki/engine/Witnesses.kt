package app.aniki.engine

import java.util.Random
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

/** How often a witness was right so far: when it was so, and when it wasn't. Where nobody knows for certain, a day counts for both in parts. */
class Record(val hits: Double, val misses: Double, val falseAlarms: Double, val quiet: Double) {
    constructor(hits: Int, misses: Int, falseAlarms: Int, quiet: Int) : this(hits.toDouble(), misses.toDouble(), falseAlarms.toDouble(), quiet.toDouble())

    /** How often a yes comes when it is so, and when it isn't. Somebody who was hardly ever tried says little either way. */
    val hit = (hits + 1.0) / (hits + misses + 2.0)
    val alarm = (falseAlarms + 1.0) / (falseAlarms + quiet + 2.0)

    /** How much a yes or a no speaks for it, as a logarithm. */
    fun weight(yes: Boolean): Double = if (yes) ln(hit / alarm) else ln((1 - hit) / (1 - alarm))
}

/** Something that tells whether a thing is so. [rests] are the streams that it looks at. */
class Witness(val id: String, val rests: Set<String>, val record: Record)

/** Something that an inference rests on, and how sure that is. */
class Ground(val id: String, val sure: Double)

/** An inference that is [sure] if everything it [rests] on holds, and as likely as was thought [before] if any of that falls. */
class Inference(val id: String, val sure: Double, val before: Double, val rests: List<String> = emptyList())

/** How [sure] an inference is with all the doubt below it, and how sure each thing is that it [rests] on, down to the last. */
class Judged(val sure: Double, val rests: Map<String, Double>)

/** What the agreement of some [witnesses] has shown: how reliable each is, who errs [together], and how likely the thing is [before] anybody is heard. */
class Learnt internal constructor(val witnesses: List<Witness>, val together: Set<Set<String>>, private val manners: List<Manner>) {
    val before = manners.map { it.before }.average()

    /**
     * How sure it is after what they [said]. How reliable they are is itself a guess, so each that fits the days has
     * a say. Who said nothing speaks neither for it nor against it.
     */
    fun sure(said: Map<String, Boolean>): Double = manners.first().fits(said).let { fits -> manners.map { it.sure(fits) }.average() }.coerceIn(1 - Witnesses.MOST, Witnesses.MOST)
}

/** One way in which the witnesses may answer: for each of the [groups] that count as one, how often it gives each combination of answers when the thing isn't so, and when it is. */
internal class Manner(private val groups: List<List<String>>, val before: Double, private val answers: List<List<DoubleArray>>) {
    /** The logarithms of how likely it is that it wasn't so and they said this, and that it was. */
    fun both(fits: List<IntArray>): Pair<Double, Double> {
        fun one(t: Int, start: Double) = groups.indices.sumOf { g -> if (fits[g].size == answers[t][g].size) 0.0 else ln(fits[g].sumOf { answers[t][g][it] }) } + ln(start)
        return one(0, 1 - before) to one(1, before)
    }

    fun sure(fits: List<IntArray>): Double = both(fits).let { (no, yes) -> 1 / (1 + exp(no - yes)) }

    /** For each group, the combinations that fit what its members [said], with those of silent members left open. */
    fun fits(said: Map<String, Boolean>): List<IntArray> = groups.map { group ->
        (0 until (1 shl group.size)).filter { cell -> group.withIndex().all { (i, name) -> said[name]?.let { it == (cell shr i and 1 == 1) } ?: true } }.toIntArray()
    }
}

/** How several sources make one certainty (E23), and how doubt is handed on (E24). */
object Witnesses {
    /** Two that err together more often than this rate of agreement count as one. */
    private const val TOGETHER = 0.3

    /** Nothing is ever surer than this, whoever speaks for it. */
    const val MOST = 0.99

    /** Fewer days than this say too little about who is right. */
    const val LEAST = 28

    /** By how much one explanation of the days has to beat a simpler one, as a logarithm. */
    private const val CLEARLY = 3.0

    /** So many versions of the world are played through, in each of which every inference holds or doesn't. */
    private const val VERSIONS = 1_000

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
        val start = before.coerceIn(1 - MOST, MOST)
        return (1 / (1 + exp(-(ln(start / (1 - start)) + sum)))).coerceIn(1 - MOST, MOST)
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
     * of it but what was thought [before]. The grounds have to be independent of each other; [judge] does without that.
     */
    fun handOn(sure: Double, before: Double, grounds: List<Ground>): Double = grounds.fold(1.0) { all, g -> all * g.sure }.let { hold -> sure * hold + before * (1 - hold) }

    /**
     * Learns how reliable each witness is from how often they agree, without being told what was so (Dawid and Skene,
     * 1979). Each of [days] has what they said about one thing that was so or not, and [rests] has the streams that each
     * looks at. Null when that can't be told: with fewer than [least] days, when nothing they say hangs together, or with fewer than
     * three that err apart, because two that disagree don't show which of them is wrong.
     *
     * Among three or four, agreement alone can't tell which of them copy each other. So whoever is known to look at the
     * same thing must say so in [rests].
     */
    fun learn(days: List<Map<String, Boolean>>, rests: Map<String, Set<String>>, least: Int = LEAST): Learnt? {
        val names = rests.keys.sorted().filter { name -> days.any { name in it } }
        val heard = days.map { day -> day.filterKeys { it in names } }.filter { it.isNotEmpty() }
        if (heard.size < least) return null
        val counted = heard.groupingBy { it }.eachCount()
        var groups = groups(names.map { Witness(it, rests.getValue(it), Record(0, 0, 0, 0)) }).map { g -> g.map { it.id }.sorted() }
        if (groups.size < 3) return null
        var best = Agreement(groups, counted)
        while (true) {
            val pairs = groups.indices.flatMap { i -> (0 until i).map { j -> setOf(i, j) } }
            val better = pairs.map { it to Agreement(joined(groups, listOf(it)), counted).worth }.sortedByDescending { it.second }
            val top = better.first().second
            if (top < best.worth + CLEARLY) break
            // Where others explain it as well, nobody can say which of them err together, so none is taken for independent.
            val join = better.filter { it.second > top - CLEARLY }.map { it.first }
            groups = joined(groups, join)
            if (groups.size < 3) return null
            best = Agreement(groups, counted)
        }
        if (best.worth < best.apart + CLEARLY) return null
        val together = groups.flatMap { g -> g.flatMap { a -> g.filter { it > a }.map { setOf(a, it) } } }.toSet()
        return Learnt(names.map { Witness(it, rests.getValue(it), best.record(it)) }, together, best.manners())
    }

    private fun joined(groups: List<List<String>>, pairs: List<Set<Int>>): List<List<String>> {
        val out = groups.indices.map { setOf(it) }.toMutableList()
        for (pair in pairs) {
            val same = out.filter { g -> g.any { it in pair } }
            out -= same.toSet()
            out += same.flatten().toSet()
        }
        return out.map { g -> g.flatMap { groups[it] }.sorted() }
    }

    /**
     * How sure each of some inferences is when they rest on each other. A thousand versions of the world are played
     * through, so a doubt that reaches an inference by two ways counts once. One that rests on something which isn't
     * among them any more is left with what was thought before, so whatever falls is left out and the rest judged again.
     */
    fun judge(all: List<Inference>): Map<String, Judged> {
        val byName = all.associateBy { it.id }
        require(byName.size == all.size) { "two inferences have the same name" }
        val holds = HashMap<String, BooleanArray>()
        val out = LinkedHashMap<String, Judged>()
        val open = HashSet<String>()
        fun visit(one: Inference) {
            if (one.id in out) return
            require(open.add(one.id)) { "${one.id} rests on itself" }
            one.rests.forEach { name -> byName[name]?.let(::visit) }
            val grounds = one.rests.map { holds[it] }
            val chance = DoubleArray(VERSIONS) { v -> if (grounds.all { it != null && it[v] }) one.sure else one.before }
            // Its luck in each version hangs on its name alone, so nothing changes because something else came or went.
            val luck = (0 until VERSIONS).shuffled(Random(one.id.hashCode().toLong()))
            holds[one.id] = BooleanArray(VERSIONS) { v -> (luck[v] + 0.5) / VERSIONS < chance[v] }
            val below = LinkedHashMap<String, Double>()
            for (name in one.rests) {
                below[name] = out[name]?.sure ?: 0.0
                out[name]?.let { below += it.rests }
            }
            out[one.id] = Judged(chance.average(), below)
        }
        all.forEach(::visit)
        return out
    }
}

/**
 * What explains best who said what on [days], each with how often it came: that something was so or not, and that every
 * group has its own way of answering to either. The members of a group may copy each other in any way.
 */
private class Agreement(private val groups: List<List<String>>, private val days: Map<Map<String, Boolean>, Int>) {
    private val count = days.values.sum()

    /** For each group, how often it gives each combination of answers: when it wasn't so, and when it was. */
    private var answers = List(2) { groups.map { g -> DoubleArray(1 shl g.size) } }
    private var so = days.keys.associateWith { day -> groups.mapNotNull { g -> g.mapNotNull { day[it] }.ifEmpty { null }?.let { said -> said.count { it } / said.size.toDouble() } }.average() * 0.8 + 0.1 }

    private val fits = days.keys.associateWith { day -> Manner(groups, 0.5, answers).fits(day) }
    private var before = 0.5

    /** The logarithm of how likely the days are, less what so many free numbers would explain by chance. */
    val worth: Double

    /** The same if there were nothing that they all look at. */
    val apart: Double

    init {
        apart = List(groups.size) { g -> alone(g) }.sum() - free() * ln(count.toDouble()) / 2
        var last = Double.NEGATIVE_INFINITY
        for (round in 0 until 500) {
            fit()
            val now = weighDays()
            if (now - last < 1e-6 && round > 5) {
                last = now
                break
            }
            last = now
        }
        worth = last - (2 * free() + 1) * ln(count.toDouble()) / 2
    }

    private fun free() = groups.sumOf { (1 shl it.size) - 1 }

    private fun fit() {
        val old = answers
        answers = List(2) { t -> groups.indices.map { g -> spread(g, old[t][g], t) { day -> if (t == 1) so.getValue(day) else 1 - so.getValue(day) } } }
        before = (days.entries.sumOf { (day, n) -> n * so.getValue(day) } + 1) / (count + 2)
    }

    /** How often group [g] gives each combination on days that count by [weight]. An answer left open goes where it went [so far][old]. */
    private inline fun spread(g: Int, old: DoubleArray, so: Int?, weight: (Map<String, Boolean>) -> Double): DoubleArray {
        val out = so?.let { beforehand(g, it) } ?: DoubleArray(old.size) { 2.0 / old.size }
        for ((day, n) in days) {
            val cells = fits.getValue(day)[g]
            if (cells.size == old.size) continue
            val all = cells.sumOf { old[it] }
            for (c in cells) out[c] += n * weight(day) * (if (all > 0) old[c] / all else 1.0 / cells.size)
        }
        val sum = out.sum()
        return DoubleArray(out.size) { out[it] / sum }
    }

    private fun weighDays(): Double {
        val manner = Manner(groups, before, answers)
        var sum = 0.0
        so = days.mapValues { (day, n) ->
            val (no, yes) = manner.both(fits.getValue(day))
            val both = maxOf(no, yes) + ln(1 + exp(-abs(no - yes)))
            sum += n * both
            exp(yes - both)
        }
        return sum
    }

    /**
     * Ways of answering that would all have given these days, as often as they are likely. By turns it is drawn what was
     * so on each day, and from that how everybody answers (Gibbs). The draws are the same every night.
     */
    fun manners(): List<Manner> {
        val r = Random(1)
        var manner = Manner(groups, before, answers)
        var tables = answers
        return (0 until SETTLING + DRAWN).mapNotNull { round ->
            val seen = List(2) { t -> groups.indices.map { g -> beforehand(g, t) } }
            val often = doubleArrayOf(1.0, 1.0)
            for ((day, n) in days) {
                val fit = fits.getValue(day)
                val yes = manner.sure(fit)
                repeat(n) {
                    val t = if (r.nextDouble() < yes) 1 else 0
                    often[t]++
                    for (g in fit.indices) if (fit[g].size < seen[t][g].size) seen[t][g][pick(fit[g], tables[t][g], r)]++
                }
            }
            tables = seen.map { some -> some.map { shares(it, r) } }
            manner = Manner(groups, shares(often, r)[1], tables)
            manner.takeIf { round >= SETTLING }
        }
    }

    private fun pick(cells: IntArray, shares: DoubleArray, r: Random): Int {
        if (cells.size == 1) return cells[0]
        var left = r.nextDouble() * cells.sumOf { shares[it] }
        return cells.firstOrNull { c -> shares[c].let { left -= it; left < 0 } } ?: cells.last()
    }

    /** Shares that would give such [counts], drawn from all that could. */
    private fun shares(counts: DoubleArray, r: Random): DoubleArray {
        val parts = DoubleArray(counts.size) { gamma(counts[it], r).coerceAtLeast(1e-9) }
        val sum = parts.sum()
        return DoubleArray(parts.size) { parts[it] / sum }
    }

    /** A draw from a gamma distribution, after Marsaglia and Tsang (2000). */
    private fun gamma(shape: Double, r: Random): Double {
        if (shape < 1) return gamma(shape + 1, r) * r.nextDouble().pow(1 / shape)
        val d = shape - 1.0 / 3
        while (true) {
            val x = r.nextGaussian()
            val v = (1 + x / sqrt(9 * d)).pow(3)
            if (v > 0 && ln(1 - r.nextDouble()) < x * x / 2 + d - d * v + d * ln(v)) return d * v
        }
    }

    /** What is thought of group [g] until the days say otherwise. */
    private fun beforehand(g: Int, t: Int) = DoubleArray(1 shl groups[g].size) { cell -> TRIED * groups[g].indices.fold(1.0) { all, i -> all * if (cell shr i and 1 == t) RIGHT else 1 - RIGHT } }

    private fun alone(g: Int): Double {
        var table = DoubleArray(1 shl groups[g].size)
        repeat(20) { table = spread(g, table, null) { 1.0 } }
        return days.entries.sumOf { (day, n) -> n * ln(fits.getValue(day)[g].sumOf { table[it] }) }
    }

    fun record(name: String): Record {
        fun sum(yes: Boolean, weight: (Double) -> Double) = days.entries.filter { it.key[name] == yes }.sumOf { (day, n) -> n * weight(so.getValue(day)) }
        return Record(sum(true) { it }, sum(false) { it }, sum(true) { 1 - it }, sum(false) { 1 - it })
    }

    private companion object {
        /** Until the days say otherwise, a witness is taken to be right this often, as if it had been tried so many times. */
        const val RIGHT = 0.8
        const val TRIED = 5.0

        /** The first draws still hang on where they began. */
        const val SETTLING = 50
        const val DRAWN = 200
    }
}
