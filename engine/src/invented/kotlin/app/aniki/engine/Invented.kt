package app.aniki.engine

import app.aniki.core.Entry
import app.aniki.core.Fix
import app.aniki.core.Json
import app.aniki.core.Life
import app.aniki.core.Moves
import app.aniki.core.SeriesBuffer
import app.aniki.core.StreamSpec
import app.aniki.core.Streams
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Random
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

private const val MIN = 60_000L
private const val HOUR = 60 * MIN
private const val DAY = 24 * HOUR

/**
 * Somebody who doesn't exist. Their life is known to the second, and with it goes the ledger that a phone in their
 * pocket would have kept: late, vague, with gaps, and sometimes wrong.
 *
 * It is written from what is known of people and phones and not from what the engine expects, or a test with it would
 * prove nothing.
 */
class Invented(
    seed: Long,
    private val days: Int,
    private val habit: Habit = Habit.OFFICE,
    /** How many of the nights the watch is worn, from 0 to 1. */
    private val watch: Double = 0.92,
    /** How often a day the recorder is down for a while. */
    private val gaps: Double = 0.08,
    private val home: ZoneId = ZoneId.of("Etc/GMT-2"),
    /** Without a phone there is only the life and no ledger, which is much faster when many people are wanted. */
    phone: Boolean = true,
    /** How many beats a minute the heart goes faster than usual, for whom that matters. Nobody is ever ill by themselves. */
    private val strain: (Long) -> Double = { 0.0 },
    /** On which days, counted from the first, all clocks are moved at two in the morning, and by how many minutes. */
    private val clocks: Map<Int, Int> = emptyMap(),
) : Book {
    enum class Habit { OFFICE, SHIFTS, HOME, STUDENT, TRAVELLER }

    class Spot(val name: String, val latitude: Double, val longitude: Double, val wifi: String?)

    class Stay(val spot: Spot, val from: Long, var to: Long)

    /** [byFoot] or in something faster. [carried] is false when the phone was left behind. */
    class Trip(val a: Spot, val b: Spot, val from: Long, val to: Long, val byFoot: Boolean, val carried: Boolean)

    private val r = Random(seed)
    val start: Long = LocalDate.of(2026, 3, 2).atStartOfDay(home).toInstant().toEpochMilli()
    val end: Long = start + days * DAY

    // What really happened.
    val sleeps = ArrayList<Span>()
    val awakenings = ArrayList<Span>()
    val stays = ArrayList<Stay>()
    val trips = ArrayList<Trip>()
    val sessions = ArrayList<Span>()
    val calls = ArrayList<Span>()
    /** Calls by way of an app. The phone's list knows nothing of them. */
    val spoken = ArrayList<Span>()

    /** What stood in the calendar, and whether it took place. */
    val meetings = ArrayList<Pair<Span, Boolean>>()
    val workouts = ArrayList<Span>()

    /** With whom there was what, as far as the phone could know of it. */
    class Contact(val who: String, val at: Long, val way: String)
    val met = ArrayList<Contact>()

    /** When which device was connected. */
    val connected = ArrayList<Pair<String, Span>>()

    /** From when on which offset holds, in minutes. */
    private val zones = java.util.TreeMap<Long, Int>()

    // What the phone kept of it.
    private val pages = HashMap<String, ArrayList<Entry>>()
    private val book = HashMap<String, List<Page>>()
    private val lives = ArrayList<Life>()

    private fun normal(mean: Double, spread: Double) = mean + r.nextGaussian() * spread
    private fun between(a: Double, b: Double) = a + r.nextDouble() * (b - a)
    private fun chance(p: Double) = r.nextDouble() < p
    private fun wait(mean: Double) = -ln(1 - r.nextDouble()) * mean
    private fun ms(minutes: Double) = (minutes * MIN).toLong()

    fun zone(t: Long): Int = zones.floorEntry(t)?.value ?: zones.firstEntry().value
    private fun hour(t: Long): Double = Math.floorMod(t + zone(t) * MIN, DAY) / HOUR.toDouble()

    override fun read(stream: String, from: Long, to: Long): List<Page> {
        val all = book[stream].orEmpty()
        // No entry is longer than half a day, but for a sleep.
        val first = all.binarySearch { it.t0.compareTo(from - DAY) }.let { if (it < 0) -it - 1 else it }
        return all.subList(first, all.size).asSequence().takeWhile { it.t0 <= to }.filter { it.t1 >= from }.toList()
    }
    override fun lives(): List<Life> = lives

    /** Takes something away, as if its owner had switched it off. */
    fun without(vararg streams: String): Book {
        fun gone(stream: String) = streams.any { stream == it || (it.endsWith("*") && stream.startsWith(it.dropLast(1))) }
        return Less(this, SOURCES.filter { (_, fills) -> gone(fills) }.keys, ::gone)
    }

    /** Adds what somebody entered or what another source brought. Each has its stream, its beginning and its end, and its fields. */
    fun with(vararg more: Said): Book = object : Book {
        private val said = more.withIndex().groupBy({ it.value.stream }) { (i, s) -> Page(10_000_000L + i, Entry.packed(s.stream, s.from, s.to, zone(s.from), 1, Json.obj(*s.fields), s.key)) }

        override fun read(stream: String, from: Long, to: Long): List<Page> =
            said[stream]?.let { some -> (this@Invented.read(stream, from, to) + some.filter { it.t0 <= to && it.t1 >= from }).sortedBy { it.t0 } } ?: this@Invented.read(stream, from, to)

        override fun lives() = lives
    }

    class Said(val stream: String, val from: Long, val to: Long, vararg val fields: Pair<String, Any?>, val key: String? = null)

    fun asleep(t: Long) = sleeps.any { t >= it.from && t < it.to } && awakenings.none { t >= it.from && t < it.to }

    // The life

    private val base = doubleArrayOf(between(-50.0, 50.0), between(-120.0, 120.0))
    private fun spot(name: String, km: Double, wifi: Boolean): Spot {
        val way = between(0.0, 2 * Math.PI)
        return Spot(name, base[0] + km / 111.195 * cos(way), base[1] + km / 111.195 * sin(way) / cos(Math.toRadians(base[0])), if (wifi) "net of $name" else null)
    }

    private val house = spot("home", 0.0, chance(0.95))
    private val job = spot("work", between(2.0, 18.0), chance(0.8))
    private val cafe = Spot("cafe", job.latitude + between(0.003, 0.006), job.longitude + between(-0.004, 0.004), if (chance(0.3)) "net of cafe" else null)
    private val haunts = listOf(spot("gym", between(0.6, 5.0), chance(0.4)), spot("friend", between(1.0, 12.0), chance(0.6)), spot("market", between(0.3, 1.1), false))
    private val far = Spot("hotel", -base[0] / 2 + 7, if (base[1] > 0) base[1] - 70 else base[1] + 70, "net of hotel")
    private val farJob = Spot("fair", far.latitude + 0.03, far.longitude + 0.02, if (chance(0.5)) "net of fair" else null)

    private var here = house
    private var bed = house

    private fun go(to: Spot, at: Long): Long {
        val km = distance(here, to) / 1000 * between(1.15, 1.45)
        val flight = km > 400
        val byFoot = km < 1.6
        val minutes = when {
            flight -> km / 750 * 60 + 150
            byFoot -> km / between(4.2, 5.6) * 60
            else -> km / between(16.0, 32.0) * 60 + between(3.0, 9.0)
        }
        val arrives = at + ms(minutes)
        stays.last().to = at
        // Now and then the phone stays at home, and is found there again on coming back.
        trips += Trip(here, to, at, arrives, byFoot, carried = flight || here != bed || !chance(0.04))
        stays += Stay(to, arrives, Long.MAX_VALUE)
        here = to
        return arrives
    }

    private fun live() {
        stays += Stay(house, start, Long.MAX_VALUE)
        val away = if (habit == Habit.TRAVELLER) days / 3 until days / 3 + 7 else IntRange.EMPTY
        // Asleep since the evening before.
        var wake = start + ms(night(0, morning = true))
        sleeps += Span(start, wake)
        disturb(start, wake)
        for (d in 0 until days) {
            if (wake >= end) break
            val date = ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(wake), java.time.ZoneOffset.ofTotalSeconds(zone(wake) * 60)).toLocalDate()
            var t = wake
            if (d == away.first && !away.isEmpty()) {
                t = go(far, wake + ms(between(90.0, 180.0)))
                zones[t - 30 * MIN] = zone(start) + if (base[1] > 0) -270 else 330
                bed = far
            } else if (!away.isEmpty() && d == away.last + 1) {
                t = go(house, wake + ms(between(90.0, 180.0)))
                zones[t - 30 * MIN] = zone(start)
                bed = house
            } else {
                t = day(d, date, wake, d in away)
            }
            if (here != bed) t = go(bed, t)
            var sleep = maxOf(t + ms(between(25.0, 80.0)), at(date, night(d)))
            // Nobody is up for more than twenty hours in these lives.
            sleep = minOf(sleep, maxOf(t + 20 * MIN, wake + 20 * HOUR))
            nap(t, sleep, wake)
            var up = at(date, 24 * 60 + night(d + 1, morning = true))
            if (habit == Habit.SHIFTS && shift(d) == 'N') up = sleep + ms(normal(6.6 * 60, 50.0))
            up = up.coerceIn(sleep + ms(between(200.0, 290.0)), sleep + ms(between(560.0, 640.0)))
            sleeps += Span(sleep, up)
            disturb(sleep, up)
            wake = up
        }
        stays.last().to = maxOf(end, stays.last().from + MIN)
        plan()
        phone()
        call()
        train()
    }

    /** Meetings at work, and some in the evening. A quarter comes to nothing. */
    private fun plan() {
        for (stay in stays) {
            val works = stay.spot == job || stay.spot == farJob
            val room = stay.to - stay.from
            if (!works || room < 3 * HOUR || stay.to > end) continue
            var t = stay.from + ms(between(20.0, 120.0))
            while (t < stay.to - 70 * MIN && meetings.size < days * 3) {
                val quarter = t - Math.floorMod(t, 15 * MIN)
                val s = Span(quarter, quarter + 30 * MIN * (1 + r.nextInt(3)))
                if (s.from > stay.from && s.to < stay.to) meetings += s to chance(0.75)
                t = s.to + ms(30 + wait(150.0))
            }
        }
    }

    private fun train() {
        for (stay in stays) if (stay.spot.name == "gym" && stay.to - stay.from > 45 * MIN && stay.to < end && chance(0.7)) workouts += Span(stay.from + ms(between(5.0, 14.0)), stay.to - ms(between(5.0, 18.0)))
    }

    private fun at(date: LocalDate, minutes: Double): Long {
        val guess = date.atTime(LocalTime.MIDNIGHT).toInstant(java.time.ZoneOffset.ofTotalSeconds(0)).toEpochMilli() + ms(minutes)
        return guess - zone(guess - zone(start) * MIN) * MIN
    }

    private fun shift(d: Int): Char = "DDDDOONNNNOOO"[d % 13]
    private fun free(date: LocalDate) = date.dayOfWeek == DayOfWeek.SATURDAY || date.dayOfWeek == DayOfWeek.SUNDAY

    /** When day [d] begins or ends, in minutes after midnight. */
    private fun night(d: Int, morning: Boolean = false): Double {
        val date = LocalDate.of(2026, 3, 2).plusDays(d.toLong())
        val rest = if (morning) free(date) else free(date.plusDays(1))
        return when (habit) {
            Habit.OFFICE, Habit.TRAVELLER -> if (morning) (if (rest) normal(510.0, 45.0) else normal(415.0, 9.0)) else (if (rest) normal(24 * 60 + 35.0, 55.0) else normal(23 * 60 + 15.0, 32.0))
            Habit.HOME -> if (morning) normal(465.0, 30.0) else normal(23 * 60 + 40.0, 35.0)
            Habit.STUDENT -> if (morning) normal(570.0, 70.0) else normal(25 * 60 + 20.0, 75.0)
            Habit.SHIFTS -> when {
                morning -> if (shift(d) == 'D') normal(330.0, 8.0) else normal(490.0, 45.0)
                shift(d) == 'N' -> 24 * 60 + normal(450.0, 25.0)
                shift(d + 1) == 'D' -> normal(22 * 60 + 5.0, 30.0)
                else -> normal(23 * 60 + 50.0, 45.0)
            }
        }
    }

    /** Where a day leads. Returns when the last errand is done. */
    private fun day(d: Int, date: LocalDate, wake: Long, away: Boolean): Long {
        var t = wake
        fun visit(to: Spot, leave: Long, stay: Double): Long = go(to, maxOf(leave, t + 10 * MIN)) + ms(stay)
        val works = when (habit) {
            Habit.OFFICE, Habit.TRAVELLER -> !free(date)
            Habit.SHIFTS -> shift(d) != 'O'
            Habit.STUDENT -> !free(date) && chance(0.7)
            Habit.HOME -> false
        }
        if (works) {
            val place = if (away) farJob else job
            val leave = when {
                habit == Habit.SHIFTS && shift(d) == 'N' -> at(date, normal(21 * 60 + 5.0, 8.0))
                habit == Habit.SHIFTS -> wake + ms(normal(45.0, 6.0))
                else -> wake + ms(normal(75.0, 14.0))
            }
            val hours = if (habit == Habit.STUDENT) between(2.0, 6.5) else if (habit == Habit.SHIFTS) between(7.8, 8.6) else between(7.6, 10.2)
            t = go(place, maxOf(leave, wake + 15 * MIN))
            val done = t + ms(hours * 60)
            if (!away && habit != Habit.SHIFTS && chance(0.4)) {
                val lunch = t + ms(hours * 60 * between(0.4, 0.55))
                t = go(cafe, lunch)
                t = go(place, t + ms(between(25.0, 60.0)))
            }
            t = maxOf(done, t + 30 * MIN)
            if (habit == Habit.SHIFTS && shift(d) == 'N') return t
            if (!away && chance(0.33)) t = visit(haunts[r.nextInt(3)], t, between(35.0, 150.0))
        } else {
            repeat(if (habit == Habit.HOME) (if (chance(0.6)) 1 else 0) else r.nextInt(3)) {
                val latest = at(date, 20 * 60.0)
                val leave = t + ms(between(70.0, 260.0))
                if (leave < latest) {
                    val to = when {
                        away -> farJob
                        chance(0.8) -> haunts[r.nextInt(3)]
                        else -> spot("elsewhere ${trips.size}", between(1.0, 25.0), chance(0.3))
                    }
                    t = visit(to, leave, between(40.0, 210.0))
                    if (chance(0.7)) t = go(bed, t)
                }
            }
        }
        return t
    }

    private fun nap(t: Long, sleep: Long, wake: Long) {
        val often = when (habit) { Habit.STUDENT -> 0.3; Habit.SHIFTS -> 0.2; Habit.HOME -> 0.15; else -> 0.06 }
        if (here != bed || !chance(often)) return
        val stay = stays.last { it.spot == bed }
        val from = maxOf(stay.from + 30 * MIN, wake + 5 * HOUR + ms(between(0.0, 120.0)))
        val to = from + ms(between(20.0, 95.0))
        if (to < minOf(sleep - 3 * HOUR, stay.to) && t <= from) sleeps += Span(from, to)
    }

    private fun disturb(from: Long, to: Long) {
        var t = from + ms(70.0 + wait(240.0))
        while (t < to - 40 * MIN) {
            val up = t + ms(between(3.0, 17.0))
            awakenings += Span(t, up)
            t = up + ms(45.0 + wait(240.0))
        }
    }

    private fun long() = ms(exp(normal(ln(1.2), 1.1)).coerceIn(0.05, 45.0))

    /** Every time the phone is taken up. */
    private fun phone() {
        val left = trips.filter { !it.carried }.map { trip -> Span(trip.from, trips.firstOrNull { it.from > trip.from && it.b == trip.a }?.to ?: end) }
        val out = ArrayList<Span>()
        val nights = sleeps.sortedBy { it.from }
        for (i in 0 until nights.size) {
            val up = nights[i].to
            val down = nights.getOrNull(i + 1)?.from ?: end
            // The phone is near for a while, then it isn't.
            var t = if (chance(0.8)) up + ms(between(0.5, 14.0)) else up + ms(between(15.0, 80.0))
            while (t < down) {
                val near = t + ms(5 + wait(45.0))
                while (t < minOf(near, down)) {
                    val s = Span(t, minOf(t + long(), down - MIN))
                    if (s.length > 2_000) out += s
                    t = s.to + ms(0.3 + wait(6.0))
                }
                val works = stays.lastOrNull { it.from <= t }?.spot == job
                t = maxOf(t, near) + ms(5 + wait(if (works) 55.0 else 32.0))
            }
            if (chance(0.85) && down < end) {
                val last = down - ms(between(1.0, 18.0))
                val first = last - ms(between(2.0, 30.0))
                if (first > up) out += Span(first, last)
            }
        }
        for (a in awakenings) if (chance(0.35)) out += Span(a.from + 30_000, minOf(a.to, a.from + ms(between(1.0, 7.0))))
        val held = meetings.filter { it.second }.map { it.first }
        sessions += out.merged(1_000).filter { s -> s.to <= end && left.none { it.touches(s) } && (held.none { it.touches(s) } || chance(0.2)) }
    }

    private fun call() {
        var t = start + ms(wait(700.0))
        while (t < end) {
            val s = Span(t, t + ms(exp(normal(ln(3.0), 0.9)).coerceAtMost(70.0)))
            if (!asleep(s.from) && sleeps.none { it.touches(s) } && hour(t) > 8) {
                calls += s
                val type = 1 + r.nextInt(2)
                val n = 1 + r.nextInt(12)
                keep("phone.calls", s.from, s.to, "$t", "seconds" to s.length / 1000, "type" to type, "number" to number(n), "name" to "Friend $n".takeIf { n != STRANGER })
                met += Contact("Friend $n", s.from, if (type == 2) "out_calls" else "in_calls")
            }
            t += ms(wait(700.0))
        }
        t = start + ms(wait(2_000.0))
        while (t < end) {
            val s = Span(t, t + ms(exp(normal(ln(9.0), 0.9)).coerceIn(0.5, 90.0)))
            if (hour(t) > 8 && (sleeps + calls).none { Span(it.from - 5 * MIN, it.to + 5 * MIN).touches(s) }) spoken += s
            t = s.to + ms(wait(2_000.0))
        }
    }

    // What the phone keeps

    private fun keep(stream: String, from: Long, to: Long, key: String?, vararg fields: Pair<String, Any?>) {
        pages.getOrPut(stream) { ArrayList() } += Entry.packed(stream, from, to, zone(from), 1, Json.obj(*fields), key)
    }

    private fun event(stream: String, t: Long, vararg fields: Pair<String, Any?>) {
        if (t in start until end && up(t)) keep(stream, t, t, null, *fields)
    }

    private fun up(t: Long) = lives.any { t >= it.started && t <= it.alive }

    private fun series(stream: String, points: List<Pair<Long, DoubleArray>>, span: Long = 12 * HOUR) {
        val spec: StreamSpec = Streams[stream]
        val buffer = SeriesBuffer(spec, ::zone, maxSpanMs = span)
        val out = pages.getOrPut(stream) { ArrayList() }
        for ((t, v) in points.sortedBy { it.first }) if (up(t)) buffer.add(t, *v)?.let { out += it }
        buffer.flush()?.let { out += it }
    }

    private fun carry() {
        var t = start
        while (t < end) {
            val down = t + ms(if (gaps <= 0) 1e9 else wait(24 * 60 / gaps))
            lives += Life(t, minOf(down, end), "test")
            for (source in SOURCES.keys) event("recorder.source", t + 100, "source" to source, "state" to "working")
            t = down + ms(exp(normal(ln(50.0), 1.0)).coerceIn(2.0, 400.0))
        }
        screen()
        walk()
        position()
        surroundings()
        wrist()
        for (s in spoken) {
            event("phone.audio", s.from, "mode" to 3, "ringer" to 2)
            event("phone.audio", s.to, "mode" to 0, "ringer" to 2)
        }
        for ((k, meeting) in meetings.withIndex()) {
            val (s, held) = meeting
            val called = !held && chance(0.15)
            // It was put in days before, and read again when something about it changed.
            keep("phone.calendar", s.from, s.to, "$k@${s.from}#a", "all_day" to false, "title" to "Plan $k", "status" to 1, "answer" to 1, "calendar" to "Work", "guests" to 1)
            if (called) keep("phone.calendar", s.from, s.to, "$k@${s.from}#b", "all_day" to false, "title" to "Plan $k", "status" to 2, "answer" to 1, "calendar" to "Work", "guests" to 1)
        }
        if (watch > 0) for (s in workouts) {
            keep("health.exercise", s.from, s.to, "${s.from}", "app" to "com.example.watch", "type" to 70)
            if (chance(0.2)) keep("health.exercise", s.from + 20_000, s.to - 40_000, "b${s.from}", "app" to "com.example.other", "type" to 70)
        }
    }

    companion object {
        const val CHAT = "com.example.chat"
        const val STRANGER = 11

        /** The recorder's sources, and a stream that each fills. */
        val SOURCES = mapOf(
            "screen" to "phone.screen", "apps" to "phone.apps", "steps" to "phone.steps", "light" to "phone.light", "near" to "phone.near", "places" to "phone.location",
            "network" to "phone.network", "battery" to "phone.power", "calls" to "phone.calls", "notices" to "phone.notices", "health" to "health.sleep",
        )
    }

    private val apps = listOf("com.example.chat", "com.example.reader", "com.example.video", "com.example.mail", "com.example.maps")

    /**
     * The Wi-Fi, the mobile cells and the charger of the phone and nothing else, with dice of their own, so that the rest
     * of this life stays as it is. [near] puts work under the cell of home. On the days [quiet] the router at home is off,
     * and from the day [moved] on home is another place with its own Wi-Fi and cells.
     */
    fun radio(near: Boolean = false, quiet: IntRange = IntRange.EMPTY, moved: Int = Int.MAX_VALUE): Book {
        val dice = Random(start + 7_919 * (house.latitude * 1e6).toLong())
        fun p(share: Double) = dice.nextDouble() < share
        fun some(from: Double, to: Double) = ms(from + dice.nextDouble() * (to - from))
        val said = HashMap<String, ArrayList<Entry>>()
        val up = ArrayList<Life>()
        fun put(stream: String, t: Long, vararg fields: Pair<String, Any?>) = said.getOrPut(stream) { ArrayList() }.add(Entry.packed(stream, t, t, zone(t), 1, Json.obj(*fields)))
        var t = start
        while (t < end) {
            val down = t + if (gaps <= 0) end else ms(-ln(1 - dice.nextDouble()) * 24 * 60 / gaps)
            up += Life(t, minOf(down, end), "test")
            for (source in listOf("network", "cells", "battery")) put("recorder.source", t + 100, "source" to source, "state" to "working")
            t = down + some(5.0, 180.0)
        }
        fun day(t: Long) = ((t - start) / DAY).toInt()
        // Some phones are much more often wrong than others.
        val strays = 0.01 + 0.12 * dice.nextDouble()
        val outages = 0.3 + 3 * dice.nextDouble()
        // Where the phone is: what was carried takes it along, and a trip without it leaves it behind.
        val carried = trips.filter { it.carried }
        fun spot(t: Long): Spot? {
            val trip = carried.lastOrNull { it.from <= t } ?: return house
            return if (t < trip.to) null else trip.b
        }
        val atHouse = house.name
        fun called(spot: Spot, t: Long) = if (spot.name == atHouse && day(t) >= moved) "new home" else spot.name
        val turns = (listOf(start) + carried.flatMap { listOf(it.from + some(0.4, 1.6), it.to + some(0.2, 2.5)) }).toMutableList()
        // The network goes away for a while now and then.
        val dropouts = ArrayList<Span>()
        var drop = start + ms(-ln(1 - dice.nextDouble()) * 24 * 60 * outages)
        while (drop < end) {
            val back = drop + some(0.5, 150.0)
            dropouts += Span(drop, back)
            turns += drop
            turns += back
            drop += ms(150 - ln(1 - dice.nextDouble()) * 24 * 60 * outages)
        }
        fun router(t: Long): String? {
            if (dropouts.any { t >= it.from && t < it.to }) return null
            val spot = spot(t) ?: return null
            if (spot.wifi == null || spot.name == atHouse && day(t) in quiet) return null
            return "router of ${called(spot, t)}"
        }
        var last: String? = "none"
        fun network(t: Long, always: Boolean = false) {
            val router = router(t)
            if (router == last && !always) return
            last = router
            if (up.any { t >= it.started && t <= it.alive }) put("phone.network", t, "over" to if (router == null) "mobile" else "wifi", "router" to router, "metered" to (router == null))
        }
        val starts = up.map { it.started + 300 }.toSet()
        for (at in (turns + starts + quiet.flatMap { listOf(start + it * DAY, start + (it + 1) * DAY) }).sorted()) if (at < end) network(at, at in starts)
        // The cells are looked at on a round, and written when the one that the phone is registered in has changed.
        var cell = ""
        var round = start + ms(3.0)
        while (round < end) {
            val life = up.firstOrNull { round >= it.started && round <= it.alive }
            if (life != null) {
                val spot = spot(round)
                val name = spot?.let { if (near && it.name == "work") atHouse else it.name }?.let { if (it == atHouse && day(round) >= moved) "new home" else it }
                val now = when {
                    name == null -> "way ${dice.nextInt(12)}"
                    p(strays) -> "way ${dice.nextInt(12)}"
                    p(0.08) -> "beside $name"
                    else -> name
                }
                if (now != cell) {
                    cell = now
                    put("phone.cells", round, "cells" to listOf(mapOf("kind" to "4G", "area" to 1, "cell" to now, "registered" to true)))
                }
            }
            round += some(10.0, 20.0)
        }
        // On the charger through most nights at home, and now and then by day, at home or elsewhere.
        for (s in sleeps) if (s.length > 3 * HOUR && p(0.75)) {
            put("phone.power", s.from - some(0.0, 25.0), "charger" to true)
            put("phone.power", s.to + some(0.0, 25.0), "charger" to false)
        }
        for (stay in stays) if (stay.to - stay.from > 2 * HOUR && p(if (stay.spot.name == atHouse) 0.15 else 0.1)) {
            val from = stay.from + ms(dice.nextDouble() * (stay.to - stay.from - HOUR) / MIN)
            if (sleeps.none { it.touches(Span(from - HOUR, from + HOUR)) }) {
                put("phone.power", from, "charger" to true)
                put("phone.power", from + some(20.0, 60.0), "charger" to false)
            }
        }
        var id = 0L
        val pages = said.mapValues { (_, some) -> some.sortedBy { it.t0 }.map { Page(++id, it) } }
        return object : Book {
            override fun read(stream: String, from: Long, to: Long): List<Page> = pages[stream].orEmpty().filter { it.t1 >= from && it.t0 <= to }
            override fun lives() = up
        }
    }

    /** Whether the phone, not its owner, is at home at [t]. */
    fun phoneHome(t: Long): Boolean {
        val trip = trips.lastOrNull { it.carried && it.from <= t } ?: return true
        return t >= trip.to && trip.b.name == house.name
    }

    private fun screen() {
        // Now and then it lights up by itself.
        val glances = ArrayList<Span>()
        var t = start
        while (t < end) {
            t += ms(wait(170.0))
            val s = Span(t, t + ms(between(0.1, 0.3)))
            if (s.to < end && sessions.none { it.touches(s) }) glances += s
        }
        val rows = ArrayList<Triple<Long, Int, String>>()
        for (s in sessions) {
            event("phone.screen", s.from, "is" to "on")
            event("phone.screen", s.from + 900, "is" to "unlocked")
            event("phone.screen", s.to, "is" to "off")
            rows += Triple(s.from, 15, "android")
            rows += Triple(s.from + 900, 18, "android")
            var at = s.from + 1_000
            while (at < s.to) {
                val app = apps[r.nextInt(apps.size)]
                val until = minOf(s.to, at + ms(0.1 + wait(2.0)))
                rows += Triple(at, 1, app)
                rows += Triple(until, 2, app)
                at = until + 50
            }
            rows += Triple(s.to, 16, "android")
        }
        for (s in glances) {
            event("phone.screen", s.from, "is" to "on")
            event("phone.screen", s.to, "is" to "off")
            rows += Triple(s.from, 15, "android")
            rows += Triple(s.to, 16, "android")
        }
        for ((slice, some) in rows.sortedBy { it.first }.groupBy { (it.first - start) / (2 * HOUR) }) {
            val from = start + slice * 2 * HOUR
            val names = some.map { it.third }.distinct()
            keep("phone.apps", from, some.last().first, null, "names" to names, "rows" to some.map { listOf(it.first - from, it.second, names.indexOf(it.third)) })
        }
    }

    private fun walk() {
        val points = ArrayList<Pair<Long, DoubleArray>>()
        var total = 5_000.0
        val walks = trips.filter { it.byFoot && it.carried }.map { Span(it.from, it.to) }
        var t = start
        var held = true
        var change = start
        while (t < end) {
            if (t >= change) {
                held = !held
                change = t + ms(5 + wait(40.0))
            }
            val more = when {
                walks.any { t >= it.from && t < it.to } -> normal(107.0, 7.0)
                !asleep(t) && held && chance(0.07) -> between(8.0, 45.0)
                else -> 0.0
            }
            if (more > 0) {
                total += Math.rint(more)
                points += t + MIN to doubleArrayOf(total)
            }
            t += MIN
        }
        series("phone.steps", points)
    }

    private fun distance(a: Spot, b: Spot) = Fix(0, a.latitude, a.longitude, 0.0).metresTo(Fix(0, b.latitude, b.longitude, 0.0))

    private fun where(t: Long): DoubleArray {
        val trip = trips.firstOrNull { t >= it.from && t < it.to }
        if (trip == null || !trip.carried) {
            // The phone stays where it was left.
            val spot = trips.lastOrNull { it.to <= t && it.carried }?.b ?: house
            return doubleArrayOf(spot.latitude, spot.longitude)
        }
        val share = (t - trip.from).toDouble() / (trip.to - trip.from)
        val bend = sin(share * Math.PI) * 0.12
        val dLat = trip.b.latitude - trip.a.latitude
        val dLon = trip.b.longitude - trip.a.longitude
        return doubleArrayOf(trip.a.latitude + share * dLat - bend * dLon, trip.a.longitude + share * dLon + bend * dLat)
    }

    /** The recorder asks for positions as the real one does: once there is a sign of a move, until the phone rests. */
    private fun position() {
        val points = ArrayList<Pair<Long, DoubleArray>>()
        val signs = java.util.TreeMap<Long, String>()
        val moves = trips.filter { it.carried }
        val joined = java.util.TreeMap<Long, String?>()
        for (stay in stays.filter { s -> s.spot.wifi != null }) {
            val arrival = trips.lastOrNull { it.to == stay.from }
            if (arrival != null && !arrival.carried) continue
            val on = if (arrival == null) stay.from + 1_000 else stay.from + ms(between(0.2, 2.5))
            val off = stay.to + ms(between(0.4, 1.6))
            if (on >= stay.to) continue
            joined[on] = stay.spot.wifi
            joined[off] = null
            // The network goes away for a moment now and then.
            var t = on + ms(wait(24 * 60 * 6.0))
            while (t < stay.to - 10 * MIN) {
                joined[t] = null
                joined[t + ms(between(0.5, 4.0))] = stay.spot.wifi
                t += ms(10 + wait(24 * 60 * 6.0))
            }
        }
        fun network(t: Long, wifi: String?) =
            event("phone.network", t, "over" to if (wifi == null) "mobile" else "wifi", "wifi" to wifi, "router" to wifi?.let { "02:00:%02x".format(abs(it.hashCode()) % 256) }, "metered" to (wifi == null))
        for ((t, wifi) in joined) {
            network(t, wifi)
            signs[t] = if (wifi == null) "the Wi-Fi is gone" else "joined"
        }
        // What it is on when the recorder starts, it hears at once.
        for (life in lives) network(life.started + 300, joined.floorEntry(life.started)?.value)
        for (trip in moves) if (trip.a.wifi == null || !chance(0.9)) {
            val late = if (chance(0.92)) between(0.4, 4.0) else between(8.0, 45.0)
            signs.putIfAbsent(trip.from + ms(late), "movement")
        }
        fun fix(t: Long): Fix {
            val (latitude, longitude) = where(t)
            val accuracy = if (chance(0.72)) between(8.0, 40.0) else if (chance(0.7)) between(50.0, 160.0) else between(300.0, 1_300.0)
            val off = accuracy / 1.5
            return Fix(t, latitude + r.nextGaussian() * off / 111_195 / sqrt(2.0), longitude + r.nextGaussian() * off / 111_195 / sqrt(2.0) / cos(Math.toRadians(latitude)), accuracy)
        }
        var real = Moves(start)
        val began = lives.map { it.started }.toMutableList()
        fun taken(f: Fix) {
            points += f.t to doubleArrayOf(f.latitude, f.longitude, f.accuracy, Double.NaN, Double.NaN, 3.0)
            val before = real.asking
            if (real.fix(f)) event("phone.moves", f.t, "moving" to real.asking, "sign" to if (before) "it stayed" else "seen elsewhere")
        }
        var t = start
        while (t < end) {
            if (began.isNotEmpty() && t >= began.first()) real = Moves(began.removeAt(0))
            for ((at, sign) in signs.subMap(t, t + MIN)) {
                if (!up(at)) continue
                if (real.sign(at)) event("phone.moves", at, "moving" to true, "sign" to sign)
                if (sign == "joined") real.joined(at)
            }
            val flying = trips.any { it.to - it.from > 200 * MIN && t in it.from + 60 * MIN..it.to - 30 * MIN }
            // The motion sensor is set again whenever the phone rests, and rings once it is shaken about.
            val anchored = joined.floorEntry(t)?.value != null
            if (!real.asking && !anchored && !flying && up(t) && moves.any { t in it.from until it.to } && chance(0.4)) {
                real.sign(t)
                event("phone.moves", t, "moving" to true, "sign" to "movement")
            }
            if (!flying && up(t)) {
                if (real.asking && (t - start) / MIN % 4 == 0L && chance(0.92)) taken(fix(t + ms(between(0.0, 0.9))))
                else if (!real.asking && chance(0.0006)) taken(fix(t))
                if (real.wait(t)) event("phone.moves", t, "moving" to false, "sign" to "no position came")
            }
            t += MIN
        }
        series("phone.location", points)
    }

    private fun surroundings() {
        val light = ArrayList<Pair<Long, DoubleArray>>()
        val near = ArrayList<Pair<Long, DoubleArray>>()
        var t = start + 7 * MIN
        while (t < end) {
            val asleep = asleep(t)
            val covered = chance(if (asleep) 0.08 else 0.3)
            val sun = hour(t) in 6.5..19.0
            val lux = when {
                covered -> between(0.0, 1.0)
                asleep && !sun -> if (chance(0.85)) between(0.0, 1.0) else between(2.0, 9.0)
                asleep -> if (chance(0.7)) between(0.0, 6.0) else between(10.0, 60.0)
                sun -> exp(normal(ln(160.0), 1.0))
                else -> exp(normal(ln(50.0), 0.8))
            }
            light += t to doubleArrayOf(lux)
            near += t to doubleArrayOf(if (covered) 0.0 else 5.0)
            t += ms(if (asleep) between(55.0, 65.0) else between(14.0, 40.0))
        }
        series("phone.light", light)
        series("phone.near", near)
        for (s in sleeps) if (s.length > 3 * HOUR && chance(0.75)) {
            event("phone.power", s.from - ms(between(0.0, 25.0)), "charger" to true)
            event("phone.power", s.to + ms(between(0.0, 25.0)), "charger" to false)
        }
    }

    private fun wrist() {
        if (watch <= 0) return
        fun session(from: Long, to: Long, awake: List<Span>) {
            val stages = ArrayList<List<Any>>()
            var t = from
            // Deep sleep comes first in each stretch, and dreams last.
            fun asleep(to: Long) {
                val fifth = (to - t) / 5
                stages += listOf(t - from, t + fifth - from, 5)
                stages += listOf(t + fifth - from, to - fifth - from, 4)
                stages += listOf(to - fifth - from, to - from, 6)
            }
            for (a in awake.sortedBy { it.from }.filter { it.from > from + 5 * MIN && it.to < to - 5 * MIN }) {
                asleep(a.from)
                stages += listOf(a.from - from, a.to - from, 1)
                t = a.to
            }
            asleep(to)
            keep("health.sleep", from, to, "$from", "app" to "com.example.watch", "stages" to stages)
        }
        val worn = ArrayList<Span>()
        var on = chance(watch)
        var since = start
        for (s in sleeps.sortedBy { it.from }) {
            if (s.length < 3 * HOUR) {
                if (on && s.length > 40 * MIN && chance(0.6)) session(s.from + ms(between(2.0, 12.0)), s.to + ms(between(-6.0, 4.0)), emptyList())
                continue
            }
            // It is charged for a while in the evening, and then put on again or not.
            val off = s.from - ms(between(60.0, 200.0))
            if (on && off > since) worn += Span(since, off)
            on = chance(watch)
            since = off + ms(between(40.0, 80.0))
            if (!on) continue
            var from = s.from + ms(normal(4.0, 9.0))
            if (chance(0.06)) from = s.from - ms(between(25.0, 60.0))
            val to = s.to + ms(normal(-1.0, 5.0))
            val awake = awakenings.filter { it.from > s.from && it.to < s.to && it.length > 5 * MIN && chance(0.6) }
            if (chance(0.05)) {
                val cut = from + ((to - from) * between(0.3, 0.8)).toLong()
                session(from, cut, awake.filter { it.to < cut })
                session(cut + ms(between(15.0, 50.0)), to, awake.filter { it.from > cut + 50 * MIN })
            } else {
                session(from, to, awake)
            }
        }
        if (on) worn += Span(since, end)
        for (w in worn) {
            var t = w.from
            while (t < w.to) {
                val until = minOf(t + HOUR, w.to)
                val samples = ArrayList<List<Long>>()
                var at = t
                while (at < until) {
                    samples += listOf(at - t, ((if (asleep(at)) normal(54.0, 4.0) else normal(76.0, 12.0)) + strain(at)).toLong())
                    at += 10 * MIN
                }
                keep("health.heart_rate", t, until, "$t", "app" to "com.example.watch", "samples" to samples)
                t = until
            }
        }
    }

    /** People who write, in an app and by text message, and things that connect. Drawn by dice of its own, so that the rest stays what it was. */
    private val dice = Random(seed * 31 + 7)

    /** Only this friend's number is never seen with a name in the list of calls. The app for texts knows it. */
    private fun number(n: Int, abroad: Boolean = false) = (if (abroad) "+99" else "0") + "5550${100 + n}"

    private fun company() {
        fun spread(a: Double, b: Double) = a + dice.nextDouble() * (b - a)
        val awake = sessions.sortedBy { it.from }
        fun notice(t: Long, app: String, kind: String, place: String, vararg fields: Pair<String, Any?>) {
            val id = "0|$app|1|$place|10@$t"
            event("phone.notices", t, "id" to id, "app" to app, "kind" to kind, "channel" to "messages", *fields)
        }
        for (s in awake) {
            if (dice.nextDouble() > 0.12) continue
            // Some friends write far more than others.
            val n = 1 + (dice.nextDouble() * dice.nextDouble() * 9).toInt()
            var t = s.from + 2_000
            repeat(1 + dice.nextInt(7)) {
                t += ms(spread(0.05, 0.6))
                if (t >= end) return@repeat
                val mine = dice.nextDouble() < 0.4
                notice(t, CHAT, "msg", "friend$n", "from" to if (mine) null else "Friend $n", "own" to true.takeIf { mine })
                if (up(t)) met += Contact("Friend $n", t, if (mine) "out_messages" else "in_messages")
            }
        }
        var t = start
        while (t < end) {
            t += ms(-ln(1 - dice.nextDouble()) * 220)
            if (t >= end || asleep(t)) continue
            when (dice.nextInt(4)) {
                0 -> {
                    val n = 1 + dice.nextInt(12)
                    notice(t, CHAT, "msg", "hikers", "from" to "Friend $n", "chat" to "The hikers")
                    if (up(t)) met += Contact("The hikers", t, "in_messages")
                }
                1 -> notice(t, "com.example.shop", "promo", "x", "channel" to "news")
                else -> {
                    // A text comes in whether the recorder is up or not. It is read from the phone's list later.
                    val n = if (dice.nextDouble() < 0.5) STRANGER else 9 + dice.nextInt(2)
                    val shop = dice.nextDouble() < 0.4
                    val out = !shop && dice.nextDouble() < 0.4
                    keep("phone.texts", t, t, "text$t", "way" to if (out) "out" else "in", "number" to if (shop) "AB-SHOPPE" else number(n, abroad = true), "length" to 20)
                    if (!out) notice(t + 1_500, "com.example.texts", "msg", "t$n$shop", "from" to if (shop) "AB-SHOPPE" else "Friend $n")
                    if (!shop) met += Contact("Friend $n", t, if (out) "out_texts" else "in_texts")
                }
            }
        }
        for ((i, s) in spoken.withIndex()) if (i % 4 != 3) notice(s.from - 5_000, CHAT, "call", "call", "from" to "Friend ${1 + i % 8}")
        // Earbuds on the way, and a car for whoever has one.
        val drives = dice.nextDouble() < 0.5
        for (trip in trips) if (trip.carried && trip.to < end && trip.to - trip.from > 8 * MIN) {
            val car = !trip.byFoot && drives && trip.to - trip.from < 3 * HOUR
            if (!car && dice.nextDouble() > 0.7) continue
            val name = if (car) "The car" else "Earbuds"
            val span = Span(trip.from + 30_000, trip.to - 20_000)
            event("phone.bluetooth", span.from, "connected" to true, "name" to name, "address" to "02:00:00:00:00:0${name.length % 10}")
            event("phone.bluetooth", span.to, "connected" to false, "name" to name, "address" to "02:00:00:00:00:0${name.length % 10}")
            connected += name to span
        }
    }

    // Last, because everything above has to be there first.
    init {
        zones[Long.MIN_VALUE] = home.rules.getOffset(java.time.Instant.ofEpochMilli(start)).totalSeconds / 60
        for ((day, minutes) in clocks.toSortedMap()) (start + day * DAY + 2 * HOUR).let { zones[it] = zone(it - 1) + minutes }
        live()
        if (phone) {
            carry()
            company()
        }
        var id = 0L
        val numbered = pages.flatMap { (stream, entries) -> entries.map { stream to it } }.sortedBy { it.second.t1 }.map { (stream, e) -> stream to Page(++id, e) }
        for ((stream, some) in numbered.groupBy({ it.first }, { it.second })) book[stream] = some.sortedBy { it.t0 }
    }
}
