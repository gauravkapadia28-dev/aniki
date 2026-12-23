package app.aniki.record.sources

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.SensorManager
import android.hardware.TriggerEvent
import android.hardware.TriggerEventListener
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.LocationRequest
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.telephony.CellIdentityNr
import android.telephony.CellInfo
import android.telephony.CellInfoGsm
import android.telephony.CellInfoLte
import android.telephony.CellInfoNr
import android.telephony.CellInfoWcdma
import android.telephony.TelephonyManager
import app.aniki.core.Door
import app.aniki.core.Doors
import app.aniki.core.Fix
import app.aniki.core.Moves
import app.aniki.core.SeriesBuffer
import app.aniki.core.Streams
import app.aniki.core.Strides
import app.aniki.record.Group
import app.aniki.record.PhoneNeed
import app.aniki.record.Recording
import app.aniki.record.Source
import app.aniki.record.Way

/**
 * Where the phone is, from the phone's own location service. It needs no Google library, so it works on any
 * Android phone.
 *
 * Positions cost more battery than everything else together, so the phone is only asked while it is on its way;
 * [Moves] decides. While it is on a Wi-Fi that stays in its place, losing that Wi-Fi is the sign that it has
 * left. Elsewhere it is the motion sensor, which notices a move on a chip of its own while the phone sleeps.
 * Positions that other apps ask for, a map for instance, are always taken along.
 */
@SuppressLint("MissingPermission") // the recorder only starts it once location is allowed
class Places(private val strides: Strides) : Source("places", "Places", "Where the phone is, asked for only once it has moved.", Group.PLACES, Way.ASKED) {
    override val needs get() = listOf(PhoneNeed.LOCATION)
    override val helps get() = listOf(PhoneNeed.LOCATION_ALWAYS)
    override val dear get() = true

    private var recording: Recording? = null
    private val buffer = SeriesBuffer(Streams["phone.location"], { recording?.zone(it) ?: 0 }, maxSpanMs = 12 * 60 * 60_000L)
    private var moves = Moves(0)
    private var newest = 0L

    /** Whom the phone is being asked through, or null while it isn't. */
    private var asked: String? = null
    private val answers = Ear { taken(it, bidden = true) }
    private val others = Ear { taken(it, bidden = false) }

    /** The Wi-Fi the phone is on, if it is one that stays in its place. */
    private var anchor: Network? = null
    private var connection: ConnectivityManager.NetworkCallback? = null
    private var armed = false
    private var stepsAtRest: Double? = null

    override fun missing(context: Context): String? =
        if (context.packageManager.hasSystemFeature(PackageManager.FEATURE_LOCATION)) null else "This device has no location service"

