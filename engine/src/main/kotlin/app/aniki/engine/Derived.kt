package app.aniki.engine

import app.aniki.engine.six.Before
import app.aniki.engine.six.Deriving
import app.aniki.engine.six.Listing
import kotlin.math.min

/** One number, or one listing, that is made of others. [of] is what it reads, and [print] changes with its entry and with those below it. */
internal class Derived(val name: String, val of: Set<String>, val print: String, val measure: Measure? = null, val listing: Listing? = null)

/** A chapter as it stands: its [first] date, a [stamp] that says something else once it is written anew, and whether its last day is still going on. */
class Stands(val first: Long, val stamp: String, val open: Boolean)

/**
 * Works out the numbers that are made of other numbers, and the rows that can't be told without the weeks before them, on all days whose
 * inputs have changed. A chapter that is written anew changes what rests on its days: all dates from its first one on, and none
 * before. Each chapter is kept as soon as it is done, so a night that is cut short goes on there the next time.
 */
internal class Deriver(private val side: Side, private val register: Register, private val results: Results) {
    private val all = register.derived
    private val stands = results.chapters(side).sortedBy { it.first }
    private val chapters = stands.associate { it.first to it.stamp }
    private val known by lazy { Fresh(results.known(side)) }
    private val ground by lazy { Ground() }
    private val broken = LinkedHashMap<String, String>()

    /** What went wrong with some of them, on one day or more. */
    val trouble: Collection<String> get() = broken.values

    /** Returns false when the time was up before all of them were there. */
    fun work(may: () -> Boolean): Boolean {
        results.keepDerived(side, if (chapters.isEmpty()) emptySet() else all.mapTo(HashSet()) { it.name })
        if (chapters.isEmpty()) return true
        val before = results.derived(side)
        for (one in all) {
            val old = before[one.name]?.let(::stamped)?.takeIf { it.first == one.print }?.second ?: emptyMap()
            val from = (chapters.keys + old.keys).sorted().firstOrNull { chapters[it] != old[it] } ?: continue
            if (!derive(one, from, may)) return false
        }
        return true
    }

    private fun derive(one: Derived, from: Long, may: () -> Boolean): Boolean {
        val starts = chapters.keys.toList()
        // Before the first chapter there can be days of one that is gone.
        val first = starts.lastOrNull { it <= from } ?: from
        var valued = one.measure != null && known.figures(one.name).any { it.value != null && it.day < first }
        known.naming = one
        for ((i, start) in starts.withIndex()) {
            val end = starts.getOrNull(i + 1) ?: Long.MAX_VALUE
            if (end <= first) continue
            if (!may()) return false
            val begin = if (i == 0) min(start, first) else start
            val figures = ArrayList<Figure>()
            val rows = ArrayList<Packed>()
            for (day in ground.days) if (day.number in begin until end) View(one, day).let { view ->
                if (one.measure == null) view.packed(one.listing!!)?.let(rows::add) else view.figure(one.measure).let { f ->
                    // Until there was a first value, nobody misses one.
                    valued = valued || f.value != null
                    if (valued) figures += f
                }
            }
            results.derive(side, one.name, begin until end, figures, rows, stamp(one.print, starts.take(i + 1).associateWith { chapters.getValue(it) }))
        }
        known.forget(one)
        ground.forget(one)
        return true
    }

    private fun stamp(print: String, chapters: Map<Long, String>) = (listOf(print) + chapters.map { "${it.key} ${it.value}" }).joinToString("\n")
    private fun stamped(stamp: String) = stamp.lines().let { lines -> lines.first() to lines.drop(1).associate { it.substringBefore(' ').toLong() to it.substringAfter(' ') } }

