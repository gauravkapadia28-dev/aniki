package app.aniki.engine

import app.aniki.core.Doors
import app.aniki.core.Json
import app.aniki.core.Kind as Form
import app.aniki.core.Streams
import app.aniki.engine.six.Pieces
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.zip.Deflater
import java.util.zip.Inflater

private const val HOUR = 3_600_000L
private const val DAY = 24 * HOUR

/**
 * One thing that was read, at its moment. [fields] are its numbers, a yes being 1, and [words] the few that are fixed, such
 * as the name of an app's package. What it doesn't know it doesn't have.
 *
 * Nothing in it was ever typed, and nobody is named. A person is the number that [Bond.number] gives, and any other name is
 * a [numberOf].
 */
class Row(val at: Long, val fields: Map<String, Double> = emptyMap(), val words: Map<String, String> = emptyMap()) {
    override fun toString() = "$at $fields $words"
}

/**
 * Takes the rows of a day out of what was read. [streams] and the days [before] and [after] are those that it may look at,
 * as in a [Reading]. `rows:uses` among the streams is another gathering, and its streams count as this one's.
 *
 * It tells of what began on the day. One of the streams [seen] has to have been listened to for half of it.
 */
class Gathering(val streams: Set<String>, val before: Int = 0, val after: Int = 0, val seen: Set<String> = streams, val of: (WorkingDay) -> List<Row>) {
    init {
        require(before in 0..Reading.MOST && after in 0..Reading.MOST) { "a gathering looks ${Reading.MOST} days either way at most" }
        require(streams.containsAll(seen)) { "it is seen by a stream that it doesn't name" }
    }

    /** What one entry alone gives, where that is how it goes. Such an entry can say what held for months after it. */
    var each: ((WorkingDay, Page) -> List<Row>)? = null
        private set

    companion object {
        /** One that takes the entries of a [stream] one by one. */
        fun each(stream: String, before: Int = 0, after: Int = 0, one: (WorkingDay, Page) -> List<Row>) = Gathering(setOf(stream), before, after) { day ->
            val series = Streams.find(stream)?.kind == Form.SERIES
            // A series is stored in pieces that don't end with a day.
            if (series) day.pages(stream, day.span.from, day.span.to).flatMap { one(day, it) }.filter { it.at >= day.span.from && it.at < day.span.to }
            else day.pages(stream, day.span.from - before * DAY, day.span.to + after * DAY).filter(day::tells).flatMap { one(day, it) }
        }.also { it.each = one }
    }
}

/** A time with a beginning and, unless it still runs, an end. */
class Spell(val begin: Long, val end: Long?, val more: Map<String, Double> = emptyMap())

/** Something written, or the name of something played. It is read while somebody asks for it, and nothing keeps it. */
class Text(val at: Long, val words: String, val own: Boolean)

/** An app as the phone lists it. [category] is Android's, in a word. [installed] is when it came, and [updates] when it changed. */
class App(val category: String?, val installed: Long, val updates: List<Long>)

/** Stands for a name where the name itself may not stand: the first six bytes of its print, whatever its capitals. */
fun numberOf(name: String): Double =
    MessageDigest.getInstance("SHA-256").digest(name.lowercase().toByteArray()).take(6).fold(0L) { all, b -> (all shl 8) or (b.toLong() and 0xff) }.toDouble()

/** The rows of one date, put up small. [whole] says that the day is over and that somebody was listening for enough of it. */
class Packed(val name: String, val day: Long, val whole: Boolean, val says: ByteArray) {
    val rows: List<Row> get() = RowCodec.read(says)
}

/** What there is on some [dates], where [of] works out each one only when somebody asks for it. */
internal class Dated<T : Any>(dates: Collection<Long>, private val of: (Long) -> T) : AbstractMap<Long, T>() {
    private val own = java.util.TreeSet(dates)
    override val size get() = own.size
    override val keys: Set<Long> get() = own
    override fun containsKey(key: Long) = key in own
    override fun get(key: Long) = if (key in own) of(key) else null
    override val entries: Set<Map.Entry<Long, T>> = object : AbstractSet<Map.Entry<Long, T>>() {
        override val size get() = own.size
        override fun iterator() = own.asSequence().map { java.util.AbstractMap.SimpleImmutableEntry(it, of(it)) }.iterator()
    }
}

/**
 * All that is kept of one gathering, by its dates. In five years there are hundreds of thousands of rows, so each date is
 * only unpacked when it is asked for. [people] says which number somebody has now whose number in the rows is an older one.
 */
class RowBook(some: List<Packed>, private val people: Map<Double, Double> = emptyMap()) {
    private val all = java.util.TreeMap<Long, Packed>().apply { for (p in some) put(p.day, p) }

    private fun rows(p: Packed): List<Row> = p.rows.let { rows ->
        if (people.isEmpty()) rows else rows.map { row -> row.fields[PERSON]?.let(people::get)?.let { Row(row.at, row.fields + (PERSON to it), row.words) } ?: row }
    }

    /** The dates on which somebody was listening, with what there was. A date that isn't there is unknown. */
    val byDate: Map<Long, List<Row>> = dates { it.whole }

    /** Every date that has rows, also today and those of which too little is known to say that this was all. */
    val every: Map<Long, List<Row>> = dates { true }

    private fun dates(which: (Packed) -> Boolean): Map<Long, List<Row>> = Dated(all.filterValues(which).keys) { rows(all.getValue(it)) }

    /** The dates that have any rows, and the one that was opened last. Whoever asks for a state asks for many, one after another. */
    private val full by lazy { java.util.TreeMap(all.filterValues { it.says.size > RowCodec.EMPTY }) }
    private var open: Pair<Long, List<Row>>? = null

