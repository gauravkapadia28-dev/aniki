package app.aniki.made

import app.aniki.core.Contact
import app.aniki.core.Enc
import app.aniki.core.Entry
import app.aniki.core.Fix
import app.aniki.core.Json
import app.aniki.core.Series
import app.aniki.core.SeriesCodec
import app.aniki.core.Streams
import app.aniki.engine.Numbers
import app.aniki.engine.Site
import app.aniki.engine.Span
import app.aniki.store.Ledger
import app.aniki.store.Stored

/**
 * What one erasure takes: the entries with these [numbers]. Of those that are only meant in part, [instead] has the rest, each with the look that had brought it.
 * [forecasts] says that some of the numbers are forecasts which go only because of the others.
 */
class Picked(val numbers: Set<Long>, val instead: List<Pair<Entry, Long?>> = emptyList(), val forecasts: Boolean = false)

/** Works out which entries tell of a stretch of time, a source, a place or a person (L6). It only reads. */
class Eraser(private val ledger: Ledger) {
    /**
     * [picked], and every forecast that was written after the earliest of its entries began. A forecast rests on all days
     * before it, so it can still tell of what is erased.
     */
    fun withForecasts(picked: Picked): Picked {
        // Nothing is computed from these, and a total begins up to a year before what is erased.
        val unused = listOf("phone.app_totals", "phone.screen_totals", "phone.app_data").flatMapTo(HashSet()) { ledger.numbers(it) }
        val since = ledger.firstOf(picked.numbers - unused, Streams.MADE) ?: return picked
        val more = ledger.names().filter { it.startsWith(Streams.MADE) }.flatMap { ledger.numbersSeen(it, since) }.filterNot { it in picked.numbers }
        return if (more.isEmpty()) picked else Picked(picked.numbers + more, picked.instead, forecasts = true)
    }

    /**
     * Everything between [from] and [to]. What the recorder says about itself stays, so that the gap can be told from one in which it was down.
     * A forecast has the dates that it is about, which say nothing of when it was written, so [withForecasts] decides on those.
     */
    fun stretch(from: Long, to: Long): Picked {
        val picked = cut(ledger.names().filterNot { it.startsWith("recorder.") || it.startsWith(Streams.MADE) }.flatMap { ledger.read(it, from, to, Int.MAX_VALUE) }) { it in from..to }
        // A total is stored at its beginning, which can be long before what it holds.
        val totals = HashSet<Long>()
        for (stream in listOf("phone.app_totals", "phone.screen_totals")) each(stream) { if (it.entry.t0 <= to && (said(it)["until"] as Number).toLong() > from) totals += it.id }
        return Picked(picked.numbers + totals, picked.instead)
    }

    /** Everything that a source has brought. [brings] are its streams, as its doors name them. */
    fun source(brings: List<String>): Picked =
        Picked(ledger.names().filter { name -> brings.any { it == name || it.endsWith(".*") && name.startsWith(it.dropLast(1)) } }.flatMapTo(HashSet()) { ledger.numbers(it) })

    /**
     * Whatever tells where a place is: positions near it, also those in photos, the networks there, the mobile cells during the [stays] and the weather of those days. That
     * somebody was at rest then, and what they did meanwhile, can still be told, but not where.
     */
    fun place(site: Site, stays: List<Span>): Picked {
        val here = site.place
        val picked = HashSet<Long>()
        val instead = ArrayList<Pair<Entry, Long?>>()
        each("phone.location") { s ->
            val series = SeriesCodec.decode(s.entry.body, s.entry.t0)
            val near = (0 until series.size).filterTo(HashSet()) { i ->
                val accuracy = series.channels[2][i].let { if (it.isNaN()) 0.0 else it }.coerceAtMost(VAGUE)
                here.metresTo(Fix(series.times[i], series.channels[0][i], series.channels[1][i], accuracy)) < NEAR + accuracy
            }
            if (near.isNotEmpty()) {
                picked += s.id
                instead += parts(s.entry, series) { it !in near }.map { it to s.read }
            }
        }
        fun some(stream: String, meant: (Stored) -> Boolean) = each(stream) { if (meant(it)) picked += it.id }
        some("phone.network") { said(it)["router"] in site.routers }
        some("phone.cells") { s -> stays.any { s.entry.t0 in it.from - MARGIN..it.to + MARGIN } }
        // The weather names the city.
        some("world.weather") { s -> stays.any { it.from <= s.entry.t1 && it.to >= s.entry.t0 } }
        // A photo was still taken, only nobody can tell where.
        each("phone.photos") { s ->
            val o = said(s)
            val latitude = o["latitude"] as? Number
            val longitude = o["longitude"] as? Number
            if (latitude != null && longitude != null && here.metresTo(Fix(0, latitude.toDouble(), longitude.toDouble(), 0.0)) < NEAR) {
                picked += s.id
                val rest = o.filterKeys { it != "latitude" && it != "longitude" }.map { it.key to it.value }
                instead += Entry.packed(s.entry.stream, s.entry.t0, s.entry.t1, s.entry.zone, s.entry.n, Json.obj(*rest.toTypedArray()), s.entry.key) to s.read
            }
        }
        some("said.name") { s ->
            val o = said(s)
            val latitude = o["latitude"] as? Number
            val longitude = o["longitude"] as? Number
            latitude != null && longitude != null && here.metresTo(Fix(0, latitude.toDouble(), longitude.toDouble(), 0.0)) < NEAR
        }
        return Picked(picked, instead)
    }