    /** What is kept is read once, but for what has just been worked out. */
    private inner class Fresh(private val all: Known) : Known by all {
        /** The one that is being worked out. */
        lateinit var naming: Derived
        private val figures = HashMap<String, List<Figure>>()
        private val rows = HashMap<String, Map<Long, List<Row>>>()
        private val hours = HashMap<String, Map<Long, DoubleArray>>()
        private val episodes = HashMap<Kind, List<Episode>>()
        private val stays = HashMap<Role, List<Episode>>()
        private val ties = HashMap<Tie, List<Bond>>()
        private val atWork = HashMap<Long, Pair<Double, Double>?>()
        override val days by lazy { all.days.sortedBy { it.number } }
        override val zones by lazy { all.zones }
        override val places by lazy { all.places }
        override val holidays by lazy { all.holidays }
        override val apps by lazy { all.apps }
        override fun figures(measure: String) = figures.getOrPut(measure) { all.figures(measure).sortedBy { it.day } }
        override fun rows(name: String) = rows.getOrPut(name) { all.rows(name) }
        override fun hours(name: String) = hours.getOrPut(name) { all.hours(name) }
        override fun episodes(kind: Kind) = episodes.getOrPut(kind) { all.episodes(kind) }
        override fun stays(role: Role) = stays.getOrPut(role) { all.stays(role) }
        override fun ties(tie: Tie) = ties.getOrPut(tie) { all.ties(tie) }
        override fun spells(name: String) = spells(name, this)

        // As the days were told by then: whether there is a place of work isn't known before somebody has been there.
        override val kinds by lazy { KindOfDay.kinds(this, then = true) }
        override fun workingHours(day: Long) = if (day in atWork) atWork[day] else KindOfDay.workingHours(this, day).also { atWork[day] = it }
        override fun endOfWork(day: Long) = KindOfDay.endOfWork(this, day)
        override val foretold get() = emptyList<Foretold>()

        /** What was read before [one] was there isn't true any more. */
        fun forget(one: Derived) {
            figures.remove(one.name)
            rows.remove(one.name.removePrefix(Gathers.ROWS))
        }
    }

    /** Spells out of what is known in [known]. What is worked out here has to be there before, so an entry that names such spells names it too. */
    private fun spells(name: String, known: Known): List<Spell> = register.spells.getValue(name)(object : Known by known {
        private val of = this@Deriver.known.naming.of
        private fun there(what: String) = require(what in of || all.none { it.name == what }) { "an entry that reads the spells \"$name\" has to name \"$what\" too" }
        private fun made(row: String) = there(Gathers.ROWS + row).also { require(row in register.gathers.asked || Gathers.ROWS + row in of) { "an entry that reads the spells \"$name\" has to name \"rows:$row\" too" } }
        override fun figures(measure: String) = there(measure).let { known.figures(measure) }
        override fun rows(name: String) = made(name).let { known.rows(name) }
        override fun stateAt(name: String, at: Long) = made(name).let { known.stateAt(name, at) }
    }).sortedBy { it.begin }

    /** What many days ask for. */
    private inner class Ground {
        val days = known.days
        private val byDate = days.associateBy { it.number }
        private val tracks = HashMap<String, Track>()
        private val spells = HashMap<String, List<Spell>>()
        private val weeks = HashMap<Pair<String, Long>, Any?>()
        private val episodes = HashMap<Kind, Map<Long, List<Episode>>>()

        fun track(measure: String) = tracks.getOrPut(measure) { Track(known.figures(measure)) }
        fun spells(name: String) = spells.getOrPut(name) { known.spells(name) }

        /** Those that began on a date. */
        fun episodes(kind: Kind, date: Long): List<Episode> = if (date !in byDate) emptyList() else episodes.getOrPut(kind) {
            known.episodes(kind).groupBy { e -> days.binarySearch { if (it.to <= e.from) -1 else if (it.from > e.from) 1 else 0 }.let { if (it < 0) Long.MIN_VALUE else days[it].number } }
        }[date].orEmpty().sortedBy { it.from }

        /** The same for all days of a week. */
        fun week(name: String, sunday: Long, make: () -> Any?): Any? = (name to sunday).let { key -> if (key in weeks) weeks[key] else make().also { weeks[key] = it } }

        fun forget(one: Derived) {
            tracks.remove(one.name)
            spells.clear()
            weeks.clear()
        }
    }

