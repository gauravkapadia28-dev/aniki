package app.aniki.engine

/** Numbers of the owner's beside published ones. */
object Formulas {
    val computes = mapOf(
        /** Lays the middle of the last days beside the span from `low` to `high` of a yardstick. */
        "against" to Computation { work ->
            val yardstick = requireNotNull(work.method.yardstick) { "it has nothing to compare with" }
            val low = yardstick.numbers.getValue("low")
            val high = yardstick.numbers.getValue("high")
            val some = work.only(work.first.takeLast(work.method.number("over", 60.0).toInt())).map { checkNotNull(it.value) }
            val middle = some.median()
            mapOf(
                "middle" to middle, "low" to low, "high" to high, "days" to some.size,
                "side" to if (middle < low) "below" else if (middle > high) "above" else "within",
                "below" to some.count { it < low }, "above" to some.count { it > high },
            )
        },
    )
}