    /** The contacts as the ledger has them, each time that they were stored, the oldest first. */
    private fun contacts(): List<Pair<Long, Contact>> {
        val out = ArrayList<Pair<Long, Contact>>()
        each("phone.contacts") { s ->
            val o = said(s)
            fun all(name: String) = (o[name] as? List<*>).orEmpty().map { "$it" }
            out += s.id to Contact("${o["name"]}", all("numbers"), all("shared"))
        }
        return out.sortedBy { it.first }
    }

    /** All names and numbers by which [who] would be looked for, those included that the contacts add. */
    fun goesBy(who: Collection<String>): Set<String> = goesBy(who, contacts())

    private fun goesBy(who: Collection<String>, contacts: List<Pair<Long, Contact>>): Set<String> {
        // Who is the same person is told only by how each was seen last, because a number may have gone from one to another.
        val now = Contact.alike(who.toSet(), contacts.associate { it.second.name to it.second }.values, Numbers::same)
        return now + Contact.former(now, contacts.map { it.second }, Numbers::same)
    }

    /** Every call, text and message with somebody who goes by the names and numbers in [who] or by those that the contacts add, or in a group of that name. */
    fun person(who: Collection<String>): Picked {
        val contacts = contacts()
        val names = goesBy(who, contacts)
        val numbers = names.filter(Numbers::isOne)
        fun meant(name: Any?, number: Any? = null): Boolean =
            name is String && (name in names || numbers.any { Numbers.same(it, name) }) || number is String && (number in names || numbers.any { Numbers.same(it, number) })
        val picked = HashSet<Long>()
        for ((id, contact) in contacts) if (meant(contact.name) || contact.numbers.any { meant(it) }) picked += id
        each("phone.calls") { s -> said(s).let { if (meant(it["name"], it["number"])) picked += s.id } }

        val texts = HashSet<Any?>()
        each("phone.texts") { s ->
            if (meant(null, said(s)["number"])) {
                picked += s.id
                texts += s.entry.key
            }
        }
        if (texts.isNotEmpty()) each("phone.text_words") { if (said(it)["of"] in texts) picked += it.id }

        val added = HashSet<Any?>()
        each("file.chat") { s ->
            val o = said(s)
            if (meant(o["from"]) || meant(o["with"]) || meant(o["chat"])) {
                picked += s.id
                added += s.entry.key
            }
        }
        if (added.isNotEmpty()) each("file.chat_words") { if (said(it)["of"] in added) picked += it.id }

        // The owner's own lines in a conversation don't name the other one. They stand in the same notification.
        val places = HashSet<String>()
        each("phone.notices") { s -> said(s).let { if (meant(it["chat"]) || it["chat"] == null && meant(it["from"])) places += place(it["id"]) } }
        val notices = HashSet<Any?>()
        each("phone.notices") { s ->
            val o = said(s)
            if (meant(o["from"]) || meant(o["chat"]) || o["own"] == true && place(o["id"]) in places) {
                picked += s.id
                notices += o["id"]
            }
        }
        if (notices.isNotEmpty()) each("phone.notice_words") { if (said(it)["of"] in notices) picked += it.id }
        if (places.isNotEmpty()) each("phone.notices_gone") { if ("${said(it)["id"]}" in places) picked += it.id }
        return Picked(picked)
    }

