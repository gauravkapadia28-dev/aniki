package app.aniki.engine

import app.aniki.engine.six.Pieces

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
class Work(val method: Method, val inputs: List<List<Figure>>, val known: Known, private val may: () -> Boolean = { true }) {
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

/**
 * Where the results of the nights are kept, beside the chapters. A method is called by its id here, and an old version of one by its id and
 * version, as [Register.nameOf] has it.
 */
interface Results {
    fun known(side: Side): Known

    /** Says something else whenever the chapters of a [side] have changed. */
    fun stamp(side: Side): String

    /** The stamp of the last result of each method, by the method and the side. */
    fun stamps(): Map<Pair<String, Side>, String>

    /** When each was last begun, in numbers that go up. */
    fun begun(): Map<Pair<String, Side>, Long>

    /** Notes that a method is begun, so that one which never ends goes last the next time. */
    fun begin(method: String, side: Side)
    fun put(result: Result, stamp: String)

    /** The same for what came of an old version (E34). */
    fun older(result: Result, name: String, stamp: String) {}

    /** The newest date there was when each was worked out. */
    fun dates(): Map<Pair<String, Side>, Long> = emptyMap()

    /** The last result of a method over all days, or null. */
    fun last(method: String, side: Side): Result?

    /** Puts what came of a method with other choices of days in the place of what was there before. */
    fun others(method: String, side: Side, results: Map<String, Result>)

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
 * The work of a night: every method whose readings have changed, each guarded by itself (E18), for as long as there is
 * time (E19). What was left goes first the next time, so nothing waits for ever.
 *
 * Ahead of those that waited go the methods in [first], on the side with what the owner enters: there the owner called
 * their sentence wrong (V9). Only the order changes.
 */
class Night(
    private val register: Register, private val results: Results, private val computations: Map<String, Computation> = Computations.all, without: Set<String> = emptySet(),
    private val first: Set<String> = emptySet(), /** Which methods lead a question on each side, each with its version. */ private val leading: Map<Side, Set<Pair<String, Int>>> = emptyMap(),
    /** The sides for which a week is foretold tonight. */ private val weekly: Set<Side> = Side.entries.toSet(),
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

    /** Returns how many methods are left. */
    fun work(may: () -> Boolean = { true }): Int {
        results.keep(methods.map { it.name }.toSet())
        // A method may read any of these, so none of them runs before all are there.
        val there = derive(may)
        val stamps = results.stamps()
        val begun = results.begun()
        val dates = results.dates()
        val now = Side.entries.associateWith(results::stamp)
        val known = Side.entries.associateWith { side -> lazy { Remembered(results.known(side), register.spells, register.rows) { foretold(side, it) } } }
        val choices = HashMap<Side, Choices?>()
        fun choices(side: Side) = if (side in choices) choices[side] else choices(side, known.getValue(side).value).also { choices[side] = it }
        val done = HashSet<Pair<Method, Side>>()
        val today = Side.entries.associateWith { side -> lazy { known.getValue(side).value.days.lastOrNull()?.number } }

        /**
         * An old version goes again once its day of the week has come. What is said of a week is written once a week for all, so one that looks so far
         * ahead goes on that night, or it could never be held against another. One that leads is asked every night.
         */
        fun turn(method: Method, side: Side): Boolean {
            if (!method.old || (method.id to method.version) in leading[side].orEmpty()) return true
            val last = dates[method.name to side] ?: return true
            if (method.view == View.WEEK) return side in weekly
            return Turns.last(method, today.getValue(side).value ?: return true) > last
        }
        fun due() = Side.entries.flatMap { side -> mine.getValue(side).map { it to side } }
            .filter { (m, side) -> m to side !in done && stamps[m.name to side] != stamp(m, now.getValue(side)) { choices(side) } && turn(m, side) }
            .sortedWith(compareBy({ (m, side) -> side != Side.WITH || m.old || m.id !in first }, { (m, side) -> begun[m.name to side] ?: -1L }))
        /** Returns false when the time is up. */
        fun run(method: Method, side: Side): Boolean {
            if (!may()) return false
            results.begin(method.name, side)
            // Out of time isn't out of order: what it had before stays, and it is due again.
            val result = one(method, side, { known.getValue(side).value }, may) ?: return false
            val scored = method.compute in Forecasts.FORMS && result.standing == Standing.RUNS
            val others = if (!scored) emptyMap() else others(method, side, known.getValue(side).value, choices(side), may) ?: return false
            results.others(method.name, side, others)
            stamp(method, now.getValue(side)) { choices(side) }.let { if (method.old) results.older(result, method.name, it) else results.put(result, it) }
            done += method to side
            // It may have found other phases.
            if (method == phases) choices.remove(side)
            return true
        }
        if (!there) return maxOf(1, due().size)
        // One that didn't end the last time it was begun waits its turn like the others, or it would stand in their way every night.
        val early = Side.entries.filter { side ->
            val turn = phases?.let { begun[it.id to side] }
            phases != null && (turn == null || begun.any { (key, other) -> key.second == side && other > turn })
        }.toMutableSet()
        while (true) {
            val (next, side) = due().firstOrNull() ?: return 0
            // A rival tells of what the usual ones foretell, so those of its side go before it.
            val method = if (!next.rival) next else due().firstOrNull { (m, s) -> s == side && !m.old && m.compute in Forecasts.USUALS }?.first ?: next
            val before = method.compute in Forecasts.FORMS && early.remove(side) && stamps[phases!!.id to side] != stamp(phases, now.getValue(side)) { null } && phases to side !in done
            if (!if (before) run(phases!!, side) else run(method, side)) return due().size
        }
    }

    /**
     * The methods whose result for [side] was worked out from the chapters as they are now. One that had no time, or
     * hasn't had its turn, still has an older one, or none.
     */
    fun current(side: Side): List<Method> {
        val stamps = results.stamps()
        val chapters = results.stamp(side)
        val choices by lazy { choices(side) }
        return mine.getValue(side).filter { stamps[it.name to side] == stamp(it, chapters) { choices } }
    }

    /**
     * The rows for one [view] of the methods that are [current], for each choice of days: each from its result in [results], which has them by
     * [Register.nameOf], and with a usual day that is made from the same days of [figures]. One whose readings ended [SILENT] days ago
     * or longer says nothing until there are new ones.
     */
    fun forecasts(side: Side, view: String, results: (String) -> Map<String, Result>, figures: (String) -> List<Figure>): List<Forecast> {
        val known = this.results.known(side)
        val today = known.days.lastOrNull()?.number
        val current = current(side).filter { m -> today == null || !silent(m, results(Forecasts.ALL)[m.name], today, known, figures) }
        val choices = choices(side)
        return Forecasts.CHOICES.flatMap { choice ->
            val some = results(choice)
            current.flatMap { m -> some[m.name]?.let { r -> Forecasts.rows(m, r, view, { name -> figures(name).filter { choices == null || choices.has(choice, it.day) } }, choice) }.orEmpty() }
        }
    }

    /** Whether one of the sources that a method went by has brought nothing for so long. A day on which somebody listened in vain counts as one. */
    private fun silent(method: Method, result: Result?, today: Long, known: Known, figures: (String) -> List<Figure>): Boolean {
        val read = result?.used?.keys.orEmpty().mapNotNull { name -> figures(name).lastOrNull { it.valid }?.day }
        val rows = method.of.filter { it.startsWith(Gathers.ROWS) }.map { known.rows(it.removePrefix(Gathers.ROWS)).keys.maxOrNull() ?: Long.MIN_VALUE }
        return (read + rows).any { it <= today - SILENT }
    }

    private val Method.rival get() = "*" in foretells

    private fun foretold(side: Side, known: Known): List<Foretold> = mine.getValue(side).filter { it.compute in Forecasts.USUALS && !it.old }.flatMap { method ->
        val last = results.last(method.id, side) ?: return@flatMap emptyList()
        listOf(Forecasts.DAY, Forecasts.WEEK).flatMap { view -> Forecasts.rows(method, last, view, known::figures).filter { it.low != null }.map { Foretold(it.measure!!, view) } }
    }.distinct()

    /** The choices of days beside all of them for [side], as its last phases have them, or null where there is only all. */
    fun choices(side: Side): Choices? = choices(side, results.known(side))

    private fun choices(side: Side, known: Known): Choices? = phases?.let { Choices.of(results.last(it.id, side), it, known.days.lastOrNull()?.number) }

    /** Only what has a forecast can be worked out in more than one way, so only its stamp changes with the choices. */
    private fun stamp(method: Method, chapters: String, choices: () -> Choices?) =
        "${method.print} $chapters" + if (method.compute in Forecasts.FORMS) " ${choices()?.key.orEmpty()}" else ""

    private fun one(method: Method, side: Side, known: () -> Known, may: () -> Boolean): Result? = try {
        run(method, side, known(), may)
    } catch (e: InterruptedException) {
        throw e
    } catch (e: TimeUp) {
        null
    } catch (e: Exception) {
        Result(method.id, method.version, side, Standing.BROKE, trouble = e.message ?: e.javaClass.simpleName)
    } catch (e: StackOverflowError) {
        Result(method.id, method.version, side, Standing.BROKE, trouble = "it went round in circles")
    } catch (e: OutOfMemoryError) {
        Result(method.id, method.version, side, Standing.BROKE, trouble = "it needs more memory than the phone has free")
    }

    private fun run(method: Method, side: Side, known: Known, may: () -> Boolean): Result {
        fun other(standing: Standing, more: Int = 0, lacks: List<String> = emptyList()) = Result(method.id, method.version, side, standing, more = more, lacks = lacks)
        val inputs = inputs(method, known)
        val lacks = inputs.filter { it.second.isEmpty() }.map { it.first }
        if (lacks.isNotEmpty()) return other(Standing.LACKS, lacks = lacks)
        if (inputs.isEmpty()) nothing(method, known).let { if (it.isNotEmpty()) return other(Standing.LACKS, lacks = it) }
        val fewest = inputs.minOfOrNull { it.second.size }
        if (fewest != null && fewest < method.days) return other(Standing.WAITS, more = method.days - fewest)
        return computed(method, side, known, inputs.map { it.second }, may)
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

    private fun computed(method: Method, side: Side, known: Known, inputs: List<List<Figure>>, may: () -> Boolean, more: Map<String, Any?> = emptyMap()): Result {
        val work = Work(method, inputs, Named(known, method.of), may)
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
     * What comes of [method] with the other choices of days, by their names, or null when the time is up. It reads the same
     * measures as over all days, or their forecasts couldn't be compared. A choice with all days, or with
     * too few, has nothing, one with the same days as another has the same, and one that breaks takes nothing from the rest.
     */
    private fun others(method: Method, side: Side, known: Known, choices: Choices?, may: () -> Boolean): Map<String, Result>? {
        val inputs = inputs(method, known).map { it.second }
        val seen = HashMap<List<List<Long>>, Result?>().apply { put(inputs.map { some -> some.map { it.day } }, null) }
        val out = LinkedHashMap<String, Result>()
        class Days(val name: String, val has: (Long) -> Boolean, val words: (List<Long>) -> String)
        val all = ArrayList<Days>()
        if (choices != null) for (name in listOf(Forecasts.PHASE, Forecasts.LIKE)) all += Days(name, { choices.has(name, it) }) { choices.words(name, it) }
        val today = known.days.lastOrNull()?.number
        // The measure that the method is about says how long a stretch is.
        if (today != null) Stretches.length(inputs.first(), today)?.let { n -> all += Days(Forecasts.STRETCH, { it > today - n }) { Stretches.words(n) } }
        if (method.days <= Stretches.FEW) Stretches.last(inputs.map { some -> some.filter { Forecasts.counts(method, it.day) } })?.let { from -> all += Days(Forecasts.LAST28, { it >= from }) { Stretches.LAST } }
        for (choice in all) {
            val name = choice.name
            val some = inputs.map { days -> days.filter { choice.has(it.day) } }
            val days = some.map { figures -> figures.map { it.day } }
            if (some.any { it.size < method.days || it.isEmpty() }) continue
            val words = choice.words(days.first())
            if (days in seen) {
                seen[days]?.let { out[name] = Result(it.method, it.version, it.side, it.standing, it.says + ("of_days" to words), it.from, it.to, it.used, it.more, it.lacks, it.trouble) }
                continue
            }
            seen[days] = null
            try {
                val result = computed(method, side, Chosen(known, choice.has), some, may, mapOf("of_days" to words))
                if (result.standing == Standing.RUNS) {
                    out[name] = result
                    seen[days] = result
                }
            } catch (e: InterruptedException) {
                throw e
            } catch (e: TimeUp) {
                return null
            } catch (e: Exception) {
                continue
            } catch (e: StackOverflowError) {
                continue
            } catch (e: OutOfMemoryError) {
                continue
            }
        }
        return out
    }

    private companion object {
        /** So many days without a figure, and a measure is taken to have stopped. */
        const val SILENT = 28
    }

    /** What a method sees of what is known. Rows, spells and texts that its entry doesn't name are an error, or nobody would gather them. */
    private class Named(private val all: Known, of: List<String>) : Known by all {
        private val of = of.toSet()
        private fun named(what: String) = require(what in of) { "its entry doesn't name \"$what\"" }
        override fun rows(name: String) = named("rows:$name").let { all.rows(name) }
        override fun stateAt(name: String, at: Long) = named("rows:$name").let { all.stateAt(name, at) }
        override fun spells(name: String) = named("spells:$name").let { all.spells(name) }
        override fun texts(name: String, from: Long, to: Long) = named("texts:$name").let { all.texts(name, from, to) }
        override val foretold get() = all.foretold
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
    private class Remembered(private val known: Known, private val stretch: Map<String, (Known) -> List<Spell>>, private val asked: Set<String>, private val tell: (Known) -> List<Foretold>) : Known {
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
