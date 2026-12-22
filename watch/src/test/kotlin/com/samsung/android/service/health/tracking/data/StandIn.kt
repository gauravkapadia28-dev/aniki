@file:Suppress("unused")

package com.samsung.android.service.health.tracking.data

enum class HealthTrackerType { HEART_RATE_CONTINUOUS, EDA_CONTINUOUS, SKIN_TEMPERATURE_CONTINUOUS, PPG_CONTINUOUS }

class ValueKey<T> {
    object HeartRateSet {
        @JvmField val HEART_RATE = ValueKey<Int>()
        @JvmField val HEART_RATE_STATUS = ValueKey<Int>()
        @JvmField val IBI_LIST = ValueKey<List<Int>>()
        @JvmField val IBI_STATUS_LIST = ValueKey<List<Int>>()
    }

    object EdaSet {
        @JvmField val SKIN_CONDUCTANCE = ValueKey<Float>()
        @JvmField val STATUS = ValueKey<Int>()
    }

    object SkinTemperatureSet {
        @JvmField val OBJECT_TEMPERATURE = ValueKey<Float>()
        @JvmField val AMBIENT_TEMPERATURE = ValueKey<Float>()
        @JvmField val STATUS = ValueKey<Int>()
    }
}

class DataPoint(private val timestamp: Long, private val values: Map<ValueKey<*>, Any>) {
    fun getTimestamp(): Long = timestamp

    @Suppress("UNCHECKED_CAST")
    fun <T> getValue(key: ValueKey<T>): T = (values[key] ?: throw IllegalArgumentException("not in this reading")) as T
}
