package app.aniki.ui

import app.aniki.engine.Span

/** Today from midnight to midnight, as far as it is known. */
class DayBand(
    val from: Long, val to: Long, val now: Long, val parts: List<Bar>, val ways: List<Bar>, val phone: List<Span>, val plans: List<Bar>,
    /** When nothing was recorded. */
    val unknown: List<Span>,
    /** From midnight until Aniki began, on its first day. */
    val before: Span?,
    val axis: List<Pair<Long, String>>, val says: String,
)
