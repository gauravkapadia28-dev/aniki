package app.aniki.engine

/** What the app keeps in its database, kept in memory: the chapters of both versions, and the results of the nights. */
class Kept(val chapters: Map<Side, List<Chapter>>) : Results {
    /** One version for both, for a test that doesn't care. */
    constructor(chapters: List<Chapter>) : this(Side.entries.associateWith { chapters })

    val results = HashMap<Pair<String, Side>, Result>()
    private val stamps = HashMap<Pair<String, Side>, String>()
    private val begun = HashMap<Pair<String, Side>, Long>()

    /** Goes up when a test changes the chapters. */
    var state = 0

    override fun known(side: Side) = object : Known {
        private val all = chapters.getValue(side)
        override val days = all.flatMap { it.days }
        override val zones = Zones(java.util.TreeMap(all.flatMap { it.zones.entries }.associate { it.key to it.value }))
        override fun figures(measure: String) = all.flatMap { it.figures }.filter { it.measure == measure }
        override fun episodes(kind: Kind) = all.flatMap { c -> c.episodes.filter { it.kind == kind && !c.wrong.holds(it) } }
        override fun stays(role: Role) = all.flatMap { c -> c.episodes.filter { it.kind == Kind.STAY && !c.wrong.holds(it) && c.roles[it.what?.toIntOrNull()]?.first == role } }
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

    override fun keep(methods: Set<String>) {
        for (all in listOf(results, stamps, begun)) all.keys.removeIf { it.first !in methods }
    }

    fun result(method: String, side: Side = Side.WITH): Result = results.getValue(method to side)

    companion object {
        /** All chapters of somebody, and a night's work on them. [book] is what is left of their ledger. */
        fun of(one: Invented, book: Book = one, register: Register = Register.own, now: Long = one.end): Kept {
            fun all(side: Side) = Chronicle(side.of(book), one.start, register.measures).let { c -> (Chronicle.number(one.start)..Chronicle.number(now - 1)).map { c.write(it, now) } }
            return Kept(Side.entries.associateWith(::all)).also { Night(register, it).work() }
        }
    }
}

/** Figures out of thin air, one a day, for tests of what is made of them. */
fun figures(values: List<Double?>, way: String = "watch", first: Long = 20_000): List<Figure> =
    values.mapIndexed { i, v -> Figure("invented", first + i, v, way.takeIf { v != null }, if (v == null) 0.0 else 1.0, emptyMap()) }
