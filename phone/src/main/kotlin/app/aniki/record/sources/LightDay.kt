package app.aniki.record.sources

import android.content.Context
import android.hardware.display.DisplayManager
import app.aniki.core.Doors
import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.record.Group
import app.aniki.record.PhoneNeed
import app.aniki.record.Recording
import app.aniki.record.Source
import app.aniki.record.Way
import java.lang.reflect.InvocationTargetException
import java.time.LocalDate
import kotlin.math.roundToLong

/** For how many [seconds] the lit screen was in light of each step. [bounds] are the steps' lower ends in lux. */
internal class LitDay(val date: LocalDate, val bounds: List<Double>, val seconds: List<Double>)

/**
 * In how much light the phone was used (75.2). Android counts it for its own automatic brightness and keeps it for seven
 * days, so no sensor is asked. A day without any of it was one on which it didn't count, and stays a gap.
 */
class LightDay internal constructor(private val ask: (Context) -> List<LitDay>) : Source(
    "light_day", "Light around the screen, by day", "In how much light you used the phone, as Android counts it for its automatic brightness. It keeps seven days.", Group.PLACES, Way.KEPT,
) {
    constructor() : this(::answered)

    private var shut = false
    override val needs get() = listOf(PhoneNeed.LIGHT_DAY)
    override val every get() = ONCE_A_DAY
    override val atCharge get() = true

    override fun missing(context: Context): String? = if (shut) "This phone doesn't give it away" else null

    override fun visit(r: Recording) = r.look(Doors.LIGHT_DAY) { look ->
        val days = try {
            ask(r.context)
        } catch (e: InvocationTargetException) {
            // The call is there and refused. What only went wrong this once is tried again like any other trouble.
            if (e.cause !is SecurityException && e.cause !is UnsupportedOperationException) throw e
            shut = true
            return@look
        } catch (e: ReflectiveOperationException) {
            shut = true
            return@look
        }
        look.saw(days.size)
        // A day that was only partly erased would tell of the rest as well.
        val erased = r.ledger.newest("recorder.erased")?.entry?.t0 ?: 0
        look.keep(entries(days, r.now(), r::zone).filter { it.t0 >= erased })
        Unit
    }

    internal companion object {
        private const val DAY = 24 * 60 * 60_000L

        /** Only days that are over, for the numbers of today still grow. */
        fun entries(days: List<LitDay>, now: Long, zone: (Long) -> Int): List<Entry> = days.filter { day -> day.seconds.any { it > 0 } }.mapNotNull { day ->
            val noon = day.date.toEpochDay() * DAY + DAY / 2
            val minutes = zone(noon)
            val from = noon - DAY / 2 - minutes * 60_000L
            if (from + DAY > now) return@mapNotNull null
            Entry.packed("phone.light_day", from, from + DAY, minutes, 1, Json.obj("bounds" to day.bounds, "seconds" to day.seconds.map { it.roundToLong() }), "${day.date}")
        }

        /** The method isn't in Android's documentation, though it is open to apps that have the right. */
        private fun answered(context: Context): List<LitDay> {
            val display = context.getSystemService(DisplayManager::class.java)
            val days = DisplayManager::class.java.getMethod("getAmbientBrightnessStats").invoke(display) as? List<*>
            return days.orEmpty().filterNotNull().map { day ->
                fun numbers(name: String) = (day.javaClass.getMethod(name).invoke(day) as FloatArray).map { "$it".toDouble() }
                LitDay(day.javaClass.getMethod("getLocalDate").invoke(day) as LocalDate, numbers("getBucketBoundaries"), numbers("getStats"))
            }
        }
    }
}
