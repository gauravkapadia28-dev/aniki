package app.aniki.engine.find

import app.aniki.engine.Small
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EventsTest {
    private val raw = Small.invented(5)
    private val m0 = raw.getValue("m0")

    private fun moved(values: DoubleArray): DoubleArray =
        DoubleArray(values.size) { if (it >= 300) values[it] + 60 else values[it] }

    private fun movedAll(): Map<String, DoubleArray> {
        val all = LinkedHashMap(raw)
        all["m0"] = moved(raw.getValue("m0"))
        all["m2"] = moved(raw.getValue("m2"))
        return all
    }

    @Test
    fun compareHasItsKnownNumbers() {
        val c = compare(m0, 299, 300)!!
        assertEquals(0.3128396565446937, c.chance, 1e-9)
        assertEquals(0.37191878312782634, c.shift, 1e-9)
        assertEquals(0.009405157387070123, c.first, 1e-9)
        assertEquals(0.7344324088685826, c.second, 1e-9)

        val movedC = compare(moved(m0), 299, 300)!!
        assertEquals(0.00013510750208644713, movedC.chance, 1e-9)
        assertEquals(1.217515702239388, movedC.shift, 1e-9)
        assertEquals(0.9395415070897176, movedC.first, 1e-9)
        assertEquals(1.495489897389059, movedC.second, 1e-9)
    }

    @Test
    fun usualWobbleHasItsKnownNumber() {
        val c = compare(moved(m0), 299, 300)!!
        assertEquals(0.030303030303030304, usualWobble(moved(m0), 299, c.chance)!!, 1e-9)
    }

    @Test
    fun afterEventFindsTheMovedMeasures() {
        val found = afterEvent(movedAll(), 299, 300)
        assertEquals(2, found.size)
        assertEquals("m2", found[0].measure)
        assertEquals(4.916188405310493e-06, found[0].chance, 1e-9)
        assertEquals(1.3370619507167256, found[0].shift, 1e-9)
        assertTrue(found[0].lasted)
        assertEquals("m0", found[1].measure)
        assertEquals(0.00013510750208644713, found[1].chance, 1e-9)
        assertEquals(1.217515702239388, found[1].shift, 1e-9)
        assertTrue(found[1].lasted)
    }

    @Test
    fun afterEventSaysNothingWhenNothingMoved() {
        assertTrue(afterEvent(raw, 299, 300).isEmpty())
    }

    @Test
    fun compareNeedsTwentyOneDaysOnEachSide() {
        assertNull(compare(m0, 15, 16))
    }
}
