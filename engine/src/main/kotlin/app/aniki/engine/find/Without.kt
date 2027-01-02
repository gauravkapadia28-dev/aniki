package app.aniki.engine.find

import app.aniki.engine.Figure
import app.aniki.engine.Known
import app.aniki.engine.Mark

/** How sure a link is on the same days, with all sources and without one of them (E9). */
class Without(val whole: Double, val less: Double)

/** The same for the link [id], and for the [source] that was taken out. */
class Leaning(val id: String, val source: String, val whole: Double, val less: Double)

/** x, y: cleaned values with all sources. lessX, lessY: the same without one source. start: the first position that counts. */
fun without(x: DoubleArray, y: DoubleArray, lessX: DoubleArray, lessY: DoubleArray, lag: Int, sign: Int, start: Int): Without =
    Without(follow(x, y, lag, sign, start).belief.sure(), follow(lessX, lessY, lag, sign, start).belief.sure())

/** How a day was recorded. Only days that were recorded alike are cleaned together. */
internal fun recorded(figure: Figure): String = "${figure.way} ${Mark.THIN in figure.marks} ${Mark.SPARING in figure.marks}"

/**
 * What the standing [links] are worth without each source, up to [date] and on the days for which that was worked out. A
 * source that neither measure needs isn't named, and neither is one where those days alone are too few to say anything.
 * [go] throws when the time is up.
 */
fun leanings(known: Known, table: Table, links: List<FoundLink>, date: Long, go: () -> Unit = {}): List<Leaning> {
    val sources = known.sources
    val own = HashMap<String, Map<Long, Figure>>()
    fun own(measure: String) = own.getOrPut(measure) { known.figures(measure).associateBy { it.day } }
    val out = ArrayList<Leaning>()
    for (source in sources) {
        go()
        val less = HashMap<String, Map<Long, Figure>>()
        fun less(measure: String) = less.getOrPut(measure) { known.without(source, measure).associateBy { it.day } }
        for (link in links) {
            val (x, y) = less(link.x) to less(link.y)
            val dates = x.keys.filter { it in y && it in table.first..date }.toSortedSet()
            if (dates.isEmpty()) continue
            fun differs(measure: String, some: Map<Long, Figure>) = dates.any { day ->
                val (here, there) = own(measure)[day]?.takeIf { it.valid } to some.getValue(day).takeIf { it.valid }
                here?.value != there?.value || here?.way != there?.way
            }
            if (!differs(link.x, x) && !differs(link.y, y)) continue
            go()
            val begins = dates.first()
            val size = (dates.last() - table.first + 1).toInt()
            // Of the days that are compared both sides know the same dates, and before them both have the link's own past.
            fun values(measure: String, some: Map<Long, Figure>): DoubleArray {
                val days = (table.first..dates.last()).mapNotNull { day -> (if (day < begins) own(measure)[day] else if (day in dates) some[day] else null)?.takeIf { it.valid } }
                return clean(days.map { Triple(it.day, it.value!!, recorded(it)) }, table.first, size).values
            }
            val start = maxOf(begins, link.named?.plus(1) ?: begins) - table.first
            val both = without(values(link.x, own(link.x)), values(link.y, own(link.y)), values(link.x, x), values(link.y, y), link.lag, link.sign, start.toInt())
            if (both.whole >= STANDS) out += Leaning(link.id, source, both.whole, both.less)
        }
    }
    return out
}