    override fun start(r: Recording) {
        recording = r
        newest = r.now().let { r.ledger.until("phone.location", it - 24 * 60 * 60_000L, it) } ?: 0
        moves = Moves(r.now())
        val locations = r.context.locations
        if (LocationManager.PASSIVE_PROVIDER in locations.allProviders) {
            locations.requestLocationUpdates(LocationManager.PASSIVE_PROVIDER, 30_000L, 20f, others, r.handler.looper)
        }
        val listener = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, now: NetworkCapabilities) = on(network, fixed(now))
            override fun onLost(network: Network) = on(network, false)
        }
        r.context.getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(listener, r.handler)
        connection = listener
        follow(r)
    }

    override fun stop(r: Recording) {
        connection?.let { r.context.getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) }
        connection = null
        anchor = null
        r.context.locations.removeUpdates(others)
        hush(r)
        disarm(r)
        r.moving = false
        flush(r)
        recording = null
    }

    override fun paced(r: Recording) = follow(r)

    /** Takes the last positions that other apps asked for, and asks for those the phone is still holding back. */
    override fun visit(r: Recording) {
        val locations = r.context.locations
        val fresh = SystemClock.elapsedRealtimeNanos() - OLD * 1_000_000
        locations.getProviders(true).mapNotNull(locations::getLastKnownLocation)
            .also { r.saw(Doors.LOCATION, 0) }.filter { it.elapsedRealtimeNanos > fresh }.sortedBy { it.elapsedRealtimeNanos }.forEach { taken(it, bidden = false) }
        val steps = strides.total
        val rest = stepsAtRest
        when {
            moves.wait(r.now()) -> turned(r, Doors.LOCATION, "no position came")
            // Without a sensor for it, a walk gives the move away, though only at the next round.
            !moves.asking && anchor == null && !armed && steps != null && rest != null && steps - rest > FEW_STEPS -> signed(r, Doors.LOCATION, "steps")
        }
        follow(r)
        if (Build.VERSION.SDK_INT >= 31) asked?.takeIf(locations::isProviderEnabled)?.let { locations.requestFlush(it, answers, 0) }
    }

    /** Something that came through [door] suggests that the phone has moved. */
    private fun signed(r: Recording, door: Door, what: String) {
        if (!moves.sign(r.now())) return
        turned(r, door, what)
        r.stir()
    }

    /** The phone has set off or come to rest. */
    private fun turned(r: Recording, door: Door, why: String) {
        r.event(door, "phone.moves", "moving" to moves.asking, "sign" to why)
        follow(r)
    }

    /** Does what [moves] says, as far as the battery allows. */
    private fun follow(r: Recording) {
        r.moving = moves.asking
        if (moves.asking) {
            stepsAtRest = null
            disarm(r)
        } else {
            if (stepsAtRest == null) stepsAtRest = strides.total
            if (anchor == null) arm(r) else disarm(r)
        }
        if (moves.asking && !r.spares(this)) ask(r) else hush(r)
    }

    private fun on(network: Network, fixed: Boolean) {
        val r = recording ?: return
        r.saw(Doors.ANCHOR)
        val before = anchor
        when {
            fixed && network != before -> {
                anchor = network
                signed(r, Doors.ANCHOR, "another Wi-Fi")
                moves.joined(r.now())
                // Asked for anew, the one position that is still wanted comes at once and not in some minutes.
                hush(r)
                follow(r)
            }
            !fixed && before != null -> {
                anchor = null
                signed(r, Doors.ANCHOR, "the Wi-Fi is gone")
                follow(r)
            }
        }
    }

    /** A Wi-Fi that isn't somebody's phone or a train. Those call themselves metered. */
    private fun fixed(now: NetworkCapabilities) =
        now.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && now.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)

    private fun ask(r: Recording) {
        val locations = r.context.locations
        val provider = best(locations) ?: error("the phone names no location provider")
        if (provider == asked) return
        hush(r)
        asked = provider
        r.saw(Doors.LOCATION, 0) // Android notes the asking itself as an access
        if (Build.VERSION.SDK_INT >= 31) {
            val request = LocationRequest.Builder(Moves.EVERY).setQuality(LocationRequest.QUALITY_BALANCED_POWER_ACCURACY)
                .setMinUpdateIntervalMillis(Moves.EVERY / 2).setMaxUpdateDelayMillis(Moves.EVERY * 2).build()
            locations.requestLocationUpdates(provider, request, { r.handler.post(it) }, answers)
        } else {
            locations.requestLocationUpdates(provider, Moves.EVERY, 0f, answers, r.handler.looper)
        }
    }

    private fun hush(r: Recording) {
        if (asked == null) return
        r.context.locations.removeUpdates(answers)
        asked = null
    }

    /** The cheapest way to a position that is switched on, or else the cheapest there is. */
    private fun best(locations: LocationManager): String? {
        val known = listOfNotNull(
            LocationManager.FUSED_PROVIDER.takeIf { Build.VERSION.SDK_INT >= 31 },
            LocationManager.NETWORK_PROVIDER,
            LocationManager.GPS_PROVIDER,
        ).filter { it in locations.allProviders }
        return known.firstOrNull(locations::isProviderEnabled) ?: known.firstOrNull()
    }

    /** It rings once, and has to be set again. The phone is woken for it, so it is told to stay awake a moment. */
    private val alarm = object : TriggerEventListener() {
        override fun onTrigger(event: TriggerEvent) {
            val r = recording ?: return
            r.awake(this@Places, 5_000)
            r.handler.post {
                armed = false
                r.saw(Doors.MOTION)
                if (recording != null) signed(r, Doors.MOTION, "movement")
            }
        }
    }

    private fun arm(r: Recording) {
        if (armed) return
        val sensor = r.context.sensors.getDefaultSensor(checkNotNull(Doors.MOTION.sensor)) ?: return
        armed = r.context.sensors.requestTriggerSensor(alarm, sensor)
    }

    private fun disarm(r: Recording) {
        if (armed) r.context.sensors.cancelTriggerSensor(alarm, null)
        armed = false
    }

    private fun taken(location: Location, bidden: Boolean) {
        val r = recording ?: return
        r.saw(Doors.LOCATION)
        // By the phone's own clock, like everything else here: a satellite's clock can be years out.
        val t = r.time(location.elapsedRealtimeNanos)
        // The same position can come in several ways; a repeat of the last one says nothing new. A last one that lies
        // ahead only shows that the clock was set back.
        if (t < newest + 1_000 && newest < r.now() + 60_000) return
        newest = t
        val accuracy = if (location.hasAccuracy()) location.accuracy.toDouble() else Double.NaN
        r.write(
            Doors.LOCATION,
            buffer.add(
                t, location.latitude, location.longitude, accuracy,
                if (location.hasAltitude()) location.altitude else Double.NaN,
                if (location.hasSpeed()) location.speed.toDouble() else Double.NaN,
                when (location.provider) {
                    LocationManager.GPS_PROVIDER -> 1.0
                    LocationManager.NETWORK_PROVIDER -> 2.0
                    "fused" -> 3.0
                    else -> 4.0
                },
            ),
        )
        if (bidden) r.taken(this).run { if (location.provider == LocationManager.GPS_PROVIDER) satelliteFixes++ else fixes++ }
        val before = moves.asking
        if (moves.fix(Fix(t, location.latitude, location.longitude, if (accuracy.isNaN()) VAGUE else accuracy))) {
            turned(r, Doors.LOCATION, if (before) "it stayed" else "seen elsewhere")
        }
        r.stir()
    }

    override fun flush(r: Recording) = r.write(Doors.LOCATION, buffer.flush())

    /** Android 10 calls all of these, even though later versions dropped the last three. */
    private class Ear(private val hear: (Location) -> Unit) : LocationListener {
        override fun onLocationChanged(location: Location) = hear(location)
        override fun onProviderEnabled(provider: String) = Unit
        override fun onProviderDisabled(provider: String) = Unit

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
    }

    private companion object {
        val Context.locations: LocationManager get() = getSystemService(LocationManager::class.java)
        val Context.sensors: SensorManager get() = getSystemService(SensorManager::class.java)
        const val OLD = 60 * 60_000L
        const val FEW_STEPS = 300
        const val VAGUE = 500.0
    }
}

