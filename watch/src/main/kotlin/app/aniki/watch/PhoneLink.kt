package app.aniki.watch

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.os.PowerManager
import app.aniki.core.link.Link
import app.aniki.core.link.Sent
import app.aniki.record.Group
import app.aniki.record.Need
import app.aniki.record.Recording
import app.aniki.record.Source
import app.aniki.store.Ledger
import app.aniki.store.LedgerOutbox
import java.util.Timer
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.schedule

/**
 * Calls the phone every quarter of an hour and hands over what it doesn't have yet.
 *
 * The call goes straight to the phone over Bluetooth, on the pairing the two already have. When the phone
 * is out of reach nothing happens: the readings stay here until the next call gets through.
 */
@SuppressLint("MissingPermission") // only started once Bluetooth is allowed
class PhoneLink : Source("phone", "The phone", "Hands the readings over by Bluetooth, every quarter of an hour.", Group.DEVICE) {
    override val needs: List<Need> get() = listOf(WatchNeed.BLUETOOTH)
    private val busy = AtomicBoolean()

    override fun missing(context: Context): String? = if (adapter(context) == null) "This watch has no Bluetooth" else null

    override fun visit(r: Recording) = call(r.context, r.ledger) { r.zone(r.now()) }

    /** Runs on a thread of its own, because an unreachable phone takes a while to give up on. */
    private fun call(context: Context, ledger: Ledger, zone: () -> Int) {
        if (!busy.compareAndSet(false, true)) return
        Thread({
            val awake = context.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "aniki:phone")
            awake.acquire(LIMIT)
            try {
                hand(context, ledger, zone)
            } catch (e: Exception) {
                ledger.mark(TROUBLE, e.message ?: e.javaClass.simpleName)
            } finally {
                if (awake.isHeld) awake.release()
                busy.set(false)
            }
        }, "phone").start()
    }

    private fun hand(context: Context, ledger: Ledger, zone: () -> Int) {
        val adapter = adapter(context) ?: return
        if (!adapter.isEnabled) return ledger.mark(TROUBLE, "Bluetooth is off")
        val known = ledger.mark(ADDRESS)
        val phones = adapter.bondedDevices.orEmpty()
            .filter { it.address == known || it.bluetoothClass?.majorDeviceClass == BluetoothClass.Device.Major.PHONE }
            .sortedByDescending { it.address == known }
        if (phones.isEmpty()) return ledger.mark(TROUBLE, "no phone is paired")
        var why = ""
        for (phone in phones) {
            try {
                val sent = send(adapter, phone, ledger, zone)
                ledger.mark(ADDRESS, phone.address)
                ledger.mark(AT, "${System.currentTimeMillis()}")
                ledger.mark(COUNT, "${sent.rows}")
                ledger.mark(TROUBLE, "")
                return
            } catch (e: Exception) {
                why = e.message ?: e.javaClass.simpleName
            }
        }
        ledger.mark(TROUBLE, "the phone didn't answer ($why)")
    }

    private fun send(adapter: BluetoothAdapter, phone: BluetoothDevice, ledger: Ledger, zone: () -> Int): Sent {
        adapter.cancelDiscovery()
        val socket = phone.createRfcommSocketToServiceRecord(UUID.fromString(Link.SERVICE))
        val limit = Timer(true).apply { schedule(LIMIT) { runCatching { socket.close() } } }
        try {
            return socket.use {
                it.connect()
                Link.send(it.inputStream, it.outputStream, LedgerOutbox(ledger, zone), System::currentTimeMillis)
            }
        } finally {
            limit.cancel()
        }
    }

    private fun adapter(context: Context): BluetoothAdapter? = context.getSystemService(BluetoothManager::class.java)?.adapter

    /** The last call, for the watch's screen. */
    class Last(val at: Long?, val records: Int, val trouble: String?)

    companion object {
        private const val LIMIT = 10 * 60_000L
        private const val ADDRESS = "phone.address"
        private const val AT = "phone.at"
        private const val COUNT = "phone.count"
        private const val TROUBLE = "phone.trouble"

        fun last(ledger: Ledger) = Last(ledger.mark(AT)?.toLongOrNull(), ledger.mark(COUNT)?.toIntOrNull() ?: 0, ledger.mark(TROUBLE)?.ifEmpty { null })
    }
}
