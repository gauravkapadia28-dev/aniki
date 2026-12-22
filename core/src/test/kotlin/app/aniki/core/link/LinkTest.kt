package app.aniki.core.link

import app.aniki.core.Entry
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class LinkTest {
    private class Watch(count: Int) : Outbox {
        override val device = Device("watch-uid", "watch", "Test watch", "0.1")
        val rows = (1..count).map {
            Row(it * 2L, Entry("watch.motion", 1000L * it, 1000L * it + 500, 570, 10, 1, ByteArray(3000) { b -> (b * it).toByte() }, if (it % 5 == 0) "k$it" else null), 1000L * it + 900)
        }
        var confirmed = -1L
        var offset = 0L
        override fun rowsAfter(id: Long, maxBytes: Int): List<Row> {
            var size = 0
            return rows.filter { it.id > id }.takeWhile { row -> (size == 0 || size < maxBytes).also { size += row.entry.body.size } }
        }
        override fun lives() = listOf(LifeRow(1, 5, 900, "0.1", "started", null), LifeRow(2, 950, 990, "0.1", "restarted", "low memory"))
        override fun clock(offsetMs: Long, roundTripMs: Long) { offset = offsetMs }
        override fun stored(id: Long) { confirmed = id }
    }

    private class Phone(var failAfter: Int = Int.MAX_VALUE) : Inbox {
        override val device = Device("phone-uid", "phone", "Test phone", "0.1")
        val rows = mutableListOf<Row>()
        var lives = emptyList<LifeRow>()
        override fun last(device: Device) = rows.lastOrNull()?.id ?: 0
        override fun lives(device: Device, lives: List<LifeRow>) { this.lives = lives }
        override fun store(device: Device, rows: List<Row>) {
            if (this.rows.size >= failAfter) throw IOException("disk full")
            this.rows += rows
        }
    }

    /** Runs both ends on their own thread, as they do on two devices. */
    private fun run(watch: Outbox, phone: Inbox, spoil: (OutputStream) -> OutputStream = { it }): Pair<Result<Sent>, Result<Pair<Device, Int>>> {
        val toPhone = PipedOutputStream()
        val atPhone = PipedInputStream(toPhone, 1 shl 20)
        val toWatch = PipedOutputStream()
        val atWatch = PipedInputStream(toWatch, 1 shl 20)
        val pool = Executors.newFixedThreadPool(2)
        fun <T> side(close: List<AutoCloseable>, work: () -> T) = pool.submit(Callable { try { work() } finally { close.forEach { runCatching { it.close() } } } })
        val sending = side(listOf<AutoCloseable>(toPhone, atWatch)) { Link.send(atWatch, spoil(toPhone), watch) { 1_000_000L } }
        val receiving = side(listOf<AutoCloseable>(toWatch, atPhone)) { Link.receive(atPhone, toWatch, phone) { 1_042_000L } }
        fun <T> result(f: java.util.concurrent.Future<T>) = try { Result.success(f.get(20, TimeUnit.SECONDS)) } catch (e: ExecutionException) { Result.failure(e.cause!!) }
        return (result(sending) to result(receiving)).also { pool.shutdownNow() }
    }

    @Test
    fun everythingArrivesOnceAndInOrder() {
        val watch = Watch(400)
        val phone = Phone()
        val (sent, received) = run(watch, phone)
        assertEquals(400, sent.getOrThrow().rows)
        assertEquals("watch-uid" to 400, received.getOrThrow().let { it.first.uid to it.second })
        assertEquals(watch.rows.map { it.id }, phone.rows.map { it.id })
        assertArrayEquals(watch.rows[77].entry.body, phone.rows[77].entry.body)
        assertEquals("k5", phone.rows[4].entry.key)
        assertEquals(570, phone.rows[4].entry.zone)
        assertEquals(watch.rows[4].seen, phone.rows[4].seen)
        assertEquals(800L, watch.confirmed)
        assertEquals("the phone's clock is 42 s ahead", 42_000L, watch.offset)
        assertEquals(listOf(null, "low memory"), phone.lives.map { it.ended })

        val again = run(watch, phone)
        assertEquals("nothing new, nothing sent", 0, again.first.getOrThrow().rows)
        assertEquals(400, phone.rows.size)
    }

    @Test
    fun aBrokenTransferGoesOnWhereItStopped() {
        val watch = Watch(400)
        val phone = Phone(failAfter = 100)
        val (sent, received) = run(watch, phone)
        assertTrue(sent.isFailure && received.isFailure)
        val kept = phone.rows.size
        assertTrue(kept in 100 until 400)
        assertEquals("only what is on the phone is confirmed", phone.rows.last().id, watch.confirmed)
        phone.failAfter = Int.MAX_VALUE
        assertEquals(400 - kept, run(watch, phone).first.getOrThrow().rows)
        assertEquals(watch.rows.map { it.id }, phone.rows.map { it.id })
    }

    @Test
    fun aDamagedBatchIsNotStored() {
        val phone = Phone()
        val (sent, received) = run(Watch(5), phone) { out ->
            object : OutputStream() {
                var seen = 0
                override fun write(b: Int) = out.write(b)
                override fun write(b: ByteArray, off: Int, len: Int) {
                    val copy = b.copyOfRange(off, off + len)
                    seen += len
                    if (len > 5_000) copy[len / 2] = (copy[len / 2] + 1).toByte()
                    out.write(copy)
                }
                override fun flush() = out.flush()
            }
        }
        assertTrue(received.exceptionOrNull() is LinkException)
        assertTrue(sent.isFailure)
        assertEquals(0, phone.rows.size)
    }

    @Test
    fun anUnknownVersionIsTurnedAway() {
        val out = java.io.ByteArrayOutputStream()
        Wire(InputStream.nullInputStream(), out).send(Wire.HELLO, app.aniki.core.Bytes().apply {
            unsigned(99); text("u"); text("watch"); text("w"); text("9")
        }.toByteArray())
        assertThrows(LinkException::class.java) {
            Link.receive(out.toByteArray().inputStream(), java.io.ByteArrayOutputStream(), Phone()) { 0L }
        }
    }

    @Test
    fun noiseIsNotMistakenForAWatch() {
        assertThrows(LinkException::class.java) {
            Link.receive("GET / HTTP/1.1\r\nHost: x\r\n\r\n".toByteArray().inputStream(), java.io.ByteArrayOutputStream(), Phone()) { 0L }
        }
    }
}
