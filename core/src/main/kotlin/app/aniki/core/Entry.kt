package app.aniki.core

/** How the body of a record is written. */
object Enc {
    /** UTF-8 JSON. */
    const val JSON = 0

    /** A packed series of numbers, see [SeriesCodec]. */
    const val SERIES = 1

    /** UTF-8 JSON, compressed with zlib. */
    const val ZJSON = 2
}

/**
 * One thing to store.
 *
 * [t0] and [t1] are wall-clock milliseconds since 1970 (UTC); [zone] is the local offset at [t0], in
 * minutes east of UTC. [key] names an imported item (a call, a sleep session), so that reading it
 * twice stores it once; anything the app measured itself has none.
 */
class Entry(
    val stream: String,
    val t0: Long,
    val t1: Long,
    val zone: Int,
    val n: Int,
    val enc: Int,
    val body: ByteArray,
    val key: String? = null,
) {
    init {
        require(t1 >= t0) { "$stream ends before it starts" }
    }

    companion object {
        fun json(stream: String, t: Long, zone: Int, vararg fields: Pair<String, Any?>): Entry =
            Entry(stream, t, t, zone, 1, Enc.JSON, Json.obj(*fields).toByteArray(Charsets.UTF_8))

        /** JSON of any size; it is compressed when that saves room. */
        fun packed(
            stream: String,
            t0: Long,
            t1: Long,
            zone: Int,
            n: Int,
            json: String,
            key: String? = null,
        ): Entry {
            val plain = json.toByteArray(Charsets.UTF_8)
            val small = Zlib.deflate(plain)
            return if (small.size < plain.size) {
                Entry(stream, t0, t1, zone, n, Enc.ZJSON, small, key)
            } else {
                Entry(stream, t0, t1, zone, n, Enc.JSON, plain, key)
            }
        }

        fun text(enc: Int, body: ByteArray): String = when (enc) {
            Enc.JSON -> String(body, Charsets.UTF_8)
            Enc.ZJSON -> String(Zlib.inflate(body), Charsets.UTF_8)
            else -> error("encoding $enc is not text")
        }
    }
}
