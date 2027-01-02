package app.aniki.engine

import app.aniki.core.Json
import app.aniki.core.Streams
import app.aniki.engine.six.Deriving
import app.aniki.engine.six.Listing
import app.aniki.engine.six.Pieces
import java.security.MessageDigest

/** What a published source says about others (E8). [people] is whom it looked at, and [stands] where in the source the [numbers] are. */
class Yardstick(val source: String, val people: String, val year: Int, val stands: String, val numbers: Map<String, Double>)

/** How far ahead a method looks (E29). */
enum class View { DAY, WEEK, NONE }

/**
 * A method, as its entry in the register has it. [reads] are measures; each of them can have others that stand in for it,
 * the best first. [days] is how many valid days it needs, [expects] what later days would have to show, and [origin] where
 * it comes from. [version] goes up when the same readings would give something else.
 */
class Method(
    val id: String, val chapter: String, val title: String, val question: String, val reads: List<List<String>>, val compute: String, val view: View, val with: Map<String, Any?>, val days: Int,
    val yardstick: Yardstick?, val expects: String, val origin: String, val version: Int,
    /** Changes with every change of the entry. */
    val print: String,
    /** Whether only the version with what is entered knows it. */
    val guna: Boolean = false,
    /** Its sentence, with the names of its numbers in braces. */
    val says: String? = null,
    /** The measures that it foretells. A star stands for all. */
    val foretells: List<String> = emptyList(),
    /** What it reads beside its measures, or instead of them. */
    val of: List<String> = emptyList(),
    /** The units of the values in its sentences, by their names. */
    val units: Map<String, String> = emptyMap(),
    /** Sentences to choose from: a result names one of them as `says`. */
    val sentences: Map<String, String> = emptyMap(),
    /** The ideas it works out, as numbers with a space between them (E37). */
    val idea: String? = null,
    /** Changes with everything in the entry but its version. */ internal val same: String = print,
    /** How many days go by between two runs, or null where nothing says so. For one that foretells something it is its fit alone that waits so long. */
    val every: Int? = null,
) {
    /** A number of its own, or [other] when the entry doesn't say. */
    fun number(name: String, other: Double): Double = (with[name] as? Number)?.toDouble() ?: other
}

/** How far apart the two sides of a question lie. */
enum class Pace { DAY, WEEK }

/** A link that was named beforehand. [lag] counts days or weeks, as [by] says. A [sign] of 0 asks for both directions. */
class Link(val x: String, val y: String, val lag: Int, val sign: Int, val by: Pace, val origin: String, val guna: Boolean, val idea: String? = null)

/** How the days of a case are laid beside others. */
enum class Shape { MATCHED, AFTER, BEFORE }

/**
 * A question about the days that [mark] names. [measure] is what is looked at: afterwards, or before a start where the shape is
 * [Shape.BEFORE]. [begin] and [end] are days from the marked one, and [words] what it is called in a sentence.
 */
class Case(
    val id: String, val title: String, val shape: Shape, val mark: String, val measure: String, val lag: Int, val begin: Int?, val end: Int?, val sign: Int, val words: String, val of: List<String>,
    val idea: String?, val origin: String, val guna: Boolean,
)

/**
 * Something that others use, and that has no result of its own to show. One that says [every] how many days it runs is run by the
 * night itself, and the others find what it said in [Known.kept].
 */
class Tool(val id: String, val title: String, val question: String?, val of: List<String>, val idea: String?, val every: Int? = null, internal val print: String = id)

/** An entry that can't be used, and why. The others go on without it. */
class Refused(val chapter: String, val id: String, val why: String) {
    override fun toString() = "$chapter, $id: $why"
}

/**
 * All measures and methods (E6). They stand in files, one for each chapter, so a method is added without a change to the
 * app. An entry that is not in order is refused: one that doesn't say what it expects could never be contradicted (E25),
 * and a yardstick without its source, its people and its year can't be checked (E8).
 */
