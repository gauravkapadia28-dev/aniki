package app.aniki.engine.find

import app.aniki.engine.Known
import app.aniki.engine.Mark
import app.aniki.engine.Measure

/** The figures of one version as arrays by position, from [first] to [last]. */
class Table(
    val first: Long,
    val last: Long,
    val raw: Map<String, DoubleArray>,
    val clean: Map<String, DoubleArray>,
    val recorded: Map<String, Array<String?>>,
    val cleaners: Map<String, Cleaner>,
    val families: Map<String, String>,
    /** The measures that the open search leaves alone. */
    val closed: Set<String> = emptySet(),
) {
    /** The cleaned values without the last position, which is still going on. */
    fun finished(): Map<String, DoubleArray> = clean.mapValues { (_, values) -> values.copyOf(values.size - 1) }

    /** The same without those that the open search leaves alone. The check on shuffled days takes these as well. */
    fun searched(): Map<String, DoubleArray> = finished() - closed

    companion object {
        fun of(known: Known, measures: List<Measure>): Table? {
            if (known.days.isEmpty()) return null
            val last = known.days.last().number

            val enough = measures.filter { it.id != "height" }.mapNotNull { measure ->
                val figures = known.figures(measure.id).filter { it.valid }
                if (figures.size < 28) null else measure to figures
            }
            val within = enough.mapNotNull { (measure, figures) ->
                figures.filter { it.day <= last }.takeIf { it.isNotEmpty() }?.let { measure to it }
            }
            if (within.isEmpty()) return null

            val firstDates = within.map { (_, figures) -> figures.minOf { it.day } }.sorted()
            val first = if (firstDates.size < 5) firstDates.last() else firstDates[4]
            val size = (last - first + 1).toInt()

            val raw = HashMap<String, DoubleArray>()
            val clean = HashMap<String, DoubleArray>()
            val recorded = HashMap<String, Array<String?>>()
            val cleaners = HashMap<String, Cleaner>()
            val families = HashMap<String, String>()

            for ((measure, figures) in within) {
                val rawValues = DoubleArray(size) { Double.NaN }
                val recordedValues = arrayOfNulls<String>(size)
                val days = ArrayList<Triple<Long, Double, String>>()
                for (figure in figures.filter { it.day >= first }.sortedBy { it.day }) {
                    val at = (figure.day - first).toInt()
                    val text = "${figure.way} ${Mark.THIN in figure.marks} ${Mark.SPARING in figure.marks}"
                    rawValues[at] = figure.value!!
                    recordedValues[at] = text
                    days += Triple(figure.day, figure.value!!, text)
                }
                val cleaned = clean(days, first, size)
                raw[measure.id] = rawValues
                clean[measure.id] = cleaned.values
                recorded[measure.id] = recordedValues
                families[measure.id] = measure.family
                val cleaner = cleaned.cleaner
                if (cleaner != null && cleaner.ordered.size >= 28 && cleaner.count >= 7 && cleaner.lastDate != null && cleaner.lastDate!! >= last - 7) {
                    cleaners[measure.id] = cleaner
                }
            }

            return Table(first, last, raw, clean, recorded, cleaners, families, within.map { it.first }.filter { !it.search }.map { it.id }.toSet())
        }
    }
}
