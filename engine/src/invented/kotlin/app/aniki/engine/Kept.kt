package app.aniki.engine

/** What the app keeps in its database, kept in memory: the chapters of both versions, and the results of the nights. */
class Kept(
    /** A test can put others in their place, and they count as written anew. */ var chapters: Map<Side, List<Chapter>>, private val sources: List<String> = emptyList(), /** The ledger, for what is only read while somebody asks. */ private val book: Book? = null,
    /** The same finished chapters with a source taken out. */ private val less: (Side, String) -> List<Chapter> = { _, _ -> emptyList() },
) : Results {
    /** One version for both, for a test that doesn't care. */
    constructor(chapters: List<Chapter>) : this(Side.entries.associateWith { chapters })

    val results = HashMap<Pair<String, Side>, Result>()
    private val stamps = HashMap<Pair<String, Side>, String>()
    private val begun = HashMap<Pair<String, Side>, Long>()

    /** Goes up when a test changes the chapters. */
    var state = 0

    private val without = HashMap<Pair<Side, String>, List<Figure>>()

    override fun known(side: Side) = object : Known {
        override val sources = this@Kept.sources

        /** Slow, so nothing of it is worked out before somebody asks. */
        override fun without(source: String, measure: String) = this@Kept.without.getOrPut(side to source) { less(side, source).flatMap { it.figures } }.filter { it.measure == measure }
        private val all = chapters.getValue(side)
        override val days = all.flatMap { it.days }
        override val zones = Zones(java.util.TreeMap(all.flatMap { it.zones.entries }.associate { it.key to it.value }))
        override fun figures(measure: String) = made[side to measure]?.figures?.values?.toList() ?: all.flatMap { it.figures }.filter { it.measure == measure }
        override fun hours(name: String) = all.flatMap { it.hours }.filter { it.name == name }.associate { it.day to it.values }
        private val atlas by lazy { Atlas(all.map(::Sighted)) }
        override val places get() = atlas.places
        private val directory by lazy { directory(side) }
        private val seen by lazy { side.of(book ?: Nothing) }
        private val rows = HashMap<String, RowBook>()
        private fun book(name: String) = rows.getOrPut(name) { RowBook(made[side to "rows:$name"]?.rows?.values?.toList() ?: all.flatMap { it.rows }.filter { it.name == name }, directory.numbers(persons(side))) }
        override fun rows(name: String) = book(name).byDate
        override fun stateAt(name: String, at: Long) = book(name).at(at)
        override val holidays by lazy { Rows.holidays(book("plans").every) }
        override fun texts(name: String, from: Long, to: Long) = Rows.texts(seen, name, from, to)
        override val apps by lazy { Rows.apps(seen.read("phone.installed", 0, Long.MAX_VALUE / 2)) }
        override fun nameOf(stream: String, field: String, number: Double) = Rows.nameOf(seen, stream, field, number)
        override fun ties(tie: Tie) = all.flatMap { c -> c.bonds.filter { it.tie == tie } }.map { it.by(directory) }
        override fun episodes(kind: Kind) = all.flatMap { c -> c.episodes.filter { it.kind == kind && !c.wrong.holds(it) }.map { atlas.across(c.number, it) } }
        override fun stays(role: Role) = all.flatMap { c -> c.episodes.filter { it.kind == Kind.STAY && !c.wrong.holds(it) && c.roles[it.what?.toIntOrNull()]?.first == role }.map { atlas.across(c.number, it) } }
    }

    private object Nothing : Book {
        override fun read(stream: String, from: Long, to: Long) = emptyList<Page>()
        override fun lives() = emptyList<app.aniki.core.Life>()
    }

    private class Made(val figures: java.util.TreeMap<Long, Figure> = java.util.TreeMap(), val rows: java.util.TreeMap<Long, Packed> = java.util.TreeMap(), var stamp: String = "")

    private val made = HashMap<Pair<Side, String>, Made>()

    /** What was worked out for numbers that are made of others, one line each: which, and from which date on. */
    val derived = ArrayList<Triple<Side, String, Long>>()

    override fun chapters(side: Side) = chapters.getValue(side).map { Stands(it.days.firstOrNull()?.number ?: Math.floorDiv(it.from, 86_400_000L), "${System.identityHashCode(it)}", !it.settled) }
    override fun derived(side: Side) = made.filterKeys { it.first == side }.map { (key, some) -> key.second to some.stamp }.toMap()
    override fun derive(side: Side, name: String, from: Long, figures: List<Figure>, rows: List<Packed>, stamp: String) = made.getOrPut(side to name) { Made() }.let { some ->
        derived += Triple(side, name, from)
        for (all in listOf(some.figures, some.rows)) all.keys.removeIf { it >= from }
        figures.associateByTo(some.figures) { it.day }
        rows.associateByTo(some.rows) { it.day }
        some.stamp = stamp
    }

    private fun persons(side: Side) = chapters.getValue(side).flatMap { c -> c.bonds.filter { it.tie == Tie.PERSON }.map { it.name } }.distinct()
    private fun directory(side: Side) = Directory(chapters.getValue(side).reversed().map { it.names }, persons(side))
    override fun people(side: Side) = "${directory(side).numbers(persons(side)).toSortedMap()}"

    override fun keepDerived(side: Side, names: Set<String>) {
        made.keys.removeIf { it.first == side && it.second !in names }
    }

    override fun stamp(side: Side) = "$state ${chapters.getValue(side).map(System::identityHashCode)}"
    override fun stamps() = stamps
    override fun begun() = begun
    override fun begin(method: String, side: Side) {
        begun[method to side] = (begun.values.maxOrNull() ?: 0) + 1
        tries.merge(method to side, 1, Int::plus)
        if (telling) untold += method to side
    }

    /** Whether a test says itself when the forecasts are written. */
    var telling = false
    private val untold = HashSet<Pair<String, Side>>()
    override fun untold() = untold.toSet()
    override fun told(methods: Collection<String>, side: Side) {
        untold -= methods.map { it to side }.toSet()
    }

    private val tries = HashMap<Pair<String, Side>, Int>()
    override fun tries() = tries.toMap()
    override fun end(method: String, side: Side) {
        tries.remove(method to side)
    }

    private val fits = HashMap<Pair<String, Side>, Fit>()
    override fun fit(name: String, side: Side) = fits[name to side]
    override fun keep(name: String, side: Side, fit: Fit) {
        fits[name to side] = fit
    }

    private fun dated(name: String, side: Side) = chapters.getValue(side).lastOrNull { it.days.isNotEmpty() }?.let { dates[name to side] = it.days.last().number }

    override fun put(result: Result, stamp: String) {
        results[result.method to result.side] = result
        stamps[result.method to result.side] = stamp
        dated(result.method, result.side)
    }

    /** What came of old versions, and when each was worked out last. */
    val older = HashMap<Pair<String, Side>, Result>()
    private val dates = HashMap<Pair<String, Side>, Long>()

    override fun older(result: Result, name: String, stamp: String) {
        older[name to result.side] = result
        stamps[name to result.side] = stamp
        dated(name, result.side)
    }

    override fun dates() = dates

    /** What came of each with one choice of days, by the names that [Register.nameOf] gives. */
    fun named(side: Side, choice: String): Map<String, Result> =
        if (choice == Forecasts.ALL) (results + older).filterKeys { it.second == side }.mapKeys { it.key.first } else others.filterKeys { it.second == side }.mapNotNull { (key, some) -> some[choice]?.let { key.first to it } }.toMap()

    /** What came of methods with other choices of days, by method and side. */
    val others = HashMap<Pair<String, Side>, Map<String, Result>>()

    override fun last(method: String, side: Side) = results[method to side] ?: older[method to side]

    override fun other(method: String, side: Side, choice: String, result: Result?, stamp: String) {
        others[method to side] = others[method to side].orEmpty().let { if (result == null) it - choice else it + (choice to result) }
        stamps[Night.nameOf(method, choice) to side] = stamp
        dated(Night.nameOf(method, choice), side)
    }

    override fun keep(methods: Set<String>) {
        for (all in listOf(results, older, dates, stamps, begun, others, tries, fits)) all.keys.removeIf { it.first !in methods }
    }

    fun result(method: String, side: Side = Side.WITH): Result = results.getValue(method to side)

    companion object {
        /** All chapters of somebody, and a night's work on them. [book] is what is left of their ledger. */
        fun of(one: Invented, book: Book = one, register: Register = Register.own, now: Long = one.end): Kept {
            fun all(side: Side) = Chronicle(side.of(book), one.start, register.on(side).worked, register.on(side).gathers).let { c -> (Chronicle.number(one.start)..Chronicle.number(now - 1)).map { c.write(it, now) } }
            val chapters = Side.entries.associateWith(::all)
            fun less(side: Side, source: String) = Chronicle(side.of(Less(book, source)), one.start, register.on(side).worked, register.on(side).gathers).let { c ->
                chapters.getValue(side).filter { it.settled }.takeLast(Less.CHAPTERS).map { c.write(it.number, now, rows = false) }
            }
            return Kept(chapters, Less.sources(register.worked), book, ::less).also { Night(register, it).work() }
        }
    }
}

/** Figures out of thin air, one a day, for tests of what is made of them. */
fun figures(values: List<Double?>, way: String = "watch", first: Long = 20_000): List<Figure> =
    values.mapIndexed { i, v -> Figure("invented", first + i, v, way.takeIf { v != null }, if (v == null) 0.0 else 1.0, emptyMap()) }
