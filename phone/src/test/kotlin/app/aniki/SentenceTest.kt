package app.aniki

import app.aniki.engine.Method
import app.aniki.engine.Register
import app.aniki.engine.Result
import app.aniki.engine.Side
import app.aniki.engine.Standing
import app.aniki.ui.Results
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** E6 and E29: the sentence of an entry, with the values of its result in it. */
class SentenceTest {
    private fun register(more: String) = Register.of(
        mapOf(
            "sleep" to """{"measures":[{"id":"steps","title":"T","unit":"steps","high":"h","low":"l","ways":[{"id":"invented","title":"W","from":"series","stream":"phone.steps","field":"steps","take":"sum","seen":["value"]}]}],
                "methods":[{"id":"onward","title":"T","question":"Q?","reads":["steps"],"compute":"usual","view":"day","days":14,"expects":"E","origin":"O",$more}]}""",
        ),
    ).also { assertEquals(emptyList<Any>(), it.refused) }

    private fun told(more: String, vararg says: Pair<String, Any?>): String? {
        val register = register(more)
        val method: Method = register.method("onward")!!
        return Results(register) { x, unit -> "$x $unit" }.sentence(method, Result("onward", 1, Side.WITH, Standing.RUNS, mapOf(*says)))
    }

    @Test
    fun theValuesStandWhereTheirNamesWere() {
        val entry = """"says":"The two lie {gap} apart, on {count} days called {name}.","units":{"gap":"hours"}"""
        assertEquals("The two lie 1.5 hours apart, on 12.0 days called so.", told(entry, "gap" to 1.5, "count" to 12L, "name" to "so"))
        assertNull("a value is missing", told(entry, "gap" to 1.5, "name" to "so"))
    }

    @Test
    fun aResultPicksOneOfTheSentences() {
        val entry = """"sentences":{"late":"Your day began {by} later.","same":"Your day began as usual."},"units":{"by":"minutes"}"""
        assertEquals("Your day began 20.0 minutes later.", told(entry, "says" to "late", "by" to 20.0))
        assertEquals("Your day began as usual.", told(entry, "says" to "same"))
        assertNull(told(entry, "says" to "other"))
    }
}
