package app.aniki.core.link

import app.aniki.core.Bytes
import app.aniki.core.Entry
import app.aniki.core.Reader
import java.io.InputStream
import java.io.OutputStream

/** A device that records. [uid] is made up at install time, so it says nothing about the hardware. */
class Device(val uid: String, val kind: String, val label: String, val app: String)

/** A stored record with its number on the device that recorded it. */
class Row(val id: Long, val entry: Entry, val seen: Long)

/** One run of the recorder, sent along so the phone knows when the watch was not recording. */
class LifeRow(val id: Long, val started: Long, val alive: Long, val app: String, val reason: String, val ended: String?)

/** The watch's side: what there is to send. */
interface Outbox {
    val device: Device

    /** Records after [id] in order, up to about [maxBytes] but at least one if there is any. */
    fun rowsAfter(id: Long, maxBytes: Int): List<Row>

    fun lives(): List<LifeRow>

    /** The phone's clock minus the watch's, in milliseconds, and how long the question took. */
    fun clock(offsetMs: Long, roundTripMs: Long)

    /** Everything up to [id] is safely stored on the phone. */
    fun stored(id: Long)
}

/** The phone's side: where it goes. */
interface Inbox {
    val device: Device

    /** The highest number already stored for this device, or 0. */
    fun last(device: Device): Long

    fun lives(device: Device, lives: List<LifeRow>)

    /** Stores all [rows] or none, then returns. */
    fun store(device: Device, rows: List<Row>)
}

class Sent(val rows: Int, val bytes: Long, val offsetMs: Long, val roundTripMs: Long)

/**
 * Hands records from the watch to the phone over any two-way stream.
 *
 * The phone says what it already has, the watch sends the rest in batches, and each batch is confirmed
 * only after it is on the phone's disk. A broken connection therefore costs nothing: the next one goes on
 * from the last confirmed batch. Nothing here knows about Bluetooth, so all of it is tested without it.
 */
object Link {
    const val VERSION = 1

    /** Names this service to the other device. Made up for this app. */
    const val SERVICE = "5f1c7a52-3c0e-4b0e-9d5b-0a4e1b8c2d10"

    private const val BATCH = 192 * 1024
    private const val PINGS = 5

    /** Runs on the watch. [now] is the watch's clock. */
    fun send(input: InputStream, output: OutputStream, outbox: Outbox, now: () -> Long): Sent {
        val wire = Wire(input, output)
        wire.send(Wire.HELLO, hello(outbox.device))
        val welcome = Reader(wire.receive(Wire.WELCOME))
        val version = welcome.unsigned().toInt()
        if (version != VERSION) throw LinkException("the phone speaks version $version, the watch $VERSION")
        device(welcome)
        var last = welcome.unsigned()

        var offset = 0L
        var best = Long.MAX_VALUE
        repeat(PINGS) {
            val asked = now()
            wire.send(Wire.PING)
            val there = Reader(wire.receive(Wire.PONG)).signed()
            val back = now()
            if (back - asked < best) {
                best = back - asked
                offset = there - (asked + back) / 2
            }
        }
        outbox.clock(offset, best)
        wire.send(Wire.LIVES, lives(outbox.lives()))

        var count = 0
        var bytes = 0L
        outbox.stored(last)
        while (true) {
            val batch = outbox.rowsAfter(last, BATCH)
            if (batch.isEmpty()) break
            val body = rows(batch)
            wire.send(Wire.ROWS, body)
            val stored = Reader(wire.receive(Wire.STORED)).unsigned()
            if (stored < batch.last().id) throw LinkException("the phone stored up to $stored, not ${batch.last().id}")
            last = batch.last().id
            outbox.stored(last)
            count += batch.size
            bytes += body.size
        }
        wire.send(Wire.BYE)
        return Sent(count, bytes, offset, best)
    }

    /** Runs on the phone until the watch says goodbye. [now] is the phone's clock. Returns the watch and how many records came. */
    fun receive(input: InputStream, output: OutputStream, inbox: Inbox, now: () -> Long): Pair<Device, Int> {
        val wire = Wire(input, output)
        val greeting = Reader(wire.receive(Wire.HELLO))
        val version = greeting.unsigned().toInt()
        val from = device(greeting)
        wire.send(
            Wire.WELCOME,
            Bytes().apply {
                raw(hello(inbox.device), length = false)
                unsigned(if (version == VERSION) inbox.last(from) else 0)
            }.toByteArray(),
        )
        if (version != VERSION) throw LinkException("the watch speaks version $version, the phone $VERSION")
        var count = 0
        while (true) {
            val frame = wire.receive()
            when (frame.type) {
                Wire.PING -> wire.send(Wire.PONG, Bytes().apply { signed(now()) }.toByteArray())
                Wire.LIVES -> inbox.lives(from, lives(Reader(frame.body)))
                Wire.ROWS -> {
                    val batch = rows(Reader(frame.body))
                    inbox.store(from, batch)
                    count += batch.size
                    wire.send(Wire.STORED, Bytes().apply { unsigned(batch.last().id) }.toByteArray())
                }
                Wire.BYE -> return from to count
                else -> throw LinkException("unexpected frame ${frame.type}")
            }
        }
    }

    private fun hello(d: Device): ByteArray = Bytes().apply {
        unsigned(VERSION.toLong())
        text(d.uid)
        text(d.kind)
        text(d.label)
        text(d.app)
    }.toByteArray()

    private fun device(r: Reader) = Device(r.text(), r.text(), r.text(), r.text())

    private fun lives(list: List<LifeRow>): ByteArray = Bytes().apply {
        unsigned(list.size.toLong())
        for (l in list) {
            unsigned(l.id)
            signed(l.started)
            signed(l.alive)
            text(l.app)
            text(l.reason)
            text(l.ended ?: "")
        }
    }.toByteArray()

    private fun lives(r: Reader): List<LifeRow> = List(r.unsigned().toInt()) {
        LifeRow(r.unsigned(), r.signed(), r.signed(), r.text(), r.text(), r.text().ifEmpty { null })
    }

    internal fun rows(rows: List<Row>): ByteArray = Bytes().apply {
        val names = rows.map { it.entry.stream }.distinct()
        unsigned(names.size.toLong())
        names.forEach { text(it) }
        unsigned(rows.size.toLong())
        var id = 0L
        var t = 0L
        for (row in rows) {
            val e = row.entry
            unsigned(row.id - id)
            unsigned(names.indexOf(e.stream).toLong())
            signed(e.t0 - t)
            unsigned(e.t1 - e.t0)
            signed(e.zone.toLong())
            unsigned(e.n.toLong())
            unsigned(e.enc.toLong())
            text(e.key ?: "")
            signed(row.seen - e.t1)
            raw(e.body)
            id = row.id
            t = e.t0
        }
    }.toByteArray()

    internal fun rows(r: Reader): List<Row> {
        val names = List(r.unsigned().toInt()) { r.text() }
        var id = 0L
        var t = 0L
        val rows = List(r.unsigned().toInt()) {
            id += r.unsigned()
            val name = names[r.unsigned().toInt()]
            t += r.signed()
            val t1 = t + r.unsigned()
            val zone = r.signed().toInt()
            val n = r.unsigned().toInt()
            val enc = r.unsigned().toInt()
            val key = r.text().ifEmpty { null }
            val seen = t1 + r.signed()
            Row(id, Entry(name, t, t1, zone, n, enc, r.raw(), key), seen)
        }
        if (rows.isEmpty() || !r.done) throw LinkException("a damaged batch")
        return rows
    }
}
