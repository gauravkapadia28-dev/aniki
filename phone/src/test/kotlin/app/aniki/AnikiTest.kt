package app.aniki

import android.app.AlarmManager
import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.hardware.Sensor
import android.location.Location
import android.location.LocationManager
import android.location.LocationRequest
import android.net.Uri
import android.os.Process
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import app.aniki.core.Doors
import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.core.SeriesCodec
import app.aniki.record.BackupFolder
import app.aniki.record.Hidden
import app.aniki.record.Part
import app.aniki.record.PhoneNeed
import app.aniki.record.PhoneService
import app.aniki.record.State
import app.aniki.record.Switchboard
import app.aniki.record.Turn
import app.aniki.record.Way
import app.aniki.record.sources.HEALTH_TYPES
import app.aniki.record.sources.Health
import app.aniki.record.sources.SamsungExports
import app.aniki.ui.MainModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AnikiTest {
    private val app = ApplicationProvider.getApplicationContext<Context>() as Aniki

    /** The simulated phone has only just been switched on, and then Aniki leaves it alone. */
    @Before
    fun hasBeenOnForAWhile() = ShadowSystemClock.advanceBy(Duration.ofMinutes(30))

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

    /** T2: whatever is read comes through a door on the list, and each door belongs to one source. */
    @Test
    fun everySourceHasItsDoors() {
        val sources = app.recorder.state.value.sources.map { it.source }
        // The reader's doors are on the list before Aniki has sources for them: task 7b.10 makes those, and this line goes then.
        val later = setOf(Doors.SCREEN_PAGES.source, Doors.SCREEN_TYPED.source)
        assertEquals(sources.map { it.id }.toSet(), Doors.all.map { it.source }.toSet() - later)
        assertTrue(sources.all { it.doors.isNotEmpty() })
        // The list has Android's numbers without its names. These are the names.
        val sensors = mapOf(
            "step_counter" to Sensor.TYPE_STEP_COUNTER, "movement_on_a_walk" to Sensor.TYPE_ACCELEROMETER, "movement_in_the_hand" to Sensor.TYPE_ACCELEROMETER,
            "motion_alarm" to Sensor.TYPE_SIGNIFICANT_MOTION, "light" to Sensor.TYPE_LIGHT, "near" to Sensor.TYPE_PROXIMITY, "pressure" to Sensor.TYPE_PRESSURE,
            "temperature" to Sensor.TYPE_AMBIENT_TEMPERATURE, "humidity" to Sensor.TYPE_RELATIVE_HUMIDITY,
        )
        assertEquals(sensors, Doors.all.filter { it.sensor != null }.associate { it.id to it.sensor })
        val asked = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions!!.toSet()
        // From Android 13 on, photos have rights of their own, and the one for all files isn't asked for any more.
        for (door in Doors.all) for (right in door.rights - "READ_EXTERNAL_STORAGE") if (right == right.uppercase()) assertTrue("${door.id} by $right", "android.permission.$right" in asked)
    }

    /** P1: after a minute away, or in a new start, the phone has to know its owner again. */
    @Test
    fun theScreensOpenOnlyForTheirOwner() {
        var clock = 0L
        var wanted = true
        var asked = 0
        val gate = Gate(app, { wanted }) { clock }
        val phone = shadowOf(app.getSystemService(android.app.KeyguardManager::class.java))
        phone.setIsDeviceSecure(false)
        gate.comes { asked++ }
        assertTrue("a phone without a lock has nothing to ask for", gate.open.value && asked == 0)

        phone.setIsDeviceSecure(true)
        val shut = Gate(app, { wanted }) { clock }
        shut.comes { asked++ }
        assertTrue(!shut.open.value && asked == 1)
        shut.answered(false)
        shut.goes()
        shut.comes { asked++ }
        assertTrue("turned away, they are not asked again and again", !shut.open.value && asked == 1)
        shut.answered(true)
        assertTrue(shut.open.value)
        shut.goes()
        clock += 50_000
        shut.comes { asked++ }
        assertTrue("less than a minute away", shut.open.value && asked == 1)
        shut.goes()
        clock += 61_000
        shut.comes { asked++ }
        assertTrue("and more", !shut.open.value && asked == 2)
        wanted = false
        shut.comes { asked++ }
        assertTrue("switched off, it stands open", shut.open.value && asked == 2)
    }

    /** T3: orders over the cable, and the button of the notice. */
    @Test
    fun itCanBeSwitchedFromOutside() {
        app.recorder.start("test")
        settle()
        fun order(action: String, source: String? = null): String {
            val intent = Intent(action).apply { source?.let { putExtra("source", it) } }
            var said = ""
            // Android hands the answer on to whoever listens last.
            app.registerReceiver(Switchboard(), android.content.IntentFilter(action), Context.RECEIVER_NOT_EXPORTED)
            app.sendOrderedBroadcast(intent.setPackage(app.packageName), null, object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    said = resultData.orEmpty()
                }
            }, null, 0, null, null)
            shadowOf(android.os.Looper.getMainLooper()).idle()
            settle()
            return said
        }
        val list = order(Switchboard.LIST)
        assertTrue(list, "on   screen: Screen" in list)
        assertEquals("Screen is off.", order(Switchboard.OFF, "screen"))
        assertEquals(State.OFF, app.recorder.state.value.sources.single { it.source.id == "screen" }.state)
        assertTrue("off  screen: Screen" in order(Switchboard.LIST))
        assertTrue("no source called" in order(Switchboard.OFF, "nonsense"))
        order(Switchboard.ON, "screen")
        assertEquals(State.WORKING, app.recorder.state.value.sources.single { it.source.id == "screen" }.state)
        order(Switchboard.OFF, Switchboard.EVERYTHING)
        assertFalse(app.recording)
        Turn().onReceive(app, Intent(Turn.GO))
        assertTrue(app.recording)
        app.still = true
        assertFalse(app.recording)
        assertTrue("standing still for a while is no choice of the owner's, so it isn't remembered", app.prefs.recording)
        app.still = false
        Turn().onReceive(app, Intent(Turn.PAUSE))
        assertFalse(app.recording)
    }

    /** T4: what was declined or taken back is not asked for on the first screen. */
    @Test
    fun itAsksOnceAndNoMore() {
        val prefs = app.prefs
        assertTrue(prefs.asks(PhoneNeed.CALENDAR))
        prefs.asked = prefs.asked + "calendar"
        assertFalse("declined", prefs.asks(PhoneNeed.CALENDAR))
        shadowOf(app).grantPermissions(android.Manifest.permission.READ_CALL_LOG)
        prefs.note(app)
        shadowOf(app).denyPermissions(android.Manifest.permission.READ_CALL_LOG)
        assertFalse(PhoneNeed.CALLS.met(app))
        assertFalse("taken back", prefs.asks(PhoneNeed.CALLS))
        assertFalse("no tap can give this one", prefs.asks(PhoneNeed.DUMP))
    }

    /** H2: the export folder is chosen on the source's page, and the Recorder screen never asks for one. */
    @Test
    fun theExportFolderIsNotAskedForOnTheRecorderScreen() {
        shadowOf(app.packageManager).installPackage(PackageInfo().apply { packageName = "com.sec.android.app.shealth" })
        assertFalse(PhoneNeed.EXPORT.met(app))
        assertTrue(app.prefs.asks(PhoneNeed.EXPORT))
        assertFalse(PhoneNeed.EXPORT in MainModel(app).toRecordMore())
        assertTrue("still offered on the source's page", PhoneNeed.EXPORT in SamsungExports().needs)
    }

    /** T5: an app that is left out is looked past, and nothing about it is kept. */
    @Test
    fun anAppThatIsLeftOutIsNotKept() {
        val usage = shadowOf(app.getSystemService(UsageStatsManager::class.java))
        val t = System.currentTimeMillis() - 3_600_000
        usage.addEvent("com.example.reader", t, UsageEvents.Event.ACTIVITY_RESUMED)
        usage.addEvent("com.example.private", t + 1_000, UsageEvents.Event.ACTIVITY_RESUMED)
        app.prefs.leave(Part.APP, "com.example.private", true)
        assertEquals(emptySet<String>(), app.recorder.without(Part.WIFI))
        app.recorder.start("test")
        settle()
        val kept = app.ledger.read("phone.apps", 0, Long.MAX_VALUE / 2).joinToString { Entry.text(it.entry.enc, it.entry.body) }
        assertTrue(kept, "com.example.reader" in kept)
        assertFalse(kept, "private" in kept)
        val log = app.ledger.reads("apps")
        assertEquals("the log says that there was more", listOf(2L, 1L), listOf(log.sumOf { it.seen }, log.sumOf { it.kept }))
        app.prefs.leave(Part.APP, "com.example.private", false)
        assertEquals(emptySet<String>(), app.recorder.without(Part.APP))
    }

    /** T5: at a place that is left out nothing is kept that says where it is. That it was looked at, the log says. */
    @Test
    fun aPlaceThatIsLeftOutIsNotKept() {
        shadowOf(app).grantPermissions(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION, android.Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_LOCATION, true)
        val locations = shadowOf(app.getSystemService(LocationManager::class.java))
        locations.setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
        app.prefs.leave(Part.PLACE, Hidden(10.0, 20.0, setOf("02:00:00:00:00:77"), "Nowhere").key, true)
        app.recorder.start("test")
        settle()
        // The test's wall clock stands still, so the positions come minutes old: two in one second would count as one.
        for ((latitude, age) in listOf(10.05 to 20L, 10.0005 to 15L, 10.0 to 10L, 10.02 to 5L)) {
            locations.simulateLocation(Location(LocationManager.NETWORK_PROVIDER).apply {
                this.latitude = latitude
                longitude = 20.0
                accuracy = 20f
                time = System.currentTimeMillis() - age * 60_000
                elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos() - Duration.ofMinutes(age).toNanos()
            })
            settle()
        }
        app.recorder.stop("test")
        settle()
        val kept = app.ledger.read("phone.location", 0, Long.MAX_VALUE / 2).flatMap { SeriesCodec.decode(it.entry.body, it.entry.t0).channels[0].toList() }
        val log = app.ledger.reads("places").filter { it.door == Doors.LOCATION.id }
        val moves = app.ledger.read("phone.moves", 0, Long.MAX_VALUE / 2).map { it.entry.t0 to Entry.text(it.entry.enc, it.entry.body) }
        assertEquals("${log.map { listOf(it.from, it.to, it.seen, it.kept) }} $moves ${app.recorder.state.value.sources.first { it.source.id == "places" }.run { "$state $detail" }}", listOf(10.05, 10.02), kept)
        assertTrue("${log.map { it.seen to it.kept }}", log.sumOf { it.seen } >= 4 && log.sumOf { it.kept } == 2L)
    }

    /** R15: without the network's service it asks for no position, and that is no error. */
    @Test
    fun withoutTheNetworkProviderItAsksNothing() {
        shadowOf(app).grantPermissions(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION, android.Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_LOCATION, true)
        val locations = shadowOf(app.getSystemService(LocationManager::class.java))
        locations.setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        locations.setProviderEnabled(LocationManager.FUSED_PROVIDER, true)
        locations.removeProvider(LocationManager.NETWORK_PROVIDER)
        app.recorder.start("test")
        settle()
        val places = app.recorder.state.value.sources.first { it.source.id == "places" }
        assertEquals("${places.state} ${places.detail}", State.WORKING, places.state)
        for (provider in listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.FUSED_PROVIDER)) {
            assertEquals("a request to $provider", emptyList<LocationRequest>(), locations.getLocationRequests(provider))
        }
        app.recorder.stop("test")
        settle()
    }

    /** R15: the network's service alone is asked, in low power, and never the GPS or the combined one. */
    @Test
    fun itAsksOnlyTheNetworkForPositions() {
        shadowOf(app).grantPermissions(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION, android.Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_LOCATION, true)
        val locations = shadowOf(app.getSystemService(LocationManager::class.java))
        locations.setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
        locations.setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        locations.setProviderEnabled(LocationManager.FUSED_PROVIDER, true)
        app.recorder.start("test")
        settle()
        val requests = locations.getLocationRequests(LocationManager.NETWORK_PROVIDER)
        assertEquals("${locations.getLocationRequests(LocationManager.GPS_PROVIDER)} ${locations.getLocationRequests(LocationManager.FUSED_PROVIDER)}", 1, requests.size)
        assertEquals(LocationRequest.QUALITY_LOW_POWER, requests.single().quality)
        assertTrue(locations.getLocationRequests(LocationManager.GPS_PROVIDER).isEmpty())
        assertTrue(locations.getLocationRequests(LocationManager.FUSED_PROVIDER).isEmpty())
        app.recorder.stop("test")
        settle()
    }

    /** R15: a position that GPS worked out for another app is taken along, without a request of its own. */
    @Test
    fun aGpsPositionOfAnotherAppIsKept() {
        shadowOf(app).grantPermissions(android.Manifest.permission.ACCESS_FINE_LOCATION, android.Manifest.permission.ACCESS_COARSE_LOCATION, android.Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_LOCATION, true)
        val locations = shadowOf(app.getSystemService(LocationManager::class.java))
        locations.setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
        locations.setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        app.recorder.start("test")
        settle()
        assertEquals(1, locations.getLocationRequests(LocationManager.PASSIVE_PROVIDER).size)
        locations.simulateLocation(Location(LocationManager.GPS_PROVIDER).apply {
            latitude = 10.0
            longitude = 20.0
            accuracy = 5f
            time = System.currentTimeMillis()
            elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
        })
        settle()
        assertTrue(locations.getLocationRequests(LocationManager.GPS_PROVIDER).isEmpty())
        app.recorder.stop("test")
        settle()
        val kept = app.ledger.read("phone.location", 0, Long.MAX_VALUE / 2).map { SeriesCodec.decode(it.entry.body, it.entry.t0).channels }
        assertEquals("latitude, and 1 for a satellite", listOf(10.0 to 1.0), kept.flatMap { c -> c[0].indices.map { c[0][it] to c[5][it] } })
    }

    /** The date was days ahead for a while. Android has moved its log back with the clock, and Aniki goes on with it. */
    @Test
    fun aClockThatIsSetBackLosesNoAppUse() {
        ShadowSystemClock.advanceBy(Duration.ofDays(400))
        val now = System.currentTimeMillis()
        val hour = 3_600_000L
        fun kept(t: Long) = Entry.packed("phone.apps", t, t + 1_000, 0, 1, Json.obj("names" to listOf("com.example.before"), "rows" to listOf(listOf(0, 1, 0))))
        app.ledger.append(listOf(kept(now - 30 * hour), kept(now + 72 * hour)))
        app.ledger.mark("apps.until", "${now + 73 * hour}")
        val usage = shadowOf(app.getSystemService(UsageStatsManager::class.java))
        usage.addEvent("com.example.known", now - 40 * hour, UsageEvents.Event.ACTIVITY_RESUMED)
        usage.addEvent("com.example.missed", now - 20 * hour, UsageEvents.Event.ACTIVITY_RESUMED)
        app.recorder.start("test")
        settle()
        fun said() = app.ledger.read("phone.apps", 0, now + hour).joinToString { Entry.text(it.entry.enc, it.entry.body) }
        assertTrue(said(), "com.example.missed" in said())
        assertFalse("what is older than the last entry was read before", "com.example.known" in said())
        assertTrue(app.ledger.mark("apps.until")!!.toLong() <= now + hour)

        // The other way round: a phone that thought it was 1970 doesn't go through half a century.
        app.ledger.mark("apps.until", "0")
        val began = System.nanoTime()
        app.recorder.visit(asked = true)
        settle()
        assertEquals("nothing twice", 1, Regex("com.example.missed").findAll(said()).count())
        assertTrue("${(System.nanoTime() - began) / 1_000_000} ms", System.nanoTime() - began < 20_000_000_000)
    }

    /** R2: Android may end a service again that it has just brought back. */
    @Test
    fun endedByAndroidItComesBackInAMinute() {
        val alarms = shadowOf(app.getSystemService(AlarmManager::class.java))
        fun rings() = alarms.scheduledAlarms.minOf { it.triggerAtTime } - SystemClock.elapsedRealtime()
        val service = Robolectric.buildService(PhoneService::class.java, Intent()).create().startCommand(0, 1)
        settle()
        assertTrue("while it runs, the alarm is far off", rings() > 5 * 60_000)
        service.destroy()
        settle()
        assertTrue("${rings()} ms", rings() in 1..60_000)
        assertFalse(app.recorder.state.value.recording)
    }

    /** G9: a backup stays on the phone. */
    @Test
    fun aFolderOfAnOnlineServiceIsRefused() {
        assertTrue(BackupFolder.onPhone(Uri.parse("content://com.android.externalstorage.documents/tree/primary%3ADocuments")))
        for (online in listOf("com.google.android.apps.docs.storage", "com.microsoft.skydrive.content.StorageAccessProvider", "com.dropbox.product.android.dbapp.document_provider.documents")) {
            val place = Uri.parse("content://$online/tree/root")
            assertFalse(BackupFolder.onPhone(place))
            app.prefs.backupFolder = place
            assertTrue(runCatching { app.backup.piece() }.exceptionOrNull()?.message.orEmpty().contains("isn't on the phone"))
            assertTrue("and the screen can say so", app.backup.trouble.orEmpty().contains("isn't on the phone"))
            assertTrue(runCatching { app.backup.whole(place) }.exceptionOrNull()?.message.orEmpty().contains("isn't on the phone"))
        }
        app.prefs.backupFolder = null
    }

    @Test
    fun itAsksForNothingItMustNotHave() {
        val asked = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions!!.toSet()
        for (never in listOf("INTERNET", "RECORD_AUDIO", "CAMERA", "READ_SMS", "RECEIVE_SMS")) assertFalse(never, "android.permission.$never" in asked)
        for (right in listOf("READ_CONTACTS", "READ_CELL_BROADCASTS", "MANAGE_EXTERNAL_STORAGE")) assertTrue(right, "android.permission.$right" in asked)
        for (type in HEALTH_TYPES) assertTrue("${type.permission} is missing in the manifest", type.permission in asked)
        for (permission in Health.permissions + PhoneNeed.entries.flatMap { it.permissions }) assertTrue(permission, permission in asked)
    }

    /** G3: with nothing allowed the three new needs are unmet, and neither they nor the rest break. */
    @Test
    fun theNewNeedsAreUnmetWithNothingAllowed() {
        for (need in PhoneNeed.entries) runCatching { need.met(app) }.onFailure { throw AssertionError("${need.id}: $it") }
        for (need in listOf(PhoneNeed.CONTACTS, PhoneNeed.FILES, PhoneNeed.WARNINGS)) {
            assertFalse(need.id, need.met(app))
            assertTrue("${need.id} can be offered", need.action != null)
            runCatching { need.page(app) }.onFailure { throw AssertionError("${need.id} page: $it") }
        }
        assertTrue("the list of files is no dialog", PhoneNeed.FILES.permissions.isEmpty())
        assertEquals(listOf(android.Manifest.permission.READ_CONTACTS), PhoneNeed.CONTACTS.permissions)
        assertEquals(listOf("android.permission.READ_CELL_BROADCASTS"), PhoneNeed.WARNINGS.permissions)
    }

    /** S14: no need has a title twice. */
    @Test
    fun noNeedHasItsTitleTwice() {
        assertEquals(PhoneNeed.entries.size, PhoneNeed.entries.map { it.title }.distinct().size)
    }

    /** T5: whoever is left out by name is shown as left out by number too, and comes back as a whole. */
    @Test
    fun somebodyIsLeftOutAndTakenInByAllTheirNames() = runBlocking {
        Locale.setDefault(Locale.US)
        val t = System.currentTimeMillis() - 60_000
        fun row(stream: String, key: String?, vararg fields: Pair<String, Any?>) = Entry.packed(stream, t, t, 570, 1, Json.obj(*fields), key)
        app.ledger.append(
            listOf(
                row("phone.calls", "1", "name" to "Quokka Marlowe", "number" to "(650) 555-0109"), row("phone.texts", "2", "way" to "in", "number" to "+16505550109", "length" to 3),
                row("phone.texts", "3", "way" to "in", "number" to "(650) 555-0101", "length" to 3), row("phone.contacts", null, "name" to "Quokka Marlowe", "numbers" to listOf("(650) 555-0109")),
            ),
        )
        val model = MainModel(app)
        suspend fun out() = model.choices(Part.PERSON).filter { it.out }.map { it.key }.toSet()
        val all = setOf("Quokka Marlowe", "(650) 555-0109", "+16505550109")
        assertEquals(emptySet<String>(), out())
        model.leave(Part.PERSON, "Quokka Marlowe", true)
        assertEquals(all, out())
        assertEquals("one was chosen", 1, model.left(Part.PERSON))
        for (again in 1..2) {
            model.leave(Part.PERSON, "+16505550109", false)
            assertEquals("by the number they come back as well", emptySet<String>(), out())
            assertEquals(0, model.left(Part.PERSON))
            model.leave(Part.PERSON, "Quokka Marlowe", true)
            assertEquals("and go again", all, out())
        }
        // The same when nobody looked in between.
        model.leave(Part.PERSON, "Quokka Marlowe", false)
        model.leave(Part.PERSON, "Quokka Marlowe", true)
        assertEquals(all, out())
        assertEquals(setOf("Quokka Marlowe"), app.namesakes.chosen(listOf("(650) 555-0109")))

        // What a page knows of them can be a number that went to somebody else, who isn't to be left out with them.
        val known = listOf("Quokka Marlowe", "(650) 555-0109")
        assertEquals(known, app.namesakes.theirs(known))
        app.ledger.append(
            listOf("Quokka Marlowe" to listOf("(650) 555-0110"), "Somebody Else" to listOf("(650) 555-0109")).map { (name, numbers) -> row("phone.contacts", null, "name" to name, "numbers" to numbers) },
        )
        assertEquals(listOf("Quokka Marlowe"), app.namesakes.theirs(known))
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
        shadowOf(app.packageManager).installPackage(
            PackageInfo().apply {
                packageName = secrets[4]
                permissions = arrayOf(PermissionInfo().apply { name = "${secrets[4]}.MEET"; packageName = secrets[4] })
            },
        )
        app.recorder.start("test")
        settle()
        val report = MainModel(app).report()
        assertTrue(report, "rights that this version doesn't know" in report || "right that this version doesn't know" in report)
        assertTrue(report, "Aniki test report" in report && "Sources" in report)
        for (secret in secrets + "Dentist") assertFalse("$secret is in the report", secret in report)
    }
}
