package app.aniki.engine

import java.util.TreeMap
import kotlin.math.max
import kotlin.math.min

private const val MIN = 60_000L
private const val HOUR = 60 * MIN

/** Whom and what somebody has to do with. Places have their stays. */
enum class Tie { PERSON, GROUP, APP, DEVICE }

/** One day with one of them: how often, for how long in all, and when it began and ended. [often] is 0 when an app only sent notifications, or somebody only wrote to a group or by mail. */
class Touch(val day: Long, val from: Long, val to: Long, val often: Int, val long: Long)

/**
 * A person, a group, an app or a device through one chapter. [hours] is when, by the clock on the wall, and [places]
 * where, by the number of the place, or `way`. In both, apps and devices weigh by their time and people by how often.
 * [ways] counts how: calls, texts, messages and through which app. [replies] go from when a person first waited for an
 * answer to when the owner gave one. They are there only while a chapter is written, for its figures.
 */
class Bond(
    val tie: Tie, val name: String, val days: List<Touch>, val hours: List<Long>, val places: Map<String, Long>, val ways: Map<String, Long>, val replies: List<Span> = emptyList(),
) {
    /** What stands for the name where it may not stand itself, as in the rows of a day. */
    val number: Double get() = numberOf(name)

    /** The same under the name that [directory] has for them through all chapters. */
    fun by(directory: Directory) = if (tie == Tie.PERSON) Bond(tie, directory.name(name), days, hours, places, ways, replies) else this
}

/**
 * Whose number is whose. The phone's list of calls carries the names that its owner gave, and a number is written with
 * and without the code of its country, so two are the same when one ends with the other.
 */
class Numbers(pairs: Collection<Pair<String, String>>) {
    private val names = HashMap<String, ArrayList<Pair<String, String>>>()

    init {
        for ((number, name) in pairs) digits(number)?.let { d -> names.getOrPut(d.takeLast(SHORTEST)) { ArrayList() }.let { some -> if (some.none { it.first == d }) some += d to name } }
    }

    /** The name that belongs to [number], or null. */
    fun name(number: String): String? {
        val d = digits(number) ?: return null
        return names[d.takeLast(SHORTEST)]?.firstOrNull { it.first.endsWith(d) || d.endsWith(it.first) }?.second
    }

    companion object {
        private const val SHORTEST = 7

        /** Only the number of a person has digits enough, and no letters. */
        private fun digits(number: String): String? =
            number.filter { it.isDigit() }.trimStart('0').takeIf { it.length >= SHORTEST && number.none { c -> c.isLetter() } }

        fun isOne(text: String): Boolean = digits(text) != null
        fun same(a: String, b: String): Boolean = digits(a)?.let { x -> digits(b)?.let { x.endsWith(it) || it.endsWith(x) } } == true
    }
}

/**
 * Tells who is the same in different chapters: a number that got a name in one of them, and numbers that are written
 * with and without their country. [names] are those of the chapters, the newest first, and [seen] is everybody in them.
 */
class Directory(names: Collection<Map<String, String>>, seen: Collection<String>) {
    private val called = Numbers(names.flatMap { some -> some.map { it.key to it.value } })
    private val written = Numbers(seen.filter(Numbers::isOne).sortedByDescending { it.length }.map { it to it })

    /** Which number each of [seen] has now, for those whose number in the rows of a chapter is another one. */
    fun numbers(seen: Collection<String>): Map<Double, Double> = seen.filter { name(it) != it }.associate { numberOf(it) to numberOf(name(it)) }

    fun name(who: String): String = if (Numbers.isOne(who)) called.name(who) ?: written.name(who) ?: who else who
}

/** Calls, texts and messages of a time, and who is who in them. */
class Heard(book: Book, from: Long, to: Long) {
    val calls = book.read("phone.calls", from, to)
    val texts = book.read("phone.texts", from, to)
    val notices = book.read("phone.notices", from, to).sortedBy { it.t0 }

    /** Conversations that the owner has added from files. They reach back to before there was a recorder. */
    val added = book.read("file.chat", from, to)

    /** Every text comes with a notification of the app that shows texts. Such a notification tells of nothing new. */
    private val doubles = HashSet<Long>()
    val numbers: Numbers

    /** What the numbers of this time are called. */
    val names: Map<String, String>