    /** The last row at [at] or before it. */
    fun at(at: Long): Row? {
        // A day can begin on the date before the one that it is named after, and last into the one after it.
        for ((day, p) in full.headMap(Math.floorDiv(at, DAY) + 2, true).descendingMap()) {
            val rows = open?.takeIf { it.first == day }?.second ?: rows(p).also { open = day to it }
            rows.lastOrNull { it.at <= at }?.let { return it }
        }
        return null
    }

    companion object {
        const val PERSON = "person"
        val NOTHING = RowBook(emptyList())
    }
}

/** Writes rows small and exactly: a table with one column for each field, whole numbers and those with few decimals as differences. */
internal object RowCodec {
    /** How much no rows at all take. */
    val EMPTY by lazy { write(emptyList()).size }

    fun write(rows: List<Row>): ByteArray {
        val out = ByteArrayOutputStream()
        out.number(rows.size.toLong())
        var last = 0L
        for (row in rows) {
            out.number(row.at - last)
            last = row.at
        }
        val fields = rows.flatMapTo(java.util.TreeSet()) { it.fields.keys }
        out.number(fields.size.toLong())
        for (name in fields) {
            out.text(name)
            val some = rows.map { it.fields[name] }
            out.which(some)
            val values = some.filterNotNull()
            val scale = SCALES.firstOrNull { s -> values.all { whole(it, s) } }
            out.number((scale ?: 0).toLong())
            if (scale == null) for (v in values) java.lang.Double.doubleToRawLongBits(v).let { bits -> for (i in 0 until 8) out.write((bits shr (8 * i)).toInt()) }
            else values.fold(0L) { before, v -> Math.rint(v * scale).toLong().also { out.number(it - before) } }
        }
        val words = rows.flatMapTo(java.util.TreeSet()) { it.words.keys }
        out.number(words.size.toLong())
        for (name in words) {
            out.text(name)
            val some = rows.map { it.words[name] }
            out.which(some)
            val used = some.filterNotNull().distinct()
            out.number(used.size.toLong())
            for (word in used) out.text(word)
            some.filterNotNull().forEach { out.number(used.indexOf(it).toLong()) }
        }
        val deflater = Deflater(Deflater.BEST_COMPRESSION, true)
        try {
            deflater.setInput(out.toByteArray())
            deflater.finish()
            val small = ByteArrayOutputStream()
            val some = ByteArray(4_096)
            while (!deflater.finished()) small.write(some, 0, deflater.deflate(some))
            return small.toByteArray()
        } finally {
            deflater.end()
        }
    }

    fun read(says: ByteArray): List<Row> {
        val inflater = Inflater(true)
        val whole = ByteArrayOutputStream()
        try {
            // Without a header it wants one more byte than there is.
            inflater.setInput(says + 0)
            val some = ByteArray(8_192)
            while (!inflater.finished()) {
                val n = inflater.inflate(some)
                check(n > 0 || inflater.finished()) { "rows that can't be read" }
                whole.write(some, 0, n)
            }
        } finally {
            inflater.end()
        }
        return Reader(whole.toByteArray()).run {
            val size = number().toInt()
            var last = 0L
            val at = LongArray(size) { last += number(); last }
            val fields = Array(size) { LinkedHashMap<String, Double>() }
            repeat(number().toInt()) {
                val name = text()
                val there = which(size)
                val scale = number().toInt()
                var before = 0L
                for (i in 0 until size) if (there[i]) fields[i][name] = if (scale == 0) raw() else { before += number(); before / scale.toDouble() }
            }
            val words = Array(size) { LinkedHashMap<String, String>() }
            repeat(number().toInt()) {
                val name = text()
                val there = which(size)
                val used = List(number().toInt()) { text() }
                for (i in 0 until size) if (there[i]) words[i][name] = used[number().toInt()]
            }
            List(size) { Row(at[it], fields[it], words[it]) }
        }
    }

    private val SCALES = listOf(1, 10, 100, 1_000)

    /** Whether [v] comes back as it was when it is kept as a whole number of parts. */
    private fun whole(v: Double, scale: Int): Boolean {
        val n = Math.rint(v * scale)
        return kotlin.math.abs(n) < 1e15 && (n / scale).compareTo(v) == 0
    }

    private fun ByteArrayOutputStream.number(n: Long) {
        var rest = (n shl 1) xor (n shr 63)
        while (rest and 0x7f.inv() != 0L) {
            write((rest.toInt() and 0x7f) or 0x80)
            rest = rest ushr 7
        }
        write(rest.toInt())
    }

    private fun ByteArrayOutputStream.text(text: String) = text.toByteArray().let {
        number(it.size.toLong())
        write(it, 0, it.size)
    }

    private fun ByteArrayOutputStream.which(some: List<Any?>) = some.chunked(8).forEach { eight -> write(eight.withIndex().sumOf { (i, v) -> if (v != null) 1 shl i else 0 }) }

    private class Reader(private val all: ByteArray) {
        private var i = 0

        fun number(): Long {
            var n = 0L
            var shift = 0
            while (true) {
                val b = all[i++].toLong()
                n = n or ((b and 0x7f) shl shift)
                if (b >= 0) return (n ushr 1) xor -(n and 1)
                shift += 7
            }
        }

        fun raw(): Double {
            var bits = 0L
            for (k in 0 until 8) bits = bits or ((all[i++].toLong() and 0xff) shl (8 * k))
            return java.lang.Double.longBitsToDouble(bits)
        }

        fun text(): String {
            val n = number().toInt()
            return String(all, i, n, Charsets.UTF_8).also { i += n }
        }

        fun which(size: Int): BooleanArray {
            val from = i
            i += (size + 7) / 8
            return BooleanArray(size) { all[from + it / 8].toInt() shr (it % 8) and 1 == 1 }
        }
    }
}

