package app.aniki.engine.six

import app.aniki.engine.Amount
import app.aniki.engine.Computation
import app.aniki.engine.Known
import app.aniki.engine.Reading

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
    val workings: Map<String, Reading> get() = emptyMap()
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
        R6b05, R6b06, R6b07, R6b08, R6b09, R6b10, R6b11, R6b12,
        R6b13, R6b14, R6b15, R6b16, R6b17, R6b18, R6b19, R6b20,
        R6b21, R6b22, R6b23, R6b24, R6b25, R6b26, R6b27, R6b28,
        R6b29, R6b30, R6b31, R6b32, R6b33, R6b34, R6b35, R6b36,
        R6b37, R6b38, R6b39, R6b40, R6b41, R6b42, R6b43, R6b44,
        R6b45, R6b46,
    )

    val computes: Map<String, Computation> get() = all.fold(emptyMap()) { some, it -> some + it.computes }
    val workings: Map<String, Reading> get() = all.fold(emptyMap()) { some, it -> some + it.workings }
}
