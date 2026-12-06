package com.loopandlearn.loopfollow.engine.stats

import com.loopandlearn.loopfollow.engine.ShareGlucoseData
import com.loopandlearn.loopfollow.engine.TIRCalculator
import com.loopandlearn.loopfollow.engine.TIRPercentages
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * TIR and GRI use inclusive bands (70-180 is in range), compared at the display precision
 * of the given unit. The unit is passed in, so these tests never touch the stored setting.
 */
class StatsBoundaryTest {
    private val readings = listOf(53.0, 54.0, 69.0, 70.0, 71.0, 180.0, 181.0, 182.0, 250.0, 251.0)

    private fun tir(mmol: Boolean): TIRPercentages =
        TIRCalculator.calculatePercentages(readings, veryLow = 54.0, low = 70.0, high = 180.0, veryHigh = 250.0, mmol = mmol)

    @Test
    fun tirMgdlLinesAreInRangeAndCutoffsAreNotExtreme() {
        val p = tir(mmol = false)
        assertEquals(10.0, p.veryLow, 1e-9) // 53
        assertEquals(20.0, p.low, 1e-9) // 54, 69
        assertEquals(30.0, p.inRange, 1e-9) // 70, 71, 180
        assertEquals(30.0, p.high, 1e-9) // 181, 182, 250
        assertEquals(10.0, p.veryHigh, 1e-9) // 251
    }

    @Test
    fun tirMmolReadingsThatDisplayTheSameValueShareABand() {
        val p = tir(mmol = true)
        assertEquals(10.0, p.veryLow, 1e-9) // 53 -> 2.9
        assertEquals(20.0, p.low, 1e-9) // 54 -> 3.0, 69 -> 3.8
        assertEquals(40.0, p.inRange, 1e-9) // 70, 71 -> 3.9; 180, 181 -> 10.0
        assertEquals(30.0, p.high, 1e-9) // 182 -> 10.1; 250, 251 -> 13.9
        assertEquals(0.0, p.veryHigh, 1e-9)
    }

    @Test
    fun griOnALineReadingsAreNotLowOrHighAndDisplayPrecisionApplies() {
        val data = listOf(71, 181).map { ShareGlucoseData(it, 0.0, null) }

        val mgdl = GRICalculator.calculate(data, mmol = false)
        assertEquals(0.0, mgdl.hypoComponent, 1e-9)
        assertEquals(25.0, mgdl.hyperComponent, 1e-9) // 181 is above 180: 0.5 x 50%

        val mmol = GRICalculator.calculate(data, mmol = true)
        assertEquals(0.0, mmol.hypoComponent, 1e-9)
        assertEquals(0.0, mmol.hyperComponent, 1e-9) // 181 displays 10.0
    }
}
