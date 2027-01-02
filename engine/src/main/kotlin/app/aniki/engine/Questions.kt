package app.aniki.engine

import java.text.Normalizer
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Month
import java.time.format.DateTimeParseException
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

private const val HOUR = 3_600_000L

/** The dates that a question is about, the first and the last included, or only those of some weekdays among them. */
data class Stretch(val from: Long, val to: Long, val on: Set<DayOfWeek>? = null) {
    val single get() = from == to
    fun holds(day: Long) = day in from..to && (on == null || weekday(day) in on)

    internal companion object {
        fun weekday(day: Long): DayOfWeek = LocalDate.ofEpochDay(day).dayOfWeek
    }
}

/** One time that something happened, or one day with somebody. [often] counts what a day held, and [episode] leads on where there is one. */
class Once(val day: Long, val from: Long, val to: Long, val often: Int = 1, val long: Long = to - from, val episode: Episode? = null)

/** Something that happens now and then: a kind of episode, being at home or at work, or somebody or something with a name. */
class Theme(val title: String, val kind: Kind? = null, val role: Role? = null, val named: Named? = null, /** Whether only talks with them were meant. */ val talks: Boolean = false)

/**
 * Somebody or something with a name of its own. [tie] is null for a place. [times] tells when there was something with them,
 * the oldest first, and only talks when it is asked for those. [page] is for the screens.
 */
class Named(val tie: Tie?, val name: String, val page: String = "", val times: (talks: Boolean) -> List<Once>)

/** A limit in a question, such as "less than six hours". */
class Bound(val below: Boolean, val value: Double) {
    fun holds(x: Double) = if (below) x < value else x > value
}

/**
 * One measure on both sides of a comparison. [clear] when the days lie further apart than chance would put them.
 * [missing] is how many days the side with fewer still lacks, and then there are no middles.
 */
class Difference(val measure: Measure, val one: List<Figure>, val other: List<Figure>, val middle: Double?, val against: Double?, val clear: Boolean, val missing: Int)

/** An answer with what it rests on, or with the days that it still needs (S7). */
sealed interface Answer {
    /** The question wasn't understood. [words] are those that nobody could make anything of. An answer that passed over them would be one to another question. */
    class Unknown(val words: List<String> = emptyList()) : Answer

    /** Several are called that. */
    class Which(val some: List<Named>) : Answer

    /**
     * How much of [measure]. [total] is null where adding up makes no sense. On a single day [middle] is that day's own
     * value. When it is null, [missing] says how many days it lacks, and [closed] that there won't be enough of them in that time.
     */
    class Much(val measure: Measure, val over: Stretch, val used: List<Figure>, val middle: Double?, val low: Double?, val high: Double?, val total: Double?, val missing: Int = 0, val closed: Boolean = false) : Answer

    /** When or how often: every time that is known, the newest first. [last] when only the last one was asked for. */
    class Times(val theme: Theme, val over: Stretch, val times: List<Once>, val last: Boolean, /** Whether there ever was one. */ val ever: Boolean) : Answer

    /** The days on which [measure] was beyond [bound], the newest first, among all those that could be told. */
    class Days(val measure: Measure, val bound: Bound, val over: Stretch, val days: List<Figure>, val among: List<Figure>, val last: Boolean, val missing: Int = 0, val closed: Boolean = false) : Answer

    /** How [one] differs from [other]. */
    class Differ(val one: Stretch, val other: Stretch, val all: List<Difference>) : Answer

    /** What goes with [measure]. Whoever asks looks that up among the findings. */
    class Goes(val measure: Measure) : Answer

    /** Whether [one] and [other] go together. */
    class Two(val one: Measure, val other: Measure) : Answer
}

/**
 * Answers questions that are typed (S7). It knows four kinds of them: when, how much or how often, how these days
 * differ from those, and what goes with what. A question is taken apart by its words. Every word has to have a place, or there is no answer.
 */
class Questions(private val register: Register, private val known: Known, private val names: () -> List<Named> = { emptyList() }) {
    private val days by lazy { known.days }
    private val today by lazy { days.last().number }

