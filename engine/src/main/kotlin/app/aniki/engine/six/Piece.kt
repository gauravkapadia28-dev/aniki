package app.aniki.engine.six

import app.aniki.engine.Computation
import app.aniki.engine.Day
import app.aniki.engine.Known

/** A number for a day, how much of it was seen, and how likely it is that what it comes from happened at all. */
class Amount(val value: Double, val share: Double = 1.0, val sure: Double = 1.0)

/** What a [Working] can look at: a day, and what was recorded around it. */
interface WorkingDay {
    val day: Day
}

/** Works a number for a day out of readings. Null is a gap. */
fun interface Working {
    fun of(day: WorkingDay): Amount?
}

/** What a [Deriving] can look at: a date and all that was known by then, and never a later one. */
interface Before {
    val day: Long
}

/** Works a number for a day out of other numbers. Null is a gap. */
fun interface Deriving {
    fun of(before: Before): Amount?
}

/** Says of each date yes or no. A date that is missing is unknown. */
fun interface Marking {
    fun of(known: Known): Map<Long, Boolean>
}

/** What one task brings, by the names that its entries in the register call it. */
interface Piece {
    val computes: Map<String, Computation> get() = emptyMap()
    val workings: Map<String, Working> get() = emptyMap()
    val derivings: Map<String, Deriving> get() = emptyMap()
    val markings: Map<String, Marking> get() = emptyMap()
}

/** All of them. */
object Pieces {
    val all: List<Piece> = listOf(
        R6a39, R6a40, R6a41, R6a42, R6a43, R6a44, R6a45, R6a46,
        R6a47, R6a48, R6a49, R6a50, R6a51, R6a52, R6a53, R6a54,
        R6a55, R6a56, R6a57, R6a58, R6a59, R6a60, R6a61, R6a62,
        R6a63, R6a64, R6a65, R6a66, R6a67, R6a68, R6a69, R6a70,
    )

    val computes: Map<String, Computation> get() = all.fold(emptyMap()) { some, it -> some + it.computes }
}
