package app.aniki

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.core.SeriesBuffer
import app.aniki.core.Streams
import app.aniki.core.Weather
import app.aniki.record.sources.Skies
import app.aniki.store.Ledger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

private const val HOUR = 3_600_000L
private const val DAY = 24 * HOUR

/** Y4: each day gets the weather of the city that was nearest, and only what the file knows. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SkiesTest {
    private val ledger = Ledger(ApplicationProvider.getApplicationContext<Context>(), "phone", "a phone", "test", null)
    private val weather = Weather.of { File("../core/src/test/resources/weather.aniki").inputStream() }

    /** Days are counted from the first one in the file. On its clock, the first city is two hours ahead. */
    private fun at(day: Int, hour: Int) = (weather.first + day) * DAY + (hour - 2) * HOUR

    private fun was(day: Int, latitude: Double, longitude: Double) {
        val buffer = SeriesBuffer(Streams["phone.location"], { 120 }, maxSpanMs = DAY)
        for (hour in 9..10) buffer.add(at(day, hour), latitude, longitude, 20.0, Double.NaN, Double.NaN, 2.0)
        ledger.append(listOf(buffer.flush()!!))
    }

    private fun skies(day: Int) = Skies(ledger, weather, at(day, 12))
    private fun Skies.keep() = new().sumOf { ledger.append(it) }
    private fun kept() = ledger.read(Skies.STREAM, 0, Long.MAX_VALUE / 2).map { it.entry to Json.fields(Entry.text(it.entry.enc, it.entry.body)) }
    private fun days(city: String) = kept().filter { it.second["city"] == city }.map { (e, _) -> (Math.floorDiv(e.t0 + e.zone * 60_000L, DAY) - weather.first).toInt() }

    @Test
    fun eachDayGetsTheWeatherOfTheNearestCity() {
        assertEquals("nobody knows where it was", 0, skies(30).keep())
        was(1, 10.1, 20.1)
        was(15, 50.0, 50.0)
        was(20, -30.4, 150.2)
        val before = skies(25)
        before.keep()
        assertEquals("the days without a position are spent where the last one was, for a while", (1..11).toList(), days("Exampleville"))
        assertEquals("up to yesterday", (20..24).toList(), days("Sampleton"))

        val (entry, said) = kept().first { it.second["city"] == "Exampleville" }
        assertEquals("a day goes from midnight to midnight there", listOf(at(1, 0), at(2, 0) - 1, 120L), listOf(entry.t0, entry.t1, entry.zone.toLong()))
        val real = weather.of(weather.cities[0]).on(weather.first + 1)
        for ((name, value) in real) assertEquals(name, value, (said[name] as Number).toDouble(), 0.005)

        assertEquals("nothing comes twice", 0, skies(25).keep())
        assertEquals("a new day brings one more", 1, skies(26).keep())
        ledger.append(listOf(Entry.packed("phone.photos", at(13, 15), at(13, 15), 120, 1, Json.obj("kind" to "photo", "latitude" to 10.0, "longitude" to 20.0), "a")))
        assertNotEquals("old photos can fill a gap", before.mark, skies(25).mark)
        assertEquals(2, skies(26).keep())
        assertEquals((1..14).toList() - 12, days("Exampleville"))
    }

    @Test
    fun whatTheFileDoesNotKnowComesWithTheNext() {
        was(33, 10.1, 20.1)
        skies(60).keep()
        // The 34th day is one of those that the sample leaves empty, and with the 39th it ends.
        assertEquals(listOf(33, 35, 36, 37, 38, 39), days("Exampleville"))
    }
}