    fun ask(question: String): Answer {
        val said = Said(plain(question))
        if (said.rest.isBlank() || days.isEmpty()) return Answer.Unknown()
        links(said.rest)?.let { return it }
        val differs = DIFFER.containsMatchIn(said.rest)
        val night = NIGHT.containsMatchIn(said.rest)
        val found = Dates(today).find(said, differs)
        val than = Regex("\\bthan\\b").containsMatchIn(said.rest)
        if (differs || than && found.size > 1) return differ(said, found)
        // "On Mondays in March": the weekdays narrow the stretch down.
        val stretches = found.filter { it.on == null }
        val weekdays = found.mapNotNull { it.on }
        if (stretches.size > 1 || weekdays.size > 1) return Answer.Unknown()
        val limit = said.limit()
        val ago = said.take(AGO) != null
        val often = said.take(OFTEN) != null
        val long = said.take(LONG) != null
        val many = Regex("\\bhow many\\b").containsMatchIn(said.rest)
        val whenever = ago || WHEN.containsMatchIn(said.rest)
        val last = ago || Regex("\\blast\\b").containsMatchIn(said.rest)
        val usually = USUALLY.containsMatchIn(said.rest)
        val words = said.words()
        fun over(length: Long?): Stretch {
            val all = stretches.firstOrNull() ?: Stretch(if (length == null) days.first().number else today - (if (weekdays.isEmpty()) length else 3 * length) + 1, today)
            return Stretch(all.from, all.to, weekdays.firstOrNull())
        }

        val wanted: (Target) -> Int? = { t ->
            // What a day has isn't known by the night.
            if (night && (t as? Target.Of)?.measure?.ways?.all { it.during == During.NIGHT } != true) null else when (t) {
                is Target.Of -> when {
                    limit != null -> if (limit.on(t.measure) != null) 0 else null
                    often -> null
                    whenever || last -> if (t.measure.unit == CLOCK) 1 else null
                    long -> if (t.measure.unit == "hours") 0 else null
                    many -> if (stem(t.measure.unit.substringBefore(' ')) in words.map(::stem)) 0 else 3
                    else -> 0
                }
                is Target.About -> when {
                    limit != null && limit.length == null -> null
                    whenever && usually -> null
                    else -> if (t.theme.named == null) 1 else 2
                }
            }
        }
        val target = when (val best = best(words, wanted)) {
            is Best.One -> best.target
            is Best.Several -> return Answer.Which(best.some)
            is Best.None -> return Answer.Unknown(best.left + if (night) listOf("night") else emptyList())
        }
        return when (target) {
            is Target.Of -> {
                val bound = limit?.on(target.measure)
                when {
                    bound != null -> beyond(target.measure, bound, over(if (whenever || last) null else WINDOW), whenever || last)
                    last && stretches.isEmpty() -> newest(target.measure, over(null))
                    else -> much(target.measure, over(WINDOW))
                }
            }
            is Target.About -> {
                val stretch = over(if (whenever || last) null else WINDOW).let { it.copy(from = max(it.from, days.first().number)) }
                val all = target.times().filter { limit?.length?.holds(it.long / HOUR.toDouble()) != false }
                Answer.Times(target.theme, stretch, all.filter { stretch.holds(it.day) }.sortedByDescending { it.from }, whenever || last, all.isNotEmpty())
            }
        }
    }

    // How much

    private fun closed(over: Stretch) = over.to < today || (over.from..over.to).count(over::holds) < LEAST

    private fun much(measure: Measure, over: Stretch): Answer.Much {
        val all = known.figures(measure.id).filter { over.holds(it.day) }
        if (over.single) return all.firstOrNull { it.value != null }.let { f -> Answer.Much(measure, over, listOfNotNull(f), f?.value, f?.value, f?.value, null, if (f == null) 1 else 0, closed = over.to < today) }
        // Thin days and full ones aren't mixed (E20).
        val some = Usual.like(all)
        if (some.size < LEAST) return Answer.Much(measure, over, some, null, null, null, null, LEAST - some.size, closed(over))
        val values = some.map { checkNotNull(it.value) }
        return Answer.Much(measure, over, some, values.median(), values.min(), values.max(), values.sum().takeIf { some.all { f -> measure.way(f.way)?.take in ADDED } && measure.unit != CLOCK })
    }

    private fun newest(measure: Measure, over: Stretch): Answer.Much {
        val f = known.figures(measure.id).lastOrNull { it.value != null }
        return Answer.Much(measure, f?.let { Stretch(it.day, it.day) } ?: over, listOfNotNull(f), f?.value, f?.value, f?.value, null, if (f == null) 1 else 0)
    }

    private fun beyond(measure: Measure, bound: Bound, over: Stretch, last: Boolean): Answer.Days {
        val valid = known.figures(measure.id).filter { it.valid && over.holds(it.day) }
        // Of a day that was only seen in part nobody knows that it had less.
        val whole = if (bound.below) valid.filter { Mark.THIN !in it.marks } else valid
        val among = if (last) whole else Usual.like(whole)
        val near = if (measure.unit == CLOCK && among.isNotEmpty()) among.map { it.value!! }.median().let { m -> Bound(bound.below, listOf(-24, 0, 24).map { bound.value + it }.minBy { abs(it - m) }) } else bound
        val missing = if (last) (if (among.isEmpty()) 1 else 0) else max(0, LEAST - among.size)
        return Answer.Days(measure, near, over, if (missing > 0) emptyList() else among.filter { near.holds(it.value!!) }.reversed(), among, last, missing, closed(over))
    }

