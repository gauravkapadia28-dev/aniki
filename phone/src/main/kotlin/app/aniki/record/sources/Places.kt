package app.aniki.record.sources

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.LocationRequest
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.telephony.CellInfo
import android.telephony.CellInfoGsm
import android.telephony.CellInfoLte
import android.telephony.CellInfoNr
import android.telephony.CellInfoWcdma
import android.telephony.CellIdentityNr
import android.telephony.TelephonyManager
import app.aniki.core.Json
import app.aniki.core.SeriesBuffer
import app.aniki.core.Streams
import app.aniki.record.Group
import app.aniki.record.PhoneNeed
import app.aniki.record.Recording
import app.aniki.record.Source

/**
 * Where the phone is, from the phone's own location service.
 *
 * Asks for a fix every few minutes at low power, and picks up any better one that another app, such as a
 * map, has asked for. It needs no Google library, so it works on any Android phone.
 */
@SuppressLint("MissingPermission") // the recorder only starts it once location is allowed
class Places : Source("places", "Places", "Where the phone is, every few minutes.", Group.PLACES), LocationListener {
    override val needs get() = listOf(PhoneNeed.LOCATION)
    override val helps get() = listOf(PhoneNeed.LOCATION_ALWAYS)

    private var recording: Recording? = null
    private val buffer = SeriesBuffer(Streams["phone.location"], { recording?.zone(it) ?: 0 }, maxSpanMs = 6 * 60 * 60_000L)
    private var asked: String? = null
    private var newest = 0L

    override fun missing(context: Context): String? =
        if (context.packageManager.hasSystemFeature(PackageManager.FEATURE_LOCATION)) null else "This device has no location service"

    override fun start(r: Recording) {
        recording = r
        newest = r.ledger.newest("phone.location")?.entry?.t1 ?: 0
        ask(r)
    }

    /**
     * Takes the last fix that any app asked for, and asks the phone for those it is still holding back. When the
     * owner has switched off the way it was asking, it changes to the next best one.
     */
    override fun visit(r: Recording) {
        val locations = r.context.locations
        val fresh = SystemClock.elapsedRealtimeNanos() - OLD * 1_000_000
        locations.getProviders(true).mapNotNull(locations::getLastKnownLocation)
            .filter { it.elapsedRealtimeNanos > fresh }.sortedBy { it.elapsedRealtimeNanos }.forEach(::onLocationChanged)
        if (best(locations) != asked) {
            locations.removeUpdates(this)
            ask(r)
        } else if (Build.VERSION.SDK_INT >= 31) {
            asked?.takeIf(locations::isProviderEnabled)?.let { locations.requestFlush(it, this, 0) }
        }
    }

    private fun ask(r: Recording) {
        val locations = r.context.locations
        val provider = best(locations) ?: error("the phone names no location provider")
        asked = provider
        // Satellites cost far more than the network, so where they are all there is, they are asked less often.
        val every = if (provider == LocationManager.GPS_PROVIDER) SATELLITES else EVERY
        if (Build.VERSION.SDK_INT >= 31) {
            val request = LocationRequest.Builder(every).setQuality(LocationRequest.QUALITY_BALANCED_POWER_ACCURACY)
                .setMinUpdateIntervalMillis(EVERY / 3).setMaxUpdateDelayMillis(BATCH).build()
            locations.requestLocationUpdates(provider, request, { r.handler.post(it) }, this)
        } else {
            locations.requestLocationUpdates(provider, every, 0f, this, r.handler.looper)
        }
        if (LocationManager.PASSIVE_PROVIDER in locations.allProviders) {
            locations.requestLocationUpdates(LocationManager.PASSIVE_PROVIDER, 30_000L, 20f, this, r.handler.looper)
        }
    }

    /** The cheapest way to a fix that is switched on, or else the cheapest there is. */
    private fun best(locations: LocationManager): String? {
        val known = listOfNotNull(
            LocationManager.FUSED_PROVIDER.takeIf { Build.VERSION.SDK_INT >= 31 },
            LocationManager.NETWORK_PROVIDER,
            LocationManager.GPS_PROVIDER,
        ).filter { it in locations.allProviders }
        return known.firstOrNull(locations::isProviderEnabled) ?: known.firstOrNull()
    }

    override fun stop(r: Recording) {
        r.context.locations.removeUpdates(this)
        flush(r)
        recording = null
    }

    override fun onLocationChanged(location: Location) {
        val r = recording ?: return
        // By the phone's own clock, like everything else here: a satellite's clock can be years out.
        val t = r.time(location.elapsedRealtimeNanos)
        // The same fix can come in several ways; a repeat of the last one says nothing new.
        if (t < newest + 1_000) return
        newest = t
        r.rates.seen(title, t)
        r.write(
            buffer.add(
                t, location.latitude, location.longitude,
                if (location.hasAccuracy()) location.accuracy.toDouble() else Double.NaN,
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
    }

    // Android 10 calls these even though later versions dropped them.
    override fun onProviderEnabled(provider: String) = Unit
    override fun onProviderDisabled(provider: String) = Unit

    @Deprecated("Deprecated in Java")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit

    override fun flush(r: Recording) = r.write(buffer.flush())

    private companion object {
        val Context.locations: LocationManager get() = getSystemService(LocationManager::class.java)
        const val EVERY = 3 * 60_000L
        const val SATELLITES = 15 * 60_000L
        const val BATCH = 10 * 60_000L
        const val OLD = 60 * 60_000L
    }
}

/** Mobile cells in reach: a rough place that costs nothing, and works where satellites don't. */
@SuppressLint("MissingPermission")
class Cells : Source("cells", "Mobile cells", "Which mobile cells are in reach: a rough place that costs no battery.", Group.PLACES) {
    override val needs get() = listOf(PhoneNeed.LOCATION)
    private var before = ""

    override fun missing(context: Context): String? =
        if (context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)) null else "This device has no mobile radio"

    override fun visit(r: Recording) {
        val cells = r.context.getSystemService(TelephonyManager::class.java).allCellInfo.orEmpty().mapNotNull(::describe)
        val registered = cells.filter { it["registered"] == true }.map { it["cell"] }.toString()
        if (cells.isEmpty() || registered == before) return
        before = registered
        r.event("phone.cells", "cells" to cells)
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
