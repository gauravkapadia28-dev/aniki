package app.aniki.record

import app.aniki.core.Fix

/**
 * A place that the owner has left out (T5), as it stands among their choices: where it is, its Wi-Fi routers and what
 * it is called.
 */
class Hidden(val latitude: Double, val longitude: Double, val routers: Set<String>, val name: String) {
    val key get() = "$latitude,$longitude|${routers.sorted().joinToString(" ")}|$name"

    fun holds(fix: Fix) = Fix(0, latitude, longitude, 0.0).metresTo(fix) < NEAR + fix.accuracy.coerceAtMost(VAGUE)

    companion object {
        private const val NEAR = 250.0
        private const val VAGUE = 1_500.0

        fun of(key: String): Hidden {
            val (spot, routers, name) = key.split('|', limit = 3)
            val (latitude, longitude) = spot.split(',').map { it.toDouble() }
            return Hidden(latitude, longitude, routers.split(' ').filter { it.isNotEmpty() }.toSet(), name)
        }
    }
}

/** Knows whether the phone is at a place that is left out. The sources that could give it away ask here before they keep something. */
class Whereabout {
    private var from: Set<String> = emptySet()
    private var places: List<Hidden> = emptyList()

    /** True from the first sign of such a place until the first sign of another. */
    var hidden = false
        private set

    private fun of(r: Recording): List<Hidden> {
        val now = r.without(Part.PLACE)
        if (now != from) {
            from = now
            places = now.map(Hidden::of)
            if (places.isEmpty()) hidden = false
        }
        return places
    }

    /** A position came in. Returns whether it may be kept. */
    fun seen(r: Recording, fix: Fix): Boolean {
        val some = of(r)
        if (some.isNotEmpty()) hidden = some.any { it.holds(fix) }
        return !hidden
    }

    /** The phone is on the Wi-Fi of [router]. Returns whether that may be kept. Losing a Wi-Fi alone doesn't say that the phone has left. */
    fun joined(r: Recording, router: String?): Boolean {
        val some = of(r)
        if (some.isNotEmpty() && router != null) hidden = some.any { router in it.routers }
        return !hidden
    }
}
