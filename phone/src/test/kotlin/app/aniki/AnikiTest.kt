package app.aniki

import android.app.AppOpsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Process
import androidx.test.core.app.ApplicationProvider
import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.record.PhoneNeed
import app.aniki.record.State
import app.aniki.record.Way
import app.aniki.record.sources.HEALTH_TYPES
import app.aniki.record.sources.Health
import app.aniki.ui.MainModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AnikiTest {
    private val app = ApplicationProvider.getApplicationContext<Context>() as Aniki

    private fun settle() = shadowOf(app.recorder.handler.looper).idle()

    @Test
    fun withNothingAllowedItRecordsWhatNeedsNothing() {
        // The simulation allows usage access unless told otherwise.
        shadowOf(app.getSystemService(AppOpsManager::class.java)).setMode(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), app.packageName, AppOpsManager.MODE_ERRORED)
        app.recorder.start("test")
        settle()
        val board = app.recorder.state.value
        assertTrue(board.recording)
        val states = board.sources.groupBy({ it.state }, { it.source.id })
        assertEquals("none broke: ${board.sources.filter { it.state == State.FAILING }.map { it.source.id + " " + it.detail }}", null, states[State.FAILING])
        assertTrue("$states", states.getValue(State.WORKING).containsAll(listOf("screen", "audio", "network", "settings", "battery", "clock", "installed", "sensors", "device")))
        // Everything that needs a yes waits for it, unless this phone doesn't have it at all.
        for (standing in board.sources.filter { it.source.needs.isNotEmpty() }) assertTrue(standing.source.id, standing.state in setOf(State.WAITING, State.MISSING))
        assertEquals(1, app.ledger.lives("phone").size)
        assertTrue(app.ledger.newest("phone.device") != null)
    }

    @Test
    fun nothingIsNamedTwice() {
        val sources = app.recorder.state.value.sources.map { it.source }
        assertEquals(sources.size, sources.map { it.id }.distinct().size)
        assertEquals(sources.size, sources.map { it.title }.distinct().size)
        // What may be held back for costing too much has to know how to do without.
        assertEquals(listOf("walk", "places"), sources.filter { it.dear }.map { it.id })
        assertTrue(sources.filter { it.dear }.all { it.way == Way.ASKED })
    }

    @Test
    fun itAsksForNothingItMustNotHave() {
        val asked = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions!!.toSet()
        for (never in listOf("INTERNET", "RECORD_AUDIO", "CAMERA", "READ_SMS", "RECEIVE_SMS", "READ_CONTACTS")) assertFalse(never, "android.permission.$never" in asked)
        for (type in HEALTH_TYPES) assertTrue("${type.permission} is missing in the manifest", type.permission in asked)
        for (permission in Health.permissions + PhoneNeed.entries.flatMap { it.permissions }) assertTrue(permission, permission in asked)
    }

    @Test
    fun theReportGivesNothingAway() {
        val t = System.currentTimeMillis() - 60_000
        val secrets = listOf("Alex Example", "+15550100", "Example Clinic", "HomeRouter5G", "com.example.dating", "51.4779")
        fun row(stream: String, vararg fields: Pair<String, Any?>) = Entry.packed(stream, t, t, 570, 1, Json.obj(*fields))
        app.ledger.append(
            listOf(
                row("phone.calls", "name" to secrets[0], "number" to secrets[1]),
                row("phone.calendar", "title" to "Dentist", "where" to secrets[2]),
                row("phone.network", "over" to "wifi", "wifi" to secrets[3]),
                row("phone.apps", "app" to secrets[4]),
                row("phone.location", "latitude" to secrets[5]),
            ),
        )
        app.recorder.start("test")
        settle()
        val report = MainModel(app).report()
        assertTrue(report, "Aniki test report" in report && "Sources" in report)
        for (secret in secrets + "Dentist") assertFalse("$secret is in the report", secret in report)
    }
}