    // How these days differ from those

    private fun differ(said: Said, found: List<Stretch>): Answer {
        val on = found.mapNotNull { it.on }
        val stretches = found.filter { it.on == null }
        if (stretches.size > 2 || on.size > 2 || stretches.size == 2 && on.size == 2) return Answer.Unknown()
        val (one, other) = when {
            on.isNotEmpty() && stretches.size < 2 -> {
                val all = stretches.firstOrNull() ?: Stretch(today - 3 * WINDOW + 1, today)
                all.copy(on = on[0]) to all.copy(on = on.getOrNull(1) ?: (DayOfWeek.entries - on[0]).toSet())
            }
            else -> {
                val first = stretches.firstOrNull() ?: Stretch(today - 6, today)
                val second = stretches.getOrNull(1) ?: Dates.before(first, WINDOW)
                first.copy(on = on.firstOrNull()) to second.copy(on = on.firstOrNull())
            }
        }
        val words = said.words().filter { it !in COMPARING }
        val measures = if (words.none { it !in FILLERS }) register.measures else when (val best = best(words) { if (it is Target.Of) 0 else null }) {
            is Best.One -> listOf((best.target as Target.Of).measure)
            is Best.Several -> return Answer.Unknown()
            is Best.None -> return Answer.Unknown(best.left)
        }
        val drafts = measures.mapNotNull { m -> pair(m, one, other) }
        // The more is compared, the more differs by chance. So the smallest chances have to be smaller still.
        val chances = drafts.mapNotNull { it.second }.sorted()
        val limit = chances.withIndex().lastOrNull { (i, p) -> p <= CHANCE * (i + 1) / chances.size }?.value ?: -1.0
        val all = drafts.map { (d, p) -> Difference(d.measure, d.one, d.other, d.middle, d.against, p != null && p <= limit, d.missing) to (p ?: 2.0) }
        return Answer.Differ(one, other, all.sortedBy { it.second }.map { it.first })
    }

    /** One measure on both sides, only from days that were recorded alike (E20), and how easily chance alone would set them so far apart. */
    private fun pair(measure: Measure, one: Stretch, other: Stretch): Pair<Difference, Double?>? {
        val valid = known.figures(measure.id).filter { it.valid }
        if (valid.isEmpty()) return null
        val a = valid.filter { one.holds(it.day) }
        val b = valid.filter { other.holds(it.day) && !one.holds(it.day) }
        val model = (a + b).maxByOrNull { m -> min(a.count(m::alike), b.count(m::alike)) }
        val x = a.filter { model!!.alike(it) }
        val y = b.filter { model!!.alike(it) }
        val missing = max(0, LEAST - min(x.size, y.size))
        if (missing > 0) return Difference(measure, x, y, null, null, false, missing) to null
        return Difference(measure, x, y, x.map { it.value!! }.median(), y.map { it.value!! }.median(), false, 0) to Chance.of(x, y)
    }

    // What goes with what

    /** Null when the question is another one. */
    private fun links(text: String): Answer? {
        GOES.find(text)?.let { m ->
            val (measure, left) = measured(m.groupValues[1])
            return if (measure == null) Answer.Unknown(left) else Answer.Goes(measure)
        }
        val (_, first, second) = TWO.firstNotNullOfOrNull { it.find(text) }?.groupValues ?: return null
        val (one, left) = measured(first)
        val (other, more) = measured(second)
        if (one == null || other == null) return Answer.Unknown(left + more)
        // Two names of one measure ask about that one.
        return if (one.id == other.id) Answer.Goes(one) else Answer.Two(one, other)
    }

    /** The measure that some words mean, or the words that nobody could make anything of. */
    private fun measured(text: String): Pair<Measure?, List<String>> = when (val best = best(text.split(' ')) { if (it is Target.Of) 0 else null }) {
        is Best.One -> (best.target as Target.Of).measure to emptyList()
        is Best.Several -> null to emptyList()
        is Best.None -> null to best.left
    }

    // What a question is about

    private sealed interface Target {
        class Of(val measure: Measure) : Target
        class About(val theme: Theme, val times: () -> List<Once>) : Target
    }

    private sealed interface Best {
        class One(val target: Target) : Best
        class Several(val some: List<Named>) : Best
        class None(val left: List<String>) : Best
    }

    /** [left] are the words that it leaves over, and [whole] says that all of its name was said. */
    private class Fit(val target: Target, val rank: Int, val left: List<String>, val whole: Boolean, val length: Int)

