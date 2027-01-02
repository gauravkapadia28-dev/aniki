package app.aniki.engine

import app.aniki.core.Json
import app.aniki.engine.six.Pieces
import app.aniki.engine.six.Running

/** What a method can look at: one version of everything that was worked out so far, the oldest first. */
interface Known {
    val days: List<Day>
    val zones: Zones

    /** The figures of a measure, those without a value as well. */
    fun figures(measure: String): List<Figure>

    /** The course of each date for which anything is known, by the [name] of what is told (see [Hours]): 48 half hours from its midnight on, NaN for a gap. */
    fun hours(name: String): Map<Long, DoubleArray> = emptyMap()

    /** The episodes of a [kind], without those that the owner called wrong if this version takes their word. The numbers of the places in them are those of [places]. */
    fun episodes(kind: Kind): List<Episode>

    /** The stays at home or at work. */
    fun stays(role: Role): List<Episode>

    /** Where the places are, by the numbers that stays and trips call them. */
    val places: Map<Int, Place> get() = emptyMap()

    /** Everybody or everything of one kind that there was to do with, once for each chapter. Somebody has the same name in all of them. */
    fun ties(tie: Tie): List<Bond> = emptyList()

    /** The sources that were taken out one at a time, by their names in Doors.kt. None as long as no night has done that. */
    val sources: List<String> get() = emptyList()

    /** The figures of a [measure] as they would be if [source] were off, for the last finished chapters that were worked out in that way (E9). */
    fun without(source: String, measure: String): List<Figure> = emptyList()

    /** The numbers for which a range of what is usual is written tonight, which a rival has to tell of as well. */
    val foretold: List<Foretold> get() = emptyList()

    /** Which kind of day each day was, worked out once each night. A day without a kind is left out. */
    val kinds: Map<Long, DayKind> get() = KindOfDay.kinds(this)

    /**
     * The rows of a gathering, or of the entries of a stream by its own name, by their dates. A date on which nobody was listening
     * for half of the day is missing, and so is today. One without rows is a day on which nothing happened. Only those are there
     * that an entry of the register names as `rows:`.
     */
    fun rows(name: String): Map<Long, List<Row>> = emptyMap()

    /** The last row at a moment or before it, however long ago that was. What some streams say holds until they say something else. */
    fun stateAt(name: String, at: Long): Row? = null

    /** Times with a beginning and an end that an entry has worked out, by their name. */
    fun spells(name: String): List<Spell> = Register.own.spells[name]?.invoke(this).orEmpty()

    /** What was written or played between two moments, in the order of time. It is read while it is asked for, and may never be kept. Only what runs once a week may ask. */
    fun texts(name: String, from: Long, to: Long): Sequence<Text> = emptySequence()

    /** Every app that was ever seen on the phone, by the name of its package. */
    val apps: Map<String, App> get() = emptyMap()

    /** The name behind a [number] in the rows of a [stream], for a page that shows it, or null when the ledger has it no longer. */
    fun nameOf(stream: String, field: String, number: Double): String? = null

    /** What a [tool] said that the night runs by itself every so many days, or null before the first time. */
    fun kept(tool: String): Map<String, Any?>? = null

    /** The dates that are whole-day entries of the calendar for a holiday. */
    val holidays: Set<Long> get() = emptySet()

    /** The usual working hours on [day], as hours of the clock: the median beginning and end of the working days among the 56 before it. */
    fun workingHours(day: Long): Pair<Double, Double>? = KindOfDay.workingHours(this, day)

    /** The end of the last stay at work or meeting on [day], or the usual end on a working day without one. */
    fun endOfWork(day: Long): Long? = KindOfDay.endOfWork(this, day)
}

/**
 * What a computation gets. [inputs] has the valid figures of each measure that the method reads, or of the one that stands
 * in for it. One that takes only some of them says so with [only], so that the result names the days it rests on. One
 * that takes long calls [go] now and then.
 */
class Work(val method: Method, val inputs: List<List<Figure>>, val known: Known, private val fits: (() -> Map<String, Any?>) -> Map<String, Any?> = { it() }, private val may: () -> Boolean = { true }) {
    val first get() = inputs.first()

    /** The date of the newest day there is, with figures or without. What speaks of the last days has to look from here, or it would tell of last spring once a watch is put away. */
    val today: Long get() = maxOf(inputs.firstOrNull()?.last()?.day ?: Long.MIN_VALUE, known.days.lastOrNull()?.number ?: Long.MIN_VALUE)

    /** The figures that the result rests on, by their measure. */
    val rests: MutableMap<String, List<Figure>> = inputs.filter { it.isNotEmpty() }.associateByTo(LinkedHashMap()) { it.first().measure }

