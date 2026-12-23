package app.aniki.record.sources

import android.content.Context
import app.aniki.core.Doors
import app.aniki.core.Entry
import app.aniki.core.Fix
import app.aniki.core.Json
import app.aniki.core.SeriesCodec
import app.aniki.core.Weather
import app.aniki.record.Errand
import app.aniki.record.Group
import app.aniki.record.Recording
import app.aniki.record.Way
import app.aniki.store.Ledger
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * The weather and the air of the city nearest to where the phone was (Y4). Both come in a file inside the app, with some
 * hundred other cities. So nothing is fetched, and nobody learns which city it is. Each newer version of Aniki brings the
 * days that have passed since the last.
 */
class CityWeather : Errand("weather", "Weather and air", "Of the nearest large city, day by day, from a file that comes inside Aniki. Nothing is fetched, and nobody learns which city it is.", Group.PLACES, Way.KEPT) {
    override val heavy get() = true
    override val patience get() = 5 * 60_000L

    override fun missing(context: Context): String? = if (FILE in context.assets.list("").orEmpty()) null else "This version of Aniki came without the file"

    override fun run(r: Recording) {
        val weather = open(r.context)
        val skies = Skies(r.ledger, weather, r.now())
        if (r.ledger.mark(MARK) == skies.mark) return
        r.look(Doors.WEATHER) { look ->
            for (some in skies.new()) {
                if (Thread.interrupted()) throw InterruptedException()
                look.saw(some.size)
                look.keep(some)
            }
        }
        r.ledger.mark(MARK, skies.mark)
    }

    internal companion object {
        private const val FILE = "weather.aniki"
        private const val MARK = "weather.until"

        private fun open(context: Context) = Weather.of { context.assets.open(FILE) }

        /** Whom the numbers come from, as their licences want it said. */
        fun credits(context: Context): List<String> = runCatching { open(context).sources }.getOrDefault(emptyList())
    }
}

/** Works out from the positions in the [ledger] which city was the nearest on each day, and what its weather was. */
internal class Skies(private val ledger: Ledger, private val weather: Weather, now: Long) {
    private val last = minOf(weather.last, Math.floorDiv(now, DAY) - 1)

    /** As long as this is the same, there is nothing new to find: neither in the file nor among old photos. */
    val mark = "${weather.made}|$last|${ledger.lastOf("phone.photos")}"

    private class Seen(val day: Long, val fix: Fix)

    private val near = HashMap<Pair<Int, Int>, Weather.City?>()
    private val days = HashMap<Weather.City, Weather.Days>()

    /** Many positions lie close together, so a city is looked for once in each tenth of a degree. */
    private fun city(fix: Fix) = near.getOrPut((fix.latitude * 10).roundToInt() to (fix.longitude * 10).roundToInt()) { weather.nearest(fix) }

    /** What the ledger doesn't have yet, four weeks at a time. */
    fun new(): Sequence<List<Entry>> = sequence {
        val first = maxOf(weather.first, Math.floorDiv(ledger.earliest(WHERE, 0) ?: return@sequence, DAY))
        var here: Weather.City? = null
        var since = Long.MIN_VALUE / 2
        for (from in first..last step WEEKS) {
            val to = minOf(from + WEEKS - 1, last)
            val seen = seen(from, to).groupBy { it.day }
            val found = (from..to).flatMap { day ->
                val some = seen[day]?.map { city(it.fix) }
                if (some != null) {
                    here = some.last()
                    since = day
                }
                // Whoever stays in one place gives no positions. Where they were is still where they are, for a while.
                (some?.filterNotNull()?.distinct() ?: listOfNotNull(here.takeIf { day - since <= WHILE })).mapNotNull { entry(it, day) }
            }
            val known = ledger.known(STREAM, found.map { it.key!! })
            yield(found.filter { it.key !in known })
        }
    }

    private fun seen(from: Long, to: Long): List<Seen> {
        val a = (from - 1) * DAY
        val b = (to + 2) * DAY
        val positions = ledger.read("phone.location", a, b, Int.MAX_VALUE).flatMap { s ->
            val series = SeriesCodec.decode(s.entry.body, s.entry.t0)
            List(series.size) { i -> Seen(Math.floorDiv(series.times[i] + s.entry.zone * 60_000L, DAY), Fix(series.times[i], series.channels[0][i], series.channels[1][i], 0.0)) }
        }
        val photos = ledger.read("phone.photos", a, b, Int.MAX_VALUE).mapNotNull { s ->
            val o = Json.fields(Entry.text(s.entry.enc, s.entry.body))
            val latitude = o["latitude"] as? Number
            val longitude = o["longitude"] as? Number
            if (latitude == null || longitude == null) null else Seen(Math.floorDiv(s.entry.t0 + s.entry.zone * 60_000L, DAY), Fix(s.entry.t0, latitude.toDouble(), longitude.toDouble(), 0.0))
        }
        return (positions + photos).filter { it.day in from..to }.sortedBy { it.fix.t }
    }

    private fun entry(city: Weather.City, day: Long): Entry? {
        val said = days.getOrPut(city) { weather.of(city) }.on(day)
        // The air is known some days before the weather. The next file has both.
        if ("high" !in said) return null
        val zone = runCatching { ZoneId.of(city.zone) }.getOrDefault(ZoneOffset.UTC)
        val from = LocalDate.ofEpochDay(day).atStartOfDay(zone)
        val to = LocalDate.ofEpochDay(day + 1).atStartOfDay(zone).toInstant().toEpochMilli() - 1
        val fields = listOf("city" to city.name, "country" to city.country) + said.map { (name, value) -> name to (value * 100).roundToLong() / 100.0 }
        return Entry.packed(STREAM, from.toInstant().toEpochMilli(), to, from.offset.totalSeconds / 60, 1, Json.obj(*fields.toTypedArray()), "${city.name}|${city.latitude}|${city.longitude}@$day")
    }

    companion object {
        const val STREAM = "world.weather"
        private val WHERE = listOf("phone.location", "phone.photos")
        private const val DAY = 24 * 60 * 60_000L
        private const val WEEKS = 28L
        private const val WHILE = 10
    }
}