    /** What takes in all [words]. Between several, [rank] decides, and then the longer name. It is null for what the question can't mean. */
    private fun best(words: List<String>, rank: (Target) -> Int?): Best {
        val stems = words.map(::stem)
        val fits = ArrayList<Fit>()
        fun fit(target: Target, phrases: List<List<String>>, beside: Set<String>, whole: Boolean = true) {
            val place = rank(target) ?: return
            val hits = phrases.filter { p -> p.isNotEmpty() && stems.windowed(p.size).any { it == p } }
            if (hits.isEmpty()) return
            val taken = hits.flatten().toSet() + beside
            fits += Fit(target, place, words.filterIndexed { i, w -> w !in FILLERS && stems[i] !in taken }, whole, hits.maxOf { p -> p.sumOf { it.length } })
        }
        for (m in register.measures) {
            val beside = stems(m.title) + stems(m.unit) + m.words.flatMap(::stems) + if (m.unit == CLOCK) OF_CLOCKS else emptySet()
            fit(Target.Of(m), (m.words + m.title).map(::stems), beside.toSet())
        }
        for (k in KINDS) fit(Target.About(Theme(k.title, k.kind)) { episodes(k) }, k.words.map(::stems), k.words.flatMap(::stems).toSet() + k.beside)
        for ((role, title, some) in ROLES) fit(Target.About(Theme(title, role = role)) { times(joined(known.stays(role))) }, some.map { listOf(stem(it)) }, OF_PLACES)
        // Only what nothing else explains can be a name.
        if (fits.none { it.left.isEmpty() }) for (n in names()) {
            val name = plain(n.name).split(' ').filter { it.isNotEmpty() }
            val heard = name.filter { it in words }
            if (heard.isEmpty() || heard.size < name.size && heard.all { it in FILLERS || it.length < 2 }) continue
            val talks = n.tie == Tie.PERSON && stems.any { it in TALKS }
            fit(Target.About(Theme(n.name, named = n, talks = talks)) { n.times(talks) }, heard.map { listOf(stem(it)) }, name.map(::stem).toSet() + BESIDE.getValue(n.tie), heard.size == name.size)
        }
        val good = fits.filter { it.left.isEmpty() }.ifEmpty { return Best.None(fits.minByOrNull { it.left.size }?.left ?: words.filter { it !in FILLERS }) }
        val top = good.sortedWith(compareBy({ it.rank }, { !it.whole }, { -it.length }))
        val same = top.filter { it.rank == top[0].rank && it.whole == top[0].whole && it.length == top[0].length }.mapNotNull { (it.target as? Target.About)?.theme?.named }
        return if (same.size > 1) Best.Several(same) else Best.One(top[0].target)
    }

    private fun episodes(k: KindOf): List<Once> = times(joined(known.episodes(k.kind).filter { it.certainty >= 0.5 && (k.what == null || it.what == k.what) }).filter { k.longest == null || it.length < k.longest })
    private fun times(some: List<Episode>): List<Once> = known.zones.let { z -> some.map { Once(z.day(it.from), it.from, it.to, episode = it) } }

    private class KindOf(val kind: Kind, val title: String, val words: List<String>, val beside: Set<String> = emptySet(), val what: String? = null, val longest: Long? = null)

    /** The words of a question. Whatever was understood is taken out, so that the rest shows what wasn't. */
    internal class Said(var rest: String) {
        fun take(regex: Regex): MatchResult? = regex.find(rest)?.also { blank(it.range) }
        fun blank(range: IntRange) {
            rest = rest.replaceRange(range, " ".repeat(range.last - range.first + 1))
        }

        fun words(): List<String> = rest.split(' ').filter { it.isNotEmpty() }

        fun limit(): Limit? {
            take(TIME)?.let { m ->
                val g = m.groupValues
                val hour = when (g[2]) {
                    "midnight" -> 0.0
                    "noon" -> 12.0
                    else -> (g[3].toInt() % (if (g[5].isEmpty()) 24 else 12)) + (if (g[5] == "pm") 12 else 0) + (g[4].toIntOrNull() ?: 0) / 60.0
                }
                return Limit(g[1] in listOf("before", "earlier than"), hour, CLOCK)
            }
            take(LIMIT)?.let { m ->
                val g = m.groupValues
                val unit = g[4].take(1)
                val value = g[3].toDouble() + if (g[5].isEmpty()) 0.0 else g[5].toDouble() / 60
                return Limit(g[1].isNotEmpty(), if (unit == "m") value / 60 else value, if (unit.isEmpty()) null else "hours")
            }
            return null
        }
    }

    internal class Limit(private val below: Boolean, private val value: Double, private val unit: String?) {
        /** As a length in hours, for something that happens. */
        val length = if (unit == "hours") Bound(below, value) else null
        fun on(measure: Measure): Bound? = if (unit == measure.unit || unit == null && measure.unit != CLOCK) Bound(below, value) else null
    }

