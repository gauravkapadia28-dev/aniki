@file:Suppress("unused", "UNUSED_PARAMETER")

package com.samsung.android.service.health.tracking

import android.content.Context
import com.samsung.android.service.health.tracking.data.DataPoint
import com.samsung.android.service.health.tracking.data.HealthTrackerType
import java.util.concurrent.CountDownLatch

/*
 * A stand-in for Samsung's sensor kit, written for these tests from its published documentation. It has the
 * same names and behaves as the tests tell it to; there is nothing of Samsung's in it.
 */

/** What the tests make the stand-in do. */
object Script {
    var refusal: Int? = null
    var offers = listOf(HealthTrackerType.HEART_RATE_CONTINUOUS, HealthTrackerType.EDA_CONTINUOUS, HealthTrackerType.SKIN_TEMPERATURE_CONTINUOUS)
    var service: HealthTrackingService? = null
    var connections = 0
    @Volatile var flushes = 0

    /** Samsung's flush can hang until the next readings are due. */
    @Volatile var hang: CountDownLatch? = null
}

interface ConnectionListener {
    fun onConnectionSuccess()
    fun onConnectionEnded()
    fun onConnectionFailed(exception: HealthTrackerException)
}

class HealthTrackerException(private val code: Int) : RuntimeException() {
    fun getErrorCode(): Int = code

    companion object {
        @JvmField val OLD_PLATFORM_VERSION = 2
        @JvmField val PACKAGE_NOT_INSTALLED = 3
    }
}

class HealthTrackerCapability {
    fun getSupportHealthTrackerTypes(): List<HealthTrackerType> = Script.offers
}

class HealthTrackingService(val listener: ConnectionListener, context: Context) {
    val trackers = HashMap<HealthTrackerType, HealthTracker>()
    var connected = false

    fun connectService() {
        Script.service = this
        Script.connections++
        val refusal = Script.refusal
        if (refusal == null) {
            connected = true
            listener.onConnectionSuccess()
        } else {
            listener.onConnectionFailed(HealthTrackerException(refusal))
        }
    }

    fun disconnectService() {
        connected = false
    }

    fun getTrackingCapability() = HealthTrackerCapability()

    fun getHealthTracker(type: HealthTrackerType): HealthTracker = trackers.getOrPut(type) { HealthTracker() }
}

class HealthTracker {
    var listener: TrackerEventListener? = null

    interface TrackerEventListener {
        fun onDataReceived(points: List<DataPoint>)
        fun onFlushCompleted()
        fun onError(error: TrackerError)
    }

    enum class TrackerError { PERMISSION_ERROR, SDK_POLICY_ERROR }

    fun setEventListener(listener: TrackerEventListener) {
        this.listener = listener
    }

    fun unsetEventListener() {
        listener = null
    }

    fun flush() {
        Script.hang?.await()
        Script.flushes++
    }
}
