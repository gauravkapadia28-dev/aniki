package app.aniki.engine

/** An answer (S7): the days that it rests on, or how many more it needs. [measure] is null when the question wasn't understood. */
class Answer(val measure: Measure?, val used: List<Figure> = emptyList(), val middle: Double? = null, val low: Double? = null, val high: Double? = null, val missing: Int = 0)

/** Answers questions that are typed. It knows a few forms of them, and says so when it doesn't know one. */
class Questions(private val register: Register, private val known: Known) {
    fun ask(question: String): Answer {
        val words = question.lowercase()
        // Each kind of question has its own form. This one is "how much": how long, how many, how much of something.
        if (!HOW_MUCH.containsMatchIn(words)) return Answer(null)
        val measure = measure(words) ?: return Answer(null)
        val today = known.days.lastOrNull()?.number ?: return Answer(measure, missing = LEAST)
        val figures = known.figures(measure.id).filter { it.valid && it.day > today - stretch(words) }
        // Thin days and full ones aren't mixed (E20).
        val some = Usual.like(figures)
        if (some.size < LEAST) return Answer(measure, some, missing = LEAST - some.size)
        val values = some.map { checkNotNull(it.value) }
        return Answer(measure, some, values.median(), values.min(), values.max())
    }

    /** The measure whose words stand in the question. Where there are several, the longest words are meant. */
    private fun measure(words: String): Measure? =
        register.measures.flatMap { m -> (m.words + m.title.lowercase()).map { it to m } }.filter { (word, _) -> Regex("\\b${Regex.escape(word)}\\b").containsMatchIn(words) }.maxByOrNull { it.first.length }?.second

    private fun stretch(words: String): Int = SPAN.find(words)?.let { m -> (m.groupValues[1].toIntOrNull()?.coerceIn(1, 3_700) ?: 1) * UNITS.getValue(m.groupValues[2]) } ?: 28

    private companion object {
        /** Fewer days say more about those days than about their owner. */
        const val LEAST = 5
        val HOW_MUCH = Regex("\\bhow (much|many|long|often)\\b")
        val SPAN = Regex("\\b(?:last|past) (?:(\\d+) )?(day|week|month|year)s?\\b")
        val UNITS = mapOf("day" to 1, "week" to 7, "month" to 30, "year" to 365)
    }
}
