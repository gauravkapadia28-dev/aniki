package app.aniki.engine

/** What the app keeps in its database, kept in memory: the chapters of both versions, and the results of the nights. */
class Kept(
    val chapters: Map<Side, List<Chapter>>, private val sources: List<String> = emptyList(), /** The ledger, for what is only read while somebody asks. */ private val book: Book? = null,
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
        override fun figures(measure: String) = all.flatMap { it.figures }.filter { it.measure == measure }
        override fun hours(name: String) = all.flatMap { it.hours }.filter { it.name == name }.associate { it.day to it.values }
        private val atlas by lazy { Atlas(all.map(::Sighted)) }
        override val places get() = atlas.places
        private val directory by lazy { Directory(all.reversed().map { it.names }, all.flatMap { c -> c.bonds.filter { it.tie == Tie.PERSON }.map { it.name } }.distinct()) }
        private val seen by lazy { side.of(book ?: Nothing) }
        private val rows = HashMap<String, RowBook>()
        private fun book(name: String) = rows.getOrPut(name) { RowBook(all.flatMap { it.rows }.filter { it.name == name }, directory.numbers(all.flatMap { c -> c.bonds.filter { it.tie == Tie.PERSON }.map { it.name } }.distinct())) }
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

    override fun stamp(side: Side) = "$state"
    override fun stamps() = stamps
    override fun begun() = begun
    override fun begin(method: String, side: Side) {
        begun[method to side] = (begun.values.maxOrNull() ?: 0) + 1
    }

    override fun put(result: Result, stamp: String) {
        results[result.method to result.side] = result
        stamps[result.method to result.side] = stamp
    }

    /** What came of methods with other choices of days, by method and side. */
    val others = HashMap<Pair<String, Side>, Map<String, Result>>()

    override fun last(method: String, side: Side) = results[method to side]

    override fun others(method: String, side: Side, results: Map<String, Result>) {
        others[method to side] = results
    }

    override fun keep(methods: Set<String>) {
        for (all in listOf(results, stamps, begun, others)) all.keys.removeIf { it.first !in methods }
    }

    fun result(method: String, side: Side = Side.WITH): Result = results.getValue(method to side)

    companion object {
        /** All chapters of somebody, and a night's work on them. [book] is what is left of their ledger. */
        fun of(one: Invented, book: Book = one, register: Register = Register.own, now: Long = one.end): Kept {
            fun all(side: Side) = Chronicle(side.of(book), one.start, register.on(side).measures, register.on(side).gathers).let { c -> (Chronicle.number(one.start)..Chronicle.number(now - 1)).map { c.write(it, now) } }
            val chapters = Side.entries.associateWith(::all)
            fun less(side: Side, source: String) = Chronicle(side.of(Less(book, source)), one.start, register.on(side).measures, register.on(side).gathers).let { c ->
                chapters.getValue(side).filter { it.settled }.takeLast(Less.CHAPTERS).map { c.write(it.number, now, rows = false) }
            }
            return Kept(chapters, Less.sources(register.measures), book, ::less).also { Night(register, it).work() }
        }
    }
}

/** Figures out of thin air, one a day, for tests of what is made of them. */
fun figures(values: List<Double?>, way: String = "watch", first: Long = 20_000): List<Figure> =
    values.mapIndexed { i, v -> Figure("invented", first + i, v, way.takeIf { v != null }, if (v == null) 0.0 else 1.0, emptyMap()) }