    init {
        val come = texts.filter { it.text("way") == "in" && it.text("number") != null }
        val written = notices.filter { it.text("kind") == "msg" && it.text("from") != null }
        val beside = come.associateWith { text -> written.filter { it.t0 in text.t0 - 10_000..text.t0 + MIN } }
        val teller = beside.values.flatMap { some -> some.map { it.text("app") }.distinct() }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.takeIf { it.value >= 2 && it.value * 2 >= come.size }?.key
        val votes = HashMap<String, HashMap<String, Int>>()
        for ((text, some) in beside) {
            val by = some.filter { it.text("app") == teller }
            doubles += by.map { it.id }
            val name = by.mapNotNull { it.text("from") }.distinct().singleOrNull() ?: continue
            val number = text.text("number")!!
            if (Numbers.isOne(number) && !Numbers.isOne(name)) votes.getOrPut(number) { HashMap() }.merge(name, 1, Int::plus)
        }
        val listed = calls.sortedByDescending { it.t0 }.mapNotNull { c -> c.text("number")?.let { n -> c.text("name")?.takeIf { it.isNotBlank() }?.let { n to it } } }
        val voted = votes.mapNotNull { (number, some) -> some.maxBy { it.value }.takeIf { it.value >= 2 && it.value * 3 >= some.values.sum() * 2 }?.let { number to it.key } }
        numbers = Numbers(listed + voted)
        names = (listed + voted).distinctBy { it.first }.toMap()
    }

    fun isDouble(notice: Page) = notice.id in doubles

    /** What to call whoever has this [name] and [number]. Null for those that are nobody: hidden numbers, and senders without a number. */
    fun who(name: String?, number: String?): String? = name?.takeIf { it.isNotBlank() } ?: number?.takeIf(Numbers::isOne)?.let { numbers.name(it) ?: it }

    /** With whom a conversation is, by the notification it stands in. The owner's own lines don't say it. */
    private val partners: Map<String, String> =
        notices.filter { it.text("kind") == "msg" && it.text("chat") == null && it.text("from") != null }.associate { place(it) to it.text("from")!! }

    fun partner(notice: Page): String? = partners[place(notice)]

    private fun place(notice: Page) = notice.text("id").orEmpty().substringBeforeLast('@')

    /** Whoever writes through [app] is known there by name. */
    fun writes(app: String?, name: String): Boolean = name in writers[app].orEmpty()

    private val writers: Map<String?, Set<String>> by lazy {
        notices.filter { it.text("kind") == "msg" }.groupBy({ it.text("app") }, { it.text("from") }).mapValues { (_, some) -> some.filterNotNull().toSet() }
    }
}