/** What a gathering or a working reaches: its own streams with those of the gatherings that it reads, and how many days either way. */
class Reach(val streams: Set<String>, val before: Int, val after: Int)

/** All gatherings by their names, [some] of which tasks have brought, and those that are [asked] for. Only these are ever made. */
class Gathers(private val some: Map<String, Gathering> = Rows.own + Pieces.gathers, val asked: Set<String> = emptySet()) {
    private val streams = HashMap<String, Gathering>()

    /** A name that no gathering has is that of a stream. */
    fun find(name: String): Gathering? = some[name] ?: if (Rows.isStream(name)) synchronized(streams) { streams.getOrPut(name) { Rows.stream(name) } } else null

    /** Follows the gatherings among [streams] to the streams that they rest on. One that comes back to itself is refused. */
    fun reach(streams: Set<String>, before: Int = 0, after: Int = 0, path: List<String> = emptyList()): Reach {
        val (rows, own) = streams.partition { it.startsWith(ROWS) }
        val further = rows.map { it.removePrefix(ROWS) }.map { name ->
            require(name !in path) { "\"${path.first()}\" goes round in a circle" }
            val one = requireNotNull(find(name)) { "nothing gathers \"$name\"" }
            reach(one.streams, one.before, one.after, path + name)
        }
        return Reach(own.toSet() + further.flatMap { it.streams }, before + (further.maxOfOrNull { it.before } ?: 0), after + (further.maxOfOrNull { it.after } ?: 0))
    }

    fun reach(name: String): Reach = reach(setOf(ROWS + name))

    /** Whether it rests on something that is entered in Guna, or on nothing but what is entered. The version alone doesn't know such a one. */
    fun entered(name: String): Boolean = reach(name).streams.let { all -> all.any { it.startsWith(Streams.GUNA) } || all.all(Streams::entered) }

    fun asking(names: Set<String>) = Gathers(some, names)

    /** The streams that all those rest on that are asked for. */
    val reads: Set<String> by lazy { asked.flatMapTo(LinkedHashSet()) { reach(it).streams } }

    /** How many days after its own the one that looks furthest needs. */
    val after: Int by lazy { asked.maxOfOrNull { reach(it).after } ?: 0 }

    companion object {
        const val ROWS = "rows:"
        val NONE = Gathers(emptyMap())
    }
}

/** The gatherings that many methods share, and what the entries of each stream give as rows of their own. */
object Rows {
    private const val MIN = 60_000L
    private const val FIVE = 5 * MIN

    /** These are made whether an entry of the register asks or not: which kind of day it was rests on them. */
    val ALWAYS = setOf("plans")

    /** The names under which [texts] gives something. */
    val TEXTS = setOf("own_words", "others_words", "notes", "titles")