    /** How sure the days are that it rests on. Of several measures the most doubtful counts. */
    val sure: Double get() = rests.values.filter { it.isNotEmpty() }.minOfOrNull { some -> some.map { it.sure }.average() } ?: 1.0

    /** How sure something is that would be [sure] if those days held, and was as likely as [before] without them (E24). */
    fun handOn(sure: Double, before: Double) = Witnesses.handOn(sure, before, listOf(Ground("days", this.sure)))

    fun only(some: List<Figure>): List<Figure> = some.also { if (it.isNotEmpty()) rests[it.first().measure] = it }

    /** The dates that a result rests on which was made of something else than figures. */
    var over: LongRange? = null
        private set

    /** Says so: from the first date to the last. */
    fun over(from: Long, to: Long) {
        over = from..to
    }

    /**
     * What takes long to [make] and holds for a while. A method whose entry says `heavy` or `every` gets the same back until so many
     * days have gone by, and puts only the values of today into it. It may hold numbers, words, and lists and maps of them.
     */
    fun fit(make: () -> Map<String, Any?>): Map<String, Any?> = fits(make)

    /** Throws when the time for tonight is up. The method is then tried again another night. */
    fun go() {
        if (!may()) throw TimeUp()
    }
}

class TimeUp : RuntimeException("the time was up")

/** Not enough of what a computation needs, beyond the days that its entry asks for. */
class NotYet(val days: Int) : RuntimeException("it needs $days more days")

/** Nothing brings [what] a computation needs, beyond the measures that its entry reads. */
class Lacking(val what: List<String>) : RuntimeException("nothing brings ${what.joinToString(", ")}")

/** Turns figures into a result: names with numbers, words, or lists of them. Nothing else may go in, and nothing may depend on chance or the hour. */
fun interface Computation {
    fun of(work: Work): Map<String, Any?>
}

/** Every computation that an entry in the register can name. Each file brings its own. */
object Computations {
    val all: Map<String, Computation> = Usual.computes + Rhythms.computes + Formulas.computes + Statements.computes + Trends.computes + Heart.computes + Habits.computes + Signs.computes + People.computes + Haunts.computes + Pieces.computes
}

/** On which day of the week something has its turn that doesn't run every night, so that each night has its part. */
object Turns {
    /** From 0 to 6, always the same for a method with its version and its [choice] of days. */
    fun of(id: String, version: Int, choice: String = Forecasts.ALL): Int = (print("$id $version $choice").toLong(16) % 7).toInt()

    /** The last date up to [today] on which a method had its turn. One that speaks of some days of the week alone has it on the day before one of these. */
    fun last(method: Method, today: Long, choice: String = Forecasts.ALL): Long {
        val own = (0L..6L).filter { Forecasts.counts(method, it + 1) }
        return today - Math.floorMod(today - own[of(method.id, method.version, choice) % own.size], 7L)
    }

    private fun print(text: String) = java.security.MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).take(4).joinToString("") { "%02x".format(it) }
}

/** How it stands with a method. */
enum class Standing {
    /** It has a result. */
    RUNS,

    /** It needs more days, and the result says how many. */
    WAITS,

    /** Nothing brings what it reads. */
    LACKS,

    /** It broke. */
    BROKE,
}

/**
 * What came of a method (E7): which one, in which [version], for which [side], over the days from [from] to [to], and which ways
 * it [used] on how many days. [more] is how many days are missing, and [lacks] what nobody measures.
 */
class Result(
    val method: String, val version: Int, val side: Side, val standing: Standing, val says: Map<String, Any?> = emptyMap(), val from: Long? = null, val to: Long? = null,
    val used: Map<String, Map<String, Int>> = emptyMap(), val more: Int = 0, val lacks: List<String> = emptyList(), val trouble: String? = null,
)

/** What took long to work out and holds for a while: on which [date], from an entry with which [print], and what it [says] as JSON. */
class Fit(val date: Long, val print: String, val says: String)

/**
 * Where the results of the nights are kept, beside the chapters. A method is called by its id here, and an old version of one by its id and
 * version, as [Register.nameOf] has it.
 */
interface Results {
    fun known(side: Side): Known

    /** Says something else whenever the chapters of a [side] have changed. */
    fun stamp(side: Side): String

    /** The stamp of the last result of each method, by the method and the side. That of another choice of days stands under [Night.nameOf]. */
    fun stamps(): Map<Pair<String, Side>, String>

    /** When each was last begun, in numbers that go up. */
    fun begun(): Map<Pair<String, Side>, Long>

    /** Notes that a method is begun, so that one which never ends goes last the next time. */
    fun begin(method: String, side: Side)

    /** Notes that it came to its end, whatever came of it. */
    fun end(method: String, side: Side) {}