/** Mobile cells in reach: a rough place that costs nothing, and works where satellites don't. */
@SuppressLint("MissingPermission")
class Cells : Source("cells", "Mobile cells", "Which mobile cells are in reach: a rough place that costs no battery.", Group.PLACES, Way.ARRIVES) {
    override val needs get() = listOf(PhoneNeed.LOCATION)
    private var before = ""

    override fun missing(context: Context): String? =
        if (context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)) null else "This device has no mobile radio"

    override fun visit(r: Recording) {
        val cells = r.context.getSystemService(TelephonyManager::class.java).allCellInfo.orEmpty().mapNotNull(::describe)
        r.saw(Doors.CELLS, cells.size)
        val registered = cells.filter { it["registered"] == true }.map { it["cell"] }.toString()
        if (cells.isEmpty() || registered == before) return
        before = registered
        r.event(Doors.CELLS, "phone.cells", "cells" to cells)
    }

    /** Each kind is taken by itself: Android 10 knows the strength of a 4G cell, but not of cells in general. */
    private fun describe(info: CellInfo): Map<String, Any?>? {
        fun known(v: Int) = v.takeIf { it != CellInfo.UNAVAILABLE }
        fun cell(kind: String, area: Int, id: Long?, strength: Int) =
            mapOf("kind" to kind, "area" to known(area), "cell" to id, "registered" to info.isRegistered, "strength" to known(strength))
        return when (info) {
            is CellInfoLte -> cell("4G", info.cellIdentity.tac, known(info.cellIdentity.ci)?.toLong(), info.cellSignalStrength.dbm)
            is CellInfoNr -> (info.cellIdentity as CellIdentityNr).let { cell("5G", it.tac, it.nci.takeIf { n -> n != CellInfo.UNAVAILABLE_LONG }, info.cellSignalStrength.dbm) }
            is CellInfoWcdma -> cell("3G", info.cellIdentity.lac, known(info.cellIdentity.cid)?.toLong(), info.cellSignalStrength.dbm)
            is CellInfoGsm -> cell("2G", info.cellIdentity.lac, known(info.cellIdentity.cid)?.toLong(), info.cellSignalStrength.dbm)
            else -> null
        }
    }
}