    val own: Map<String, Gathering> = mapOf(
        "steps" to Gathering(setOf("phone.steps", "health.steps", "health.heart_rate"), seen = setOf("phone.steps", "health.steps")) { day ->
            grid(day).mapNotNull { span -> counted(day, span.from, span.to).takeIf { it.isNotEmpty() }?.let { Row(span.from, it) } }
        },
        "pulse" to Gathering(setOf("health.heart_rate", "phone.steps", "health.steps"), before = 1, seen = setOf("health.heart_rate")) { day ->
            beats(day).groupBy { Math.floorDiv(it.first, FIVE) * FIVE }.toSortedMap().filterKeys { it >= day.span.from - FIVE }.map { (at, some) ->
                val before = counted(day, at - 3 * FIVE, at).values.maxOrNull()
                Row(maxOf(at, day.span.from), listOfNotNull("beats" to some.map { it.second }.average(), before?.let { "steps" to it }).toMap())
            }
        },
        "light" to Gathering(setOf("phone.light", "phone.near"), before = 1, seen = setOf("phone.light")) { day ->
            val near = day.pages("phone.near", day.span.from - DAY, day.span.to)
            val covered = covered(near)
            // Where the phone didn't say what was near, nobody knows whether the light fell on it freely.
            val told = java.util.TreeSet(near.flatMap { it.series.times.toList() })
            day.samples("phone.light", "light", day.span.from, day.span.to).map { (t, lux) ->
                Row(t, listOfNotNull("lux" to lux, ("open" to yes(!covered(t))).takeIf { told.floor(t + MIN / 2)?.let { t - it < 20 * MIN } == true }).toMap())
            }
        },
        "looks" to Gathering(setOf("phone.screen", "phone.apps", "phone.notices"), before = 1, seen = setOf("phone.screen", "phone.apps")) { day ->
            val notices = day.pages("phone.notices", day.span.from - MIN, day.span.to).filter { it.yes("own") != true }.map { it.t0 }.sorted()
            val listening = day.heard("phone.notices")
            looks(day).map { look ->
                val told = listening.any { look.from >= it.from && look.from <= it.to }
                Row(
                    look.from,
                    listOfNotNull(
                        "seconds" to seconds(look.from, look.to), "unlocked" to yes(look.used), look.unlocked?.let { "to_unlock" to seconds(look.from, it) },
                        ("by_notice" to yes(notices.any { it <= look.from && it >= look.from - MIN })).takeIf { told },
                    ).toMap(),
                )
            }
        },
        "uses" to Gathering(setOf("phone.screen", "phone.apps")) { day ->
            looks(day).flatMap { it.uses }.map { (app, span) -> Row(span.from, mapOf("seconds" to seconds(span.from, span.to)), mapOf("app" to app)) }
        },
        // A notification can stand for days. What became of it is added for as long as its chapter is still open.
        "notices" to Gathering(setOf("phone.notices", "phone.notices_gone"), after = 2, seen = setOf("phone.notices")) { day ->
            val gone = day.pages("phone.notices_gone", day.span.from, day.span.to + 2 * DAY).groupBy { it.text("id") }
            day.pages("phone.notices", day.span.from, day.span.to).filter(day::tells).map { page ->
                val end = gone[page.text("id")?.substringBeforeLast('@')]?.firstOrNull { it.t0 >= page.t0 }
                val how = end?.text("how")
                val after = end?.let { seconds(page.t0, it.t0) }
                Row(
                    page.t0,
                    listOfNotNull(day.person(page)?.let { RowBook.PERSON to it }, "own" to yes(page.yes("own") == true), after?.takeIf { how == "opened" }?.let { "opened_after" to it }, after?.let { "gone_after" to it }).toMap(),
                    listOfNotNull(page.text("app")?.let { "app" to it }, page.text("kind")?.takeIf(SHORT::matches)?.let { "kind" to it }, how?.takeIf(SHORT::matches)?.let { "gone" to it }).toMap(),
                )
            }
        },
        "pieces" to Gathering(setOf("phone.playing"), before = 1, after = 1, of = ::pieces),
        "charging" to Gathering(setOf("phone.power", "phone.battery"), before = 1, after = 1, seen = setOf("phone.power"), of = ::charging),
        "angles" to Gathering.each("phone.hold") { _, page ->
            page.series.run {
                val (x, y, z, spread) = listOf("x", "y", "z", "spread").map { name -> channels[Streams["phone.hold"].columns.indexOfFirst { it.name == name }] }
                (0 until size).mapNotNull { i ->
                    val all = kotlin.math.sqrt(x[i] * x[i] + y[i] * y[i] + z[i] * z[i])
                    if (!all.isFinite() || all == 0.0) return@mapNotNull null
                    val degrees = Math.toDegrees(kotlin.math.asin(maxOf(kotlin.math.abs(x[i]), kotlin.math.abs(y[i])) / all))
                    // A hundredth of a degree is far below what the sensor can tell.
                    Row(times[i], mapOf("degrees" to Math.rint(degrees * 100) / 100, "on_table" to yes(z[i] > 9.5 && spread[i] < 0.05)))
                }
            }
        },
        "sound" to Gathering.each("phone.audio") { _, page ->
            fun number(name: String) = (page.said[name] as? Number)?.let { name to it.toDouble() }
            val playing = page.said["playing"] as? List<*>
            listOf(
                Row(
                    page.t0,
                    listOfNotNull(number("volume"), number("volume_max"), playing?.let { "playing" to yes(it.isNotEmpty()) }, playing?.let { "alarm" to yes(it.any { p -> "$p".startsWith("4/") }) }).toMap() + numbered("phone.audio", page),
                    listOfNotNull(RINGER[page.long("ringer")]?.let { "ringer" to it }).toMap(),
                ),
            )
        },
        // A plan for a whole day begins at midnight in Greenwich, wherever its owner is.
        "plans" to Gathering(setOf("phone.calendar"), before = 1, of = ::plans),
        "stages" to Gathering(setOf("health.sleep", "samsung.health.sleep_stage")) { day -> stages(day) },
        // An entry tells of the date that is its key, whenever it was read.
        "light_steps" to Gathering(setOf("phone.light_day"), before = 1, after = 2) { day ->
            val date = java.time.LocalDate.ofEpochDay(day.day.number).toString()
            val page = day.pages("phone.light_day", day.span.from - DAY, day.span.to + 2 * DAY).lastOrNull { it.entry.key?.substringBefore('@') == date }
            val bounds = (page?.said?.get("bounds") as? List<*>).orEmpty().map { (it as Number).toDouble() }
            val lasted = (page?.said?.get("seconds") as? List<*>).orEmpty().map { (it as Number).toDouble() }
            val at = maxOf(day.span.from, day.zones.time(day.day.number, 0.0))
            lasted.mapIndexedNotNull { i, s -> bounds.getOrNull(i)?.let { from -> Row(at, listOfNotNull("from" to from, bounds.getOrNull(i + 1)?.let { "to" to it }, "seconds" to s).toMap()) } }
        },
        "devices" to Gathering(setOf("phone.paired")) { day ->
            val newest = day.pages("phone.paired", day.span.from, day.span.to).filter(day::tells).maxByOrNull { it.t0 }
            (newest?.said?.get("devices") as? List<*>).orEmpty().filterIsInstance<Map<*, *>>().map { d ->
                Row(newest!!.t0, listOfNotNull(name("name", d["name"]), name("address", d["address"]), (d["class"] as? Number)?.let { "class" to it.toDouble() }).toMap())
            }
        },
        "app_data" to Gathering.each("phone.app_data") { _, page ->
            page.rows("rows").map { (app, over, received, sent) ->
                Row(page.t0, mapOf("received" to (received as Number).toDouble(), "sent" to (sent as Number).toDouble()), mapOf("app" to "$app", "over" to "$over"))
            }
        },
        "costs" to Gathering.each("recorder.cost") { _, page ->
            val holds = (page.said["capacity_mAh"] as? Number)?.toDouble()?.takeIf { it > 0 }
            if (holds == null) emptyList() else (page.said["mAh"] as? Map<*, *>).orEmpty().mapNotNull { (source, took) -> (took as? Number)?.let { Row(page.t0, mapOf("percent" to it.toDouble() / holds * 100), mapOf("source" to "$source")) } }
        },
    )

    /** What they are called where one is missing. */
    private val TITLES = mapOf(
        "steps" to "Steps through the day", "pulse" to "Pulse through the day", "light" to "Light around the phone", "looks" to "Times at the screen", "uses" to "Uses of apps", "notices" to "Notifications",
        "pieces" to "What was played", "charging" to "Times on the charger", "angles" to "How you hold the phone", "sound" to "Where sound goes", "plans" to "Plans in the calendar", "stages" to "Stages of sleep",
        "light_steps" to "Light around the screen, by day", "devices" to "Paired devices", "app_data" to "The data of each app", "costs" to "What Aniki takes from the battery",
        "own_words" to "What you wrote", "others_words" to "What others wrote", "notes" to "Your notes", "titles" to "What was played",
    )

