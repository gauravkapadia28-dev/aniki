package app.aniki.engine.kit

import org.junit.Assert.assertEquals
import org.junit.Test

class YearsTest {
    @Test
    fun yearsOlder() {
        assertEquals(4.505167867868494, yearsOlder(1.5, 0.09), 1e-9)
    }

    @Test
    fun lifeTable() {
        val table = lifeTable(SmoothDeaths(0.00002, 0.09, 0.0005), 40)
        assertEquals(46.90783076561851, table.years, 1e-9)
        assertEquals(71, table.chances.size)
        assertEquals(1.0, table.chances[0], 1e-9)
    }

    @Test
    fun smoothDeaths() {
        val fit = smoothDeaths(
            listOf(30.0, 35.0, 40.0, 45.0, 50.0, 55.0, 60.0, 65.0, 70.0, 75.0, 80.0),
            listOf(0.0044, 0.0057, 0.0078, 0.011, 0.016, 0.024, 0.037, 0.057, 0.087, 0.131, 0.196),
        )
        assertEquals(2.2497258099372215e-05, fit.a, 1e-9)
        assertEquals(0.09187629226709813, fit.b, 1e-9)
        assertEquals(0.0004409708488700073, fit.c, 1e-9)
    }

    @Test
    fun risksTogether() {
        val risks = risksTogether(listOf(listOf(0.8, 0.9), listOf(1.2), listOf(1.05)))
        assertEquals(0.9313469759388413, risks.shrunk, 1e-9)
        assertEquals(0.9072000000000001, risks.plain, 1e-9)
    }

    @Test
    fun yearsNeeded() {
        assertEquals(4.132246216586027, yearsNeeded(3.0, 1.0), 1e-9)
    }
}
