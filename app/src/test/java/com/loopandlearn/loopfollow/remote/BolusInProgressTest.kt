package com.loopandlearn.loopfollow.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class BolusInProgressTest {
    private val t0 = 1_790_000_000.0

    @Test
    fun runningBolusEndsAt40SecondsPerUnit() {
        val estimate = BolusInProgress.estimate(listOf(t0 to 3.0), t0 + 30)
        assertEquals(BolusInProgress.Estimate(t0, 3.0, t0 + 120), estimate)
        assertEquals(90.0, estimate!!.remaining(t0 + 30), 0.0)
    }

    @Test
    fun finishedBolusIsNotReturned() {
        assertNull(BolusInProgress.estimate(listOf(t0 to 3.0), t0 + 120))
        assertNull(BolusInProgress.estimate(listOf(t0 to 3.0), t0 + 500))
    }

    @Test
    fun smallSMBRunsBriefly() {
        assertNotNull(BolusInProgress.estimate(listOf(t0 to 0.3), t0 + 10))
        assertNull(BolusInProgress.estimate(listOf(t0 to 0.3), t0 + 13))
    }

    @Test
    fun latestStartWins() {
        val estimate = BolusInProgress.estimate(listOf(t0 to 10.0, (t0 + 60) to 0.5), t0 + 70)
        assertEquals(t0 + 60, estimate!!.start, 0.0)
    }

    @Test
    fun bolusesDatedAheadOfNowAreLeftOut() {
        assertNull(BolusInProgress.estimate(listOf((t0 + 300) to 2.0), t0))
        assertEquals(t0 + 30, BolusInProgress.estimate(listOf((t0 + 30) to 2.0), t0)!!.start, 0.0)
    }

    @Test
    fun emptyAndZeroAreNull() {
        assertNull(BolusInProgress.estimate(emptyList(), t0))
        assertNull(BolusInProgress.estimate(listOf(t0 to 0.0), t0))
    }

    @Test
    fun remainingFormatsAsMinutesAndSeconds() {
        assertEquals("1:05", BolusInProgress.formatRemaining(65.0))
        assertEquals("0:10", BolusInProgress.formatRemaining(9.2))
        assertEquals("0:00", BolusInProgress.formatRemaining(0.0))
    }
}
