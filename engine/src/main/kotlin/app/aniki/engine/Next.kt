package app.aniki.engine

/**
 * What a method expects of a number to come (E6, E17, E29). A computation puts a list of these into its result under
 * [KEY]. A [view] is only needed from a method that speaks of the day and of the week at once; without one it is the method's.
 */
object Next {
    const val KEY = "next"

    fun range(measure: String, low: Double, high: Double, view: String? = null): Map<String, Any?> {
        require(low.isFinite() && high.isFinite() && low <= high) { "its range for \"$measure\" is no range" }
        return seen(linkedMapOf("measure" to measure, "low" to low, "high" to high), view)
    }

    fun above(measure: String, limit: Double, chance: Double, view: String? = null) = yes(measure, "above", limit, chance, view)

    fun below(measure: String, limit: Double, chance: Double, view: String? = null) = yes(measure, "below", limit, chance, view)

    private fun yes(measure: String, side: String, limit: Double, chance: Double, view: String?): Map<String, Any?> {
        require(limit.isFinite() && !chance.isNaN()) { "its chance for \"$measure\" is no number" }
        // Nobody is so sure of a day to come that the other outcome costs everything.
        return seen(linkedMapOf("measure" to measure, side to limit, "yes" to chance.coerceIn(0.02, 0.98)), view)
    }

    private fun seen(told: LinkedHashMap<String, Any?>, view: String?): Map<String, Any?> = told.also { if (view != null) it["view"] = view }
}

/** A number for which a method that knows what is usual writes a range tonight, and for which [view]. A rival has to tell of the same. */
data class Foretold(val measure: String, val view: String)
