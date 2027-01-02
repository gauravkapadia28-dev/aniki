package app.aniki.engine

import app.aniki.core.Json
import app.aniki.core.Kind as Form
import app.aniki.core.Streams
import app.aniki.engine.find.MARKS
import app.aniki.engine.six.Deriving
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

private const val MIN = 60_000L
private const val HOUR = 60 * MIN
private const val DAY = 24 * HOUR

/** Where a way gets its values from. */
enum class From { EPISODES, ENTRIES, SERIES, STEPS, TIES, WORKED, DERIVED }

/** What becomes of the values of a day. [BEGINS], [ENDS] and [MIDDLE], which lies halfway between them, are those of the longest and in hours after the midnight with which the date begins, so eleven in the evening before is -1. */
enum class Take { SUM, MEAN, MEDIAN, LOW, HIGH, SPREAD, COUNT, FIRST, LAST, LONGEST, BEGINS, ENDS, MIDDLE }

/** Which part of a day counts. The night of a day is the one that it began with. */
enum class During { DAY, NIGHT, AWAKE }

/** How it can be told that somebody was looking. Where several witnesses are named, one of them is enough. */
sealed interface Seen {
    /** The recorder's own source [source] was listening. */
    data class Source(val source: String) : Seen

    /** The phone's log of its screen, or the recorder's ear for it. */
    data object Phone : Seen

    /** Entries of [stream], each of which speaks for the [minutes] around it. */
    data class Entries(val stream: String, val minutes: Long) : Seen

    /** Episodes of these [kinds]: where somebody was is known as long as they stayed or went somewhere. */
    data class Episodes(val kinds: Set<Kind>) : Seen

    /** One value stands for the whole day, such as a weight. */
    data object Value : Seen
}

/** One way to get at a measure. [least] is the share of the day that has to be seen, and [times] turns the values into the unit of the measure. */
class Way(
    val id: String, val title: String, val from: From, val take: Take, val seen: List<Seen>, val least: Double,
    val stream: String? = null, val kind: Kind? = null, val tie: Tie? = null, val field: String? = null, val role: String? = null,
    val where: Map<String, String> = emptyMap(), /** An entry that fits all of it is left out. */ val unless: Map<String, String> = emptyMap(), val during: During = During.DAY, val times: Double = 1.0, /** What it is when somebody looked and there was nothing. */ val none: Double? = null,
    /** For [From.WORKED]: the name of the working, and the working itself. */ val by: String? = null, val working: Reading? = null,
    /** For [From.DERIVED], whose name is in [by] as well, and the measures and rows that it reads. */ val deriving: Deriving? = null, val of: List<String> = emptyList(),
    /** Whether only the version with what is entered has this way. */ val guna: Boolean = false,
) {
    /** The streams it rests on, apart from the recorder's word on when it was listening. */
    val reads: Set<String> = when (from) {
        From.EPISODES -> Chronicle.USES.getValue(checkNotNull(kind))
        From.TIES -> Chronicle.TIES.getValue(checkNotNull(tie))
        From.STEPS -> setOf("phone.steps")
        From.WORKED -> checkNotNull(working).streams.filterNotTo(HashSet()) { it.startsWith(Gathers.ROWS) }
        // It rests on other measures, and not on streams of its own.
        From.DERIVED -> emptySet()
        else -> setOf(checkNotNull(stream))
    } + seen.flatMap { s ->
        when (s) {
            is Seen.Entries -> setOf(s.stream)
            is Seen.Phone -> setOf("phone.apps", "phone.screen")
            is Seen.Episodes -> s.kinds.flatMap { Chronicle.USES.getValue(it) }
            else -> emptySet()
        }
    }

    /** The same for the version with what is entered only. */
    fun forGuna() = Way(id, title, from, take, seen, least, stream, kind, tie, field, role, where, unless, during, times, none, by, working, deriving, of, guna = true)

    /** Whether it tells of something that is entered, so that it can't tell the version alone anything. */
    val entered get() = guna || stream?.let(Streams::entered) == true || working?.streams?.any { it.startsWith(Streams.GUNA) } == true
}