    fun title(name: String): String = TITLES[name] ?: if (isStream(name)) Streams.describe(name).title else name.replace('_', ' ').replaceFirstChar { it.uppercase() }

    fun isStream(name: String) = Streams.find(name) != null || listOf(Streams.HEALTH, "samsung.", Streams.GUNA).any { name.startsWith(it) && name.length > it.length }

    // One day

    private fun yes(it: Boolean) = if (it) 1.0 else 0.0
    private fun seconds(from: Long, to: Long) = Math.rint((to - from) / 100.0) / 10
    private fun name(field: String, name: Any?): Pair<String, Double>? = (name as? String)?.takeIf { it.isNotBlank() }?.let { field to numberOf(it) }

    /** Each five minutes of the day. The day begins and ends within some, and has its part of them. */
    private fun grid(day: WorkingDay): List<Span> = generateSequence(Math.floorDiv(day.span.from, FIVE) * FIVE) { it + FIVE }.takeWhile { it < day.span.to }.map { Span(maxOf(it, day.span.from), minOf(it + FIVE, day.span.to)) }.toList()

    /** The steps between two moments by the phone and by the watch, each only where it was counting. */
    private fun counted(day: WorkingDay, from: Long, to: Long): Map<String, Double> = listOfNotNull(
        day.steps(from, to)?.let { "phone" to Math.rint(it * 10) / 10 }, day.watched(from, to)?.let { "watch" to Math.rint(it * 10) / 10 },
    ).toMap()

    /** Several apps can write the same. The one with the most to say is heard, and only that one. */
    private fun <T> most(pages: List<Page>, what: (Page) -> List<T>): List<T> =
        pages.groupBy { it.text("app").orEmpty() }.toSortedMap().values.map { some -> some.flatMap(what) }.maxByOrNull { it.size }.orEmpty()

    private fun beats(day: WorkingDay): List<Pair<Long, Double>> = most(day.pages("health.heart_rate", day.span.from, day.span.to)) { page ->
        page.rows("samples").mapNotNull { row -> (row[1] as? Number)?.let { (page.t0 + (row[0] as Number).toLong()) to it.toDouble() } }.filter { it.first >= day.span.from && it.first < day.span.to }
    }

    private fun looks(day: WorkingDay) = day.looks.filter { it.from >= day.span.from && it.from < day.span.to }

    /** A pause of less than half an hour doesn't end a piece, but another one in the same player does. */
    private fun pieces(day: WorkingDay): List<Row> {
        class Played(val from: Long, var to: Long, var long: Long, val page: Page) {
            /** It was over, or nearly, and begins from the start. */
            fun again(next: Page) = (next.long("at_s") ?: Long.MAX_VALUE) < 10 && (page.long("length_s") ?: Long.MAX_VALUE) * 800 < long
        }
        val out = ArrayList<Played>()
        for (all in day.pages("phone.playing", day.span.from - DAY, day.span.to + DAY).groupBy { it.text("app") }.values) {
            var one: Played? = null
            for ((i, page) in all.withIndex()) {
                if (page.text("state") != "playing") continue
                val left = page.long("length_s")?.let { it - (page.long("at_s") ?: 0) }?.takeIf { it > 0 }?.times(1_000)
                val next = all.getOrNull(i + 1)?.t0
                // Nothing plays on for hours because nobody said that it stopped, and no piece for longer than it lasts.
                val until = minOf(next ?: Long.MAX_VALUE, page.t0 + (left ?: if (next == null) 0 else 6 * HOUR))
                val same = one?.takeIf { page.t0 - it.to < 30 * MIN && names("phone.playing", page) == names("phone.playing", it.page) && !it.again(page) }
                if (same == null) one = Played(page.t0, page.t0, 0, page).also { out += it }
                one!!.long += maxOf(0, until - page.t0)
                one.to = maxOf(one.to, until)
            }
        }
        return out.filter { it.from >= day.span.from && it.from < day.span.to }.map { p ->
            Row(
                p.from,
                listOfNotNull("seconds" to p.long / 1_000.0, p.page.long("length_s")?.let { "length" to it.toDouble() }, p.page.yes("elsewhere")?.let { "elsewhere" to yes(it) }).toMap() + numbered("phone.playing", p.page).filterKeys { it != "album" },
                listOfNotNull(p.page.text("app")?.let { "app" to it }).toMap(),
            )
        }
    }

    private fun charging(day: WorkingDay): List<Row> {
        val said = day.pages("phone.power", day.span.from, day.span.to + DAY).mapNotNull { p -> p.yes("charger")?.let { p.t0 to it } }
        val levels = day.samples("phone.battery", "level", day.span.from - DAY, day.span.to + DAY)
        val plugs = day.samples("phone.battery", "plugged", day.span.from, day.span.to + DAY)
        fun level(t: Long) = levels.lastOrNull { it.first <= t + 5 * MIN && it.first >= t - HOUR }?.second
        return said.mapIndexedNotNull { i, (from, on) ->
            if (!on || from < day.span.from || from >= day.span.to || said.getOrNull(i - 1)?.second == true) return@mapIndexedNotNull null
            // If it was put on again without having been taken off, nobody knows when it came off.
            val to = said.getOrNull(i + 1)?.takeIf { !it.second }?.first
            val plug = plugs.firstOrNull { it.first >= from && it.first <= (to ?: (from + HOUR)) && it.second > 0 }?.second?.toInt()
            Row(
                from, listOfNotNull(to?.let { "seconds" to seconds(from, it) }, level(from)?.let { "from" to it }, to?.let(::level)?.let { "to" to it }).toMap(),
                listOfNotNull(PLUGS[plug]?.let { "by" to it }).toMap(),
            )
        }
    }

