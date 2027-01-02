package app.aniki

import android.Manifest.permission.BLUETOOTH_CONNECT
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Intent
import app.aniki.record.Part
import app.aniki.record.PhoneNeed
import app.aniki.record.State
import app.aniki.record.sources.Bluetooth
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** 78.13, G3, T5: when invented earbuds join and go, and how full they are. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BluetoothTest {
    private var out = emptySet<String>()
    private val one = Lone(Bluetooth()) { if (it == Part.DEVICE) out else emptySet() }
    private val buds: BluetoothDevice = one.app.getSystemService(BluetoothManager::class.java).adapter.getRemoteDevice(ADDRESS)

    private fun ready(allowed: Boolean = true) {
        shadowOf(one.app.packageManager).setSystemFeature("android.hardware.bluetooth", true)
        if (allowed) shadowOf(one.app).grantPermissions(BLUETOOTH_CONNECT) else shadowOf(one.app).denyPermissions(BLUETOOTH_CONNECT)
        shadowOf(buds).setName("Example Buds")
    }

    private fun full(percent: Int) = shadowOf(buds).setBatteryLevel(percent)

    private fun tell(joins: Boolean) {
        one.app.sendBroadcast(Intent(if (joins) BluetoothDevice.ACTION_ACL_CONNECTED else BluetoothDevice.ACTION_ACL_DISCONNECTED).putExtra(BluetoothDevice.EXTRA_DEVICE, buds))
        one.settle()
    }

    private fun aMinute() {
        shadowOf(one.recorder.handler.looper).idleFor(Duration.ofMinutes(1))
        one.round(1_000)
    }

    private fun said() = one.kept().map { it["connected"] to it["charge"] }

    @Test
    fun theChargeIsToldAMinuteLaterAndAsLastKnownInTheEnd() {
        ready()
        one.start()
        full(-1)
        tell(joins = true)
        full(90)
        aMinute()
        full(70)
        one.round()
        // Android forgets it once the device has gone.
        full(-1)
        tell(joins = false)
        one.round(1_000)
        assertEquals(listOf(true to null, true to 90L, false to 70L), said())
        assertEquals("Example Buds disconnected. 70% charged", one.words().last())
    }

    @Test
    fun aDeviceThatSaysNothingHasNoCharge() {
        ready()
        full(-1)
        one.start()
        tell(joins = true)
        aMinute()
        tell(joins = false)
        one.round(1_000)
        assertEquals("and that is no zero", listOf(true to null, false to null), said())
        assertEquals(State.WORKING, one.standing.state)
    }

    @Test
    fun oneThatLeavesWithinTheMinuteIsNotToldAsThere() {
        ready()
        full(50)
        one.start()
        tell(joins = true)
        tell(joins = false)
        aMinute()
        assertEquals(listOf(true to null, false to 50L), said())
    }

    @Test
    fun aDeviceThatIsLeftOutLeavesNothing() {
        ready()
        out = setOf("$ADDRESS|Example Buds")
        full(50)
        one.start()
        tell(joins = true)
        aMinute()
        tell(joins = false)
        one.round(1_000)
        assertEquals(0, one.kept().size)
    }

    @Test
    fun aDeviceThatIsLeftOutWithinTheMinuteIsNotToldAgain() {
        ready()
        full(50)
        one.start()
        tell(joins = true)
        out = setOf("$ADDRESS|Example Buds")
        aMinute()
        assertEquals(listOf<Pair<Any?, Any?>>(true to null), said())
    }

    @Test
    fun oneThatWasThereBeforeTheRecorderIsKnownToo() {
        ready()
        shadowOf(one.app.getSystemService(BluetoothManager::class.java).adapter).setBondedDevices(setOf(buds))
        full(80)
        one.start()
        full(-1)
        tell(joins = false)
        one.round(1_000)
        assertEquals(listOf<Pair<Any?, Any?>>(false to 80L), said())
    }

    @Test
    fun withNothingAllowedItWaits() {
        ready(allowed = false)
        one.start()
        tell(joins = true)
        aMinute()
        assertEquals(State.WAITING to PhoneNeed.BLUETOOTH, one.standing.state to one.standing.need)
        assertEquals(0, one.kept().size)
    }

    private companion object {
        const val ADDRESS = "00:11:22:33:AA:01"
    }
}
