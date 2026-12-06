package com.loopandlearn.loopfollow.alarm

import com.loopandlearn.loopfollow.storage.GlucoseConversion
import com.loopandlearn.loopfollow.watch.GlucoseDisplayPrecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToInt

/**
 * In mmol/L, two mg/dL readings that display the same value get the same alarm result, and a threshold picked as
 * X.X mmol/L fires for a reading that displays as X.X, whichever conversion factor stored it. Each test passes its
 * unit in [AlarmData], so none of them touch the stored unit.
 */
class BGDisplayPrecisionTest {
    private val factor = GlucoseConversion.MMOL_TO_MGDL
    private val config = AlarmConfiguration()

    private fun data(sgvs: List<Int>, mmol: Boolean, now: Double) = AlarmData(
        bgReadings = sgvs.mapIndexed { i, v -> GlucoseValue(v, now - (sgvs.size - 1 - i) * 300.0) },
        predictionData = emptyList(),
        expireDate = null,
        lastLoopTime = null,
        latestOverrideStart = null,
        latestOverrideEnd = null,
        latestTempTargetStart = null,
        latestTempTargetEnd = null,
        activeOverrideEnd = null,
        activeTempTargetEnd = null,
        recBolus = null,
        cob = null,
        sageInsertTime = null,
        pumpInsertTime = null,
        latestPumpVolume = null,
        iob = null,
        recentBoluses = emptyList(),
        latestBattery = null,
        latestBatteryIsCharging = null,
        latestPumpBattery = null,
        batteryHistory = emptyList(),
        recentCarbs = emptyList(),
        dbSizePercentage = null,
        mmol = mmol,
    )

    private fun highAlarm(aboveBG: Double, persistentMinutes: Int = 0) = Alarm(type = AlarmType.HIGH, aboveBG = aboveBG, persistentMinutes = persistentMinutes)

    private fun lowAlarm(belowBG: Double) = Alarm(type = AlarmType.LOW, belowBG = belowBG, persistentMinutes = 0)

    /** Runs the alarm through `shouldFire`, as the alarm manager does, so the High latest-reading check in `passesBGLimits` counts. */
    private fun fires(alarm: Alarm, readings: List<Int>, mmol: Boolean): Boolean {
        val now = System.currentTimeMillis() / 1000.0
        val condition = if (alarm.type == AlarmType.HIGH) HighBGCondition() else LowBGCondition()
        return condition.shouldFire(alarm, data(readings, mmol, now), now, config)
    }

    private fun fires(alarm: Alarm, sgv: Int, mmol: Boolean) = fires(alarm, listOf(sgv), mmol)

    @Test
    fun high10MmolFiresForBothMgdlReadingsThatDisplay10() {
        for (stored in listOf(10.0 * factor, 10.0 * 18)) {
            val alarm = highAlarm(stored)
            assertFalse(fires(alarm, 179, true))
            assertTrue(fires(alarm, 180, true))
            assertTrue(fires(alarm, 181, true))
            assertTrue(fires(alarm, 182, true))
        }
    }

    @Test
    fun high7point8FiresAt140EvenWhenStoredAs140point4() {
        val alarm = highAlarm(7.8 * 18)
        assertFalse(fires(alarm, 139, true))
        assertTrue(fires(alarm, 140, true))
        assertTrue(fires(alarm, 141, true))
    }

    @Test
    fun persistentHighNeedsEveryReadingInTheWindowToDisplayTheLimit() {
        for (stored in listOf(10.0 * factor, 10.0 * 18)) {
            val alarm = highAlarm(stored, persistentMinutes = 15)
            assertTrue(fires(alarm, listOf(180, 181, 182), true))
            assertFalse(fires(alarm, listOf(179, 181, 182), true))
            assertFalse(fires(alarm, listOf(185, 185, 179), true))
            assertFalse(fires(alarm, listOf(181, 182), true))
        }
    }

    @Test
    fun low3point9FiresForBothMgdlReadingsThatDisplay3point9() {
        for (stored in listOf(3.9 * factor, 3.9 * 18)) {
            val alarm = lowAlarm(stored)
            assertTrue(fires(alarm, 69, true))
            assertTrue(fires(alarm, 70, true))
            assertTrue(fires(alarm, 71, true))
            assertFalse(fires(alarm, 72, true))
        }
    }

    @Test
    fun mgdlComparesWholeNumbers() {
        assertTrue(fires(highAlarm(180.0), 180, false))
        assertFalse(fires(highAlarm(180.0), 179, false))
        assertTrue(fires(lowAlarm(70.0), 70, false))
        assertFalse(fires(lowAlarm(70.0), 71, false))
    }

    @Test
    fun mgdlThresholdPickedInMmolFiresAtTheWholeNumberItDisplays() {
        for (stored in listOf(3.9 * 18, 3.9 * factor)) {
            assertTrue(fires(lowAlarm(stored), 70, false))
            assertFalse(fires(lowAlarm(stored), 71, false))
        }
        val high = 10.0 * factor
        assertTrue(fires(highAlarm(high), 180, false))
        assertFalse(fires(highAlarm(high), 179, false))
    }

    private fun rateAlarm(type: AlarmType, delta: Double) = Alarm(type = type, delta = delta, monitoringWindow = 1)

    private fun rateFires(alarm: Alarm, from: Int, to: Int, mmol: Boolean): Boolean {
        val now = System.currentTimeMillis() / 1000.0
        val condition = if (alarm.type == AlarmType.FAST_DROP) FastDropCondition() else FastRiseCondition()
        return condition.shouldFire(alarm, data(listOf(from, to), mmol, now), now, config)
    }

    @Test
    fun fastDropAndRiseOf0point6MmolFireForAChangeThatDisplays0point6() {
        for (stored in listOf(0.6 * factor, 0.6 * 18)) {
            val drop = rateAlarm(AlarmType.FAST_DROP, stored)
            assertFalse(rateFires(drop, 120, 111, true))
            assertTrue(rateFires(drop, 120, 110, true))
            assertTrue(rateFires(drop, 120, 109, true))

            val rise = rateAlarm(AlarmType.FAST_RISE, stored)
            assertFalse(rateFires(rise, 120, 129, true))
            assertTrue(rateFires(rise, 120, 130, true))
            assertTrue(rateFires(rise, 120, 131, true))
        }
    }

    @Test
    fun mgdlRatePickedInMmolFiresAtTheWholeNumberItDisplays() {
        val stored = 0.6 * factor
        assertFalse(rateFires(rateAlarm(AlarmType.FAST_DROP, stored), 120, 110, false))
        assertTrue(rateFires(rateAlarm(AlarmType.FAST_DROP, stored), 120, 109, false))
        assertFalse(rateFires(rateAlarm(AlarmType.FAST_RISE, stored), 120, 130, false))
        assertTrue(rateFires(rateAlarm(AlarmType.FAST_RISE, stored), 120, 131, false))
    }

    @Test
    fun everyMmolPickerValueRoundTripsToTheValuePicked() {
        for (tenths in 20..400) {
            val stored = tenths / 10.0 * factor
            assertEquals(tenths, (GlucoseDisplayPrecision.toDisplayPrecision(stored, true) * 10).roundToInt())
        }
    }

    @Test
    fun negativeValuesRoundHalfAwayFromZero() {
        assertEquals(-11.0, GlucoseDisplayPrecision.toDisplayPrecision(-10.5, false), 0.0)
        assertEquals(11.0, GlucoseDisplayPrecision.toDisplayPrecision(10.5, false), 0.0)
    }
}
