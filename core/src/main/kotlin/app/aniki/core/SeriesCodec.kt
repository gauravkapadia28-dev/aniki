package app.aniki.core

import java.io.ByteArrayOutputStream

/** Numbers over time. [channels] holds one array per column; NaN means the value is missing. */
class Series(val times: LongArray, val channels: Array<DoubleArray>) {
    init {
        require(channels.all { it.size == times.size }) { "columns of different lengths" }
    }

    val size get() = times.size
}

/**
 * Packs a [Series] into few bytes and back, without losing anything beyond the decimals each column keeps.
 *
 * Layout: version (1 byte), flags (1 byte, bit 0 = the rest is compressed with zlib), then
 * column count, decimals per column, sample count, the gaps between times, and each column in turn.
 * Numbers are whole after scaling by the decimals and stored as the difference from the one before.
 * tools/ledger.py reads the same format.
 */
object SeriesCodec {
    private const val VERSION = 1
    private const val COMPRESSED = 1

    fun encode(series: Series, decimals: IntArray): ByteArray {
        require(decimals.size == series.channels.size) { "one decimals value per column" }
        require(series.size > 0) { "an empty series" }
        val body = Bytes()
        body.unsigned(series.channels.size.toLong())
        decimals.forEach { body.unsigned(it.toLong()) }
        body.unsigned(series.size.toLong())
        var last = series.times[0]
        for (t in series.times) {
            body.signed(t - last)
            last = t
        }
        series.channels.forEachIndexed { c, values ->
            val scale = scale(decimals[c])
            var before = 0L
            for (v in values) {
                if (v.isNaN()) {
                    body.unsigned(0)
                } else {
                    val whole = Math.round(v * scale)
                    body.unsigned(zigzag(whole - before) + 1)
                    before = whole
                }
            }
        }
        val plain = body.toByteArray()
        val small = Zlib.deflate(plain)
        val compressed = small.size < plain.size
        return byteArrayOf(VERSION.toByte(), if (compressed) COMPRESSED.toByte() else 0) + (if (compressed) small else plain)
    }

    /** With how many decimals each column of a stored series is written. */
    fun decimals(bytes: ByteArray): IntArray {
        val rest = bytes.copyOfRange(2, bytes.size)
        val input = Reader(if (bytes[1].toInt() and COMPRESSED != 0) Zlib.inflate(rest) else rest)
        return IntArray(input.unsigned().toInt()) { input.unsigned().toInt() }
    }

    /** [t0] is the time of the first sample, which the record keeps beside the body. */
    fun decode(bytes: ByteArray, t0: Long): Series {
        require(bytes.size > 2 && bytes[0].toInt() == VERSION) { "not a version $VERSION series" }
        val rest = bytes.copyOfRange(2, bytes.size)
        val input = Reader(if (bytes[1].toInt() and COMPRESSED != 0) Zlib.inflate(rest) else rest)
        val columns = input.unsigned().toInt()
        val decimals = IntArray(columns) { input.unsigned().toInt() }
        val count = input.unsigned().toInt()
        val times = LongArray(count)
        var t = t0
        for (i in 0 until count) {
            t += input.signed()
            times[i] = t
        }
        val channels = Array(columns) { c ->
            val scale = scale(decimals[c])
            var before = 0L
            DoubleArray(count) {
                val code = input.unsigned()
                if (code == 0L) {
                    Double.NaN
                } else {
                    before += unzigzag(code - 1)
                    before / scale
                }
            }
        }
        return Series(times, channels)
    }

    private fun scale(decimals: Int): Double {
        require(decimals in 0..9) { "decimals out of range" }
        var s = 1.0
        repeat(decimals) { s *= 10.0 }
        return s
    }
}

internal fun zigzag(v: Long): Long = (v shl 1) xor (v shr 63)

internal fun unzigzag(v: Long): Long = (v ushr 1) xor -(v and 1)

/** Writes whole numbers in as few bytes as they need. */
class Bytes {
    private val out = ByteArrayOutputStream()

    fun unsigned(value: Long) {
        var v = value
        while (v and 0x7f.inv().toLong() != 0L) {
            out.write(((v and 0x7f) or 0x80).toInt())
            v = v ushr 7
        }
        out.write(v.toInt())
    }

    fun signed(value: Long) = unsigned(zigzag(value))

    fun raw(bytes: ByteArray, length: Boolean = true) {
        if (length) unsigned(bytes.size.toLong())
        out.write(bytes, 0, bytes.size)
    }

    fun text(s: String) = raw(s.toByteArray(Charsets.UTF_8))

    val size get() = out.size()

    fun toByteArray(): ByteArray = out.toByteArray()
}

/** Reads what [Bytes] wrote. */
class Reader(private val bytes: ByteArray) {
    private var at = 0

    val done get() = at >= bytes.size

    fun unsigned(): Long {
        var result = 0L
        var shift = 0
        while (true) {
            require(at < bytes.size && shift < 64) { "damaged number" }
            val b = bytes[at++].toLong()
            result = result or ((b and 0x7f) shl shift)
            if (b and 0x80 == 0L) return result
            shift += 7
        }
    }

    fun signed(): Long = unzigzag(unsigned())

    fun raw(): ByteArray {
        val length = unsigned()
        require(length in 0..(bytes.size - at).toLong()) { "damaged length" }
        return bytes.copyOfRange(at, at + length.toInt()).also { at += length.toInt() }
    }

    fun text(): String = String(raw(), Charsets.UTF_8)
}