/**
 * Something that has a number for each day (E4). [ways] are its sources, the one that is trusted most first. [words] are what somebody might call it.
 * Measures of one [family] rest partly on the same readings (E10). [high] and [low] are what a day with much or little of it is called (S9).
 */
class Measure(
    val id: String, val title: String, val unit: String, val ways: List<Way>, val words: List<String> = emptyList(),
    val family: String = id, val high: String = "", val low: String = "",
    /** Whether the open search looks at it. */ val search: Boolean = true,
    /** Whether only the version with what is entered knows it. */ val guna: Boolean = false,
    /** The ideas it works out, as numbers with a space between them (E37). */
    val idea: String? = null, /** Where its entry stands, one of [Register.CHAPTERS]. */ val chapter: String = "",
) {
    /** Whether it is made of other numbers once they are there, and not with the chapters. */
    val derived get() = ways.any { it.from == From.DERIVED }
    fun way(id: String?) = ways.firstOrNull { it.id == id }
}

/** What has to be known of a figure before it is compared with another (E20). */
enum class Mark {
    /** Less of the day was seen than a full day has. */
    THIN,

    /** The recorder was sparing the battery. */
    SPARING,

    /** The day isn't over. */
    OPEN,
}

/**
 * A measure on the day of the date [day]. [way] is the one it comes from, and [share] how much of the day that one saw.
 * [value] is null when no way saw enough; [seen] has the share of each, so that it can be told why.
 * [sure] is how likely it is that what it comes from happened at all, so that whatever rests on it can take over the doubt (E24).
 * [rests] lists what that is, by name, and how sure each is.
 */
class Figure(
    val measure: String, val day: Long, val value: Double?, val way: String?, val share: Double, val seen: Map<String, Double>, val marks: Set<Mark> = emptySet(), val sure: Double = 1.0, val rests: Map<String, Double> = emptyMap(),
) {
    /** Whether it counts among the days that a method needs. */
    val valid get() = value != null && Mark.OPEN !in marks

    /** Whether both were recorded alike. Only such days may be compared (E20). */
    fun alike(other: Figure) = way == other.way && Mark.THIN in marks == Mark.THIN in other.marks && Mark.SPARING in marks == Mark.SPARING in other.marks

    override fun toString() = "$measure $day $value $way $share $seen ${marks.sorted()} $sure"
}

/** How far a measure had come on the day of the date [day] at each of the [MARKS], in hours after the day began. */
class Part(val measure: String, val day: Long, val values: DoubleArray)

