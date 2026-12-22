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
    private var last: Location? = null

    override fun missing(context: Context): String? =
        if (context.packageManager.hasSystemFeature(PackageManager.FEATURE_LOCATION)) null else "This device has no location service"

    override fun start(r: Recording) {
        recording = r
        val locations = r.context.getSystemService(LocationManager::class.java)
        val known = locations.allProviders
        val main = listOfNotNull(
            LocationManager.FUSED_PROVIDER.takeIf { Build.VERSION.SDK_INT >= 31 },
            LocationManager.NETWORK_PROVIDER,
            LocationManager.GPS_PROVIDER,
        ).firstOrNull { it in known } ?: error("the phone names no location provider")
        if (Build.VERSION.SDK_INT >= 31) {
            val request = LocationRequest.Builder(EVERY).setQuality(LocationRequest.QUALITY_BALANCED_POWER_ACCURACY)
                .setMinUpdateIntervalMillis(EVERY / 3).setMaxUpdateDelayMillis(BATCH).build()
            locations.requestLocationUpdates(main, request, { r.handler.post(it) }, this)
        } else {
            locations.requestLocationUpdates(main, EVERY, 0f, this, r.handler.looper)
        }
        if (LocationManager.PASSIVE_PROVIDER in known) {
            locations.requestLocationUpdates(LocationManager.PASSIVE_PROVIDER, 30_000L, 20f, this, r.handler.looper)
        }
    }

    override fun stop(r: Recording) {
        r.context.getSystemService(LocationManager::class.java).removeUpdates(this)
        flush(r)
        recording = null
    }

    override fun onLocationChanged(location: Location) {
        val r = recording ?: return
        val before = last
        // Both requests deliver the same fix; a repeat of the last one says nothing new.
        if (before != null && location.time <= before.time) return
        last = location
        r.rates.seen(title, location.time)
        r.write(
            buffer.add(
                location.time, location.latitude, location.longitude,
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
        const val EVERY = 3 * 60_000L
        const val BATCH = 10 * 60_000L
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
