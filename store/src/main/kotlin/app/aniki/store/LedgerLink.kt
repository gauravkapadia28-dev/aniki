package app.aniki.store

import app.aniki.core.Entry
import app.aniki.core.link.Device
import app.aniki.core.link.Inbox
import app.aniki.core.link.LifeRow
import app.aniki.core.link.Outbox
import app.aniki.core.link.Row

/** The watch's ledger as the source of a transfer. */
class LedgerOutbox(
    private val ledger: Ledger,
    private val zone: () -> Int,
    private val now: () -> Long = System::currentTimeMillis,
) : Outbox {
    override val device get() = ledger.device

    override fun rowsAfter(id: Long, maxBytes: Int): List<Row> = ledger.rowsAfter(id, maxBytes)

    override fun lives(): List<LifeRow> = ledger.lifeRows()

    /** Stored before the records go out, so it travels with them. */
    override fun clock(offsetMs: Long, roundTripMs: Long) {
        ledger.append(listOf(Entry.json("watch.clock", now(), zone(), "phone_minus_watch_ms" to offsetMs, "round_trip_ms" to roundTripMs)))
    }

    override fun stored(id: Long) {
        ledger.mark(CONFIRMED, "$id")
        ledger.forget(id, now() - KEEP)
    }

    companion object {
        const val CONFIRMED = "link.confirmed"

        /** The watch holds on to confirmed records for two days, in case the phone is lost before its nightly backup. */
        private const val KEEP = 2 * 24 * 60 * 60_000L
    }
}

/** The phone's ledger as the destination. */
class LedgerInbox(private val ledger: Ledger) : Inbox {
    override val device get() = ledger.device

    override fun last(device: Device): Long = ledger.last(device)

    override fun lives(device: Device, lives: List<LifeRow>) = ledger.storeLives(device, lives)

    override fun store(device: Device, rows: List<Row>) {
        ledger.store(device, rows)
    }
}
