package app.aniki

import android.telephony.TelephonyManager
import app.aniki.record.State
import app.aniki.record.sources.Operator
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** 72.3, G3, T2: the network and its country, with nothing allowed, because none of it needs a right. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OperatorTest {
    private val one = Lone(Operator())
    private val phone = shadowOf(one.app.getSystemService(TelephonyManager::class.java))

    private fun has(telephony: Boolean) = shadowOf(one.app.packageManager).setSystemFeature("android.hardware.telephony", telephony)

    private fun on(network: String, sim: String, by: String, roams: Boolean) {
        phone.setNetworkCountryIso(network)
        phone.setSimCountryIso(sim)
        phone.setSimOperatorName(by)
        phone.setIsNetworkRoaming(roams)
    }

    @Test
    fun itIsStoredWhenOneOfTheFourChanges() {
        has(telephony = true)
        on("aq", "aq", "Example Mobile", false)
        one.start()
        one.round()
        assertEquals("the same is not stored again", listOf(mapOf("network_country" to "aq", "sim_country" to "aq", "provider" to "Example Mobile", "roaming" to false)), one.kept())
        on("bv", "aq", "Example Mobile", true)
        one.round()
        assertEquals("On a mobile network in Bouvet Island. Roaming. The SIM is from Antarctica, by Example Mobile", one.words().last())
        // A start of the recorder is no change of the network.
        one.stop()
        one.start()
        assertEquals(2, one.kept().size)
    }

    @Test
    fun withoutASimItSaysSoAndIsNoFault() {
        has(telephony = true)
        on("", "", "", false)
        one.start()
        assertEquals(State.WORKING, one.standing.state)
        assertEquals(listOf(mapOf("roaming" to false)), one.kept())
        assertEquals("On no mobile network. The phone names no SIM", one.words().single())
    }

    @Test
    fun aDeviceWithoutAMobileNetworkSaysSo() {
        has(telephony = false)
        one.start()
        assertEquals(State.MISSING to "This device has no mobile network", one.standing.state to one.standing.detail)
        assertEquals(0, one.kept().size)
    }
}