    companion object {
        /** Fewer days say more about those days than about their owner. */
        const val LEAST = 5

        /** What is meant when a question doesn't say. */
        const val WINDOW = 28L

        /** Where nothing differs, a comparison finds something no more often than this. */
        private const val CHANCE = 0.05
        private const val CLOCK = "clock"
        private val ADDED = setOf(Take.SUM, Take.COUNT)

        private val DIFFER = Regex("\\b(differ|differs|differed|different|difference|differences|compare|compared|versus|vs)\\b")
        private val GOES = Regex("^what (?:goes with|comes with|depends on|affects) (.+)$")
        private val TWO = listOf(Regex("^(?:do|does) (.+?) go with (.+)$"), Regex("^(?:is|are) (.+?) linked to (.+)$"), Regex("^what (?:do|does) (.+?) have to do with (.+)$"))
        private val AGO = Regex("\\bhow (long|many days) (ago|since|is it since|has it been since|is it that)\\b")
        private val WHEN = Regex("\\b(when|what day|which day|what time|at what time)\\b")
        private val OFTEN = Regex("\\bhow (often|frequently|many (times|days|nights|mornings|evenings))\\b")
        private val LONG = Regex("\\bhow (long|much time|many (hours|minutes))\\b")
        private val USUALLY = Regex("\\b(usually|normally|typically|generally|average)\\b")
        private val NIGHT = Regex("\\b(?:(?:last|yesterday|[a-z]+day) nights?|this morning)\\b")
        private val TIME = Regex("\\b(before|after|earlier than|later than|past) (midnight|noon|(\\d{1,2})(?:[:.](\\d\\d))? ?(am|pm)?(?: o clock)?)(?= |$)")
        private val LIMIT = Regex("\\b(?:(less than|fewer than|shorter than|under|below)|(more than|longer than|over|above)) (\\d+(?:\\.\\d+)?)(?: ?(hours?|h|minutes?|min|m)\\b(?: (\\d{1,2}) ?(?:minutes?|min|m)\\b)?)?")

        /** What can stand in any question without changing it. */
        private val FILLERS = (
            "i me my myself am is are was were did do does have has had be been being the a an of in on at to for from with and or by that it there s so far you what which when how much many long often " +
                "last time times day days ever total altogether all about every each per usually normally typically generally average mean spend spent get got tell show know please"
            ).split(' ').toSet()
        private val COMPARING = "differ differs differed different difference differences compare compared versus vs more less fewer longer shorter later earlier than between other others rest".split(' ').toSet()

        /** Several words that mean one of the register's. */
        private val SAME = listOf(
            Regex("\\b(go|goes|going|went|get|got) to (bed|sleep)\\b|\\b(fell|falling) asleep\\b") to "fall asleep", Regex("\\b(get|gets|getting|got|wake|wakes|waking|woke|woken) up\\b") to "woke",
            Regex("\\b(work|works|worked|working) out\\b") to "workout", Regex("n[’']t\\b") to " not", Regex("[’']s\\b") to "", Regex("(?<=\\d),(?=\\d{3}\\b)") to "",
        )
        private val OF_CLOCKS = listOf("morning", "evening", "night", "clock").map(::stem).toSet()
        private val OF_PLACES = "go went gone going visit stay arrive been".split(' ').map(::stem).toSet()
        private val TALKS = "call talk speak spoke spoken phone".split(' ').map(::stem).toSet()
        private val BESIDE: Map<Tie?, Set<String>> = mapOf(
            null to OF_PLACES, Tie.PERSON to TALKS + "text message write wrote written contact hear heard touch".split(' ').map(::stem), Tie.GROUP to "text message write wrote written group".split(' ').map(::stem).toSet(),
            Tie.APP to "use used open app".split(' ').map(::stem).toSet(), Tie.DEVICE to "use used connect wear wore".split(' ').map(::stem).toSet(),
        )

        private val KINDS = listOf(
            KindOf(Kind.SLEEP, "Naps", listOf("nap", "napped"), setOf("take", "took"), longest = 3 * HOUR),
            KindOf(Kind.SLEEP, "Sleep", listOf("sleep", "slept", "asleep")),
            KindOf(Kind.TRIP, "Flights", listOf("flight", "fly", "flew", "flown", "plane"), setOf("take", "took"), what = "air"),
            KindOf(Kind.TRIP, "Rides", listOf("ride", "rode"), setOf("take", "took"), what = "wheels"),
            KindOf(Kind.TRIP, "Ways", listOf("trip", "journey", "travel", "travelled"), setOf("take", "took", "make", "made")),
            KindOf(Kind.WALK, "Walks", listOf("walk"), setOf("take", "took", "go", "went")),
            KindOf(Kind.WORKOUT, "Workouts", listOf("workout", "exercise", "exercised", "exercising", "train", "sport")),
            KindOf(Kind.CALL, "Calls", listOf("call", "talk", "speak", "spoke"), setOf("phone", "someone", "somebody", "anyone", "anybody", "people").map(::stem).toSet()),
            KindOf(Kind.MEETING, "Meetings", listOf("meeting", "appointment")),
            KindOf(Kind.SESSION, "Times at the phone", listOf("phone", "screen"), setOf("pick", "picked", "up", "use", "used", "look").map(::stem).toSet()),
        )
        private val ROLES = listOf(Triple(Role.HOME, "At home", listOf("home")), Triple(Role.WORK, "At work", listOf("work", "worked", "office")))

        /** Small letters without accents, and nothing between the words but single spaces. */
        internal fun plain(text: String): String {
            var t = Normalizer.normalize(text, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()
            for ((some, one) in SAME) t = t.replace(some, one)
            return t.replace(Regex("(?<!\\d)[.:-]|[.:-](?!\\d)|[^\\p{L}\\p{N}.:-]"), " ").replace(Regex(" +"), " ").trim()
        }

        /** Without the endings that a verb or several of something have. Rough, but the same on both sides. */
        private fun stem(word: String): String {
            for (end in listOf("ing", "ed", "s")) if (word.endsWith(end) && word.length - end.length >= 4 && !word.endsWith("ss")) return word.dropLast(end.length)
            return word
        }

        private fun stems(phrase: String): List<String> = plain(phrase).split(' ').filter { it.isNotEmpty() }.map(::stem)

        /** A stay goes on where a chapter ends, although it is cut in two there. */
        fun joined(some: List<Episode>): List<Episode> {
            val out = ArrayList<Episode>()
            for (e in some.sortedBy { it.from }) {
                val last = out.lastOrNull()
                if (last != null && e.from <= last.to && (e.kind == Kind.STAY || e.kind == Kind.TRIP)) out[out.size - 1] = Episode(e.kind, last.from, max(last.to, e.to), min(last.certainty, e.certainty), last.what, last.detail, last.entries + e.entries) else out += e
            }
            return out
        }
    }
}

/** Finds the dates in a question. A week begins on Monday, and "the last week" is seven days while "last week" is the one before this. */
private class Dates(private val today: Long) {
    private val now = LocalDate.ofEpochDay(today)

