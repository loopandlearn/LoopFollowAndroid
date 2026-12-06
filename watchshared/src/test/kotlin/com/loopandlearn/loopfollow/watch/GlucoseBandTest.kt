package com.loopandlearn.loopfollow.watch

import org.junit.Assert.assertEquals
import org.junit.Test

class GlucoseBandTest {
    private val mmolToMgdl = 18.01559

    @Test
    fun mgdlReadingOnALineIsInRange() {
        assertEquals(GlucoseBand.LOW, GlucoseBand.of(69.0, 70.0, 180.0, mmol = false))
        assertEquals(GlucoseBand.IN_RANGE, GlucoseBand.of(70.0, 70.0, 180.0, mmol = false))
        assertEquals(GlucoseBand.IN_RANGE, GlucoseBand.of(71.0, 70.0, 180.0, mmol = false))
        assertEquals(GlucoseBand.IN_RANGE, GlucoseBand.of(180.0, 70.0, 180.0, mmol = false))
        assertEquals(GlucoseBand.HIGH, GlucoseBand.of(181.0, 70.0, 180.0, mmol = false))
    }

    @Test
    fun mgdlLinePickedInMmolIsComparedAsTheWholeNumberItDisplays() {
        // 3.9 mmol/L is stored as 70.26 (shared factor) or 70.2 (old x18 factor) and shows as 70.
        for (low in listOf(3.9 * mmolToMgdl, 3.9 * 18)) {
            assertEquals(GlucoseBand.LOW, GlucoseBand.of(69.0, low, 180.0, mmol = false))
            assertEquals(GlucoseBand.IN_RANGE, GlucoseBand.of(70.0, low, 180.0, mmol = false))
        }
        // 10.0 mmol/L is stored as 180.16 and shows as 180.
        val high = 10.0 * mmolToMgdl
        assertEquals(GlucoseBand.IN_RANGE, GlucoseBand.of(180.0, 70.0, high, mmol = false))
        assertEquals(GlucoseBand.HIGH, GlucoseBand.of(181.0, 70.0, high, mmol = false))
    }

    @Test
    fun mmolReadingsThatDisplayTheSameValueGetTheSameBand() {
        // 70 and 71 mg/dL both display 3.9; 180 and 181 both display 10.0.
        assertEquals(GlucoseBand.LOW, GlucoseBand.of(69.0, 70.0, 180.0, mmol = true)) // 3.8
        assertEquals(GlucoseBand.IN_RANGE, GlucoseBand.of(70.0, 70.0, 180.0, mmol = true))
        assertEquals(GlucoseBand.IN_RANGE, GlucoseBand.of(71.0, 70.0, 180.0, mmol = true))
        assertEquals(GlucoseBand.IN_RANGE, GlucoseBand.of(180.0, 70.0, 180.0, mmol = true))
        assertEquals(GlucoseBand.IN_RANGE, GlucoseBand.of(181.0, 70.0, 180.0, mmol = true))
        assertEquals(GlucoseBand.HIGH, GlucoseBand.of(182.0, 70.0, 180.0, mmol = true)) // 10.1
    }

    @Test
    fun mmolLineStoredWithTheOldX18PickerFactorBehavesLikeThePickedValue() {
        // 3.9 mmol/L picked with x18 is 70.2 mg/dL; 10.0 mmol/L is 180.0.
        assertEquals(GlucoseBand.LOW, GlucoseBand.of(69.0, 70.2, 180.0, mmol = true))
        assertEquals(GlucoseBand.IN_RANGE, GlucoseBand.of(70.0, 70.2, 180.0, mmol = true))
        assertEquals(GlucoseBand.IN_RANGE, GlucoseBand.of(71.0, 70.2, 180.0, mmol = true))
    }
}
