package app.aniki.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class FormulasTest {
    private fun against(values: List<Double>) = Formulas.computes.getValue("against").of(Work(Register.own.method("sleep_against_others")!!, listOf(figures(values)), Kept(emptyList()).known(Side.WITH)))

    @Test
    fun aNumberBesideThatOfOthers() {
        against(List(9) { 6.0 } + List(5) { 9.0 }).run { assertEquals(listOf(6.0, 7.0, 8.0, "below", 9, 5), listOf(get("middle"), get("low"), get("high"), get("side"), get("below"), get("above"))) }
        assertEquals("within", against(List(14) { 7.5 })["side"])
        assertEquals("only the last 60 count", "above", against(List(100) { 5.0 } + List(60) { 9.0 })["side"])
    }
}