    /** All of them in the order in which they stand. In a comparison ([differs]) a month needs no word before it, and "before" is a time. */
    fun find(said: Questions.Said, differs: Boolean): List<Stretch> {
        val found = ArrayList<Pair<Int, (Stretch?) -> Stretch>>()
        fun each(regex: String, read: (List<String>) -> Stretch?) {
            for (m in Regex("\\b(?:$regex)(?= |$)").findAll(said.rest).toList()) {
                val stretch = read(m.groupValues.drop(1)) ?: continue
                said.blank(m.range)
                found += m.range.first to { _ -> stretch }
            }
        }
        fun relative(regex: String, read: (Stretch, List<String>) -> Stretch) {
            for (m in Regex("\\b(?:$regex)(?= |$)").findAll(said.rest).toList()) {
                said.blank(m.range)
                found += m.range.first to { first -> read(first ?: Stretch(today - 6, today), m.groupValues.drop(1)) }
            }
        }
        each("(?:from|between) ($DATE) (?:to|and|until|till) ($DATE)") { (a, b) -> date(a)?.let { x -> date(b)?.let { y -> if (x <= y) Stretch(x, y) else null } } }
        each("since ($DATE)") { (a) -> date(a)?.takeIf { it <= today }?.let { Stretch(it, today) } }
        each("since ($MONTH)(?: (\\d{4}))?") { (m, y) -> month(m, y)?.let { Stretch(it.from, today) } }
        each("since yesterday") { Stretch(today - 1, today) }
        each("since ($WEEKDAY)") { (d) -> Stretch(last(weekday(d)), today) }
        each("(?:on )?(?:the )?($DATE)") { (a) -> date(a)?.let { Stretch(it, it) } }
        val before = "(?:in|during|of|last|this|from${if (differs) "|with|to|and|than|versus|vs|between" else ""}) "
        each("(?:$before)${if (differs) "?" else ""}($MONTH)(?: (\\d{4}))?") { (m, y) -> month(m, y) }
        each("(?:$before)${if (differs) "?" else ""}(20\\d\\d)") { (y) -> Stretch(LocalDate.of(y.toInt(), 1, 1).toEpochDay(), min(today, LocalDate.of(y.toInt(), 12, 31).toEpochDay())).takeIf { it.from <= it.to } }
        // Before "last week", because it holds one.
        each("the (week|month|year) before last") { (unit) -> before(whole(unit, 1)) }
        each("(?:over |within )?(?:the )?(?:last|past|previous) (\\d{1,4}|${NUMBERS.keys.joinToString("|")}) (day|night|week|month|year)s?") { (n, unit) -> rolling(NUMBERS[n] ?: n.toInt(), unit) }
        each("(?:over |within )?(?:the (?:last|past)|past) (week|month|year)") { (unit) -> rolling(1, unit) }
        each("(?:last|previous) (week|month|year)") { (unit) -> whole(unit, 1) }
        each("this (week|month|year)") { (unit) -> whole(unit, 0) }
        each("the day before yesterday") { Stretch(today - 2, today - 2) }
        // A night belongs to the day that it ended on.
        each("today|last night|yesterday night|this morning") { Stretch(today, today) }
        each("(?:on |last )?($WEEKDAY) night") { (d) -> last(weekday(d).minus(6)).let { Stretch(it, it) } }
        each("(?:on )?($WEEKDAY) nights") { (d) -> Stretch(0, 0, setOf(weekday(d).plus(1))) }
        each("yesterday") { Stretch(today - 1, today - 1) }
        each("(?:last|this|past) weekend") { last(DayOfWeek.SUNDAY).let { Stretch(it - 1, it) } }
        each("(?:on |at )?(?:the )?weekends?") { Stretch(0, 0, WEEKEND) }
        each("(?:on )?(?:weekdays|workdays|working days)") { Stretch(0, 0, DayOfWeek.entries.toSet() - WEEKEND) }
        each("(?:on )?($WEEKDAY)s|(?:every|on an?|each) ($WEEKDAY)") { (a, b) -> Stretch(0, 0, setOf(weekday(a.ifEmpty { b }))) }
        each("(?:on |last )?($WEEKDAY)") { (d) -> last(weekday(d)).let { Stretch(it, it) } }
        if (differs || Regex("\\bthan\\b").containsMatchIn(said.rest)) {
            relative("the (?:(\\d+) )?(day|week|month|year)s? before(?: that| it)?") { first, (n, unit) -> before(first, exactly = (n.toLongOrNull() ?: 1).coerceIn(1, 4_000) * UNITS.getValue(unit), whole = n.isEmpty() && unit in listOf("month", "year")) }
            each("these days|lately|recently|now") { Stretch(today - 6, today) }
            relative("(?:the )?(?:days|weeks|months|time) before(?: that| it| them)?|those(?: days| before)?|before(?: that)?|(?:the |my )?(?:usual|normal|usually|normally)(?: days)?") { first, _ -> before(first, Questions.WINDOW) }
        } else each("these days|lately|recently|nowadays") { Stretch(today - Questions.WINDOW + 1, today) }
        val sorted = found.sortedBy { it.first }.map { it.second }
        val first = sorted.firstOrNull()?.invoke(null)
        return sorted.mapIndexed { i, s -> if (i == 0) first!! else s(first) }
    }