class Register private constructor(
    val measures: List<Measure>, val methods: List<Method>, val old: List<Method>, val refused: List<Refused>, /** Changes with every change of a measure. */ val print: String,
    val questions: List<Link> = emptyList(), val cases: List<Case> = emptyList(), val tools: List<Tool> = emptyList(),
    /** Everything that can take rows out of the readings. */ private val gatherings: Gathers = Gathers.NONE, /** What works out spells, by their names. */ val spells: Map<String, (Known) -> List<Spell>> = emptyMap(),
    /** Everything that can list rows out of the weeks before. */ private val listings: Map<String, Listing> = emptyMap(), /** The text of each derived measure. */ private val texts: Map<String, String> = emptyMap(),
    /** Whether this is what the version alone knows. */ private val forAlone: Boolean = false,
    /** Measures of earlier, which only old versions still read. They are worked out like all others, and nobody is shown them. */ val past: List<Measure> = emptyList(),
    /** Old versions that nothing in the app can work out any more. */ val lost: List<Method> = emptyList(),
) {
    /** All that are worked out. */
    val worked: List<Measure> = if (past.isEmpty()) measures else measures + past
    private val byName = worked.associateBy { it.id }
    fun measure(id: String): Measure? = byName[id]
    fun method(id: String): Method? = methods.firstOrNull { it.id == id }

    /** An old version of a method, or the present one, by its id and version (E34). */
    fun method(id: String, version: Int): Method? = methods.firstOrNull { it.id == id && it.version == version } ?: old.firstOrNull { it.id == id && it.version == version }

    /**
     * Old versions whose entry says the same as one that came after it. What changed then was the code below, and that is gone, so they would only
     * say what the later one says.
     */
    val twins: List<Method> = old.filter { o -> (methods + old).any { it.id == o.id && it.version > o.version && it.same == o.same } }

    /** The old versions that can still be run as they were and foretell something, and so can lead again (E34). One that looks no way ahead can't be held against another. */
    val rivals: List<Method> = (old - twins.toSet()).filter { it.view != View.NONE }

    /** Under which name the results of a method are kept: its own, or with the version behind it for one that isn't the present one. */
    fun nameOf(method: Method): String = if (byId[method.id]?.version == method.version) method.id else "${method.id}@${method.version}"
    private val byId = methods.associateBy { it.id }

    private val alone by lazy {
        if (worked.none { m -> m.guna || m.ways.any(::hidden) } && (methods + old).none { it.guna } && questions.none { it.guna } && cases.none { it.guna } && gathers.asked.none(gatherings::entered) && derived.none { it.listing != null && entered(it.name) }) this
        else Register(
            measures.filter { !it.guna }.map { it.withoutWorkedFromEntries() }, methods.filter { !it.guna }, old.filter { !it.guna }, refused, print, questions.filter { !it.guna }, cases.filter { !it.guna }, tools,
            gatherings, spells, listings, texts, forAlone = true, past.filter { !it.guna }.map { it.withoutWorkedFromEntries() }, lost,
        )
    }

    /** What the rows called [name] are made of, where they are worked out from the weeks before, or null. */
    internal fun listed(name: String): Set<String>? = listings[name]?.of

    /**
     * The gatherings that an entry asks for. No other one is ever made. In the version alone there is none that rests on
     * what was entered: a day without entries would look like one on which nothing happened.
     */
    val gathers: Gathers by lazy {
        val names = (wanted + derived.flatMap { it.of }).filter { it.startsWith(Gathers.ROWS) }.map { it.removePrefix(Gathers.ROWS) }.filterTo(HashSet()) { it !in listings } + Rows.ALWAYS
        gatherings.asking(if (forAlone) names.filterNot(gatherings::entered).toSet() else names)
    }

    /** All rows that an entry asks for, whether they are gathered or listed. */
    val rows: Set<String> by lazy { gathers.asked + derived.filter { it.listing != null }.map { it.name.removePrefix(Gathers.ROWS) } }

    /** What is read by everything but the derived numbers. */
    private val wanted get() = (methods + rivals).flatMap { it.of } + cases.flatMap { it.of } + tools.flatMap { it.of }

    /** The numbers that are made of others, and the listings that something asks for, each after those that it reads. */
    internal val derived: List<Derived> by lazy {
        val out = LinkedHashMap<String, Derived>()
        fun add(name: String) {
            if (name in out) return
            val measure = byName[name]?.takeIf { it.derived }
            val listing = listings[name.removePrefix(Gathers.ROWS)].takeIf { measure == null && name.startsWith(Gathers.ROWS) }
            if (measure == null && listing == null || listing != null && forAlone && entered(name)) return
            val of = measure?.ways?.flatMapTo(LinkedHashSet()) { it.of } ?: listing!!.of
            of.forEach(::add)
            out[name] = Derived(name, of, print(listOf(name, texts[name].orEmpty(), measure?.ways.orEmpty().map { it.id }, of.sorted(), of.mapNotNull { out[it]?.print }).joinToString("\n")), measure, listing)
        }
        for (m in worked) add(m.id)
        wanted.forEach(::add)
        out.values.toList()
    }

    private fun entered(name: String) = entered(name, byName, gatherings, listings)

    /** A working that reads what was entered would take its absence for nothing there, so the version alone doesn't run it. */
    private fun Measure.withoutWorkedFromEntries(): Measure {
        val some = ways.filterNot(::hidden)
        return if (some.size == ways.size) this else Measure(id, title, unit, some, words, family, high, low, search, guna, idea, chapter)
    }

    /** What the version of [side] knows of it. */
    /** How many days go by between two runs of a method or tool, by its name. */
    internal fun every(id: String): Int = maxOf(7, byId[id]?.every ?: tools.firstOrNull { it.id == id }?.every ?: 7)

    fun on(side: Side): Register = if (side == Side.ALONE) alone else this

    /** The streams that its measures rest on. */
    val streams: Set<String> = worked.flatMap { m -> m.ways.flatMap { it.reads } }.toSet()

    companion object {
        /** Whether the version alone doesn't know a way. */
        private fun hidden(way: Way) = way.entered && (way.from == From.WORKED || way.from == From.DERIVED)

        /** Whether something that is read can't be told without what is entered. */
        private fun entered(name: String, measures: Map<String, Measure>, gathers: Gathers, listings: Map<String, Listing>): Boolean = when {
            name.startsWith(Gathers.ROWS) -> name.removePrefix(Gathers.ROWS).let { row -> listings[row]?.of?.any { entered(it, measures, gathers, listings) } ?: gathers.entered(row) }
            else -> measures[name]?.let { it.guna || it.ways.all(Way::entered) } == true
        }

        /** Each has a file of its name, and a chapter without one is empty. `common` holds measures that several of them read. */
        val CHAPTERS = linkedMapOf(
            "common" to "For all chapters", "sleep" to "Sleep and rhythm", "heart" to "Heart, breathing and strain", "illness" to "When something is coming", "body" to "Body and movement", "food" to "Food and weight",
            "places" to "Places and surroundings", "attention" to "Attention, work and money", "people" to "People and words", "mind" to "Mind, habits and senses", "averages" to "Against the averages", "tools" to "Tools", "long_view" to "The long view",
        )

        /** The list of the old versions, one file name on each line. */
        const val OLD = "all.txt"

        /** The files of single tasks, one name on each line, in the order in which they are read. */
        const val SIX = "files.txt"

        /** The one that comes with the app. */
        val own: Register by lazy {
            of(
                CHAPTERS.keys.mapNotNull { name -> Register::class.java.getResourceAsStream("/register/$name.json")?.use { name to it.readBytes().toString(Charsets.UTF_8) } }.toMap(),
                old = named("old", OLD), six = named("six", SIX),
            )
        }

        /** The gatherings that go with some [measures] of the register that comes with the app. Others have none. */
        fun gathersOf(measures: List<Measure>): Gathers = when {
            measures === own.measures || measures === own.worked -> own.gathers
            measures === own.on(Side.ALONE).run { this.measures } || measures === own.on(Side.ALONE).worked -> own.on(Side.ALONE).gathers
            else -> Gathers.NONE
        }

        /** The files of a folder that [list] names. A finished app can't list a folder. */
        private fun named(folder: String, list: String): Map<String, String> {
            fun text(name: String) = Register::class.java.getResourceAsStream("/register/$folder/$name")?.use { it.readBytes().toString(Charsets.UTF_8) }
            return text(list).orEmpty().lines().filter { it.isNotBlank() }.associateWith { text(it).orEmpty() }
        }

        /**
         * Reads the files of some chapters and old versions whose file names are `<id>@<version>.json` (E34). A measure that only old versions
         * read is among these as `<id>.json`, the entry as it was.
         * [computes] are the computations that a method can ask for. The files of [six], by their names, say themselves which chapter they belong to.
         */
        fun of(files: Map<String, String>, computes: Set<String> = Computations.all.keys, old: Map<String, String> = emptyMap(), six: Map<String, String> = emptyMap(), workings: Map<String, Reading> = Pieces.workings, gathers: Gathers = Gathers(), spells: Map<String, (Known) -> List<Spell>> = Pieces.spells, derivings: Map<String, Deriving> = Pieces.derivings, listings: Map<String, Listing> = Pieces.listings, running: Set<String> = Pieces.tools.keys): Register {
            val refused = ArrayList<Refused>()
            val measures = LinkedHashMap<String, Measure>()
            val methods = LinkedHashMap<String, Method>()
            val prints = LinkedHashMap<String, String>()
            val questions = ArrayList<Link>()
            val cases = LinkedHashMap<String, Case>()
            val tools = LinkedHashMap<String, Tool>()
            fun file(name: String, read: () -> Contents): Contents? = try {
                read()
            } catch (e: IllegalArgumentException) {
                refused += Refused(name, "the whole file", e.message ?: "it can't be read")
                null
            }
            val chapters = files.mapNotNull { (chapter, text) -> file(chapter) { Fields(Json.fields(text)).let { f -> Contents(chapter, f.objects("measures"), f.objects("methods")).also { f.done() } } } } +
                six.mapNotNull { (name, text) ->
                    file(name) {
                        val f = Fields(Json.fields(text))
                        val chapter = f.need("chapter")
                        require(chapter in CHAPTERS) { "there is no chapter \"$chapter\"" }
                        Contents(chapter, f.objects("measures"), f.objects("methods"), f.objects("questions"), f.objects("cases"), f.objects("tools"), six = true).also { f.done() }
                    }
                }
            fun each(chapter: String, some: List<Map<String, Any?>>, read: (Fields) -> Unit) = some.forEach { entry ->
                val fields = Fields(entry)
                try {
                    read(fields)
                    fields.done()
                } catch (e: IllegalArgumentException) {
                    refused += Refused(chapter, "${entry["id"]}", e.message ?: "it can't be read")
                }
            }
            // First all measures, because a method can read those of another chapter.
            for (c in chapters) each(c.chapter, c.measures) { f ->
                val measure = measure(f, workings, gathers, derivings, c.chapter)
                f.done()
                require(!c.six || measure.idea != null) { "it names no \"idea\"" }
                require(measure.id !in measures) { "another measure has this name" }
                measures[measure.id] = measure
                prints[measure.id] = Json.write(f.all)
            }
            val past = LinkedHashSet<String>()
            val (oldMeasures, oldVersions) = old.toSortedMap().entries.partition { '@' !in it.key.substringAfterLast('/') }
            for ((fileName, text) in oldMeasures) {
                val name = fileName.substringAfterLast('/').removeSuffix(".json")
                try {
                    val f = Fields(Json.fields(text))
                    val measure = measure(f, workings, gathers, derivings)
                    f.done()
                    require(measure.id == name) { "the file is named $name.json, not ${measure.id}.json" }
                    require(measure.id !in measures) { "a measure of now has this name" }
                    measures[measure.id] = measure
                    prints[measure.id] = Json.write(f.all)
                    past += measure.id
                } catch (e: IllegalArgumentException) {
                    refused += Refused("old", name, e.message ?: "it can't be read")
                }
            }
            /** Only an old version may read a measure of earlier. */
            var allowed = false
            fun known(id: String) = require(id in measures && (allowed || id !in past)) { "nobody measures \"$id\"" }

            /** What an entry reads beside its measures is a kind with a name behind it, such as `rows:looks`. */
            fun reads(of: List<String>): Unit = of.forEach { one ->
                val name = one.substringAfter(':', "")
                when (one.substringBefore(':')) {
                    "rows" -> listings[name]?.let { listing ->
                        round(one, measures, listings)
                        listing.of.forEach { if (':' in it) reads(listOf(it)) else known(it) }
                    } ?: gathers.reach(name)
                    "hours" -> require(name in Hours.NAMES) { "no course of a day is called \"$name\"" }
                    "spells" -> require(name in spells) { "nothing works out the spells \"$name\"" }
                    "texts" -> require(name in Rows.TEXTS) { "nobody writes \"$name\"" }
                    "figures" -> if (name != "*") known(name)
                    "known" -> require(name in KNOWN) { "nobody knows \"$name\"" }
                    else -> throw IllegalArgumentException("nobody can read \"$one\"")
                }
            }
            // A derived number that can't be worked out takes those with it that are made of it.
            val from = chapters.flatMap { c -> c.measures.map { "${it["id"]}" to c.chapter } }.toMap()
            while (true) {
                val (gone, why) = measures.values.filter { it.derived }.firstNotNullOfOrNull { m ->
                    allowed = m.id in past
                    try {
                        round(m.id, measures, listings)
                        for (one in m.ways.flatMap { it.of }) if (':' in one) reads(listOf(one)) else known(one)
                        null
                    } catch (e: IllegalArgumentException) {
                        m.id to (e.message ?: "it can't be read")
                    }
                } ?: break
                measures -= gone
                prints -= gone
                refused += Refused(from[gone] ?: "old", gone, why)
            }
            allowed = false
            // One that rests on what only the version with entries knows isn't known to the other either. That can go on from number to number.
            while (true) {
                val more = measures.values.firstNotNullOfOrNull { m ->
                    val ways = m.ways.map { w -> if (w.from == From.DERIVED && !w.guna && w.of.any { entered(it, measures, gathers, listings) }) w.forGuna() else w }
                    if (ways == m.ways) null else Measure(m.id, m.title, m.unit, ways, m.words, m.family, m.high, m.low, m.search, m.guna || ways.all(::hidden), m.idea, m.chapter)
                } ?: break
                measures[more.id] = more
            }
            for (c in chapters) each(c.chapter, c.methods) { f ->
                val method = method(c.chapter, f)
                f.done()
                require(!c.six || method.idea != null) { "it names no \"idea\"" }
                require(method.id !in methods) { "another method has this name" }
                method.reads.flatten().forEach(::known)
                require(method.compute in computes) { "nothing computes \"${method.compute}\"" }
                method.foretells.filter { it != "*" }.forEach(::known)
                reads(method.of)
                methods[method.id] = method
            }
            for (c in chapters) {
                each(c.chapter, c.questions) { f ->
                    val link = link(f)
                    f.done()
                    known(link.x)
                    known(link.y)
                    questions += link
                }
                each(c.chapter, c.cases) { f ->
                    val case = case(f)
                    f.done()
                    known(case.measure)
                    reads(case.of)
                    require(case.id !in cases) { "another case has this name" }
                    cases[case.id] = case
                }
                each(c.chapter, c.tools) { f ->
                    val tool = Tool(f.name(), f.need("title"), f.text("question"), f.words("of"), idea(f), every(f), print(Json.write(f.all)))
                    f.done()
                    require(tool.every == null || tool.id in running) { "nothing runs it, yet it says how often" }
                    require(!c.six || tool.idea != null) { "it names no \"idea\"" }
                    reads(tool.of)
                    require(tool.id !in tools) { "another tool has this name" }
                    tools[tool.id] = tool
                }
            }
            val oldMethods = LinkedHashMap<String, Method>()
            val lost = ArrayList<Method>()
            allowed = true
            for ((fileName, text) in oldVersions) {
                val base = fileName.substringAfterLast('/')
                try {
                    val method = oldMethod(fileName, text)
                    method.reads.flatten().forEach(::known)
                    method.foretells.filter { it != "*" }.forEach(::known)
                    reads(method.of)
                    require(methods.values.none { it.id == method.id && it.version == method.version } && oldMethods.values.none { it.id == method.id && it.version == method.version }) { "another method has this id and version" }
                    if (method.compute in computes) oldMethods["${method.id}@${method.version}"] = method else lost += method
                } catch (e: IllegalArgumentException) {
                    val entry = runCatching { Json.fields(text) }.getOrNull()
                    refused += Refused((entry?.get("chapter") as? String) ?: "old", (entry?.get("id") as? String) ?: base.substringBefore('@'), e.message ?: "it can't be read")
                }
            }
            val (earlier, present) = measures.values.partition { it.id in past }
            return Register(present, methods.values.toList(), oldMethods.values.toList(), refused, print(prints.values.joinToString("\n")), questions, cases.values.toList(), tools.values.toList(), gathers, spells, listings, prints, past = earlier, lost = lost).let { all ->
                // Rows are written with the chapters, so these are written anew when something else is asked for.
                val asked = all.gathers.asked - Rows.ALWAYS
                if (asked.isEmpty()) all else Register(all.measures, all.methods, all.old, refused, print(prints.values.joinToString("\n") + asked.sorted().joinToString("") { "\nrows:$it" }), questions, all.cases, all.tools, gathers, spells, listings, prints, past = all.past, lost = lost)
            }
        }

        /** Refuses what can't be told before it is known itself. */
        private fun round(name: String, measures: Map<String, Measure>, listings: Map<String, Listing>, path: List<String> = emptyList()) {
            require(name !in path) { "\"$name\" goes round in a circle" }
            val of = if (name.startsWith(Gathers.ROWS)) listings[name.removePrefix(Gathers.ROWS)]?.of else measures[name]?.ways?.flatMap { it.of }
            of?.forEach { round(it, measures, listings, path + name) }
        }

        /** What of [Known] an entry can name. */
        internal val KNOWN = setOf(
            "days", "zones", "figures", "hours", "episodes", "stays", "places", "ties", "sources", "without", "foretold", "kinds", "holidays", "workingHours", "endOfWork",
            "rows", "spells", "texts", "stateAt", "apps", "nameOf", "kept",
        )

        private fun oldMethod(fileName: String, text: String): Method {
            val base = fileName.substringAfterLast('/')
            require(base.endsWith(".json")) { "its file is not named with .json" }
            val all = Json.fields(text)
            val chapter = (all["chapter"] as? String)?.takeIf { it.isNotBlank() } ?: throw IllegalArgumentException("it names no \"chapter\"")
            val f = Fields(all - "chapter")
            val method = method(chapter, f)
            f.done()
            val expected = "${method.id}@${method.version}.json"
            require(base == expected) { "the file is named $base, not $expected" }
            return method
        }

        /** The entries of one file. */
        private class Contents(
            val chapter: String, val measures: List<Map<String, Any?>>, val methods: List<Map<String, Any?>>,
            val questions: List<Map<String, Any?>> = emptyList(), val cases: List<Map<String, Any?>> = emptyList(), val tools: List<Map<String, Any?>> = emptyList(), val six: Boolean = false,
        )

        private val IDEA = Regex("\\d+\\.\\d+( \\d+\\.\\d+)*")
        private fun idea(f: Fields): String? = f.text("idea")?.also { require(it.matches(IDEA)) { "\"idea\" is numbers with a space between them" } }

        private fun sign(f: Fields): Int = f.whole("sign").also { require(it in -1..1) { "\"sign\" is 1, -1 or 0" } }
        private fun lag(f: Fields): Int = f.whole("lag").also { require(it >= 0) { "\"lag\" can't lie ahead" } }

        private fun link(f: Fields): Link {
            val link = Link(f.need("x"), f.need("y"), lag(f), sign(f), f.oneOf<Pace>("by") ?: Pace.DAY, f.need("origin"), f.yes("guna", false), idea(f))
            require(link.x != link.y) { "both of its sides are \"${link.x}\"" }
            return link
        }

        private fun case(f: Fields): Case {
            val shape = f.one<Shape>("shape")
            val around = shape != Shape.MATCHED
            val begin = if (around) f.whole("begin") else null
            val end = if (around) f.whole("end") else null
            require(begin == null || end == null || minOf(begin, end) >= 0 && (if (shape == Shape.BEFORE) begin >= end else end >= begin)) { "its \"begin\" and \"end\" are the wrong way round" }
            return Case(
                f.name(), f.need("title"), shape, f.need("mark"), f.need(if (shape == Shape.BEFORE) "x" else "y"), if (around) 0 else lag(f),
                begin, end, sign(f), f.need("words"), f.words("of"), idea(f), f.need("origin"), f.yes("guna", false),
            )
        }

        private fun method(chapter: String, f: Fields): Method {
            val yardstick = f.fields("yardstick")?.let { y ->
                val year = y.number("year")
                Yardstick(
                    y.need("source"), y.need("people"), requireNotNull(year) { "its yardstick has no year" }.toInt(), y.need("stands"),
                    y.map("numbers").mapValues { (name, v) -> requireNotNull((v as? Number)?.toDouble()) { "\"$name\" of its yardstick is no number" } },
                ).also { y.done() }
            }
            val reads = f.list("reads").map { r -> if (r is List<*>) r.map { "$it" } else listOf("$r") }
            val of = f.words("of")
            require((reads.isNotEmpty() || of.isNotEmpty()) && reads.none { it.isEmpty() }) { "it reads nothing" }
            val days = f.number("days")?.toInt()
            require(days != null && days >= 1) { "it doesn't say how many days it needs" }
            return Method(
                f.name(), chapter, f.need("title"), f.need("question"), reads, f.need("compute"), f.one<View>("view"), f.map("with"), days, yardstick, f.need("expects"), f.need("origin"), f.number("version")?.toInt() ?: 1, print(Json.write(f.all)),
                f.yes("guna", false), f.text("says"), f.words("foretells"), of, f.texts("units"), f.texts("sentences"), idea(f), print(Json.write(f.all - "version")), every(f),
            )
        }

        /** What is heavy and doesn't say how often it runs goes once a week. */
        private fun every(f: Fields): Int? {
            val heavy = f.yes("heavy", false)
            val days = if ("every" in f.all) f.whole("every") else null
            require(days == null || days >= 1) { "\"every\" is a number of days" }
            return days ?: if (heavy) 7 else null
        }

        private fun measure(f: Fields, workings: Map<String, Reading>, gathers: Gathers, derivings: Map<String, Deriving>, chapter: String = ""): Measure {
            val least = f.number("least")?.toDouble() ?: 0.5
            val ways = f.objects("ways").map { entry -> Fields(entry).let { w -> way(w, least, workings, gathers, derivings).also { w.done() } } }
            require(ways.isNotEmpty()) { "it has no way" }
            require(ways.map { it.id }.distinct().size == ways.size) { "two of its ways have the same name" }
            require(ways.map { it.from == From.DERIVED }.distinct().size == 1) { "only some of its ways are derived" }
            val id = f.name()
            return Measure(id, f.need("title"), f.need("unit"), ways, f.list("words").map { "$it" }, f.text("family") ?: id, f.need("high"), f.need("low"), f.yes("search", true), f.yes("guna", false) || ways.all(::hidden), idea(f), chapter)
        }

        private fun way(f: Fields, least: Double, workings: Map<String, Reading>, gathers: Gathers, derivings: Map<String, Deriving>): Way {
            val from = f.one<From>("from")
            val stream = f.text("stream")
            val by = f.text("by")
            require((from == From.WORKED) == (by != null) || from == From.DERIVED) { "only a worked way names its working in \"by\"" }
            if (from == From.DERIVED) {
                require(by in derivings) { "nothing derives \"${by.orEmpty()}\"" }
                val of = f.words("of")
                require(of.isNotEmpty()) { "a derived way says in \"of\" what it reads" }
                listOf("stream", "kind", "tie", "field", "role", "where", "unless", "none", "seen", "least", "take", "during").firstOrNull { it in f.all }?.let { throw IllegalArgumentException("a derived way has no \"$it\"") }
                return Way(f.name(), f.need("title"), from, Take.LAST, emptyList(), 0.0, times = f.number("times")?.toDouble() ?: 1.0, by = by, deriving = derivings[by], of = of, guna = f.yes("guna", false))
            }
            if (from == From.WORKED) {
                require(by in workings) { "nothing works out \"$by\"" }
                listOf("stream", "kind", "tie", "field", "role", "where", "unless", "none").firstOrNull { it in f.all }?.let { throw IllegalArgumentException("a worked way has no \"$it\"") }
            }
            require((from == From.ENTRIES || from == From.SERIES) == (stream != null)) { "a way through ${from.name.lowercase()} ${if (stream == null) "names its stream" else "has no stream"}" }
            val field = f.text("field")
            if (from == From.SERIES) require(Streams.find(stream!!)?.columns?.any { it.name == field } == true) { "$stream has no column \"$field\"" }
            val share = f.number("least")?.toDouble() ?: least
            require(share > 0 && share <= 1) { "\"least\" is a share of the day, above 0 and up to 1" }
            val seen = f.list("seen").map { s ->
                if (s is String) when (s) {
                    "phone" -> Seen.Phone
                    "value" -> Seen.Value
                    else -> throw IllegalArgumentException("nobody can see by \"$s\"")
                } else Fields(@Suppress("UNCHECKED_CAST") (s as? Map<String, Any?> ?: throw IllegalArgumentException("\"seen\" can't be read"))).let { v ->
                    val source = v.text("source")
                    val entries = v.text("entries")
                    when {
                        source != null -> Seen.Source(source)
                        entries != null -> Seen.Entries(entries, requireNotNull(v.number("minutes")) { "\"seen\" by entries needs its minutes" }.toLong())
                        else -> Seen.Episodes(v.list("episodes").map { kind("$it") }.toSet().also { require(it.isNotEmpty()) { "\"seen\" can't be read" } })
                    }.also { v.done() }
                }
            }
            require(seen.isNotEmpty()) { "it doesn't say how much of the day it saw" }
            val kind = f.text("kind")?.let(::kind)
            val tie = f.text("tie")?.let { name -> requireNotNull(Tie.entries.firstOrNull { it.name.lowercase() == name }) { "\"$name\" is no tie" } }
            require((from == From.EPISODES) == (kind != null)) { "only a way through episodes has their kind" }
            require((from == From.TIES) == (tie != null)) { "only a way through ties says which" }
            return Way(
                f.name(), f.need("title"), from, if (from == From.WORKED) f.oneOf<Take>("take") ?: Take.LAST else f.one("take"), seen, share, stream, kind, tie, field, f.text("role")?.also { r -> require(Role.entries.any { it.name.lowercase() == r }) { "\"$r\" is no role of a place" } }, f.map("where").mapValues { "${it.value}" }, f.map("unless").mapValues { "${it.value}" }, f.oneOf<During>("during") ?: During.DAY,
                f.number("times")?.toDouble() ?: 1.0, f.number("none")?.toDouble(), by, workings[by]?.with(gathers),
            )
        }

        private fun kind(name: String): Kind = requireNotNull(Kind.entries.firstOrNull { it.name.lowercase() == name }) { "\"$name\" is no kind of episode" }

        internal fun print(text: String): String = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).take(8).joinToString("") { "%02x".format(it) }
    }

    /** An object of a file. It notes what it was asked for, because a word that nobody asks for is a mistake in the entry. */
    private class Fields(val all: Map<String, Any?>) {
        val asked = HashSet<String>()

        private fun get(name: String): Any? {
            asked += name
            return all[name]
        }

        fun text(name: String): String? = get(name)?.let { it as? String ?: throw IllegalArgumentException("\"$name\" is no text") }
        fun need(name: String): String = requireNotNull(text(name)?.takeIf { it.isNotBlank() }) { "it names no \"$name\"" }
        fun name(): String = need("id").also { require(it.matches(NAME)) { "a name has small letters, digits and _ only" } }
        fun number(name: String): Number? = get(name)?.let { it as? Number ?: throw IllegalArgumentException("\"$name\" is no number") }
        fun list(name: String): List<Any?> = get(name)?.let { it as? List<Any?> ?: throw IllegalArgumentException("\"$name\" is no list") }.orEmpty()

        fun words(name: String): List<String> = list(name).map { requireNotNull(it as? String) { "\"$name\" holds something that is no text" } }
        fun yes(name: String, other: Boolean): Boolean = get(name)?.let { it as? Boolean ?: throw IllegalArgumentException("\"$name\" is neither true nor false") } ?: other
        fun whole(name: String): Int = requireNotNull(number(name)) { "it names no \"$name\"" }.let { n -> n.toInt().also { require(it.toDouble() == n.toDouble()) { "\"$name\" is no whole number" } } }

        @Suppress("UNCHECKED_CAST")
        fun map(name: String): Map<String, Any?> = get(name)?.let { it as? Map<String, Any?> ?: throw IllegalArgumentException("\"$name\" can't be read") }.orEmpty()

        fun texts(name: String): Map<String, String> = map(name).mapValues { requireNotNull(it.value as? String) { "\"$name\" holds something that is no text" } }

        fun fields(name: String): Fields? = if (name in all) Fields(map(name)) else null.also { asked += name }

        @Suppress("UNCHECKED_CAST")
        fun objects(name: String): List<Map<String, Any?>> = list(name).map { it as? Map<String, Any?> ?: throw IllegalArgumentException("\"$name\" can't be read") }

        inline fun <reified E : Enum<E>> oneOf(name: String): E? = text(name)?.let { said -> requireNotNull(enumValues<E>().firstOrNull { it.name.lowercase() == said }) { "\"$said\" is nothing that \"$name\" can be" } }
        inline fun <reified E : Enum<E>> one(name: String): E = requireNotNull(oneOf<E>(name)) { "it names no \"$name\"" }

        fun done() = (all.keys - asked).let { rest -> require(rest.isEmpty()) { "nobody knows what \"${rest.first()}\" is" } }

        private companion object {
            val NAME = Regex("[a-z][a-z0-9_]*")
        }
    }
}
