package app.aniki.engine.find

import org.junit.Assert.assertEquals
import org.junit.Test

class BellTest {
    @Test
    fun quantileGivesThePlaceOnTheCurve() {
        assertEquals(1.0100667546808495e-07, Bell.quantile(0.5), 1e-9)
        assertEquals(1.281728756502709, Bell.quantile(0.9), 1e-9)
        assertEquals(1.9603949169253396, Bell.quantile(0.975), 1e-9)
        assertEquals(-2.326785332558966, Bell.quantile(0.01), 1e-9)
    }

    @Test
    fun tailsGiveTheChanceOfSoFarOut() {
        assertEquals(0.31731052279134936, Bell.tails(1.0), 1e-9)
        assertEquals(0.04999578592809224, Bell.tails(1.96), 1e-9)
        assertEquals(5.733031371558183e-07, Bell.tails(5.0), 1e-9)
    }

    @Test
    fun chanceGivesTheLikelihoodOfACorrelation() {
        assertEquals(0.00230052323191519, Bell.chance(0.3, 100), 1e-9)
        assertEquals(0.31074371028551323, Bell.chance(-0.2, 28), 1e-9)
    }

    @Test
    fun passingFollowsBenjaminiAndHochberg() {
        assertEquals(3, Bell.passing(listOf(0.001, 0.02, 0.03, 0.2), 0.05))
        assertEquals(2, Bell.passing(listOf(0.02, 0.024, 0.5, 0.6), 0.05))
    }

    @Test
    fun partAndFairGiveTheOrderedValue() {
        val ordered = listOf(1.0, 2.0, 4.0, 8.0)
        assertEquals(1.3, Bell.part(ordered, 0.1), 1e-9)
        assertEquals(3.0, Bell.part(ordered, 0.5), 1e-9)
        assertEquals(1.0, Bell.fair(ordered, 0.1), 1e-9)
        assertEquals(3.0, Bell.fair(ordered, 0.5), 1e-9)
    }

    @Test
    fun betaShareAndStudentGiveTheirShares() {
        assertEquals(0.5248, Bell.betaShare(2.0, 3.0, 0.4), 1e-9)
        assertEquals(0.07338803477073448, Bell.student(2.0, 10.0), 1e-9)
        assertEquals(0.0060381795651451966, Bell.student(-3.0, 25.0), 1e-9)
        assertEquals(1.0, Bell.student(0.0, 5.0), 1e-9)
    }

    @Test
    fun drawsAreTheSameForOneSeed() {
        val draws = Draws(1)
        assertEquals(0.7308781907032909, draws.next(), 1e-9)
        assertEquals(0.41008081149220166, draws.next(), 1e-9)
        assertEquals(0.20771484130971707, draws.next(), 1e-9)
        assertEquals(-0.431987747425832, draws.bell(), 1e-9)
        assertEquals(9, draws.pick(10))
    }
}