    private fun plans(day: WorkingDay): List<Row> {
        val versions = day.pages("phone.calendar", day.span.from - DAY, day.span.to).sortedBy { it.id }.groupBy { it.entry.key?.substringBefore('#') ?: "${it.id}" }.values
        return versions.mapNotNull { all ->
            // What was taken out of the calendar says nothing but that. What it had been stands in the version before.
            val page = all.lastOrNull { it.yes("gone") != true } ?: all.last()
            val whole = page.yes("all_day") == true
            if (if (whole) Math.floorDiv(page.t0, DAY) != day.day.number else page.t0 < day.span.from || page.t0 >= day.span.to) return@mapNotNull null
            val calendar = page.text("calendar").orEmpty().lowercase()
            Row(
                if (whole) day.zones.time(day.day.number, 0.0) else page.t0,
                listOfNotNull(
                    "minutes" to (page.t1 - page.t0) / MIN.toDouble(), page.yes("all_day")?.let { "all_day" to yes(it) }, "holiday" to yes(FREE.any { it in calendar }), "gone" to yes(all.last().yes("gone") == true),
                    (page.said["guests"] as? Number)?.let { "guests" to it.toDouble() },
                ).toMap() + numbered("phone.calendar", page),
                listOfNotNull(ANSWERS[page.long("answer")]?.let { "answer" to it }, STATUS[page.long("status")]?.let { "status" to it }).toMap(),
            )
        }
    }

    /** The dates that the calendar calls a holiday, out of the rows of `plans`. */
    fun holidays(plans: Map<Long, List<Row>>): Set<Long> = plans.entries.flatMapTo(HashSet()) { (day, rows) ->
        rows.filter { it.fields["all_day"] == 1.0 && it.fields["holiday"] == 1.0 && it.fields["gone"] != 1.0 }.flatMap { row -> (0 until maxOf(1, Math.rint((row.fields["minutes"] ?: 0.0) / 1_440).toLong())).map { day + it } }
    }

    private fun stages(day: WorkingDay): List<Row> {
        fun row(from: Long, to: Long, stage: String?) = stage?.takeIf { from >= day.span.from && from < day.span.to && to > from }?.let { Row(from, mapOf("minutes" to (to - from) / MIN.toDouble()), mapOf("stage" to it)) }
        val watch = most(day.pages("health.sleep", day.span.from, day.span.to)) { page ->
            page.rows("stages").mapNotNull { (from, to, stage) -> row(page.t0 + (from as Number).toLong(), page.t0 + (to as Number).toLong(), STAGES[(stage as Number).toInt()]) }
        }
        val nights = watch.map { Span(it.at, it.at + (it.fields.getValue("minutes") * MIN).toLong()) }.merged(HOUR)
        return watch + day.pages("samsung.health.sleep_stage", day.span.from, day.span.to).mapNotNull { page ->
            val stage = (page.said["columns"] as? Map<*, *>)?.entries?.firstOrNull { "${it.key}".substringAfterLast('.') == "stage" }?.value
            row(page.t0, page.t1, STAGES["$stage".toDoubleOrNull()?.toInt()])?.takeIf { nights.none(Span(page.t0, page.t1)::touches) }
        }
    }

    // The entries of a stream by themselves

    /**
     * The entries of [name] one by one. An entry that holds samples gives a row with a `value` for each of them. Texts are
     * left out unless the lists below know the field, so nothing that was typed comes through with a stream that is new.
     */
    fun stream(name: String): Gathering {
        // What is told of a date can lie outside the day of that date.
        val dated = name.startsWith("samsung.") || name.startsWith("world.") || Streams.entered(name)
        return Gathering.each(name, before = if (dated) 1 else 0, after = if (dated) 1 else 0) { day, page -> told(name, page, day.person(page)) }
    }

    private fun told(stream: String, page: Page, person: Double?): List<Row> {
        val spec = Streams.find(stream)
        if (spec?.kind == Form.SERIES) return page.series.run {
            (0 until size).mapNotNull { i -> spec.columns.indices.filter { channels[it][i].isFinite() }.associate { spec.columns[it].name to channels[it][i] }.takeIf { it.isNotEmpty() }?.let { Row(times[i], it) } }
        }
        val o = page.said
        val fields = LinkedHashMap<String, Double>()
        fun numbers(some: Map<*, *>, before: String = "") {
            for ((key, v) in some) when (v) {
                is Number -> v.toDouble().takeIf { it.isFinite() }?.let { fields["$before$key"] = it }
                is Boolean -> fields["$before$key"] = yes(v)
                is Map<*, *> -> numbers(v.filterKeys { FIELD.matches("$it") }, "$before$key.")
            }
        }
        val words = LinkedHashMap<String, String>()
        fun word(field: String, v: Any?) {
            val all = (v as? List<*> ?: listOf(v)).map { it as? String ?: return }
            if (all.isNotEmpty() && all.all { it.length <= LONGEST && (!stream.startsWith(Streams.GUNA) && field != "kind" || SHORT.matches(it)) }) words[field] = all.joinToString(" ")
        }
        when {
            stream.startsWith("samsung.") -> for ((key, v) in (o["columns"] as? Map<*, *>).orEmpty()) "$v".toDoubleOrNull()?.takeIf { it.isFinite() }?.let { fields["$key".substringAfterLast('.')] = it }
            stream.startsWith(Streams.GUNA) -> {
                val payload = (o["payload"] as? Map<*, *>).orEmpty()
                numbers(payload)
                for (field in GUNA_WORDS) word(field, payload[field])
                word("precision", o["precision"])
            }
            else -> {
                numbers(o)
                for (field in WORDS[stream] ?: if (stream.startsWith(Streams.HEALTH)) listOf("app") else emptyList()) word(field, o[field])
            }
        }
        fields += numbered(stream, page).filterKeys { it !in words }
        person?.let { fields[RowBook.PERSON] = it }
        val samples = o["samples"] as? List<*> ?: return listOf(Row(page.t0, fields, words))
        return samples.filterIsInstance<List<*>>().mapNotNull { s -> (s.getOrNull(1) as? Number)?.let { Row(page.t0 + (s[0] as Number).toLong(), fields + ("value" to it.toDouble()), words) } }
    }