object Ties {
    /** Everybody and everything that came up in [own]. [places] are the stays and trips of that time, and [connected] is what [devices] says. */
    fun of(heard: Heard, looks: Looks, calls: List<Episode>, connected: List<Pair<String, Span>>, places: List<Episode>, days: List<Day>, zones: Zones, own: Span): List<Bond> {
        val sheets = TreeMap<Pair<Tie, String>, Sheet>(compareBy({ it.first }, { it.second }))
        val known = places.filter { it.kind == Kind.TRIP || it.what != null }.sortedBy { it.from }
        fun where(t: Long): String? = known.getOrNull(known.binarySearch { it.from.compareTo(t) }.let { if (it < 0) -it - 2 else it })?.takeIf { t <= it.to }?.let { if (it.kind == Kind.TRIP) WAY else it.what }
        fun day(t: Long): Long = days.getOrNull(days.binarySearch { it.from.compareTo(t) }.let { if (it < 0) -it - 2 else it })?.number ?: zones.day(t)

        fun note(tie: Tie, name: String, from: Long, to: Long, often: Int, long: Long, weight: Long, vararg ways: String) {
            if (from !in own.from until own.to) return
            val sheet = sheets.getOrPut(tie to name) { Sheet() }
            sheet.day(day(from), from, to, often, long)
            sheet.hours[zones.hour(from).toInt().coerceIn(0, 23)] += weight
            // A trip is noticed a little late, so the beginning of something says less about where it was than its middle.
            where((from + to) / 2)?.let { sheet.places.merge(it, weight, Long::plus) }
            for (way in ways) sheet.ways.merge(way, 1, Long::plus)
        }

        // Calls, answered and not
        for (call in calls) {
            val who = heard.who(call.what?.takeIf { !Numbers.isOne(it) }, call.what) ?: continue
            val app = call.detail["app"] as? String
            note(Tie.PERSON, who, call.from, call.to, 1, call.length, 1, *listOfNotNull(if (call.detail["way"] == "out") "out_calls" else "in_calls", app?.let { "$VIA$it" }).toTypedArray())
        }
        for (page in heard.calls) if ((page.long("seconds") ?: 0) <= 0) {
            val who = heard.who(page.text("name"), page.text("number")) ?: continue
            note(Tie.PERSON, who, page.t0, page.t0, 1, 0, 1, if (page.long("type") == 2L) "unanswered" else "missed")
        }
        for (page in heard.texts) {
            val who = heard.who(null, page.text("number")) ?: continue
            note(Tie.PERSON, who, page.t0, page.t0, 1, 0, 1, if (page.text("way") == "out") "out_texts" else "in_texts")
        }
        // Messages, as the notifications tell of them
        for (page in heard.notices) {
            val app = page.text("app") ?: continue
            note(Tie.APP, app, page.t0, page.t0, 0, 0, 0, "notices")
            if (heard.isDouble(page)) continue
            val mine = page.yes("own") == true
            val from = page.text("from")
            val chat = page.text("chat")
            when (page.text("kind")) {
                "msg" -> {
                    if (chat != null) note(Tie.GROUP, chat, page.t0, page.t0, 1, 0, 1, if (mine) "out_messages" else "in_messages", "$VIA$app")
                    val who = if (mine) heard.partner(page).takeIf { chat == null } else from
                    val name = who?.let { heard.who(it.takeIf { !Numbers.isOne(it) }, it) ?: it }
                    if (name != null && chat == null) note(Tie.PERSON, name, page.t0, page.t0, 1, 0, 1, if (mine) "out_messages" else "in_messages", "$VIA$app")
                    // Whoever writes to many, or by mail, need not know the owner at all.
                    if (name != null && chat != null) note(Tie.PERSON, name, page.t0, page.t0, 0, 0, 0, "groups")
                }
                "email" -> if (from != null) note(Tie.PERSON, from, page.t0, page.t0, 0, 0, 0, "mails")
            }
        }
        // The same from conversations that were added. A message that was heard when it came is one of them, and each only
        // once: while a conversation is open on the screen, none is announced. The files only know the minute.
        fun told(page: Page): String = "${page.text("chat") ?: page.text("with") ?: heard.partner(page) ?: page.text("from")}|${page.yes("own") == true}"
        val before = heard.notices.filter { it.text("kind") == "msg" }.groupBy(::told, { it.t0 }).mapValues { ArrayDeque(it.value) }
        for (page in heard.added) {
            val then = before[told(page)]
            while (then != null && then.isNotEmpty() && then.first() < page.t0 - MIN) then.removeFirst()
            if (then != null && then.isNotEmpty() && then.first() <= page.t0 + 2 * MIN) {
                then.removeFirst()
                continue
            }
            val way = if (page.yes("own") == true) "out_messages" else "in_messages"
            val chat = page.text("chat")
            if (chat != null) note(Tie.GROUP, chat, page.t0, page.t0, 1, 0, 1, way)
            val who = if (chat != null) page.text("from") else page.text("with")
            if (who != null) note(Tie.PERSON, heard.who(who.takeIf { !Numbers.isOne(it) }, who) ?: who, page.t0, page.t0, if (chat != null) 0 else 1, 0, if (chat != null) 0 else 1, if (chat != null) "groups" else way)
        }
        // Apps in front. Looks with half a minute between them are one.
        val last = HashMap<String, Long>()
        for (look in looks.all) if (look.used) for ((app, ms) in look.apps) {
            val anew = look.from - (last.put(app, look.to) ?: Long.MIN_VALUE / 2) > MIN / 2
            note(Tie.APP, app, look.from, look.to, if (anew) 1 else 0, ms, ms, *if (anew) arrayOf("used") else emptyArray())
        }
        for ((name, span) in connected) {
            // It can stay connected for days, so its time goes to each hour by itself.
            var t = max(span.from, own.from)
            while (t < min(span.to, own.to)) {
                val end = minOf(span.to, t - Math.floorMod(t + zones.at(t) * MIN, HOUR) + HOUR, days.firstOrNull { it.from > t }?.from ?: Long.MAX_VALUE)
                note(Tie.DEVICE, name, t, end, if (t == span.from) 1 else 0, end - t, end - t, *if (t == span.from) arrayOf("connected") else emptyArray())
                t = end
            }
        }
        val replies = replies(heard)
        return sheets.map { (key, sheet) ->
            val answered = if (key.first == Tie.PERSON) replies[key.second].orEmpty().filter { it.to in own.from until own.to } else emptyList()
            Bond(key.first, key.second, sheet.days.map { (day, d) -> Touch(day, d[0], d[1], d[2].toInt(), d[3]) }, sheet.hours.toList(), sheet.places, sheet.ways, answered)
        }
    }

