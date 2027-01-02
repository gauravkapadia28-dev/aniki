package app.aniki

import androidx.compose.ui.graphics.Color
import app.aniki.engine.Register
import app.aniki.ui.Area
import app.aniki.ui.LifePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cbrt
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/** 70.6: one colour for each part of life, which every eye can tell from the others. */
class PartsTest {
    private val all = listOf(listOf(1.0, 0.0, 0.0), listOf(0.0, 1.0, 0.0), listOf(0.0, 0.0, 1.0))

    // How eyes without red or without green see a colour.
    private val red = listOf(listOf(0.152286, 1.052583, -0.204868), listOf(0.114503, 0.786281, 0.099216), listOf(-0.003882, -0.048116, 1.051998))
    private val green = listOf(listOf(0.367322, 0.860646, -0.227968), listOf(0.280085, 0.672501, 0.047413), listOf(-0.011820, 0.042940, 0.968881))

    private fun times(m: List<List<Double>>, v: List<Double>) = m.map { row -> row.zip(v).sumOf { (a, b) -> a * b } }
    private fun linear(c: Color) = listOf(c.red, c.green, c.blue).map { it.toDouble() }.map { if (it <= 0.04045) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }

    private fun contrast(a: Color, b: Color): Double {
        val (x, y) = listOf(a, b).map { c -> linear(c).zip(listOf(0.2126, 0.7152, 0.0722)).sumOf { (p, q) -> p * q } }
        return (max(x, y) + 0.05) / (min(x, y) + 0.05)
    }

    private fun lab(rgb: List<Double>): List<Double> {
        val lms = times(
            listOf(listOf(0.4122214708, 0.5363325363, 0.0514459929), listOf(0.2119034982, 0.6806995451, 0.1073969566), listOf(0.0883024619, 0.2817188376, 0.6299787005)),
            rgb.map { it.coerceIn(0.0, 1.0) },
        )
        return times(listOf(listOf(0.2104542553, 0.7936177850, -0.0040720468), listOf(1.9779984951, -2.4285922050, 0.4505937099), listOf(0.0259040371, 0.7827717662, -0.8086757660)), lms.map(::cbrt))
    }

    /** The smallest distance of two colours for all three kinds of eyes, times 100. */
    private fun apart(a: Color, b: Color) = listOf(all, red, green).minOf { m -> 100 * sqrt(lab(times(m, linear(a))).zip(lab(times(m, linear(b)))).sumOf { (p, q) -> (p - q) * (p - q) }) }

    @Test
    fun theSumsAreTheKnownOnes() {
        assertEquals(3.045045810349716, contrast(Color(0xFF1A82FB), Color(0xFFECE6F0)), 1e-4)
        assertEquals(3.0494271056327786, contrast(Color(0xFF8E5FFE), Color(0xFF36343B)), 1e-4)
        assertEquals(14.160656646315678, apart(Color(0xFF1E9190), Color(0xFFA67810)), 1e-3)
        assertEquals(15.661937535729386, apart(Color(0xFF56E0BE), Color(0xFF63B3F8)), 1e-3)
    }

    @Test
    fun eachColourStandsOutFromThePageAndFromTheOthers() {
        for (part in LifePart.entries) {
            for (page in listOf(Color(0xFFFFFFFF), Color(0xFFECE6F0))) contrast(part.light, page).let { assertTrue("$part in light: $it", it >= 3) }
            for (page in listOf(Color(0xFF141218), Color(0xFF36343B))) contrast(part.dark, page).let { assertTrue("$part in dark: $it", it >= 3) }
        }
        val pairs = LifePart.entries.flatMap { a -> LifePart.entries.filter { it > a }.map { a to it } }
        assertEquals(15, pairs.size)
        for ((a, b) in pairs) {
            apart(a.light, b.light).let { assertTrue("$a and $b in light: $it", it >= 12) }
            apart(a.dark, b.dark).let { assertTrue("$a and $b in dark: $it", it >= 12) }
        }
    }

    @Test
    fun everyChapterHasAPartOrIsOneOfThoseWithout() {
        val without = setOf("common", "averages", "tools", "long_view")
        for (chapter in Register.CHAPTERS.keys) if (chapter in without) assertNull(chapter, LifePart.of(chapter)) else assertTrue(chapter, LifePart.of(chapter) != null)
        assertEquals("the folds of Portrait have the same names", Area.entries.map { it.name to it.title }, LifePart.entries.map { it.name to it.title })
    }
}
