package app.aniki.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class FormatTest {
    @Test
    fun seriesComesBackAsItWentIn() {
        val random = Random(4)
        repeat(200) {
            val n = 1 + random.nextInt(600)
            var t = 1_797_900_000_000L
            val times = LongArray(n) {
                t += random.nextInt(5_000) - 300 // batches overlap now and then
                t
            }
            val decimals = intArrayOf(random.nextInt(7), 0, 2)
            val channels = Array(3) { c ->
                val scale = Math.pow(10.0, decimals[c].toDouble())
                DoubleArray(n) { if (random.nextInt(9) == 0) Double.NaN else Math.rint(random.nextGaussian() * 1000 * scale) / scale }
            }
            val back = SeriesCodec.decode(SeriesCodec.encode(Series(times, channels), decimals), times[0])
            assertArrayEquals(times, back.times)
            for (c in 0..2) assertArrayEquals(channels[c], back.channels[c], 1e-9)
        }
    }

    /** tools/test_ledger.py reads the same bytes. A change here would leave years of data unreadable. */
    @Test
    fun theFormatNeverChanges() {
        val series = Series(
            longArrayOf(1_797_922_800_000, 1_797_922_801_000, 1_797_922_800_990, 1_797_922_802_000),
            arrayOf(doubleArrayOf(1000.0, Double.NaN, 900.0, 1010.0), doubleArrayOf(-0.25, 0.5, Double.NaN, 12.75)),
        )
        assertEquals("01000200020400d00f13e40fd10f00c801dd01329701009313", SeriesCodec.encode(series, intArrayOf(0, 2)).joinToString("") { "%02x".format(it) })
    }

    @Test
    fun aSteadySignalTakesLittleRoom() {
        val times = LongArray(3600) { 1_797_900_000_000L + it * 1000L }
        val heart = DoubleArray(3600) { 60.0 + (it / 200) % 5 }
        val bytes = SeriesCodec.encode(Series(times, arrayOf(heart)), intArrayOf(0))
        assertTrue("an hour of heart rate took ${bytes.size} bytes", bytes.size < 200)
    }

    @Test
    fun aDamagedSeriesIsRefused() {
        val good = SeriesCodec.encode(Series(longArrayOf(0, 5), arrayOf(doubleArrayOf(1.0, 2.0))), intArrayOf(0))
        assertThrows(IllegalArgumentException::class.java) { SeriesCodec.decode(good.copyOf(good.size - 1), 0) }
        assertThrows(IllegalArgumentException::class.java) { SeriesCodec.decode(byteArrayOf(9, 0, 1, 1), 0) }
    }

    @Test
    fun jsonLeavesOutWhatIsUnknown() {
        assertEquals("""{"a":1,"b":[1,2.5,null],"c":"q\"\n"}""", Json.obj("a" to 1, "gone" to null, "nan" to Double.NaN, "b" to listOf(1, 2.5, null), "c" to "q\"\n"))
        assertEquals("""{"lux":21.3,"big":4096}""", Json.obj("lux" to 21.299999237060547, "big" to 4096.0))
        assertEquals("""{"lat":19.076090123}""", Json.obj("lat" to 19.076090123))
    }

    @Test
    fun jsonIsReadAsItWasWritten() {
        val whole = mapOf("a" to 1L, "b" to listOf(1L, 2.5, null, true, emptyList<Any>()), "c" to "q\"\\\n\u2028é😀", "d" to mapOf("e" to -3L, "f" to 1.5e-7), "g" to emptyMap<String, Any>())
        assertEquals(whole, Json.read(Json.write(whole)))
        assertEquals(mapOf("text" to "a/b\tA", "n" to null), Json.read(""" { "text" : "a\/b\t\u0041" , "n":null } """))
        for (broken in listOf("", "{", "[1,]", "{\"a\"}", "[1] 2", "nul", "\"open", "{\"a\":1,}", "[1 2]")) {
            assertThrows("$broken", IllegalArgumentException::class.java) { Json.read(broken) }
        }
    }

    @Test
    fun longTextIsCompressedAndReadable() {
        val json = Json.write(List(500) { mapOf("app" to "org.example.reader", "at" to it) })
        val entry = Entry.packed("phone.apps", 10, 20, 570, 500, json)
        assertEquals(Enc.ZJSON, entry.enc)
        assertTrue(entry.body.size < json.length / 4)
        assertEquals(json, Entry.text(entry.enc, entry.body))
        assertEquals(Enc.JSON, Entry.packed("phone.apps", 10, 20, 570, 1, "{}").enc)
    }

    @Test
    fun bufferSplitsWhereTheZoneOrTheClockChanges() {
        val spec = Streams["phone.light"]
        var zone = 570
        val buffer = SeriesBuffer(spec, { zone }, maxCount = 100, maxSpanMs = 60_000)
        assertNull(buffer.flush())
        assertNull(buffer.add(1_000, 5.0))
        assertNull(buffer.add(2_000, 6.0))
        zone = 0 // landed in London
        val before = buffer.add(3_000, 7.0)!!
        assertEquals(570, before.zone)
        assertEquals(2, before.n)
        assertEquals(1_000L, before.t0)
        assertEquals(2_000L, before.t1)
        val back = buffer.add(-50_000, 8.0)!! // the clock was put back
        assertEquals(1, back.n)
        val span = buffer.add(20_000, 9.0)!!
        assertEquals(1, span.n)
        assertEquals(1, buffer.size)
        assertThrows(IllegalArgumentException::class.java) { buffer.add(21_000, 1.0, 2.0) }
    }

    @Test
    fun bufferKeepsOrderWhenItGrows() {
        val buffer = SeriesBuffer(Streams["phone.light"], { 570 }, maxCount = 1000)
        repeat(1000) { assertNull(buffer.add(it * 100L, it.toDouble())) }
        val entry = buffer.add(100_000, 1.0)!!
        val back = SeriesCodec.decode(entry.body, entry.t0)
        assertEquals(1000, back.size)
        assertEquals(999.0, back.channels[0][999], 0.0)
    }

    @Test
    fun entryRefusesToEndBeforeItStarts() {
        assertThrows(IllegalArgumentException::class.java) { Entry("x", 5, 4, 0, 1, 0, ByteArray(0)) }
    }
}