    /** The valid figures of a measure by their dates. */
    private class Track(figures: List<Figure>) {
        private val valid = figures.filter { it.valid }
        private val dates = LongArray(valid.size) { valid[it].day }
        private val open = figures.filter { Mark.OPEN in it.marks }.mapTo(HashSet()) { it.day }

        fun isOpen(date: Long) = date in open
        fun at(date: Long): Figure? = dates.binarySearch(date).let { if (it >= 0) valid[it] else null }

        /** All up to a [date]. Each tells [read] when somebody looks at it. */
        fun history(date: Long, read: (Figure) -> Unit): List<Double> = object : AbstractList<Double>(), RandomAccess {
            override val size = dates.binarySearch(date).let { if (it >= 0) it + 1 else -it - 1 }
            override fun get(index: Int): Double {
                if (index !in 0 until size) throw IndexOutOfBoundsException("$index of $size")
                return valid[index].also(read).value!!
            }
        }
    }

    /** What can be seen on one day of what [one] has named. It notes how sure that was. */
    private inner class View(private val one: Derived, private val date: Day) : Before {
        private var of: Collection<String> = one.of
        private var sure = 1.0
        private val marks = HashSet<Mark>()

        private fun named(what: String) = require(what in of) { "its entry doesn't name \"$what\"" }
        private fun read(figure: Figure) {
            sure = min(sure, figure.sure)
            if (figure.marks.isNotEmpty()) marks += figure.marks
        }

        private fun back(days: Int): Long {
            require(days >= 0) { "it asked for a day to come" }
            return day - days
        }

        override val day get() = date.number
        override val days: List<Day> get() = ground.days.subList(0, ground.days.binarySearchBy(day) { it.number } + 1)
        override val zones get() = known.zones
        override val kind get() = known.kinds[day]
        override val workingHours get() = known.workingHours(day)
        override val endOfWork get() = known.endOfWork(day)?.takeIf { it <= date.to }

        override fun value(measure: String, back: Int): Double? = named(measure).let { ground.track(measure).at(back(back))?.also(::read)?.value }
        override fun history(measure: String): List<Double> = named(measure).let { ground.track(measure).history(day, ::read) }
        override fun hours(name: String, back: Int): DoubleArray? = named("hours:$name").let { known.hours(name)[back(back)]?.copyOf() }
        override fun rows(name: String, back: Int): List<Row>? = named("rows:$name").let { known.rows(name)[back(back)] }

        override fun episodes(kind: Kind, back: Int): List<Episode> = ground.episodes(kind, back(back)).map { it.until(date.to) }.onEach {
            // What probably didn't happen, like a plan that was called off, is there to be left out, and makes nothing else doubtful.
            if (it.certainty >= 0.5) sure = min(sure, it.certainty)
        }

        override fun spells(name: String): List<Spell> = named("spells:$name").let { ground.spells(name).takeWhile { it.begin < date.to }.map { if (it.end != null && it.end <= date.to) it else Spell(it.begin, null) } }

        @Suppress("UNCHECKED_CAST")
        override fun <T> weekly(name: String, make: (Known) -> T): T {
            // Day 3 after the first of January 1970 was a Sunday. On a Sunday it is the one a week ago.
            val sunday = day - 1 - Math.floorMod(day - 1 - 3, 7L)
            return ground.week(name, sunday) { make(Until(known, sunday, of.toSet(), ::spells)) } as T
        }

        private fun <T : Any> guarded(what: () -> T?): T? = try {
            what()
        } catch (e: InterruptedException) {
            throw e
        } catch (e: Exception) {
            broke(e.message ?: e.javaClass.simpleName)
        } catch (e: StackOverflowError) {
            broke("it went round in circles")
        }

        private fun broke(why: String): Nothing? {
            broken.getOrPut(one.name) { "Aniki couldn't work out “${one.measure?.title ?: Rows.title(one.name.removePrefix(Gathers.ROWS))}” for some days: $why" }
            return null
        }

        private val isOpen get() = stands.last().open && day == ground.days.last().number || one.of.any { ':' !in it && ground.track(it).isOpen(day) }

        fun figure(measure: Measure): Figure {
            if (isOpen) return Figure(measure.id, day, null, null, 0.0, emptyMap(), setOf(Mark.OPEN))
            for (way in measure.ways) {
                of = way.of
                sure = 1.0
                marks.clear()
                val it = guarded { way.deriving!!.of(this) }?.takeIf { it.value.isFinite() && it.share > 0 } ?: continue
                val share = min(it.share, 1.0)
                return Figure(measure.id, day, it.value * way.times, way.id, share, mapOf(way.id to share), marks - Mark.OPEN, min(sure, it.sure))
            }
            return Figure(measure.id, day, null, null, 0.0, emptyMap())
        }

        fun packed(listing: Listing): Packed? = if (isOpen) null else guarded { Packed(one.name.removePrefix(Gathers.ROWS), day, true, RowCodec.write(listing.make(this).sortedBy { it.at })) }
    }
}

