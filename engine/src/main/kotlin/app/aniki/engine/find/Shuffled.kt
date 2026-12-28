package app.aniki.engine.find

const val COPIES = 20
const val WRONG = 4

/** The same cleaned weeks in another order, for each measure by itself. An unfinished week at the end stays. */
fun shuffled(series: Map<String, DoubleArray>, draws: Draws): Map<String, DoubleArray> {
    val out = LinkedHashMap<String, DoubleArray>()
    for (m in series.keys.sorted()) {
        val v = series.getValue(m)
        val order = MutableList(v.size / 7) { it }
        for (i in order.size - 1 downTo 1) {
            val j = draws.pick(i + 1)
            val swap = order[i]
            order[i] = order[j]
            order[j] = swap
        }
        val row = ArrayList<Double>(v.size)
        for (w in order) for (d in 0 until 7) row.add(v[7 * w + d])
        for (i in 7 * order.size until v.size) row.add(v[i])
        out[m] = row.toDoubleArray()
    }
    return out
}

/** In how many of 20 shuffled copies did something stand at some time? */
fun check(
    series: Map<String, DoubleArray>,
    first: Long,
    family: Map<String, String>,
    seed: Long,
    go: () -> Unit = {},
): Int {
    var wrong = 0
    for (copy in 0 until COPIES) {
        val mixed = shuffled(series, Draws(seed * 100 + copy))
        if (search(mixed, first, family, setOf(), go).any {
                follow(mixed.getValue(it.x), mixed.getValue(it.y), it.lag, it.sign, it.at + 1).moves.isNotEmpty()
            }
        ) wrong += 1
    }
    return wrong
}
