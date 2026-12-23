package app.aniki.core

import java.io.DataInputStream
import java.io.EOFException
import java.io.InputStream

/**
 * The weather and the air of many cities, day by day, as tools/weather.py packs them (Y4). The whole file comes with the
 * app, and only the block of the city that is asked for is unpacked.
 */
class Weather private constructor(
    /** The first day in it, counted from 1970, and how many there are. */
    val first: Long, val days: Int,
    /** The day on which it was made. */
    val made: Long,
    private val columns: List<Column>, val cities: List<City>, val sources: List<String>, private val begin: Long, private val open: () -> InputStream,
) {
    val last get() = first + days - 1

    /** What a byte in one of the columns stands for. */
    private class Column(val name: String, val square: Boolean, val step: Double, val begin: Double) {
        fun read(byte: Int): Double = (byte - 1).toDouble().let { begin + step * if (square) it * it else it }
    }

    class City(val name: String, val country: String, val latitude: Double, val longitude: Double, val zone: String, internal val at: Long, internal val length: Int) {
        fun metresTo(fix: Fix): Double = Fix(0, latitude, longitude, 0.0).metresTo(fix)
    }

    /** The nearest city, if it is so near that it has the same weather. */
    fun nearest(fix: Fix): City? = cities.minByOrNull { it.metresTo(fix) }?.takeIf { it.metresTo(fix) <= REACH }

    /** All days of one city. */
    fun of(city: City): Days {
        val block = DataInputStream(open()).use { it.pass(begin + city.at).some(city.length) }
        return Days(Zlib.inflate(block))
    }

    inner class Days internal constructor(private val plain: ByteArray) {
        init {
            require(plain.size == columns.size * days) { "the weather file is damaged" }
            for (c in columns.indices) for (i in 1 until days) plain[c * days + i] = (plain[c * days + i] + plain[c * days + i - 1]).toByte()
        }

        /** What is known of [day], by the names of the columns. */
        fun on(day: Long): Map<String, Double> {
            if (day !in first..last) return emptyMap()
            return columns.withIndex().mapNotNull { (c, column) -> (plain[c * days + (day - first).toInt()].toInt() and 255).takeIf { it > 0 }?.let { column.name to column.read(it) } }.toMap()
        }
    }

    companion object {
        private const val MAGIC = "ANIKI WEATHER 1\n"
        private const val REACH = 100_000.0

        /** Reads what stands at the beginning. [open] is called again for each city that is asked for. */
        fun of(open: () -> InputStream): Weather = DataInputStream(open()).use { from ->
            require(from.some(MAGIC.length).toString(Charsets.US_ASCII) == MAGIC) { "this isn't a file with weather" }
            val long = from.readInt()
            require(long in 1..5_000_000) { "the weather file is damaged" }
            val head = Json.fields(Zlib.inflate(from.some(long)).toString(Charsets.UTF_8))
            fun rows(name: String) = (head[name] as List<*>).map { it as List<*> }
            Weather(
                number(head["first"]).toLong(), number(head["days"]).toInt(), number(head["made"]).toLong(),
                rows("columns").map { (name, _, kind, step, begin) -> Column("$name", kind == "square", number(step), number(begin)) },
                rows("cities").map { c -> City("${c[0]}", "${c[1]}", number(c[2]), number(c[3]), "${c[4]}", number(c[5]).toLong(), number(c[6]).toInt()) },
                (head["sources"] as List<*>).map { "$it" }, MAGIC.length + 4L + long, open,
            )
        }

        private fun number(x: Any?): Double = (x as Number).toDouble()

        private fun DataInputStream.some(n: Int): ByteArray = ByteArray(n).also { readFully(it) }

        private fun DataInputStream.pass(n: Long): DataInputStream {
            var left = n
            while (left > 0) {
                val went = skip(left)
                if (went > 0) left -= went else if (read() < 0) throw EOFException("the weather file is cut off") else left--
            }
            return this
        }
    }
}