private fun Episode.until(end: Long) = if (to <= end) this else Episode(kind, from, end, certainty, what, emptyMap(), entries)

/** What was known by the end of the date [until]. Of what it reads, [of] has to name all that an entry can name. */
internal class Until(private val all: Known, private val until: Long, private val of: Set<String>, private val make: (String, Known) -> List<Spell>) : Known {
    private fun named(what: String) = require(what in of) { "its entry doesn't name \"$what\"" }
    private val end by lazy { days.lastOrNull()?.to ?: Long.MIN_VALUE }

    override val days by lazy { all.days.filter { it.number <= until } }
    override val zones get() = all.zones
    override fun figures(measure: String) = all.figures(measure).also { named(measure) }.filter { it.day <= until }
    override fun hours(name: String) = all.hours(name).also { named("hours:$name") }.filterKeys { it <= until }
    override fun episodes(kind: Kind) = all.episodes(kind).by()
    override fun stays(role: Role) = all.stays(role).by()
    private fun List<Episode>.by() = filter { it.from < end }.map { it.until(end) }
    override val places get() = all.places

    /** At which hours and places is only known for a whole chapter, so that is left out. */
    override fun ties(tie: Tie) = all.ties(tie).mapNotNull { bond -> bond.days.filter { it.day <= until }.takeIf { it.isNotEmpty() }?.let { days -> if (days.size == bond.days.size) bond else Bond(bond.tie, bond.name, days, List(bond.hours.size) { 0L }, emptyMap(), emptyMap()) } }
    override val kinds by lazy { all.kinds.filterKeys { it <= until } }
    override fun rows(name: String): Map<Long, List<Row>> = all.rows(name).also { named("rows:$name") }.let { some -> Dated(some.keys.filter { it <= until }, some::getValue) }
    override fun stateAt(name: String, at: Long) = all.stateAt(name, minOf(at, end - 1)).also { named("rows:$name") }
    override fun spells(name: String) = named("spells:$name").let { make(name, this) }
    override fun texts(name: String, from: Long, to: Long) = named("texts:$name").let { all.texts(name, from, minOf(to, end)) }
    override val apps by lazy { all.apps.filterValues { it.installed < end }.mapValues { (_, app) -> App(app.category, app.installed, app.updates.filter { it < end }) } }
    override fun nameOf(stream: String, field: String, number: Double) = all.nameOf(stream, field, number)
    override val holidays by lazy { all.holidays.filterTo(HashSet()) { it <= until } }
    override fun workingHours(day: Long) = if (day > until) null else KindOfDay.workingHours(this, day)
    override fun endOfWork(day: Long) = if (day > until) null else KindOfDay.endOfWork(this, day)
}