    /** All entries of [stream], some weeks at a time, because years of them are too many at once. */
    private fun each(stream: String, work: (Stored) -> Unit) {
        val last = ledger.newest(stream)?.entry?.t0 ?: return
        var from = ledger.earliest(listOf(stream), Long.MIN_VALUE) ?: return
        while (from <= last) {
            val to = from + WEEKS
            for (s in ledger.read(stream, from, to, Int.MAX_VALUE)) if (s.entry.t0 in from until to) work(s)
            from = to
        }
    }

    private fun place(id: Any?) = "$id".substringBeforeLast('@')
    private fun said(s: Stored): Map<String, Any?> = Json.fields(Entry.text(s.entry.enc, s.entry.body))

    /** Takes the times that are [meant] out of some entries. Series and app use are cut, anything else that touches them goes whole. */
    private fun cut(some: List<Stored>, meant: (Long) -> Boolean): Picked {
        val instead = ArrayList<Pair<Entry, Long?>>()
        for (s in some) {
            val e = s.entry
            when {
                e.enc == Enc.SERIES -> SeriesCodec.decode(e.body, e.t0).let { series -> instead += parts(e, series) { !meant(series.times[it]) }.map { it to s.read } }
                e.stream == "phone.apps" -> instead += rows(e, meant).map { it to s.read }
            }
        }
        // What is left as it was needn't go out and in again.
        val same = some.filter { s -> instead.any { (e, _) -> e.stream == s.entry.stream && e.t0 == s.entry.t0 && e.t1 == s.entry.t1 && e.n == s.entry.n } }.toSet()
        return Picked((some - same).mapTo(HashSet()) { it.id }, instead.filterNot { (e, _) -> same.any { s -> e.stream == s.entry.stream && e.t0 == s.entry.t0 && e.t1 == s.entry.t1 && e.n == s.entry.n } })
    }

    /** The stretches of a series of which [stays] is true for each reading. */
    private fun parts(e: Entry, series: Series, stays: (Int) -> Boolean): List<Entry> {
        val out = ArrayList<Entry>()
        var from = -1
        for (i in 0..series.size) {
            val keep = i < series.size && stays(i)
            if (keep && from < 0) from = i
            if (keep || from < 0) continue
            val part = Series(series.times.copyOfRange(from, i), Array(series.channels.size) { series.channels[it].copyOfRange(from, i) })
            out += Entry(e.stream, part.times.first(), part.times.last(), e.zone, i - from, Enc.SERIES, SeriesCodec.encode(part, SeriesCodec.decimals(e.body)))
            from = -1
        }
        return out
    }

    /** The same for app use, which names the apps apart from the times. */
    private fun rows(e: Entry, meant: (Long) -> Boolean): List<Entry> {
        val o = Json.fields(Entry.text(e.enc, e.body))
        val names = (o["names"] as List<*>).map { "$it" }
        val rows = (o["rows"] as List<*>).map { it as List<*> }
        val out = ArrayList<Entry>()
        var part = ArrayList<List<*>>()
        fun close() {
            if (part.isEmpty()) return
            val first = (part.first()[0] as Number).toLong()
            val last = (part.last()[0] as Number).toLong()
            val used = part.map { (it[2] as Number).toInt() }.distinct()
            val json = Json.obj("names" to used.map { names[it] }, "rows" to part.map { row -> listOf<Any?>((row[0] as Number).toLong() - first, row[1], used.indexOf((row[2] as Number).toInt())) + row.drop(3) })
            out += Entry.packed(e.stream, e.t0 + first, e.t0 + last, e.zone, part.size, json)
            part = ArrayList()
        }
        for (row in rows) if (meant(e.t0 + (row[0] as Number).toLong())) close() else part += row
        close()
        return out
    }

    private companion object {
        /** So close to its middle, a position tells of a place. */
        const val NEAR = 250.0
        const val VAGUE = 1_500.0
        const val MARGIN = 15 * 60_000L
        const val WEEKS = 28 * 24 * 60 * 60_000L
    }
}
