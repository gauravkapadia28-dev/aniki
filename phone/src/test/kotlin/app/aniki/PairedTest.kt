package app.aniki

import android.Manifest.permission.BLUETOOTH_CONNECT
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import app.aniki.record.Part
import app.aniki.record.PhoneNeed
import app.aniki.record.State
import app.aniki.record.sources.Paired
import app.aniki.ui.Log
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** 72.5, G3, G4, T5: which devices are paired, with invented ones. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PairedTest {
    private var out = emptySet<String>()
    private val one = Lone(Paired()) { if (it == Part.DEVICE) out else emptySet() }
    private val adapter: BluetoothAdapter = one.app.getSystemService(BluetoothManager::class.java).adapter

    private fun allowed(yes: Boolean) = shadowOf(one.app).run { if (yes) grantPermissions(BLUETOOTH_CONNECT) else denyPermissions(BLUETOOTH_CONNECT) }

    private fun pair(vararg devices: Pair<String, String>) = shadowOf(adapter).setBondedDevices(devices.mapTo(HashSet()) { (address, name) -> adapter.getRemoteDevice(address).also { shadowOf(it).setName(name) } })
    private fun names() = one.kept().map { o -> (o["devices"] as List<*>).map { (it as Map<*, *>)["name"] } }

    private fun ready() {
        shadowOf(one.app.packageManager).setSystemFeature("android.hardware.bluetooth", true)
        shadowOf(adapter).setState(BluetoothAdapter.STATE_ON)
        allowed(true)
    }

    @Test
    fun onlyADeviceThatJoinsOrGoesIsNews() {
        ready()
        pair(WATCH, BUDS)
        one.start()
        one.round(Lone.DAY)
        assertEquals(listOf(listOf("Example Buds", "Example Watch")), names())
        // Another name for the same device is no other device.
        pair(WATCH, BUDS.first to "My buds")
        one.round(Lone.DAY)
        assertEquals(1, names().size)
        pair(WATCH)
        one.round(Lone.DAY)
        assertEquals(listOf("Example Watch"), names().last())
        assertEquals("One device is paired. Example Watch", one.words().last())
        pair()
        one.round(Lone.DAY)
        assertEquals("No device is paired", one.words().last())
    }

    @Test
    fun whileBluetoothIsOffNothingIsKnown() {
        ready()
        pair(WATCH)
        one.start()
        shadowOf(adapter).setState(BluetoothAdapter.STATE_OFF)
        pair()
        one.round(Lone.DAY)
        assertEquals("off is a gap, and not \"none paired\"", 1, names().size)
        shadowOf(adapter).setState(BluetoothAdapter.STATE_ON)
        pair(WATCH, BUDS)
        one.round()
        assertEquals("it is asked again on the next round, and not only the next day", 2, names().size)
    }

    /** T5: also one that hasn't connected for as long as Aniki has been there. */
    @Test
    fun everyPairedDeviceCanBeLeftOut() {
        ready()
        pair(WATCH, BUDS)
        one.start()
        pair(WATCH, BUDS.first to "My buds")
        one.round(Lone.DAY)
        pair(WATCH)
        one.round(Lone.DAY)
        val app = one.app as Aniki
        app.ledger.append(one.entries())
        assertEquals(listOf("${BUDS.first}|Example Buds", "${WATCH.first}|Example Watch"), runBlocking { Log(app).choices(Part.DEVICE) }.map { it.key })
    }

    @Test
    fun aDeviceThatIsLeftOutIsNotKept() {
        ready()
        out = setOf("${BUDS.first}|Example Buds")
        pair(WATCH, BUDS)
        one.start()
        assertEquals(listOf(listOf("Example Watch")), names())
    }

    @Test
    fun withoutTheRightItWaitsAlsoWhenItIsTakenBack() {
        ready()
        allowed(false)
        pair(WATCH)
        one.start()
        assertEquals(State.WAITING to PhoneNeed.BLUETOOTH, one.standing.state to one.standing.need)
        allowed(true)
        one.round()
        assertEquals(State.WORKING, one.standing.state)
        allowed(false)
        pair(WATCH, BUDS)
        one.round(Lone.DAY)
        assertEquals(State.WAITING, one.standing.state)
        assertEquals(1, names().size)
    }

    private companion object {
        val WATCH = "00:11:22:33:AA:02" to "Example Watch"
        val BUDS = "00:11:22:33:AA:01" to "Example Buds"
    }
}
