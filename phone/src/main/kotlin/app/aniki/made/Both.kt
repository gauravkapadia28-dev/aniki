package app.aniki.made

import android.content.Context
import app.aniki.engine.Bond
import app.aniki.engine.Book
import app.aniki.engine.Directory
import app.aniki.engine.Episode
import app.aniki.engine.Figure
import app.aniki.engine.Fit
import app.aniki.engine.Kind
import app.aniki.engine.Less
import app.aniki.engine.Packed
import app.aniki.engine.Register
import app.aniki.engine.Result
import app.aniki.engine.Results
import app.aniki.engine.Role
import app.aniki.engine.Row
import app.aniki.engine.RowBook
import app.aniki.engine.Rows
import app.aniki.engine.Side
import app.aniki.engine.Text
import app.aniki.engine.Tie
import app.aniki.store.Ledger

/**
 * Both versions of what the engine has made of the ledger (V3): one from the devices alone, and one with what the owner
 * enters. Each has a file of its own, so that no question can mix them up.
 */
class Both(
    private val context: Context, name: String? = NAME, /** The ledger, for what is only read while somebody asks and kept nowhere. */ private val ledger: () -> Ledger? = { null },
) : Results {
    val with = Made(context, name, Side.WITH)
    val alone = Made(context, name?.let(::beside), Side.ALONE)

    fun of(side: Side): Made = if (side == Side.ALONE) alone else with

    fun clear() = Side.entries.forEach { of(it).clear() }
    fun close() = Side.entries.forEach { of(it).close() }

    /** Takes both files away. What was worked out from something may not outlive it. */
    fun delete() {
        close()
        for (side in Side.entries) of(side).databaseName?.let(context::deleteDatabase)
    }

    override fun known(side: Side) = object : app.aniki.engine.Known {
        private val made = of(side)
        override val days get() = made.days(Long.MIN_VALUE / 2, Long.MAX_VALUE / 2)
        override val zones get() = made.zones()
        override fun figures(measure: String) = made.figures(measure)
        override fun hours(name: String) = made.hours(name)
        override val sources get() = if (made.lessened()) SOURCES else emptyList()
        override fun without(source: String, measure: String) = made.without(source, measure)
        override fun episodes(kind: Kind) = if (kind == Kind.SESSION) sessions(made) else made.right(kind).map { atlas.across(it.chapter, it.episode) }
        private val atlas by lazy { made.atlas() }
        override val places get() = atlas.places
        override fun ties(tie: Tie): List<Bond> {
            val directory = directory(people())
            return made.ties(tie).map { it.by(directory) }
        }
        private fun people() = made.known().filter { it.tie == Tie.PERSON }.map { it.name }.distinct()
        private fun directory(people: List<String>) = Directory(made.aliases(), people)
        private val book: Book? by lazy { ledger()?.let { side.of(LedgerBook(it, System.currentTimeMillis())) } }
        private val numbers by lazy { people().let { directory(it).numbers(it) } }
        private val rows = HashMap<String, RowBook>()
        private fun book(name: String) = synchronized(rows) { rows.getOrPut(name) { RowBook(made.rows(name), numbers) } }
        override fun rows(name: String): Map<Long, List<Row>> = book(name).byDate
        override fun stateAt(name: String, at: Long): Row? = book(name).at(at)
        override val holidays by lazy { Rows.holidays(book("plans").every) }
        override fun texts(name: String, from: Long, to: Long): Sequence<Text> = book?.let { Rows.texts(it, name, from, to) }.orEmpty()
        override val apps by lazy { book?.let { Rows.apps(it.read("phone.installed", 0, Long.MAX_VALUE / 2)) }.orEmpty() }
        override fun nameOf(stream: String, field: String, number: Double) = book?.let { Rows.nameOf(it, stream, field, number) }
        override fun stays(role: Role): List<Episode> = made.roles().filterValues { it.first == role }.keys.let { places -> made.right(Kind.STAY).filter { k -> k.episode.what?.let { k.chapter to it.toInt() } in places }.map { atlas.across(it.chapter, it.episode) } }
    }

    /**
     * The times at the phone, without their apps and entries. In five years there are more than a hundred thousand of them,
     * and with everything they would take more memory than Android gives an app.
     */
    private fun sessions(made: Made): List<Episode> = made.readableDatabase.rawQuery("SELECT t0, t1, certainty, what FROM episode WHERE kind = ${Kind.SESSION.ordinal} AND wrong = 0 ORDER BY t0", null).use { c ->
        val names = HashMap<String, String>()
        ArrayList<Episode>(c.count).apply { while (c.moveToNext()) add(Episode(Kind.SESSION, c.getLong(0), c.getLong(1), c.getDouble(2), if (c.isNull(3)) null else c.getString(3).let { names.getOrPut(it) { it } })) }
    }

    /** Whether a whole day is over. The first one is there within minutes, when the recorder still has much to ask for. */
    fun told(): Boolean = with.dates()?.let { it.first < it.last } ?: false

    override fun stamp(side: Side) = "${of(side).changes()}"
    override fun chapters(side: Side) = of(side).stands()
    override fun derived(side: Side) = of(side).derived()
    override fun derive(side: Side, name: String, from: Long, figures: List<Figure>, rows: List<Packed>, stamp: String) = of(side).derive(name, from, figures, rows, stamp)
    override fun people(side: Side): String = of(side).let { made ->
        val people = made.known().filter { it.tie == Tie.PERSON }.map { it.name }.distinct()
        Directory(made.aliases(), people).numbers(people).toSortedMap().toString().hashCode().toString()
    }

    override fun keepDerived(side: Side, names: Set<String>) = of(side).keepDerived(names)
    override fun stamps() = each { it.stamps() }
    override fun begun() = each { it.begun() + it.begun(old = true) }
    override fun dates() = each { it.worked() }
    override fun older(result: Result, name: String, stamp: String) = of(result.side).put(result, stamp, name)
    override fun begin(method: String, side: Side) = of(side).begin(method)
    override fun put(result: Result, stamp: String) = of(result.side).put(result, stamp)
    override fun last(method: String, side: Side) = of(side).all(method).values.firstOrNull()
    override fun other(method: String, side: Side, choice: String, result: Result?, stamp: String) = of(side).other(method, choice, result, stamp)
    override fun end(method: String, side: Side) = of(side).end(method)
    override fun tries() = each { it.tries() }
    override fun untold() = Side.entries.flatMapTo(HashSet()) { side -> of(side).untold().map { it to side } }
    override fun told(methods: Collection<String>, side: Side) = of(side).told(methods)
    override fun fit(name: String, side: Side) = of(side).fit(name)
    override fun keep(name: String, side: Side, fit: Fit) = of(side).keep(name, fit)
    override fun keep(methods: Set<String>) = Side.entries.forEach { of(it).keep(methods) }

    private fun <T> each(some: (Made) -> Map<String, T>): Map<Pair<String, Side>, T> = Side.entries.flatMap { side -> some(of(side)).map { (method, it) -> (method to side) to it } }.toMap()

    companion object {
        private val SOURCES by lazy { Less.sources(Register.own.worked) }
        private const val NAME = "made.db"
        private fun beside(name: String) = "alone-$name"
        val FILES = listOf(NAME, beside(NAME))
    }
}
