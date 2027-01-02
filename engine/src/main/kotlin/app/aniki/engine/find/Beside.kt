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

    /** What there is to say, or null. */
    fun of(subject: Subject, around: Around): Note?
}

/** A [line] of one sentence. [most] is how sure the finding may be shown at the most, and [half] cuts that in half. Neither changes the belief itself, so nothing is counted twice. */
class Note(val line: String, val most: Double? = null, val half: Boolean = false)

/** What a link and a question about cases have in common. [x] is null for a question about cases, whose row is [case]. [days] are the dates that count, the oldest first. */
class Subject(val id: String, val x: String?, val y: String, val lag: Int, val sign: Int, val sure: Double, val days: List<Long>, val case: Case? = null)

/** What a tool can look at: [clean] and [raw] values by position, from the date [first] to the last one that is over, and what kinds of days these were. [draws] are the same each time for one finding. */
class Around(val first: Long, val clean: Map<String, DoubleArray>, val raw: Map<String, DoubleArray>, kinds: () -> Map<Long, DayKind>, val draws: Draws, /** Ends a tool that takes long when the time is up. */ val go: () -> Unit) {
    val kinds by lazy(kinds)
}

/** What a [tool] said on the date [on]. [note] is null where it had nothing to say, or broke. */
class Told(val tool: String, val on: Long, val note: Note?)

/** Asks the tools, each once a week for each finding. [before] is what was found the last time, with what they said then. */
internal class Besides(
    private val all: List<Beside>, before: Found?, private val today: Long, private val first: Long, private val clean: Map<String, DoubleArray>, private val raw: Map<String, DoubleArray>,
    private val kinds: () -> Map<Long, DayKind>, private val go: () -> Unit,
) {
    private val told = before?.let { found -> (found.links.map { key(it.id, it.sign) to it.told } + found.cases.map { key(it.id, it.sign) to it.told }).toMap() }.orEmpty()

    fun of(subject: Subject): List<Told> {
        val last = told[key(subject.id, subject.sign)].orEmpty().associateBy { it.tool }
        return all.filter { subject.sure >= it.after }.sortedBy { it.id }.map { tool ->
            last[tool.id]?.takeIf { today - it.on in 0 until WEEK } ?: Told(tool.id, today, guarded { tool.of(subject, Around(first, clean, raw, kinds, Draws(seed("${subject.id} ${subject.sign} ${tool.id}")), go)) })
        }
    }

    /** One that breaks is left out. */
    private fun guarded(what: () -> Note?): Note? = try {
        go()
        what()
    } catch (e: InterruptedException) {
        throw e
    } catch (e: TimeUp) {
        throw e
    } catch (e: Exception) {
        null
    } catch (e: StackOverflowError) {
        null
    } catch (e: OutOfMemoryError) {
        null
    }

    companion object {
        private const val WEEK = 7
        private fun key(id: String, sign: Int) = "$id $sign"
        private fun seed(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).take(8).fold(0L) { a, b -> a shl 8 or (b.toLong() and 0xff) }

        /** How sure a finding may be shown that is [sure] by itself. Of several limits the lowest counts, and it is halved once at the most. */
        fun shown(sure: Double, told: List<Told>): Double = minOf(if (told.any { it.note?.half == true }) sure / 2 else sure, told.mapNotNull { it.note?.most }.minOrNull() ?: 1.0)

        /** Whether what was said keeps a finding from standing, however sure it is by itself. */
        fun holds(told: List<Told>): Boolean = shown(1.0, told) < STANDS
    }
}