/** Works out the figures of some days. They follow from the same entries as the chapter around them, and are written with it (E1). */
class Figures(
    private val book: Book, private val zones: Zones, private val looks: Looks, sleeps: List<Episode>, others: List<Episode>, private val roles: Map<Int, Pair<Role, Double>>, private val bonds: List<Bond>,
    private val span: Span, wrong: Wrong, /** The days of the chapter, and [now], for what gathers rows. */ private val chapter: List<Day> = emptyList(), private val now: Long = Long.MAX_VALUE,
    private val gathers: Gathers = Gathers.NONE, private val people: Heard? = null, /** The last row of a gathering before [span]. */ private val earlier: (String) -> Row? = { null },
) {
    private class Drop(val from: Long, val to: Long, val value: Double, val sure: Double = 1.0, /** Set for what was told of a whole date. */ val date: Long? = null, val rests: Map<String, Double> = emptyMap())

    private val slept = sleeps
    private val sleeps = sleeps.filterNot(wrong::holds)

    /** A plan that was called off stands in the calendar still. What probably didn't happen isn't counted. */
    private val episodes = others.filter { it.certainty >= 0.5 && !wrong.holds(it) }

    /**
     * Sleeps, stays and what a place is to somebody, each as sure as it is by itself, and every stay at such a place as
     * sure as both together. "Place N is home" rests on nothing: it holds by most nights and not by all of them.
     */
    private val judged = Witnesses.judge(
        (this.sleeps + episodes.filter { it.kind == Kind.STAY }).map { Inference(name(it), it.certainty, 0.0) } +
            roles.map { (place, role) -> Inference("${role.first} $place", role.second, 0.0) } +
            episodes.mapNotNull { e -> role(e)?.let { Inference("${name(e)} $it", 1.0, 0.0, listOf(name(e), it)) } },
    )
    private val pages = HashMap<String, List<Page>>()
    private val drops = HashMap<Way, List<Drop>>()
    private val views = HashMap<Seen, List<Span>>()
    private val together = HashMap<Way, List<Span>>()
    private val steps by lazy { Steps.of(book, span.from, span.to) }
    private val around by lazy {
        val wide by lazy { Days.of(slept, zones, span.from, span.to) }
        Around(book, span, zones, looks, this.sleeps, episodes, roles, ::standing, Chaptered(chapter, { wide }, now, gathers, people, ::night, { date(it.entry.stream, it) }, { steps }, earlier))
    }
    private val broke = LinkedHashMap<String, String>()

    /** What couldn't be worked out, one sentence for each working that failed, however many days it failed on. */
    val trouble: List<String> get() = broke.values + around.trouble.map { "Aniki couldn't gather “${Rows.title(it)}” for some days." }

    /** The rows of everything that is asked for, on the days of the chapter. */
    fun rows(): List<Packed> = gathers.asked.sorted().flatMap(around::packed)

    /** Where the recorder went slowly. Before its first word on that it is taken to have gone at full speed. */
    private val sparing: List<Span> by lazy {
        val said = pages("recorder.pace")
        said.mapIndexedNotNull { i, page -> if (page.text("pace") == "full") null else Span(page.t0, said.getOrNull(i + 1)?.t0 ?: span.to) }
    }

    /**
     * When somebody listened for where the phone was. A stay reaches across a night without the recorder. But where nobody
     * listened for days it only says that people mostly are somewhere, and no trip in such a time isn't "no trip".
     */
    private val heard by lazy { listOf("places", "network").flatMap { book.listening(it, span.from, span.to) }.merged(SILENT) }

    /** The course of each of [dates], out of what the figures are made of. */
    fun hours(dates: LongRange): List<Hours> =
        Hours.of(dates, zones, ::standing, steps, looks, sleeps, episodes.filter { it.kind == Kind.SESSION })

    /**
     * All of [measures] on all of [days]. The last day is still open when it ends [now]. A day that nobody saw is blank,
     * but where a measure was never seen at all there is nothing to say about it.
     */
    fun of(measures: List<Measure>, days: List<Day>, now: Long): List<Figure> =
        measures.filterNot { it.derived }.flatMap { m -> days.map { one(m, it, open = it.to >= now, now) }.takeIf { some -> some.any { it.seen.isNotEmpty() } }.orEmpty() }

    /**
     * For each finished day of the measures that add up over a day, what each was at the [MARKS]. A day is left out unless the
     * whole has a value and each part has one from the same way, or the parts would tell of another source than the whole.
     */
    fun parts(measures: List<Measure>, days: List<Day>, now: Long): List<Part> = measures.filter { it.id in PARTED }.flatMap { m ->
        days.filter { it.to < now }.mapNotNull { day ->
            val whole = one(m, day, open = false, now)
            if (!whole.valid) return@mapNotNull null
            val values = DoubleArray(MARKS.size)
            for ((i, hours) in MARKS.withIndex()) {
                val part = one(m, Day(day.number, day.from, min(day.to, day.from + hours * HOUR), day.woke), open = false, now)
                if (part.way != whole.way) return@mapNotNull null
                values[i] = min(part.value!!, whole.value!!)
            }
            Part(m.id, day.number, values)
        }
    }

    private fun one(measure: Measure, day: Day, open: Boolean, now: Long): Figure {
        val night = night(day)
        val seen = LinkedHashMap<String, Double>()
        var used: Way? = null
        var value: Double? = null
        var sure = 1.0
        var rests = emptyMap<String, Double>()
        for (way in measure.ways) {
            // As long as nobody knows where home is, nobody knows either that somebody wasn't there.
            if (way.role != null && roles.values.none { it.first.name.lowercase() == way.role }) continue
            val window = window(way, day, night) ?: continue
            if (window.length <= 0) continue
            val worked = if (way.from == From.WORKED) work(measure, way, day, now) ?: continue else null
            val some = if (worked == null) drops(way, day, night, window) else emptyList()
            val share = if (worked == null) share(way, window, some.isNotEmpty()) else min(worked.share, share(way, window, true))
            if (share <= 0) continue
            seen[way.id] = share
            if (used != null || share < way.least) continue
            value = (if (worked != null) worked.value else take(way, day, some) ?: way.none)?.times(way.times) ?: continue
            used = way
            if (worked != null) {
                sure = worked.sure
            } else if (some.isNotEmpty()) {
                sure = some.map { it.sure }.average()
                rests = some.flatMap { it.rests.entries }.associate { it.key to it.value }
            }
        }
        // What was read during a night also rests on there having been one. A sleep has that doubt already.
        if (used?.during == During.NIGHT && used.kind != Kind.SLEEP) {
            val slept = name(checkNotNull(night))
            val holds = judged.getValue(slept).sure
            sure *= holds
            rests = rests + (slept to holds)
        }
        val share = used?.let { seen[it.id] } ?: 0.0
        val marks = HashSet<Mark>()
        // The night that a day began with is over, even while the day isn't.
        if (open && used?.during != During.NIGHT) marks += Mark.OPEN
        if (used != null) {
            if (share < FULL) marks += Mark.THIN
            val window = checkNotNull(window(used, day, night))
            if (used.seen.any { it is Seen.Source } && sparing.sumOf { it.shared(window) } > window.length / 4) marks += Mark.SPARING
        }
        return Figure(measure.id, day.number, value, used?.id, share, seen, marks, sure, rests)
    }

    /** The night that [day] began with. */
    private fun night(day: Day): Episode? = sleeps.filter { it.length >= 3 * HOUR && it.certainty >= 0.5 && it.to >= day.from - HOUR && it.to < day.to }.minByOrNull { it.to }

    /** What the working of [way] makes of [day]. A day that it still needs isn't over yet makes a gap, and so does a working that fails (E18). */
    private fun work(measure: Measure, way: Way, day: Day, now: Long): Amount? {
        val reading = checkNotNull(way.working)
        if (reading.after > 0 && day.to + reading.after * DAY >= now) return null
        return try {
            reading.of.of(around.day(day, reading))?.takeIf { it.value.isFinite() && it.share > 0 && it.sure >= 0 }?.let { Amount(it.value, min(it.share, 1.0), min(it.sure, 1.0)) }
        } catch (e: Throwable) {
            if (e is OutOfMemoryError) throw e
            broke.getOrPut(checkNotNull(way.by)) { "Aniki couldn't work out the number “${measure.title}” for some days." }
            null
        }
    }

    private fun window(way: Way, day: Day, night: Episode?): Span? = when (way.during) {
        During.NIGHT -> night?.let { Span(it.from, it.to) }
        During.AWAKE -> Span(day.from, sleeps.filter { it.length >= 3 * HOUR && it.to >= day.to && it.from < day.to }.minByOrNull { it.from }?.from ?: day.to)
        // The night before belongs to a day, so what is said of its sleeps begins there.
        During.DAY -> Span(if (way.kind == Kind.SLEEP) min(night?.from ?: day.from, day.from) else day.from, day.to)
    }

    // What there is to count

    private fun drops(way: Way, day: Day, night: Episode?, window: Span): List<Drop> = when (way.from) {
        // One value a day has no hour that would say more than its date.
        From.TIES -> if (way.field == REPLY) bonds.filter { it.tie == way.tie }.flatMap { it.replies }.filter { it.to >= day.from && it.to < day.to }.map { Drop(it.from, it.to, it.length / MIN.toDouble()) }
        else bonds.filter { it.tie == way.tie }.mapNotNull { b -> b.days.firstOrNull { it.day == day.number }?.takeIf { it.often > 0 || it.long > 0 } }
            .map { Drop(it.from, it.to, if (way.field == "hours") it.long / HOUR.toDouble() else it.often.toDouble()) }
        From.STEPS -> steps.count(window.from, window.to)?.let { listOf(Drop(window.from, window.to, it)) }.orEmpty()
        From.EPISODES -> episodes(way, day, night, window)
        From.WORKED, From.DERIVED -> emptyList()
        else -> drops.getOrPut(way) { (if (way.from == From.SERIES) samples(way) else fields(way)).sortedBy { it.from } }.let { all ->
            // What is told of a date belongs to the day of that date, whenever somebody woke.
            if (all.any { it.date != null }) return all.filter { if (it.date != null) it.date == day.number else it.from >= window.from && it.from < window.to }
            val first = all.binarySearch { if (it.from < window.from) -1 else 1 }.let { -it - 1 }
            all.subList(first, all.size).takeWhile { it.from < window.to }
        }
    }

    private fun episodes(way: Way, day: Day, night: Episode?, window: Span): List<Drop> {
        val meant = (if (way.kind == Kind.SLEEP) sleeps else episodes).filter { e ->
            e.kind == way.kind && way.takes { if (it == "what") e.what else e.detail[it] } && (way.role == null || role(e)?.substringBefore(' ')?.lowercase() == way.role)
        }
        // A sleep belongs to the day on which it ends, and anything else to the one in which it begins, unless its length can be shared out.
        val own = when {
            way.kind == Kind.SLEEP -> meant.filter { if (way.during == During.NIGHT) it == night else it == night || it.to >= day.from && it.to < day.to }
            way.field == null && way.take in SHARED -> return meant.map { it to Span(it.from, it.to) }.filter { (_, s) -> s.touches(window) }.map { (e, s) -> drop(way, e, max(s.from, window.from), min(s.to, window.to), s.shared(window) / HOUR.toDouble()) }
            else -> meant.filter { it.from >= window.from && it.from < window.to }
        }
        return own.mapNotNull { e -> (if (way.field == null) e.length / HOUR.toDouble() else number(e.detail[way.field]))?.let { drop(way, e, e.from, e.to, it) } }
    }

    /** Where a way asks for home or work, it also has to be right about what the place is. What isn't a sleep or a stay keeps its own certainty. */
    private fun drop(way: Way, e: Episode, from: Long, to: Long, value: Double): Drop {
        val id = if (way.role == null) name(e) else "${name(e)} ${role(e)}"
        val one = judged[id] ?: return Drop(from, to, value, e.certainty)
        return Drop(from, to, value, one.sure, rests = one.rests.ifEmpty { mapOf(id to one.sure) })
    }

    private fun name(e: Episode) = "${e.kind} ${e.from}"

    /** The name of what the place of a stay is, such as that it is home, or null for any other. */
    private fun role(e: Episode): String? = if (e.kind != Kind.STAY) null else e.what?.toIntOrNull()?.let { place -> roles[place]?.let { "${it.first} $place" } }

    private fun samples(way: Way): List<Drop> {
        val column = Streams[checkNotNull(way.stream)].columns.indexOfFirst { it.name == way.field }
        return pages(way.stream).flatMap { page -> page.series.run { (0 until size).mapNotNull { i -> channels[column][i].takeIf { it.isFinite() }?.let { Drop(times[i], times[i], it) } } } }
    }

    private fun fields(way: Way): List<Drop> {
        val stream = checkNotNull(way.stream)
        val told = ArrayList<Pair<String, Drop>>()
        for (page in last(stream)) {
            if (page.yes("withdrawn") == true || !way.takes { field(page, it) }) continue
            // What sums up several days says nothing of any one of them.
            if (page.text("precision") == SUMMARY && page.t1 - page.t0 >= ONE_DATE) continue
            val by = page.text("app").orEmpty()
            val date = date(stream, page)
            val inside = way.field?.let { inside(page, it) }
            if (inside != null) told += inside.map { by to it } else when (val said = way.field?.let { field(page, it) }) {
                null -> if (way.field == null) told += by to Drop(page.t0, page.t1, (page.t1 - page.t0) / HOUR.toDouble(), date = date)
                is List<*> -> for (row in said) if (row is List<*>) number(row.getOrNull(1))?.let { v -> (page.t0 + (row[0] as Number).toLong()).let { t -> told += by to Drop(t, t, v) } }
                else -> number(said)?.let { told += by to Drop(page.t0, page.t1, it, date = date) }
            }
        }
        // Several apps can write the same steps. On each date the one with the most to say is heard, and only that one.
        if (!stream.startsWith(Streams.HEALTH)) return told.map { it.second }
        return told.groupBy { zones.day(it.second.from) }.values.flatMap { some ->
            val by = some.groupBy({ it.first }, { it.second }).entries.sortedBy { it.key }.maxByOrNull { it.value.size }!!.key
            some.filter { it.first == by }.map { it.second }
        }
    }

    /** What stands in a file that Samsung keeps beside a row, such as `binning_data.rmssd`: a value for each moment. Null when [name] means nothing of that kind. */
    private fun inside(page: Page, name: String): List<Drop>? {
        val file = (page.said["detail"] as? Map<*, *>)?.get(name.substringBefore('.', "")) as? String ?: return null
        val rows = runCatching { Json.read(file) as? List<*> }.getOrNull().orEmpty()
        return rows.mapNotNull { row ->
            val t = ((row as? Map<*, *>)?.get("start_time") as? Number)?.toLong() ?: return@mapNotNull null
            number(row[name.substringAfter('.')])?.let { Drop(t, t, it) }
        }
    }

    /**
     * The date that an entry belongs to, whatever hour it has, or null where its hour decides. That is so for a sleep that
     * was entered, which belongs to the date on which it ends, and for what goes from one midnight to the next, as the
     * weather does and Samsung's sums of a day. What was entered for one date in Guna may begin later than midnight.
     */
    private fun date(stream: String, page: Page): Long? {
        val zone = page.entry.zone * MIN
        if (stream == ENTERED_SLEEP) return Math.floorDiv(page.t1 + zone, DAY)
        val local = page.t0 + zone
        // Where the clocks are moved at midnight, a date can begin an hour late. Its middle is on it all the same.
        if (page.text("precision") == SUMMARY) return Math.floorDiv(local + DAY / 2, DAY)
        val whole = page.t1 - page.t0 in 22 * HOUR..26 * HOUR
        val entered = stream.startsWith(Streams.GUNA) && page.text("precision") == "part_of_day"
        return if (whole && (entered || Math.floorMod(local, DAY) == 0L)) Math.floorDiv(local, DAY) else null
    }

    /** The last versions without what was taken back. A series has no fields that could say so. */
    private fun standing(stream: String) = if (Streams.find(stream)?.kind == Form.SERIES) last(stream) else last(stream).filter { it.yes("withdrawn") != true }

    /** Of everything that was stored in several versions, the last one. */
    private fun last(stream: String): List<Page> {
        val all = pages(stream)
        if (VERSIONED.none(stream::startsWith)) return all
        return all.sortedBy { it.id }.associateBy { it.entry.key?.substringBefore('@') ?: "${it.id}" }.values.toList()
    }

    /** Whether an entry, whose fields [said] gives, is one that [Way.where] and [Way.unless] let through. */
    private fun Way.takes(said: (String) -> Any?): Boolean {
        // A `where` can ask for "null", a field that isn't there. Nothing is left out for what it doesn't say.
        return where.all { (name, value) -> "${said(name)}" == value } && (unless.isEmpty() || !unless.all { (name, value) -> said(name)?.toString() == value })
    }

    /** A field by its name. Samsung's tables put their own name before some of their columns, and Guna has an envelope around what was entered. */
    private fun field(page: Page, name: String): Any? {
        page.said[name]?.let { return it }
        (page.said["payload"] as? Map<*, *>)?.get(name)?.let { return it }
        val columns = page.said["columns"] as? Map<*, *> ?: return null
        return columns[name] ?: columns.entries.firstOrNull { "${it.key}".substringAfterLast('.') == name }?.value
    }

    private fun number(value: Any?): Double? = when (value) {
        is Number -> value.toDouble()
        is String -> value.toDoubleOrNull()
        else -> null
    }?.takeIf { it.isFinite() }

    private fun pages(stream: String) = pages.getOrPut(stream) { book.read(stream, span.from, span.to).filter { it.t0 >= span.from - DAY } }

    // How much of it was seen

    private fun share(way: Way, window: Span, any: Boolean): Double {
        if (Seen.Value in way.seen && any) return 1.0
        // Put together once for each way: it is asked for every day, and again for every part of a day.
        val seen = together.getOrPut(way) { way.seen.flatMap { s -> if (s is Seen.Value) emptyList() else views.getOrPut(s) { view(s) } }.merged() }
        return min(1.0, seen.sumOf { it.shared(window) } / window.length.toDouble())
    }

    private fun view(seen: Seen): List<Span> = when (seen) {
        is Seen.Source -> book.listening(seen.source, span.from, span.to)
        is Seen.Phone -> looks.known
        is Seen.Episodes -> (sleeps + episodes).filter { it.kind in seen.kinds }.map { Span(it.from, it.to) }.merged().let { all ->
            if (Kind.STAY in seen.kinds) all.flatMap { one -> heard.filter(one::touches).map { Span(max(it.from, one.from), min(it.to, one.to)) } } else all
        }
        is Seen.Entries -> pages(seen.stream).flatMap { page ->
            val around = seen.minutes * MIN / 2
            val rows = if (Streams.find(seen.stream)?.kind == Form.SERIES) page.series.times.toList() else page.rows("samples").map { page.t0 + (it[0] as Number).toLong() }
            if (rows.isEmpty()) listOf(Span(page.t0 - around, page.t1 + around)) else rows.map { Span(it - around, it + around) }
        }.merged()
        is Seen.Value -> emptyList()
    }

    private fun take(way: Way, day: Day, some: List<Drop>): Double? {
        if (way.take == Take.COUNT) return if (some.isEmpty()) null else some.size.toDouble()
        if (some.isEmpty()) return null
        val values = some.map { it.value }
        return when (way.take) {
            Take.SUM -> values.sum()
            Take.MEAN -> values.average()
            Take.MEDIAN -> values.median()
            Take.LOW -> values.min()
            Take.HIGH -> values.max()
            Take.SPREAD -> if (values.size < 2) null else values.average().let { mean -> sqrt(values.sumOf { (it - mean) * (it - mean) } / (values.size - 1)) }
            Take.FIRST -> values.first()
            Take.LAST -> values.last()
            Take.LONGEST -> values.max()
            Take.BEGINS -> hours(some.maxBy { it.to - it.from }.from, day)
            Take.ENDS -> hours(some.maxBy { it.to - it.from }.to, day)
            Take.MIDDLE -> hours(some.maxBy { it.to - it.from }.let { (it.from + it.to) / 2 }, day)
            Take.COUNT -> null
        }
    }

    /** By the clock on the wall, from the midnight with which the date of [day] began. */
    private fun hours(t: Long, day: Day) = (t + zones.at(t) * MIN - day.number * DAY) / HOUR.toDouble()

    companion object {
        /** A day of which more than this was seen is a full one. */
        const val FULL = 0.8

        /** Where nobody listened for longer than this, nobody knows where the phone was. */
        private const val SILENT = 12 * HOUR

        /** The field of a way through ties that has the minutes until each reply, on the day of the reply. */
        private const val REPLY = "reply_minutes"

        /** The measures that add up over a day and know the hour of what they count. */
        private val PARTED = setOf("steps", "screen_hours", "pickups", "notifications", "messages", "home_hours", "work_hours", "walk_hours")

        private const val ENTERED_SLEEP = "${Streams.GUNA}sleep"

        /** The precision of an entry that stands for whole days. */
        private const val SUMMARY = "day_span"

        /** A summary shorter than this is of one date, though the clocks may have been moved on it. */
        private const val ONE_DATE = 36 * HOUR

        private val SHARED = setOf(Take.SUM, Take.LONGEST)
        private val VERSIONED = listOf(Streams.HEALTH, "samsung.", Streams.GUNA)

        /** The days of [all] from which on something was recorded in another way than before (E20). */
        fun breaks(all: List<Figure>): List<Long> = all.filter { it.valid }.zipWithNext().filter { (a, b) -> !a.alike(b) }.map { it.second.day }
    }
}

/** The middle one, or the mean of the two in the middle. */
fun List<Double>.median(): Double = sorted().let { s -> if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2 }
