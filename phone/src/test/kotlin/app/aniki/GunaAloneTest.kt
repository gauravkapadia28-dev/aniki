package app.aniki

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.aniki.core.Entry
import app.aniki.core.Json
import app.aniki.engine.Register
import app.aniki.engine.Side
import app.aniki.made.Both
import app.aniki.made.Scribe
import app.aniki.store.Ledger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** V4: what is Guna's stays out of the version alone, also where both share their chapters because nothing was entered. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GunaAloneTest {
    private val app = ApplicationProvider.getApplicationContext<Context>()
    private val day = 24 * 3_600_000L

    @Test
    fun aMeasureOfGunasIsWorkedOutForOneVersion() {
        fun measure(id: String) = mapOf(
            "id" to id, "title" to id, "unit" to "kg", "high" to "much of it", "low" to "little of it",
            "ways" to listOf(mapOf("id" to "phone", "title" to "the scales", "from" to "entries", "stream" to "health.weight", "field" to "kg", "take" to "median", "seen" to listOf("value"))),
        )
        val register = Register.of(mapOf("mind" to Json.write(mapOf("measures" to listOf(measure("noticed"), measure("told") + ("guna" to true)), "methods" to emptyList<Any>()))))
        assertTrue(register.refused.toString(), register.refused.isEmpty())
        val start = 20_000 * day
        val ledger = Ledger(app, "phone", "invented", "test", "guna.db") { start + 40 * day }
        ledger.append((0 until 40).flatMap { listOf(Entry.json("phone.screen", start + it * day, 0, "on" to true), Entry.json("health.weight", start + it * day + day / 2, 0, "kg" to 50 + it % 3)) })
        val both = Both(app, null)
        val scribe = Scribe(app, ledger, both, register) { start + 40 * day }
        assertTrue(scribe.write())
        assertNull(scribe.trouble)
        assertEquals(listOf(true, true), listOf("noticed", "told").map { both.with.figures(it).isNotEmpty() })
        assertEquals(listOf(true, false), listOf("noticed", "told").map { both.alone.figures(it).isNotEmpty() })
        both.close()
        ledger.close()
    }
}