    private fun date(text: String): Long? {
        try {
            if (text[0].isDigit() && '-' in text) return LocalDate.parse(text).toEpochDay()
            val parts = text.split(' ').filter { it != "of" }
            val month = parts.firstNotNullOf { MONTHS[it] }
            val numbers = parts.mapNotNull { p -> p.takeWhile { it.isDigit() }.toIntOrNull() }
            val year = numbers.getOrNull(1)
            // Without a year it is the last one that there was.
            return LocalDate.of(year ?: now.year, month, numbers[0]).let { if (year == null && it.isAfter(now)) LocalDate.of(now.year - 1, month, numbers[0]) else it }.toEpochDay()
        } catch (e: DateTimeParseException) {
            return null
        } catch (e: java.time.DateTimeException) {
            return null
        }
    }

    private fun month(name: String, year: String): Stretch? {
        val month = MONTHS.getValue(name)
        val first = LocalDate.of(year.toIntOrNull() ?: if (month > now.month) now.year - 1 else now.year, month, 1)
        return if (first.isAfter(now)) null else Stretch(first.toEpochDay(), min(today, first.plusMonths(1).toEpochDay() - 1))
    }

    private fun rolling(n: Int, unit: String) = Stretch(today - n.toLong().coerceIn(1, 4_000) * UNITS.getValue(unit) + 1, today)