    /**
     * How long each person waited for the owner: from the first text, message or missed call that had no answer yet to the
     * next text, message or call from the owner. When the two speak because the other one called again, nobody waits any
     * more. What comes more than a day later is hardly an answer. Notifications are left out: of what the owner writes they
     * only know what was typed into them, and that is always quick.
     */
    private fun replies(heard: Heard): Map<String, List<Span>> {
        val said = ArrayList<Triple<Long, String, Turn>>()
        for (page in heard.calls) {
            val who = heard.who(page.text("name"), page.text("number")) ?: continue
            val taken = (page.long("seconds") ?: 0) > 0
            val turn = if (page.long("type") == OUTGOING) Turn.ANSWERS else if (taken) Turn.SPEAK else if (page.long("type") in listOf(MISSED, REFUSED)) Turn.ASKS else continue
            said += Triple(page.t0, who, turn)
        }
        for (page in heard.texts) said += Triple(page.t0, heard.who(null, page.text("number")) ?: continue, if (page.text("way") == "out") Turn.ANSWERS else Turn.ASKS)
        for (page in heard.added) if (page.text("chat") == null) {
            val who = page.text("with") ?: continue
            said += Triple(page.t0, heard.who(who.takeIf { !Numbers.isOne(it) }, who) ?: who, if (page.yes("own") == true) Turn.ANSWERS else Turn.ASKS)
        }
        return said.groupBy { it.second }.mapValues { (_, some) ->
            val out = ArrayList<Span>()
            var since: Long? = null
            for ((t, _, turn) in some.sortedBy { it.first }) {
                if (turn == Turn.ASKS) since = since ?: t else {
                    if (turn == Turn.ANSWERS) since?.takeIf { t - it <= 24 * HOUR }?.let { out += Span(it, t) }
                    since = null
                }
            }
            out
        }
    }

    private enum class Turn { ASKS, ANSWERS, SPEAK }

    // Android's numbers for the kinds of calls
    private const val OUTGOING = 2L
    private const val MISSED = 3L
    private const val REFUSED = 5L

    /** From when to when each Bluetooth device was connected, by its name. Nothing is known of the time in which the recorder was down, or of what was erased. */
    fun devices(book: Book, from: Long, to: Long): List<Pair<String, Span>> {
        val lives = book.lives()
        val blank = book.blank("bluetooth", from, to)
        val out = ArrayList<Pair<String, Span>>()
        // How long it was heard, whatever began then.
        fun heard(began: Long): Long? = listOfNotNull(lives.lastOrNull { it.started <= began + MIN }?.alive, blank.firstOrNull { it.to > began }?.from).minOrNull()
        for ((name, some) in book.read("phone.bluetooth", from, to).groupBy { it.text("name") ?: it.text("address") }) {
            if (name == null) continue
            var since: Long? = null
            fun close(t: Long) {
                val began = since ?: return
                since = null
                val end = min(t, heard(began) ?: t)
                if (end > began) out += name to Span(began, end)
            }
            for (page in some.sortedBy { it.t0 }) {
                val end = since?.let(::heard)
                // It connects anew, and nobody heard it go.
                if (end != null && page.t0 > end + MIN) close(end)
                if (page.yes("connected") == true) since = since ?: page.t0 else close(page.t0)
            }
            close(to)
        }
        return out.sortedBy { it.second.from }
    }

    private class Sheet {
        val days = TreeMap<Long, LongArray>()
        val hours = LongArray(24)
        val places = TreeMap<String, Long>()
        val ways = TreeMap<String, Long>()

        fun day(day: Long, from: Long, to: Long, often: Int, long: Long) {
            val d = days.getOrPut(day) { longArrayOf(from, to, 0, 0) }
            d[0] = min(d[0], from)
            d[1] = max(d[1], to)
            d[2] += often.toLong()
            d[3] += long
        }
    }

    /** On the way from one place to another. */
    const val WAY = "way"

    /** Stands before the name of an app through which a message or a call came. */
    const val VIA = "via "
}