    /** The names in an entry that become numbers, by the field that has the number. */
    private fun names(stream: String, page: Page): Map<String, String> {
        val o = page.said
        fun text(some: Map<*, *>, name: String) = (some[name] as? String)?.takeIf { it.isNotBlank() }
        return when {
            stream == "phone.playing" -> mapOf("piece" to listOfNotNull(text(o, "title"), text(o, "by")).joinToString("\n").ifEmpty { null }.takeIf { text(o, "title") != null }, "maker" to text(o, "by"), "album" to text(o, "album"))
            stream == "phone.audio" -> mapOf("headphones" to (o["to"] as? List<*>)?.firstNotNullOfOrNull { "$it".substringAfter(':', "").trim().ifEmpty { null } ?: "$it".takeIf { all -> all.isNotBlank() } })
            stream.startsWith(Streams.GUNA) -> (o["payload"] as? Map<*, *>).orEmpty().let { payload -> (GUNA_NAMES + GUNA_WORDS).associateWith { text(payload, it) } }
            else -> NAMES[stream].orEmpty().associateWith { text(o, it) }
        }.mapNotNull { (field, name) -> name?.let { field to it } }.toMap()
    }

    private fun numbered(stream: String, page: Page): Map<String, Double> = names(stream, page).mapValues { numberOf(it.value) }

    /** The name in [field] of [stream] whose [number] this is, or null when nothing in the ledger has it any more. */
    fun nameOf(book: Book, stream: String, field: String, number: Double): String? {
        fun one(page: Page): String? {
            if (stream == "phone.paired") return (page.said["devices"] as? List<*>).orEmpty().filterIsInstance<Map<*, *>>().mapNotNull { it[field] as? String }.firstOrNull { numberOf(it) == number }
            return names(stream, page)[field]?.takeIf { numberOf(it) == number }
        }
        return book.back(stream, Long.MAX_VALUE / 2).firstNotNullOfOrNull(::one)
    }

    /** All apps that had come before [until], by the names of their packages, as [pages] of `phone.installed` have them. One can have come long before its first entry. */
    fun apps(pages: List<Page>, until: Long = Long.MAX_VALUE): Map<String, App> = pages.filter { it.text("app") != null && (it.t0 < until || (it.long("installed") ?: it.t0) < until) }.groupBy { it.text("app")!! }.mapValues { (_, some) ->
        val newest = some.filter { it.t0 < until }.maxByOrNull { it.t0 } ?: some.minBy { it.t0 }
        App(newest.long("category")?.toInt()?.let(CATEGORIES::getOrNull), newest.long("installed") ?: some.minOf { it.t0 }, some.map { it.t0 }.filter { it < until }.distinct().sorted())
    }

    /** The streams in which the texts called [name] stand. */
    internal fun written(name: String): List<String> = when (name) {
        "notes" -> listOf("${Streams.GUNA}note")
        "titles" -> listOf("phone.playing")
        else -> listOf("phone.notices", "phone.notice_words", "phone.texts", "phone.text_words", "file.chat", "file.chat_words")
    }

    /**
     * What was written or played between [from] and [to], in the order of time, some weeks at a time. The same message can
     * have come as a notification, as a text and with a file. It is given once.
     */
    fun texts(book: Book, name: String, from: Long, to: Long): Sequence<Text> {
        require(name in TEXTS) { "nobody writes \"$name\"" }
        val streams = written(name)
        val first = streams.mapNotNull { book.first(it, from, to) }.minOrNull() ?: return emptySequence()
        val end = book.end(first, to)
        return generateSequence(first) { it + WEEKS }.takeWhile { it < end }.flatMap { a -> some(book, name, a, minOf(a + WEEKS, end)) }
    }

    private fun some(book: Book, name: String, from: Long, to: Long): List<Text> {
        fun pages(stream: String) = book.read(stream, from, to).filter { it.t0 in from until to }
        fun joined(vararg some: String?) = some.filterNot { it.isNullOrBlank() }.joinToString("\n").ifEmpty { null }
        if (name == "notes") return last(pages("${Streams.GUNA}note")).filter { it.yes("withdrawn") != true }.mapNotNull { p -> joined((p.said["payload"] as? Map<*, *>)?.get("text") as? String)?.let { Text(p.t0, it, true) } }.sortedBy { it.at }
        if (name == "titles") return pages("phone.playing").filter { it.text("state") == "playing" }.mapNotNull { p -> joined(p.text("title"), p.text("by"))?.let { Text(p.t0, it, false) } }
        val mine = HashSet<String?>()
        pages("phone.notices").forEach { if (it.yes("own") == true) mine += it.text("id") }
        pages("phone.texts").forEach { if (it.text("way") == "out") mine += it.entry.key }
        pages("file.chat").forEach { if (it.yes("own") == true) mine += it.entry.key }
        val out = ArrayList<Text>()
        val before = HashMap<String, Long>()
        for (p in (pages("phone.notice_words") + pages("phone.text_words") + pages("file.chat_words")).sortedWith(compareBy({ it.t0 }, { it.id }))) {
            val words = joined(p.text("title"), p.text("text")) ?: continue
            val own = p.text("of") in mine
            if (own != (name == "own_words")) continue
            // The files only know the minute.
            if (before.put(words, p.t0)?.let { p.t0 - it <= 3 * MIN } != true) out += Text(p.t0, words, own)
        }
        return out
    }

