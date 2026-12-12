package com.loopandlearn.loopfollow.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RetroBasalRateTest {
    private val t0 = 1_790_000_000.0

    private fun at(minutes: Double) = t0 + minutes * 60

    private fun dot(rate: Double, minutes: Double) = BasalGraphPoint(rate, at(minutes))

    /** Temps of 1.05 at 0, replaced by 0.20 at 5, replaced by 0.00 at 20, as the basal processing builds them. */
    private val replacedTemps = listOf(dot(1.05, 0.0), dot(1.05, 5.0), dot(0.20, 5.0), dot(0.20, 20.0), dot(0.00, 20.0), dot(0.00, 50.0))

    @Test
    fun replacedTempGivesWayAtTheSwitch() {
        assertEquals(1.05, retroBasalRate(at(2.0), replacedTemps)!!, 0.0)
        assertEquals(0.20, retroBasalRate(at(5.0), replacedTemps)!!, 0.0)
        assertEquals(0.20, retroBasalRate(at(9.0), replacedTemps)!!, 0.0)
        assertEquals(0.00, retroBasalRate(at(20.0), replacedTemps)!!, 0.0)
        assertEquals(0.00, retroBasalRate(at(30.0), replacedTemps)!!, 0.0)
    }

    @Test
    fun noRateBeforeTheFirstPoint() {
        assertNull(retroBasalRate(at(-1.0), replacedTemps))
    }

    @Test
    fun tempEndingIntoScheduledOrCancelledAtOnceGivesWayToWhatFollows() {
        val basal = listOf(dot(1.05, 0.0), dot(1.05, 5.0), dot(0.75, 5.0), dot(0.75, 10.0), dot(0.40, 10.0), dot(0.40, 10.0), dot(0.75, 10.0), dot(0.75, 20.0))
        assertEquals(0.75, retroBasalRate(at(7.0), basal)!!, 0.0)
        assertEquals(0.75, retroBasalRate(at(10.0), basal)!!, 0.0)
        assertEquals(0.75, retroBasalRate(at(15.0), basal)!!, 0.0)
        assertEquals(0.75, retroBasalRate(at(30.0), basal)!!, 0.0)
    }

    @Test
    fun pointsOutOfTimeOrderGiveTheRateOfTheSegmentHoldingTheTime() {
        val basal = listOf(dot(0.20, 5.0), dot(0.20, 20.0), dot(1.05, 0.0), dot(1.05, 4.0))
        assertEquals(1.05, retroBasalRate(at(2.0), basal)!!, 0.0)
        assertEquals(0.20, retroBasalRate(at(9.0), basal)!!, 0.0)
        assertNull(retroBasalRate(at(9.0), emptyList()))
    }

    @Test
    fun suspensionDuringReplacedTempDropsToZeroAndReturnsToTheNewRate() {
        val basal = PumpSuspension.applying(listOf(at(8.0)..at(12.0)), replacedTemps)
        assertEquals(0.20, retroBasalRate(at(6.0), basal)!!, 0.0)
        assertEquals(0.0, retroBasalRate(at(8.0), basal)!!, 0.0)
        assertEquals(0.0, retroBasalRate(at(10.0), basal)!!, 0.0)
        assertEquals(0.20, retroBasalRate(at(12.0), basal)!!, 0.0)
        assertEquals(0.20, retroBasalRate(at(15.0), basal)!!, 0.0)
        assertEquals(0.00, retroBasalRate(at(25.0), basal)!!, 0.0)
    }
}
