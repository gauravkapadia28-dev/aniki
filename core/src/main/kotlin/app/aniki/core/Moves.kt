package app.aniki.core

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** A position, and how far off it may be in metres. */
class Fix(val t: Long, val latitude: Double, val longitude: Double, val accuracy: Double) {
    fun metresTo(other: Fix): Double {
        val a = Math.toRadians(latitude)
        val b = Math.toRadians(other.latitude)
        val dLat = sin((b - a) / 2)
        val dLon = sin(Math.toRadians(other.longitude - longitude) / 2)
        return 2 * EARTH * asin(sqrt((dLat * dLat + cos(a) * cos(b) * dLon * dLon).coerceAtMost(1.0)))
    }

    /** Whether both could be the same spot. A vague position is no proof of a move. */
    fun near(other: Fix): Boolean = metresTo(other) <= REACH + accuracy + other.accuracy

    /** Too vague to tell a stay from a walk. */
    val vague get() = accuracy > VAGUE

    private companion object {
        const val EARTH = 6_371_000.0
        const val REACH = 100.0
        const val VAGUE = 250.0
    }
}

/**
 * Decides when the phone is asked where it is.
 *
 * While it rests, nothing is asked. A sign that it has moved starts the asking, which goes on until the phone
 * has stayed in one spot for [STAY]. Asking costs more than everything else the recorder does, so it also
 * ends when no position comes, as in a cellar; the next sign starts it again.
 */
class Moves(began: Long) {
    /** Nothing is known at the start, so it begins by asking. */
    var asking = true
        private set

    private var since = began
    private var spot: Fix? = null
    private var held: Long? = null

    /** Something suggests that the phone has moved. True when that is news. */
    fun sign(t: Long): Boolean {
        held = null
        if (asking) return false
        asking = true
        since = t
        spot = null
        return true
    }

    /** The phone has joined a Wi-Fi that stays in its place. One more position is enough then. */
    fun joined(t: Long) {
        if (asking) held = t
    }

    /** A position, whoever asked for it. True when it starts or ends the asking. */
    fun fix(f: Fix): Boolean {
        val before = spot
        if (!asking) {
            if (before == null) spot = f
            if (before == null || f.near(before)) return false
            // Another app has seen the phone elsewhere.
            sign(f.t)
            spot = f
            return true
        }
        since = maxOf(since, f.t)
        // Everything lies within the reach of a vague position, so the waiting begins with the first good one.
        val here = if (before == null || !f.near(before) || before.vague && !f.vague) f else before
        spot = here
        val stayed = f.t - here.t >= (if (here.vague || f.vague) PATIENCE else STAY) || held?.let { f.t >= it } == true
        if (stayed) rest()
        return stayed
    }

    /** Time goes by. True when the asking ends because nothing came of it. */
    fun wait(t: Long): Boolean {
        if (!asking) return false
        if (t < since - 60_000) {
            // The clock was set back. By the old time the phone would have to be asked until that time comes round again.
            since = t
            spot = null
            held = null
        }
        if (t - since < PATIENCE) return false
        rest()
        return true
    }

    private fun rest() {
        asking = false
        held = null
    }

    companion object {
        /** Between two positions while the phone moves. */
        const val EVERY = 4 * 60_000L
        const val STAY = 8 * 60_000L
        const val PATIENCE = 20 * 60_000L
    }
}
