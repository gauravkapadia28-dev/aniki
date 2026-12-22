package app.aniki.record.sources

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import app.aniki.core.link.Link
import app.aniki.record.Group
import app.aniki.record.PhoneNeed
import app.aniki.record.Recording
import app.aniki.record.Source
import app.aniki.store.Ledger
import app.aniki.store.LedgerInbox
import java.io.IOException
import java.util.Timer
import java.util.UUID
import kotlin.concurrent.schedule

/**
 * Waits for the watch to hand over its readings.
 *
 * The watch calls the phone directly over Bluetooth, on the pairing the two already have, which is also
 * what encrypts it. Google's own way between watch and phone can go through its servers when Bluetooth
 * drops out; this can't. Waiting costs no battery: the radio wakes the phone when the watch calls.
 */
@SuppressLint("MissingPermission") // only started once Bluetooth is allowed
class WatchLink : Source("watch", "Watch", "Readings from the watch, handed over by Bluetooth.", Group.BODY) {
    override val needs get() = listOf(PhoneNeed.BLUETOOTH)

    @Volatile private var door: BluetoothServerSocket? = null
    @Volatile private var open = false
    private var thread: Thread? = null

    override fun missing(context: Context): String? =
        if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH) || adapter(context) == null) "This phone has no Bluetooth" else null

    override fun start(r: Recording) {
        open = true
        thread = Thread({ wait(r) }, "watch").apply {
            isDaemon = true
            start()
        }
    }

    override fun stop(r: Recording) {
        open = false
        runCatching { door?.close() }
        thread?.interrupt()
        thread = null
    }

    private fun wait(r: Recording) {
        while (open) {
            try {
                val adapter = adapter(r.context) ?: return
                if (!adapter.isEnabled) {
                    Thread.sleep(30_000)
                    continue
                }
                adapter.listenUsingRfcommWithServiceRecord("Aniki", UUID.fromString(Link.SERVICE)).use { waiting ->
                    door = waiting
                    while (open) answer(r.ledger, waiting.accept())
                }
            } catch (e: InterruptedException) {
                return
            } catch (e: Exception) {
                // Bluetooth was switched off, or another connection got in the way. A pause, then again.
                if (open) runCatching { Thread.sleep(10_000) }
            }
        }
    }

    private fun answer(ledger: Ledger, socket: BluetoothSocket) {
        val began = System.currentTimeMillis()
        // A transfer that hangs would keep the next one out.
        val limit = Timer(true).apply { schedule(LIMIT) { runCatching { socket.close() } } }
        try {
            val (watch, records) = socket.use { Link.receive(it.inputStream, it.outputStream, LedgerInbox(ledger), System::currentTimeMillis) }
            ledger.mark(NAME, watch.label)
            ledger.mark(AT, "${System.currentTimeMillis()}")
            ledger.mark(COUNT, "$records")
            ledger.mark(TROUBLE, "")
        } catch (e: IOException) {
            // What arrived before the break is stored; the watch goes on from there next time.
            ledger.mark(TROUBLE, "$began|${e.message ?: e.javaClass.simpleName}")
        } finally {
            limit.cancel()
        }
    }

    private fun adapter(context: Context): BluetoothAdapter? = context.getSystemService(BluetoothManager::class.java)?.adapter

    /** The last transfer, for the screen. */
    class Last(val watch: String, val at: Long, val records: Int, val trouble: String?)

    companion object {
        private const val LIMIT = 10 * 60_000L
        private const val NAME = "watch.name"
        private const val AT = "watch.at"
        private const val COUNT = "watch.count"
        private const val TROUBLE = "watch.trouble"

        fun last(ledger: Ledger): Last? {
            val at = ledger.mark(AT)?.toLongOrNull() ?: return null
            return Last(ledger.mark(NAME) ?: "Watch", at, ledger.mark(COUNT)?.toIntOrNull() ?: 0, ledger.mark(TROUBLE)?.substringAfter('|')?.ifEmpty { null })
        }
    }
}
