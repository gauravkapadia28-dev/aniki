package app.aniki.engine

private const val MIN = 60_000L

/** The steps that were counted, laid out over time. The phone counts only while it is carried. */
class Steps private constructor(private val at: LongArray, private val sum: DoubleArray, /** When the counter was listened to. */ val known: List<Span>) {
    /** Steps between [from] and [to], or null when nobody was counting for most of that time. */
    fun count(from: Long, to: Long): Double? {
        val span = Span(from, to)
        val all = upTo(to) - upTo(from)
        if (all <= 0 && known.sumOf { it.shared(span) } * 2 < span.length) return null
        return all
    }

    /** Steps a minute between [from] and [to]. */
    fun pace(from: Long, to: Long): Double? = count(from, to)?.let { it * MIN / (to - from) }

    private fun upTo(t: Long): Double {
        val k = at.binarySearch(t).let { if (it < 0) -it - 2 else it }
        if (k < 0) return 0.0
        if (k == at.size - 1) return sum[k]
        val share = (t - at[k]).toDouble() / (at[k + 1] - at[k])
        return sum[k] + (sum[k + 1] - sum[k]) * share
    }

    companion object {
        /** Steps that came in after a longer silence were made shortly before they were counted. */
        private const val SHORTLY = MIN

        fun of(book: Book, from: Long, to: Long): Steps {
            val at = ArrayList<Long>()
            val sum = ArrayList<Double>()
            var total = 0.0
            var before: Double? = null
            var last = from
            at += from
            sum += 0.0
            val blank = book.blank("steps", from, to)
            for (page in book.read("phone.steps", from, to)) page.series.run {
                for (k in 0 until size) {
                    val t = times[k]
                    val count = channels[0][k]
                    // The counter went on through what was erased, and when those steps were made is unknown.
                    if (blank.any { it.from < t && it.to > last }) {
                        before = null
                        if (t in from..to && t > last) {
                            at += t
                            sum += total
                        }
                    }
                    val more = before?.let { if (count >= it) count - it else count } ?: 0.0
                    before = count
                    if (t !in from..to || t <= last) continue
                    if (more > 0) {
                        // About a hundred steps a minute is a walk; more of them took longer.
                        val began = maxOf(last, t - maxOf(SHORTLY, (more / 110 * MIN).toLong()))
                        if (began > last) {
                            at += began
                            sum += total
                        }
                        total += more
                        at += t
                        sum += total
                    }
                    last = maxOf(last, t)
                }
            }
            return Steps(at.toLongArray(), sum.toDoubleArray(), book.listening("steps", from, to))
        }
    }
}