    /** How often each was begun since it last came to its end. */
    fun tries(): Map<Pair<String, Side>, Int> = emptyMap()

    /** Those whose forecasts weren't written since they were last begun, because the night ended before that. */
    fun untold(): Set<Pair<String, Side>> = emptySet()

    /** Notes that the forecasts of these [methods] are written. */
    fun told(methods: Collection<String>, side: Side) {}
    fun put(result: Result, stamp: String)

    /** The same for what came of an old version (E34). */
    fun older(result: Result, name: String, stamp: String) {}

    /** The newest date there was when each was worked out. */
    fun dates(): Map<Pair<String, Side>, Long> = emptyMap()

    /** The last result of a method over all days, or null. */
    fun last(method: String, side: Side): Result?

    /** Puts what came of a method with one other [choice] of days in the place of what was there before. Null is nothing. */
    fun other(method: String, side: Side, choice: String, result: Result?, stamp: String)

    /** What was last fitted under a [name], or null. */
    fun fit(name: String, side: Side): Fit? = null
    fun keep(name: String, side: Side, fit: Fit) {}

    /** Drops the results of methods that aren't among [methods]. */
    fun keep(methods: Set<String>)

    /** All chapters, without what is in them. */
    fun chapters(side: Side): List<Stands> = emptyList()

    /** The stamps of the numbers and listings that are made of others, by their names. */
    fun derived(side: Side): Map<String, String> = emptyMap()

    /** Puts the [figures] or the [rows] of one of them in the place of all that it had [from] a date on, and keeps the [stamp]. */
    fun derive(side: Side, name: String, from: Long, figures: List<Figure>, rows: List<Packed>, stamp: String) {}

    /** Says something else when somebody in older rows is known to be somebody else by now. */
    fun people(side: Side): String = ""

    /** Drops what there is of all but [names]. */
    fun keepDerived(side: Side, names: Set<String>) {}
}

/**
 * The work of a night, each part guarded by itself (E18), for as long as there is time (E19). Every night, where the readings have
 * changed, each method has its turn as it is shown, and so has whatever leads a question, and what was never worked out before. Everything
 * else has one day of the week: old versions, and the choices of days that don't lead (E35). What was left goes first the next time, so
 * nothing waits for ever. What didn't come to its end goes behind the others, and behind all there is once that has happened twice. It may only
 * have been cut short, so once a week it goes first.
 *
 * Ahead of those that waited go the methods in [first], on the side with what the owner enters: there the owner called
 * their sentence wrong (V9). Only the order changes.
 */
