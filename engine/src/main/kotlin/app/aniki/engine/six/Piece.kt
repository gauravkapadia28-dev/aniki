package app.aniki.engine.six

import app.aniki.engine.Amount
import app.aniki.engine.Computation
import app.aniki.engine.Day
import app.aniki.engine.DayKind
import app.aniki.engine.Episode
import app.aniki.engine.Gathering
import app.aniki.engine.Kind
import app.aniki.engine.Known
import app.aniki.engine.NumberFact
import app.aniki.engine.Reading
import app.aniki.engine.Row
import app.aniki.engine.Spell
import app.aniki.engine.Zones
import app.aniki.engine.find.Beside

/** What a [Deriving] can look at: a date and all that was known by then, and never a later one. */
interface Before {
    val day: Long

    /** All days up to this one. */
    val days: List<Day>
    val zones: Zones

    /** Which kind of day it was, as far as that was known by then. */
    val kind: DayKind?
    val workingHours: Pair<Double, Double>?
    val endOfWork: Long?

    /** The valid value of a [measure] so many days [back], or null. */
    fun value(measure: String, back: Int = 0): Double?

    /** All valid values of a [measure] up to this day, the oldest first. */
    fun history(measure: String): List<Double>
    fun hours(name: String, back: Int = 0): DoubleArray?

    /** The rows of a gathering, a stream or a listing on one day, or null where nobody was listening. */
    fun rows(name: String, back: Int = 0): List<Row>?

    /** What began on a day. What was still going on when this day ended is cut there. */
    fun episodes(kind: Kind, back: Int = 0): List<Episode>

    /** Those that had begun by the end of this day. One that ended later has no end yet, and nothing more is told of it. */
    fun spells(name: String): List<Spell>

    /** Something that takes the whole of what is known, as it was on the last Sunday before this day. It is worked out once for each week. */
    fun <T> weekly(name: String, make: (Known) -> T): T
}

/** Rows for a day that can't be told without the weeks before it. [of] names what it reads, as with a derived number. */
class Listing(val of: Set<String>, val make: (Before) -> List<Row>)

/** Works a number for a day out of other numbers. Null is a gap. */
fun interface Deriving {
    fun of(before: Before): Amount?
}

/**
 * Says of each date yes or no. A date that is missing is unknown. What it says of a date has to rest on that day and those before it,
 * or a question that was answered could change its answer later. Where something starts, the days on which it goes on are missing.
 */
fun interface Marking {
    fun of(known: Known): Map<Long, Boolean>
}

/** What a tool does that the night runs by itself. One that takes long calls `go` now and then, which ends it when the time is up. */
fun interface Running {
    fun of(known: Known, go: () -> Unit): Map<String, Any?>
}

/** What one task brings, by the names that its entries in the register call it. */
interface Piece {
    val computes: Map<String, Computation> get() = emptyMap()
    val workings: Map<String, Reading> get() = emptyMap()
    val derivings: Map<String, Deriving> get() = emptyMap()
    val markings: Map<String, Marking> get() = emptyMap()

    /** What it takes out of each day, beside the gatherings of `Rows`. */
    val gathers: Map<String, Gathering> get() = emptyMap()

    /** Rows that are worked out with the derived numbers, and read like those of a gathering. */
    val listings: Map<String, Listing> get() = emptyMap()

    /** What the tools do that the register has run every so many days. */
    val tools: Map<String, Running> get() = emptyMap()

    /** What its tools say beside a finding. */
    val besides: List<Beside> get() = emptyList()

    /** What its tools say on the page of a number. */
    val facts: List<NumberFact> get() = emptyList()

    /** Times that have a beginning and an end, worked out from everything that is known. An entry that names one names what it reads as well. */
    val spells: Map<String, (Known) -> List<Spell>> get() = emptyMap()
}

/** All of them. */
object Pieces {
    val all: List<Piece> = listOf(
        R6a39, R6a40, R6a41, R6a42, R6a43, R6a44, R6a45, R6a46,
        R6a47, R6a48, R6a49, R6a50, R6a51, R6a52, R6a53, R6a54,
        R6a55, R6a56, R6a57, R6a58, R6a59, R6a60, R6a61, R6a62,
        R6a63, R6a64, R6a65, R6a66, R6a67, R6a68, R6a69, R6a70,
        R6b05, R6b06, R6b07, R6b08, R6b09, R6b10, R6b11, R6b12,
        R6b13, R6b14, R6b15, R6b16, R6b17, R6b18, R6b19, R6b20,
        R6b21, R6b22, R6b23, R6b24, R6b25, R6b26, R6b27, R6b28,
        R6b29, R6b30, R6b31, R6b32, R6b33, R6b34, R6b35, R6b36,
        R6b37, R6b38, R6b39, R6b40, R6b41, R6b42, R6b43, R6b44,
        R6b45, R6b46,
        R6c04, R6c05, R6c06, R6c07, R6c08, R6c09, R6c10, R6c11,
        R6c12, R6c13, R6c14, R6c15, R6c16, R6c17, R6c18, R6c19,
        R6c20, R6c21, R6c22, R6c23, R6c24, R6c25, R6c26, R6c27,
        R6c28, R6c29, R6c30, R6c31, R6c32, R6c33, R6c34, R6c35,
        R6c36, R6c37, R6c38, R6c39, R6c40, R6c41, R6c42, R6c43,
        R6c44, R6c45, R6c46,
        R6d05, R6d06, R6d07, R6d08, R6d09, R6d10, R6d11, R6d12,
        R6d13, R6d14, R6d15, R6d16, R6d17, R6d18, R6d19, R6d20,
        R6d21, R6d22, R6d23, R6d24, R6d25, R6d26, R6d27, R6d28,
        R6d29, R6d30, R6d31, R6d32, R6d33, R6d34, R6d35, R6d36,
        R6d37, R6d38, R6d39, R6d40, R6d41, R6d42, R6d43, R6d44,
    )

    val computes: Map<String, Computation> get() = all.fold(emptyMap()) { some, it -> some + it.computes }
    val workings: Map<String, Reading> get() = all.fold(emptyMap()) { some, it -> some + it.workings }
    val gathers: Map<String, Gathering> get() = all.fold(emptyMap()) { some, it -> some + it.gathers }
    val derivings: Map<String, Deriving> get() = all.fold(emptyMap()) { some, it -> some + it.derivings }
    val markings: Map<String, Marking> get() = all.fold(emptyMap()) { some, it -> some + it.markings }
    val listings: Map<String, Listing> get() = all.fold(emptyMap()) { some, it -> some + it.listings }
    val tools: Map<String, Running> get() = all.fold(emptyMap()) { some, it -> some + it.tools }
    val besides: List<Beside> get() = all.flatMap { it.besides }
    val facts: List<NumberFact> get() = all.flatMap { it.facts }
    val spells: Map<String, (Known) -> List<Spell>> get() = all.fold(emptyMap()) { some, it -> some + it.spells }
}
