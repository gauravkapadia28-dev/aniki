package app.aniki.engine.find

import app.aniki.engine.Case
import app.aniki.engine.DayKind
import app.aniki.engine.TimeUp
import java.security.MessageDigest

/** Something more about a finding: how large it is, whether it holds on every kind of day, or how strong a hidden third thing would have to be. */
interface Beside {
    /** That of its tool in the register. */
    val id: String

    /** How sure a finding has to be before it is looked at, such as 0.6 or 0.95. */
    val after: Double

    /** Goes up when it would say something else of the same days. It is then asked again at once. */
    val version: Int get() = 1

    /** What there is to say, or null. */
    fun of(subject: Subject, around: Around): Note?
}

/** A [line] of one sentence. [most] is how sure the finding may be shown at the most, and [half] cuts that in half. Neither changes the belief itself, so nothing is counted twice. */
class Note(val line: String, val most: Double? = null, val half: Boolean = false)

/** What a link and a question about cases have in common. [x] is null for a question about cases, whose row is [case]. [days] are the dates that count, the oldest first. */
class Subject(val id: String, val x: String?, val y: String, val lag: Int, val sign: Int, val sure: Double, val days: List<Long>, val case: Case? = null)

/** What a tool can look at: [clean] and [raw] values by position, from the date [first] to the last one that is over, and what kinds of days these were. [draws] are the same each time for one finding. */
class Around(val first: Long, val clean: Map<String, DoubleArray>, val raw: Map<String, DoubleArray>, private val day: Lazy<Map<Long, DayKind>>, val draws: Draws, /** Ends a tool that takes long when the time is up. */ val go: () -> Unit) {
    val kinds get() = day.value
}

/** What a [tool] said on the date [on], in its [version]. [note] is null where it had nothing to say, or broke. */
class Told(val tool: String, val on: Long, val note: Note?, val version: Int = 1)

/** The dates on which what was said kept a finding from standing. It still does where [to] is null. */
class Limit(val from: Long, val to: Long?) {
    operator fun contains(date: Long) = date >= from && (to == null || date <= to)
}

/** What stands beside one finding: what was [told], and since when that limits it. */
class Aside(val told: List<Told> = emptyList(), val limits: List<Limit> = emptyList()) {
    /** How sure a finding may be shown that is [sure] by itself. Of several limits the lowest counts, and it is halved once at the most. */
    fun shown(sure: Double): Double = minOf(if (told.any { it.note?.half == true }) sure / 2 else sure, told.mapNotNull { it.note?.most }.minOrNull() ?: 1.0)

    /** Whether it keeps a finding from standing, however sure that is by itself. */
    internal val holds get() = shown(1.0) < STANDS

    /**
     * The [moves] of a finding as they can be told. It stands only while nothing limits it, and is on trial again once something does. One that never
     * stood in that sense can't fade either.
     */
    internal fun moves(moves: List<Pair<Long, Stand>>): List<Pair<Long, Stand>> {
        if (limits.isEmpty()) return moves
        val out = ArrayList<Pair<Long, Stand>>()
        for (date in (moves.map { it.first } + limits.flatMap { listOfNotNull(it.from, it.to?.plus(1)) }).distinct().sorted()) {
            val own = moves.lastOrNull { it.first <= date }?.second ?: Stand.TRIAL
            val now = out.lastOrNull()?.second ?: Stand.TRIAL
            val next = when {
                own == Stand.STANDS && limits.none { date in it } -> Stand.STANDS
                now != Stand.STANDS -> now
                own == Stand.STANDS -> Stand.TRIAL
                else -> own
            }
            if (next != now) out += date to next
        }
        return out
    }

    companion object {
        val NONE = Aside()
    }
}

/**
 * Asks the tools, each once a week for each finding, and on a day of the week that follows from both, so that they don't all come on one night. [before] is
 * what was found the last time, with what they said then. If the time is up, what wasn't asked is asked the next night, and what was found is kept.
 */
internal class Besides(
    private val all: List<Beside>, before: Found?, private val today: Long, private val first: Long, private val clean: Map<String, DoubleArray>, private val raw: Map<String, DoubleArray>,
    kinds: () -> Map<Long, DayKind>, private val go: () -> Unit,
) {
    private val last = before?.let { found -> (found.links.map { key(it.id, it.sign) to (it.aside to it.state) } + found.cases.map { key(it.id, it.sign) to (it.aside to it.state) }).toMap() }.orEmpty()
    private val kinds = lazy(kinds)
    private var up = false

    /** What stands beside the [subject]. One that [stands] by itself keeps its tools also when it is less sure than they ask for, or a limit would go with them. */
    fun of(subject: Subject, stands: Boolean): Aside {
        val (aside, state) = last[key(subject.id, subject.sign)] ?: (null to null)
        val before = aside?.told.orEmpty().associateBy { it.tool }
        val told = all.filter { subject.sure >= it.after || stands && it.id in before }.sortedBy { it.id }.mapNotNull { tool ->
            val seed = seed("${subject.id} ${subject.sign} ${tool.id}")
            val old = before[tool.id]
            if (old != null && old.version == tool.version && !due(old.on, Math.floorMod(seed, 7L))) old else ask(tool, subject, seed) ?: old
        }
        val limits = aside?.limits.orEmpty()
        val holds = Aside(told).holds
        val open = limits.lastOrNull()?.takeIf { it.to == null }
        return Aside(told, when {
            // One that wasn't shown as standing never was, whatever its days say.
            holds && open == null -> limits + Limit(if (limits.isEmpty() && state != Stand.STANDS) 0 else today, null)
            !holds && open != null -> limits.dropLast(1) + listOfNotNull(if (open.from < today) Limit(open.from, today - 1) else null)
            else -> limits
        })
    }

    private fun due(on: Long, weekday: Long) = today < on || today - on >= 7 || today > on && Math.floorMod(today, 7L) == weekday

    /** Null if the time is up. One that breaks has nothing to say. */
    private fun ask(tool: Beside, subject: Subject, seed: Long): Told? {
        if (up) return null
        val note = try {
            go()
            tool.of(subject, Around(first, clean, raw, kinds, Draws(seed), go))
        } catch (e: InterruptedException) {
            throw e
        } catch (e: TimeUp) {
            up = true
            return null
        } catch (e: Exception) {
            null
        } catch (e: StackOverflowError) {
            null
        } catch (e: OutOfMemoryError) {
            null
        }
        return Told(tool.id, today, note, tool.version)
    }

    private companion object {
        fun key(id: String, sign: Int) = "$id $sign"
        fun seed(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).take(8).fold(0L) { a, b -> a shl 8 or (b.toLong() and 0xff) }
    }
}