class Night(
    private val register: Register, private val results: Results, private val computations: Map<String, Computation> = Computations.all, without: Set<String> = emptySet(),
    private val first: Set<String> = emptySet(), /** What leads a question on each side: the method, its version and the choice of days. */ private val leading: Map<Side, Set<Triple<String, Int, String>>> = emptyMap(),
    /** The sides for which a week is foretold tonight. */ private val weekly: Set<Side> = Side.entries.toSet(),
    private val tools: Map<String, Running> = Pieces.tools, facts: List<NumberFact> = Pieces.facts,
    /** How long the sentences about numbers may go on before the rest of the night. What is left of them comes at its end. */ private val briefly: () -> Boolean = { true },
) {
    /** Those that the owner doesn't want to be looked into aren't begun, and what came of them goes. Old versions that can lead again have their turn once a week (E34). */
    private val methods = (register.methods + register.rivals).filter { it.id !in without }

    /** Those that a version knows. */
    private val mine = Side.entries.associateWith { side -> register.on(side).run { methods + rivals }.filter { it.id !in without } }
    private val Method.name get() = register.nameOf(this)
    private val Method.old get() = register.method(id)?.version != version

    /** The method that says which phase it is. Some others build their choices of days on it, so it goes before the first of them. */
    private val phases = methods.firstOrNull { it.id == Choices.METHOD }

    /** What went wrong with numbers that are made of others, the last time that they were worked out. */
    var trouble: List<String> = emptyList()
        private set

    /** Whether all that is made of other numbers is there, as the chapters have it now. */
    val derived: Boolean get() = Side.entries.all { Deriver(it, register.on(it), results).done }

    /** Works out what is made of other numbers. Returns false when the time is up. */
    private fun derive(may: () -> Boolean): Boolean {
        val derivers = Side.entries.map { side -> Deriver(side, register.on(side), results) }
        return derivers.all { it.work(may) }.also { trouble = derivers.flatMap { it.trouble }.distinct() }
    }

    /** One way of working something out: a [method] on a [side], with a [choice] of days. */
    private inner class Way(val method: Method, val side: Side, val choice: String) {
        val name = nameOf(method.name, choice)
        val key get() = name to side
        val all get() = choice == Forecasts.ALL
        val leads = leading[side].orEmpty().any { it.first == method.id && it.second == method.version && (all || it.third == choice) }
        val shown get() = leads || !method.old && all
        override fun equals(other: Any?) = other is Way && other.key == key
        override fun hashCode() = key.hashCode()
    }

    private val ways = Side.entries.flatMap { side ->
        mine.getValue(side).flatMap { m -> (if (m.compute in Forecasts.FORMS) Forecasts.CHOICES else listOf(Forecasts.ALL)).map { Way(m, side, it) } }
    }

    private val done = HashSet<Way>()
    private val facts = Facts(facts, register, results)

    /** How many had their turn. */
    val ran get() = done.size

    /** Notes that the forecasts of a [side] are written. Without that, what had its turn has it again the next night. */
    fun told(side: Side) = results.told(done.filter { it.side == side }.map { it.name }, side)

    /** Does what is due, and returns how much is left. */
    fun work(may: () -> Boolean = { true }): Int = work(false, may)

    /** Does only what has its turn every night, so that something else can go on before the rest does. Returns how much of it is left. */
    fun workShown(may: () -> Boolean = { true }): Int = work(true, may)

    private fun work(shown: Boolean, may: () -> Boolean): Int {
        val own = register.tools.filter { it.every != null }
        results.keep((ways.map { it.name } + own.map { toolName(it.id) } + facts.names).toSet())
        // A method may read any of these, so none of them runs before all are there.
        val there = derive(may)
        val stamps = results.stamps()
        val begun = results.begun()
        val tries = results.tries()
        val dates = results.dates()
        val now = Side.entries.associateWith(results::stamp)
        val known = Side.entries.associateWith { side -> lazy { Remembered(results.known(side), register.spells, register.rows, { tool -> results.last(toolName(tool), side)?.says }) { foretold(side, it) } } }
        val choices = HashMap<Side, Choices?>()
        fun choices(side: Side) = if (side in choices) choices[side] else choices(side, known.getValue(side).value).also { choices[side] = it }
        val untold = results.untold()
        val today = Side.entries.associateWith { side -> lazy { known.getValue(side).value.days.lastOrNull()?.number } }

        /** Whether it was never worked out from the entry as it is now. */
        fun fresh(way: Way) = stamps[way.key]?.startsWith("${way.method.print} ") != true

        /**
         * What is said of a week is written once a week for all, so what looks so far ahead goes on that night, or it could never be held
         * against another. Anything else goes again once its day of the week has come. What doesn't foretell anything can run more seldom.
         */
        fun turn(way: Way): Boolean {
            val (method, side) = way.method to way.side
            if (fresh(way)) return true
            val last = dates[way.key]
            val date = today.getValue(side).value
            if (last == null || date == null) return true
            // A clock that was ahead for a while may have left a date that is still to come.
            if (last > date) return true
            val every = method.every.takeUnless { method.ahead }
            if (every != null && date - last < every && results.last(way.name, side)?.standing == Standing.RUNS) return false
            if (way.shown || way.key in untold) return true
            if (method.view == View.WEEK) return side in weekly
            return Turns.last(method, date, way.choice) > last
        }

        /** One that didn't end waits behind the others, or it would stand in their way every night. */
        fun place(way: Way): Int {
            val failed = tries[way.key] ?: 0
            return if (failed > 0 && Math.floorMod(today.getValue(way.side).value ?: 1, 7L) == 0L) -1 else if (failed > 1) 4 else (if (way.shown) 0 else 2) + failed
        }
        val newest = ways.filter { it.shown }.groupBy { it.side }.mapValues { (_, some) -> some.mapNotNull { dates[it.key] }.maxOrNull() ?: Long.MIN_VALUE }

        /** Whether others that are shown had their turn the last time and this one hadn't. */
        fun missed(way: Way) = way.shown && dates[way.key]?.let { it < newest.getValue(way.side) } ?: (newest.getValue(way.side) != Long.MIN_VALUE)
        fun due() = ways.filter { way -> way !in done && (!shown || way.shown) && stamps[way.key] != stamp(way, now.getValue(way.side)) { choices(way.side) } && turn(way) }
            .sortedWith(compareBy({ it.side != Side.WITH || it.method.old || it.method.id !in first }, ::place, { !missed(it) }, { it.shown && !it.leads }, { begun[it.key] ?: -1L }))

        /** Returns false when the time is up. */
        fun run(way: Way): Boolean {
            if (!may()) return false
            val (method, side) = way.method to way.side
            results.begin(way.name, side)
            // Out of time isn't out of order: what it had before stays, and it is due again.
            if (way.all) {
                val result = guarded(method, side) { run(method, side, known.getValue(side).value, may, way.name) } ?: return false
                stamp(way, now.getValue(side)) { null }.let { if (method.old) results.older(result, way.name, it) else results.put(result, it) }
            } else {
                val some = choices(side)
                val result = guarded(method, side) { other(method, side, known.getValue(side).value, some, way.choice, may, way.name) ?: Result(method.id, method.version, side, Standing.WAITS) } ?: return false
                results.other(method.name, side, way.choice, result.takeIf { it.standing == Standing.RUNS }, stamp(way, now.getValue(side)) { some })
            }
            results.end(way.name, side)
            done += way
            // It may have found other phases.
            if (method == phases) choices.remove(side)
            return true
        }
        if (!there) return maxOf(1, due().size)
        // The methods may read what these say.
        fun tools(late: Boolean) = Side.entries.all { side -> own.filter { (tries[toolName(it.id) to side] ?: 0) > 0 == late }.all { run(it, side, known.getValue(side).value, now.getValue(side), dates, may) } }
        if (!tools(late = false)) return maxOf(1, due().size)
        fun facts(end: Boolean) = facts.work(end, { known.getValue(it).value }) { may() && (end || briefly()) }
        var asked = shown
        // One that didn't end the last time it was begun waits its turn like the others.
        val early = Side.entries.filter { side -> phases != null && (tries[phases.id to side] ?: 0) == 0 }.toMutableSet()
        while (true) {
            val next = due().firstOrNull() ?: return if (shown || tools(late = true) && facts(end = true)) 0 else 1
            // What a screen shows comes first, and then the sentences on the pages of the numbers.
            if (!asked && !next.shown) {
                asked = true
                facts(end = false)
                continue
            }
            val side = next.side
            // A rival tells of what the usual ones foretell, so those of its side go before it.
            val way = if (!next.method.rival) next else due().firstOrNull { it.side == side && it.all && !it.method.old && it.method.compute in Forecasts.USUALS } ?: next
            val before = if (way.method.compute in Forecasts.FORMS && early.remove(side)) due().firstOrNull { it.side == side && it.method == phases } else null
            if (!run(before ?: way)) return due().size
        }
    }

    /** Runs a tool by itself if its days have gone by, or if it came to nothing the last time. Returns false when the time is up. */
    private fun run(tool: Tool, side: Side, known: Known, chapters: String, dates: Map<Pair<String, Side>, Long>, may: () -> Boolean): Boolean {
        val name = toolName(tool.id)
        val before = results.last(name, side)
        val last = dates[name to side]
        val date = known.days.lastOrNull()?.number ?: return true
        val stamp = results.stamps()[name to side]
        if (stamp == "${tool.print} $chapters") return true
        if (stamp?.startsWith("${tool.print} ") == true && before?.standing == Standing.RUNS && last != null && date - last in 0 until tool.every!!) return true
        if (!may()) return false
        results.begin(name, side)
        val result = guarded(tool.id, 1, side) {
            try {
                Result(tool.id, 1, side, Standing.RUNS, tools.getValue(tool.id).of(OnlyNamed(known, tool.of)) { if (!may()) throw TimeUp() })
            } catch (e: NotYet) {
                Result(tool.id, 1, side, Standing.WAITS, more = e.days)
            } catch (e: Lacking) {
                Result(tool.id, 1, side, Standing.LACKS, lacks = e.what)
            }
        } ?: return false
        results.older(result, name, "${tool.print} $chapters")
        results.end(name, side)
        return true
    }

    /**
     * The methods whose result for [side] was worked out from the chapters as they are now. One that had no time, or
     * hasn't had its turn, still has an older one, or none.
     */
    fun current(side: Side): List<Method> = current(side, Forecasts.DAY).filter { it.all }.map { it.method }

    /** What is new enough for a [view]. A week is foretold on one night for all, so what had its turn on another day in the last seven tells of it as well. */
    private fun current(side: Side, view: String): List<Way> {
        val stamps = results.stamps()
        val dates = results.dates()
        val chapters = results.stamp(side)
        val today = results.known(side).days.lastOrNull()?.number
        val choices by lazy { choices(side) }
        return ways.filter { way ->
            val last = dates[way.key]
            way.side == side && (stamps[way.key] == stamp(way, chapters) { choices } ||
                view == Forecasts.WEEK && last != null && today != null && today - last in 0..6 && stamps[way.key]?.startsWith("${way.method.print} ") == true)
        }
    }

    /**
     * The rows for one [view] of the methods that are [current], for each choice of days: each from its result in [results], which has them by
     * [Register.nameOf], and with a usual day that is made from the same days of [figures]. One whose readings ended [SILENT] days ago
     * or longer says nothing until there are new ones.
     */
    fun forecasts(side: Side, view: String, results: (String) -> Map<String, Result>, figures: (String) -> List<Figure>): List<Forecast> {
        val known = this.results.known(side)
        val today = known.days.lastOrNull()?.number
        val silent = HashMap<Method, Boolean>()
        val current = current(side, view).filterNot { way -> today != null && silent.getOrPut(way.method) { silent(way.method, results(Forecasts.ALL)[way.method.name], today, known, figures) } }
        val choices = choices(side)
        return Forecasts.CHOICES.flatMap { choice ->
            val some = results(choice)
            current.filter { it.choice == choice }.flatMap { way ->
                some[way.method.name]?.let { r -> Forecasts.rows(way.method, r, view, { name -> figures(name).filter { choices == null || choices.has(choice, it.day) } }, choice) }.orEmpty()
            }
        }
    }

    /** Whether one of the sources that a method went by has brought nothing for so long. A day on which somebody listened in vain counts as one. */
    private fun silent(method: Method, result: Result?, today: Long, known: Known, figures: (String) -> List<Figure>): Boolean {
        val read = result?.used?.keys.orEmpty().mapNotNull { name -> figures(name).lastOrNull { it.valid }?.day }
        val rows = method.of.filter { it.startsWith(Gathers.ROWS) }.map { known.rows(it.removePrefix(Gathers.ROWS)).keys.maxOrNull() ?: Long.MIN_VALUE }
        return (read + rows).any { it <= today - SILENT }
    }

    private val Method.rival get() = "*" in foretells
    private val Method.ahead get() = compute in Forecasts.FORMS || foretells.isNotEmpty()

    private fun foretold(side: Side, known: Known): List<Foretold> = mine.getValue(side).filter { it.compute in Forecasts.USUALS && !it.old }.flatMap { method ->
        val last = results.last(method.id, side) ?: return@flatMap emptyList()
        listOf(Forecasts.DAY, Forecasts.WEEK).flatMap { view -> Forecasts.rows(method, last, view, known::figures).filter { it.low != null }.map { Foretold(it.measure!!, view) } }
    }.distinct()

    /** The choices of days beside all of them for [side], as its last phases have them, or null where there is only all. */
    fun choices(side: Side): Choices? = choices(side, results.known(side))

    private fun choices(side: Side, known: Known): Choices? = phases?.let { Choices.of(results.last(it.id, side), it, known.days.lastOrNull()?.number) }

    /** What is worked out from the days of a phase changes with the phases. */
    private fun stamp(way: Way, chapters: String, choices: () -> Choices?) =
        "${way.method.print} $chapters" + if (way.choice == Forecasts.PHASE || way.choice == Forecasts.LIKE) " ${choices()?.key.orEmpty()}" else ""

    private fun guarded(method: Method, side: Side, what: () -> Result) = guarded(method.id, method.version, side, what)

    /** What comes of it, whatever goes wrong, or null when the time is up. */
    private fun guarded(id: String, version: Int, side: Side, what: () -> Result): Result? = try {
        what()
    } catch (e: InterruptedException) {
        throw e
    } catch (e: TimeUp) {
        null
    } catch (e: Exception) {
        Result(id, version, side, Standing.BROKE, trouble = e.message ?: e.javaClass.simpleName)
    } catch (e: StackOverflowError) {
        Result(id, version, side, Standing.BROKE, trouble = "it went round in circles")
    } catch (e: OutOfMemoryError) {
        Result(id, version, side, Standing.BROKE, trouble = "it needs more memory than the phone has free")
    }

    private fun run(method: Method, side: Side, known: Known, may: () -> Boolean, name: String): Result {
        fun other(standing: Standing, more: Int = 0, lacks: List<String> = emptyList()) = Result(method.id, method.version, side, standing, more = more, lacks = lacks)
        val inputs = inputs(method, known)
        val lacks = inputs.filter { it.second.isEmpty() }.map { it.first }
        if (lacks.isNotEmpty()) return other(Standing.LACKS, lacks = lacks)
        if (inputs.isEmpty()) nothing(method, known).let { if (it.isNotEmpty()) return other(Standing.LACKS, lacks = it) }
        val fewest = inputs.minOfOrNull { it.second.size }
        if (fewest != null && fewest < method.days) return other(Standing.WAITS, more = method.days - fewest)
        return computed(method, side, known, inputs.map { it.second }, may, name)
    }

    /** The last fit under this [name], until its days have gone by or its entry is another. What is made tonight is read back as it will be read later. */
    private fun fitted(method: Method, side: Side, name: String, today: Long?, days: String, make: () -> Map<String, Any?>): Map<String, Any?> {
        val every = method.every
        val print = method.print + days
        if (every == null || today == null) return make()
        val last = results.fit(name, side)
        if (last != null && last.print == print && today - last.date in 0 until every) return Json.fields(last.says)
        return Json.write(make()).also { results.keep(name, side, Fit(today, print, it)) }.let(Json::fields)
    }

    /**
     * Of each measure and those that stand in for it, the first with days enough, or else the one that will have them first.
     * One that has been silent for weeks gives way to one that still speaks.
     */
    private fun inputs(method: Method, known: Known): List<Pair<String, List<Figure>>> {
        val today = known.days.lastOrNull()?.number ?: Long.MIN_VALUE
        return method.reads.map { some ->
            val all = some.map { name -> name to known.figures(name).filter { it.valid } }
            val enough = all.filter { it.second.size >= method.days }
            enough.firstOrNull { it.second.last().day >= today - SILENT } ?: enough.firstOrNull() ?: all.maxBy { it.second.size }
        }
    }

    private fun computed(method: Method, side: Side, known: Known, inputs: List<List<Figure>>, may: () -> Boolean, name: String, days: String = "", more: Map<String, Any?> = emptyMap()): Result {
        val work = Work(method, inputs, OnlyNamed(known, method.of), { make -> fitted(method, side, name, known.days.lastOrNull()?.number, days, make) }, may)
        val says = try {
            computations.getValue(method.compute).of(work)
        } catch (e: NotYet) {
            return Result(method.id, method.version, side, Standing.WAITS, more = e.days)
        } catch (e: Lacking) {
            return Result(method.id, method.version, side, Standing.LACKS, lacks = e.what)
        }
        (says[Next.KEY] as? List<*>)?.let { ahead -> unfit(method, ahead) }?.let { return Result(method.id, method.version, side, Standing.BROKE, trouble = it) }
        // A result is read for as long as it is the newest one, so it says which date it calls tomorrow.
        val next = if ("tomorrow" in says) known.days.lastOrNull()?.let { mapOf("tomorrow_is" to it.number + 1) }.orEmpty() else emptyMap()
        val figures = work.rests.values.flatten()
        return Result(
            method.id, method.version, side, Standing.RUNS, says + next + more, work.over?.first ?: figures.minOfOrNull { it.day }, work.over?.last ?: figures.maxOfOrNull { it.day },
            work.rests.mapValues { (_, some) -> some.groupingBy { it.way!! }.eachCount().toSortedMap() },
        )
    }

    /** Why what a method expects can't be taken, or null. */
    private fun unfit(method: Method, ahead: List<*>): String? = when {
        method.view == View.NONE -> "it looks no way ahead, yet it foretells a number"
        !method.rival && ahead.any { (it as? Map<*, *>)?.get("measure") !in method.foretells } -> "it foretells a number that its entry doesn't name"
        else -> null
    }

    /**
     * What comes of [method] with another [choice] of days. It reads the same measures as over all days, or their forecasts couldn't be
     * compared. One with all days, or with too few, has nothing.
     */
    private fun other(method: Method, side: Side, known: Known, choices: Choices?, choice: String, may: () -> Boolean, name: String): Result? {
        val inputs = inputs(method, known).map { it.second }
        if (inputs.any { it.size < method.days || it.isEmpty() }) return null
        val today = known.days.lastOrNull()?.number ?: return null
        val (has, words) = when (choice) {
            Forecasts.PHASE, Forecasts.LIKE -> {
                if (choices == null) return null
                Pair({ day: Long -> choices.has(choice, day) }, { days: List<Long> -> choices.words(choice, days) })
            }
            // The measure that the method is about says how long a stretch is.
            Forecasts.STRETCH -> Stretches.length(inputs.first(), today)?.let { n -> Pair({ day: Long -> day > today - n }, { _: List<Long> -> Stretches.words(n) }) }
            else -> if (method.days > Stretches.FEW) null else Stretches.last(inputs.map { some -> some.filter { Forecasts.counts(method, it.day) } })?.let { from -> Pair({ day: Long -> day >= from }, { _: List<Long> -> Stretches.LAST }) }
        } ?: return null
        val some = inputs.map { days -> days.filter { has(it.day) } }
        if (some.any { it.size < method.days || it.isEmpty() } || some.indices.all { some[it].size == inputs[it].size }) return null
        return computed(method, side, Chosen(known, has), some, may, name, if (choice == Forecasts.PHASE || choice == Forecasts.LIKE) " ${choices?.key}" else "", mapOf("of_days" to words(some.first().map { it.day })))
    }

    companion object {
        /** What a method is called with another [choice] of days, for its stamp and its turn. */
        fun nameOf(method: String, choice: String) = if (choice == Forecasts.ALL) method else "$method@$choice"

        /** What a tool that runs by itself is kept under. */
        fun toolName(id: String) = "$id@tool"

        /** So many days without a figure, and a measure is taken to have stopped. */
        private const val SILENT = 28
    }

    /** What an entry names of single readings, if not one of it was ever recorded. */
    private fun nothing(method: Method, known: Known): List<String> {
        val some = method.of.mapNotNull { one ->
            val name = one.substringAfter(':')
            when (one.substringBefore(':')) {
                "rows" -> name to { known.rows(name).any { it.value.isNotEmpty() } }
                "spells" -> name to { known.spells(name).isNotEmpty() }
                "texts" -> name to { known.texts(name, Long.MIN_VALUE, Long.MAX_VALUE).any() }
                else -> null
            }
        }
        return if (some.isEmpty() || some.any { it.second() }) emptyList() else some.map { Rows.title(it.first) }
    }

    /** Many methods read the same figures. They are fetched once a night. */
    internal class Remembered(private val known: Known, private val stretch: Map<String, (Known) -> List<Spell>>, private val asked: Set<String>, private val say: (String) -> Map<String, Any?>? = { null }, private val tell: (Known) -> List<Foretold>) : Known {
        private val figures = HashMap<String, List<Figure>>()
        private val hours = HashMap<String, Map<Long, DoubleArray>>()
        private val episodes = HashMap<Kind, List<Episode>>()
        private val stays = HashMap<Role, List<Episode>>()
        private val ties = HashMap<Tie, List<Bond>>()
        private val without = HashMap<Pair<String, String>, List<Figure>>()
        private val atWork = HashMap<Long, Pair<Double, Double>?>()
        override val days by lazy { known.days }
        override val zones by lazy { known.zones }
        override fun figures(measure: String) = figures.getOrPut(measure) { known.figures(measure) }
        override fun hours(name: String) = hours.getOrPut(name) { known.hours(name) }
        override fun episodes(kind: Kind) = episodes.getOrPut(kind) { known.episodes(kind) }
        override fun stays(role: Role) = stays.getOrPut(role) { known.stays(role) }
        override val places by lazy { known.places }
        override fun ties(tie: Tie) = ties.getOrPut(tie) { known.ties(tie) }
        override val sources by lazy { known.sources }
        override fun without(source: String, measure: String) = without.getOrPut(source to measure) { known.without(source, measure) }
        override val holidays by lazy { known.holidays }

        // Asked of this and not of what lies behind it, which would read all sleeps again for every day.
        override val kinds by lazy { KindOfDay.kinds(this) }
        override fun workingHours(day: Long): Pair<Double, Double>? = if (day in atWork) atWork[day] else KindOfDay.workingHours(this, day).also { atWork[day] = it }

        private val rows = HashMap<String, Map<Long, List<Row>>>()
        private val spells = HashMap<String, List<Spell>>()
        override fun rows(name: String) = rows.getOrPut(name) { known.rows(name) }
        override fun stateAt(name: String, at: Long) = known.stateAt(name, at)
        override fun spells(name: String) = spells.getOrPut(name) { stretch.getValue(name)(gathered).sortedBy { it.begin } }
        override fun texts(name: String, from: Long, to: Long) = known.texts(name, from, to)
        override val apps by lazy { known.apps }
        override fun nameOf(stream: String, field: String, number: Double) = known.nameOf(stream, field, number)

        override fun kept(tool: String) = say(tool)

        /** What works out spells reads rows as well. If nobody asks for them they are never made, and it would seem that there are none. */
        private val gathered: Known = object : Known by this {
            private fun made(name: String) = require(name in asked) { "an entry that reads these spells has to name \"rows:$name\" too" }
            override fun rows(name: String) = made(name).let { this@Remembered.rows(name) }
            override fun stateAt(name: String, at: Long) = made(name).let { this@Remembered.stateAt(name, at) }
            override fun spells(name: String) = this@Remembered.spells(name)
            override val foretold: List<Foretold> get() = this@Remembered.foretold
        }

        // Asked anew each time: the usual ones may have run since the last one asked.
        override val foretold: List<Foretold> get() = tell(this)
    }
}

/** What an entry sees of what is known. Rows, spells and texts that its entry doesn't name are an error, or nobody would gather them. */
internal class OnlyNamed(private val all: Known, of: List<String>) : Known by all {
    private val of = of.toSet()
    private fun named(what: String) = require(what in of) { "its entry doesn't name \"$what\"" }
    override fun rows(name: String) = named("rows:$name").let { all.rows(name) }
    override fun stateAt(name: String, at: Long) = named("rows:$name").let { all.stateAt(name, at) }
    override fun spells(name: String) = named("spells:$name").let { all.spells(name) }
    override fun texts(name: String, from: Long, to: Long) = named("texts:$name").let { all.texts(name, from, to) }
    override val foretold get() = all.foretold
}