    /** Of everything that was stored in several versions, the last one. */
    private fun last(all: List<Page>) = all.sortedBy { it.id }.associateBy { it.entry.key?.substringBefore('@') ?: "${it.id}" }.values

    private const val WEEKS = 28 * DAY

    /** A word that came out of a list. What somebody types looks different, as a rule. */
    private val SHORT = Regex("[a-z0-9]+(_[a-z0-9]+)*")
    private const val LONGEST = 64

    /** The name of a field, and not something that somebody named. */
    private val FIELD = Regex("[A-Za-z][A-Za-z0-9_]{0,30}")

    private val STAGES = mapOf(1 to "awake", 3 to "awake", 7 to "awake", 4 to "light", 5 to "deep", 6 to "rem", 40001 to "awake", 40002 to "light", 40003 to "deep", 40004 to "rem")
    private val PLUGS = mapOf(1 to "mains", 2 to "usb", 4 to "wireless", 8 to "dock")
    private val RINGER = mapOf(0L to "silent", 1L to "vibrate", 2L to "normal")
    private val ANSWERS = mapOf(0L to "none", 1L to "accepted", 2L to "declined", 3L to "invited", 4L to "tentative")
    private val STATUS = mapOf(0L to "tentative", 1L to "confirmed", 2L to "cancelled")

    /** Android's kinds of apps, in the order of their numbers. */
    private val CATEGORIES = listOf("game", "audio", "video", "image", "social", "news", "maps", "productivity", "accessibility")

    /** The fields of each stream that hold one of a few fixed words, or the name of an app's package. */
    private val WORDS = mapOf(
        "phone.screen" to listOf("is"), "phone.network" to listOf("over"), "phone.audio" to listOf("playing"), "phone.notices" to listOf("app", "kind"), "phone.notices_gone" to listOf("app", "how"),
        "phone.playing" to listOf("app", "state"), "phone.moves" to listOf("sign"), "phone.clock" to listOf("why"), "phone.settings" to listOf("language"), "phone.device" to listOf("model", "android", "one_ui"),
        "phone.installed" to listOf("app", "version"), "phone.photos" to listOf("kind"), "phone.texts" to listOf("way"), "recorder.source" to listOf("source", "state"), "recorder.pace" to listOf("pace"), "said.wrong" to listOf("kind"),
        "said.verdict" to listOf("verdict"), "screen.pages" to listOf("app"), "screen.reader" to listOf("what", "app"), "screen.typed" to listOf("app"), "screen.keys" to listOf("app"),
    )

    private val NAMES = mapOf("phone.network" to listOf("wifi", "router"), "phone.bluetooth" to listOf("name", "address"), "phone.calendar" to listOf("place"), "health.nutrition" to listOf("name"))

    /** The fields of Guna's entries whose texts are chosen from a list. A text of another shape was typed, and becomes a number. */
    private val GUNA_WORDS = listOf(
        "type", "kind", "device", "mode", "status", "substance", "portion", "processing", "pungency", "tags", "meal", "intensity", "side", "place_kind", "phase_kind",
    )
    private val GUNA_NAMES = listOf("name", "item", "food", "dish", "exercise")

    private val FREE: Set<String> by lazy {
        val all = Rows::class.java.getResourceAsStream("/register/six/free-words.json")!!.use { Json.fields(it.readBytes().toString(Charsets.UTF_8)) }
        ((all["words"] as List<*>) + (all["languages"] as List<*>).flatMap { (it as? Map<*, *>)?.get("words") as? List<*> ?: listOf(it) }).mapTo(HashSet()) { "$it".lowercase() }
    }
}

/** The entries of [stream] that began before [at], the last one first, read some at a time and only for as long as somebody asks on. */
internal fun Book.back(stream: String, at: Long): Sequence<Page> = sequence {
    val start = lives().minOfOrNull { it.started } ?: 0L
    var to = minOf(at, maxOf(start, lives().maxOfOrNull { it.alive } ?: 0L) + 400 * DAY)
    var long = 28 * DAY
    while (to > 0) {
        // Before there was a recorder hardly anything is known, and that is read in one go.
        val from = if (to - long <= start) 0L else to - long
        yieldAll(read(stream, from, to).filter { it.t0 >= from && it.t0 < to }.sortedWith(compareBy({ it.t0 }, { it.id })).asReversed())
        to = from
        long *= 2
    }
}

/** The same without what was taken back, and of everything that was stored in several versions only the last one. */
internal fun Book.standing(stream: String, at: Long): Sequence<Page> {
    if (Streams.find(stream)?.kind == Form.SERIES) return back(stream, at)
    val seen = HashSet<String>()
    return back(stream, at).filter { page -> (page.entry.key?.substringBefore('@')?.let { "$it ${page.t0}" }?.let(seen::add) ?: true) && page.yes("withdrawn") != true }
}

/** Where there is nothing more to read, at [to] at the latest. A calendar can reach a year ahead. */
private fun Book.end(from: Long, to: Long) = minOf(to, maxOf(lives().maxOfOrNull { it.alive } ?: from, from) + 400 * DAY)

/** When the first entry of [stream] between two moments began. */
private fun Book.first(stream: String, from: Long, to: Long): Long? {
    var a = maxOf(from, 0L)
    val end = end(a, to)
    var long = maxOf(28 * DAY, (lives().minOfOrNull { it.started } ?: 0L) - a)
    while (a < end) {
        read(stream, a, minOf(a + long, end)).firstOrNull { it.t0 >= a && it.t0 < end }?.let { return it.t0 }
        a += long
        long = 28 * DAY
    }
    return null
}