    /** The week, the month or the year that lies [back] before this one. */
    private fun whole(unit: String, back: Long): Stretch {
        val (from, to) = when (unit) {
            "week" -> now.minusDays(now.dayOfWeek.value - 1L).minusWeeks(back).let { it to it.plusWeeks(1) }
            "month" -> now.withDayOfMonth(1).minusMonths(back).let { it to it.plusMonths(1) }
            else -> now.withDayOfYear(1).minusYears(back).let { it to it.plusYears(1) }
        }
        return Stretch(from.toEpochDay(), min(today, to.toEpochDay() - 1))
    }

    private fun last(day: DayOfWeek): Long = (1..7L).map { today - it }.first { Stretch.weekday(it) == day }

    companion object {
        /** What lies just before [some]: the month before a [whole] month, or else [exactly] so many days, or as many as it has and no fewer than [least]. */
        fun before(some: Stretch, least: Long = 1, exactly: Long? = null, whole: Boolean = true): Stretch {
            val from = LocalDate.ofEpochDay(some.from)
            val months = if (whole && from.dayOfMonth == 1) listOf(1L, 12L).firstOrNull { from.plusMonths(it).toEpochDay() - 1 == some.to } else null
            return Stretch(if (months != null) from.minusMonths(months).toEpochDay() else some.from - (exactly ?: max(least, some.to - some.from + 1)), some.from - 1)
        }

        private val MONTHS: Map<String, Month> = Month.entries.flatMap { m -> m.name.lowercase().let { listOf(it to m, it.take(3) to m) } }.toMap() + ("sept" to Month.SEPTEMBER)
        private val MONTH = MONTHS.keys.sortedByDescending { it.length }.joinToString("|", "(?:", ")")
        private val DATE = "\\d{4}-\\d\\d-\\d\\d|\\d{1,2}(?:st|nd|rd|th)? (?:of )?$MONTH(?: \\d{4})?|$MONTH \\d{1,2}(?:st|nd|rd|th)?(?: \\d{4})?"
        private val WEEKDAY = DayOfWeek.entries.joinToString("|", "(?:", ")") { it.name.lowercase() }
        private val WEEKEND = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)
        private val UNITS = mapOf("day" to 1L, "night" to 1L, "week" to 7L, "month" to 30L, "year" to 365L)
        private val NUMBERS = "one two three four five six seven eight nine ten".split(' ').withIndex().associate { (i, w) -> w to i + 1 }
        private fun weekday(name: String) = DayOfWeek.valueOf(name.uppercase())
    }
}

/** How easily chance alone would set two groups of days so far apart, by their ranks (Mann and Whitney). */
internal object Chance {
    fun of(one: List<Figure>, other: List<Figure>): Double {
        val all = (one.map { it to true } + other.map { it to false }).sortedBy { it.first.value }
        val n = all.size
        val ranks = HashMap<Figure, Double>()
        var ties = 0.0
        var i = 0
        while (i < n) {
            var j = i
            while (j < n && all[j].first.value == all[i].first.value) j++
            for (k in i until j) ranks[all[k].first] = (i + j + 1) / 2.0
            ties += (j - i).toDouble().let { it * it * it - it }
            i = j
        }
        val a = one.size.toDouble()
        val b = other.size.toDouble()
        val spread = a * b / 12 * (n + 1 - ties / (n * (n - 1.0)))
        if (spread <= 0) return 1.0
        val far = max(0.0, abs(one.sumOf { ranks.getValue(it) } - a * (n + 1) / 2) - 0.5) / sqrt(spread * memory(one, other, ranks))
        return 2 * tail(far)
    }

    /** A day is often like the one before it, so that ten days in a row tell less than ten days here and there. This is how many times more they scatter. */
    private fun memory(one: List<Figure>, other: List<Figure>, ranks: Map<Figure, Double>): Double {
        val left = HashMap<Long, Double>()
        var next = 0
        var product = 0.0
        for (side in listOf(one, other)) {
            val mean = side.map(ranks::getValue).average()
            val here = side.associate { it.day to ranks.getValue(it) - mean }
            for ((day, x) in here) here[day + 1]?.let { product += x * it; next++ }
            left += here
        }
        val square = left.values.sumOf { it * it } / left.size
        if (next < 3 || square <= 0) return 1.0
        // Few days show less of it than there is, and don't show it well. So it is taken to be at the upper end of what it may be.
        val r = (product / next / square + (2.0 + sqrt(left.size.toDouble())) / left.size).coerceIn(0.0, 0.8)
        return (1 + r) / (1 - r)
    }

    /** The share of a bell curve beyond [z] (Abramowitz and Stegun 26.2.17). */
    private fun tail(z: Double): Double {
        val t = 1 / (1 + 0.2316419 * z)
        return exp(-z * z / 2) / sqrt(2 * Math.PI) * t * (0.319381530 + t * (-0.356563782 + t * (1.781477937 + t * (-1.821255978 + t * 1.330274429))))
    }
}
