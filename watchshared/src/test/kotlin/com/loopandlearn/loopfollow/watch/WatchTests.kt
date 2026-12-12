package com.loopandlearn.loopfollow.watch

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchTests {
    private val now = 1_790_000_000.0

    private val limits = WatchCommandValidator.Limits(
        maxBolus = 2.0, bolusIncrement = 0.05, maxCarbs = 60.0, maxFat = 30.0, maxProtein = 30.0,
        mealWithBolus = true, mealWithFatProtein = false,
    )

    private fun validate(action: WatchCommand.Action, kind: WatchRemoteConfig.Kind, l: WatchCommandValidator.Limits = limits) =
        WatchCommandValidator.validate(action, kind, l, now)

    private fun ok(result: WatchCommandValidator.Result) = (result as? WatchCommandValidator.Result.Success)?.action

    private val trio = WatchRemoteConfig.Kind.TRIO
    private val loop = WatchRemoteConfig.Kind.LOOP

    @Test
    fun trioBolusRoundsDownAndRespectsMaximum() {
        assertEquals(WatchCommand.Action.Bolus(1.25), ok(validate(WatchCommand.Action.Bolus(1.27), trio)))
        assertNull(ok(validate(WatchCommand.Action.Bolus(2.5), trio)))
        assertNull(ok(validate(WatchCommand.Action.Bolus(0.01), trio)))
    }

    @Test
    fun loopBolusIsSentAsEntered() {
        assertEquals(WatchCommand.Action.Bolus(1.27), ok(validate(WatchCommand.Action.Bolus(1.27), loop)))
        assertNull(ok(validate(WatchCommand.Action.Bolus(2.01), loop)))
    }

    @Test
    fun loopMealIsCarbsOnlyWithinLoopsWindow() {
        assertTrue(ok(validate(WatchCommand.Action.Meal(30.0, 0.0, 0.0, 0.0, now), loop)) != null)
        assertNull(ok(validate(WatchCommand.Action.Meal(30.0, 0.0, 0.0, 1.0, now), loop)))
        assertNull(ok(validate(WatchCommand.Action.Meal(70.0, 0.0, 0.0, 0.0, now), loop)))
        assertNull(ok(validate(WatchCommand.Action.Meal(30.0, 0.0, 0.0, 0.0, now - 13 * 3600), loop)))
        assertNull(ok(validate(WatchCommand.Action.Meal(30.0, 0.0, 0.0, 0.0, now + 2 * 3600), loop)))
    }

    @Test
    fun trioMealFollowsMealSettings() {
        assertNull(ok(validate(WatchCommand.Action.Meal(30.0, 10.0, 0.0, 0.0, now), trio)))
        assertEquals(WatchCommand.Action.Meal(30.0, 0.0, 0.0, 1.25, now), ok(validate(WatchCommand.Action.Meal(30.0, 0.0, 0.0, 1.27, now), trio)))
        assertNull(ok(validate(WatchCommand.Action.Meal(30.0, 0.0, 0.0, 1.0, now), trio, limits.copy(mealWithBolus = false))))
        assertNull(ok(validate(WatchCommand.Action.Meal(30.0, 0.0, 0.0, 2.5, now), trio)))
    }

    @Test
    fun tempTargetsAreRefusedForLoop() {
        assertNull(ok(validate(WatchCommand.Action.StartTempTarget("x"), loop)))
        assertTrue(ok(validate(WatchCommand.Action.StartTempTarget("x"), trio)) != null)
    }

    @Test
    fun loopDeviceStatus() {
        val status = Json.parseToJsonElement(
            """{"loop":{"timestamp":"2026-10-19T08:00:00Z","iob":{"iob":1.2},"cob":{"cob":15.0},"recommendedBolus":0.3,
               "predicted":{"startDate":"2026-10-19T08:00:00Z","values":[120.0,125.0,130.0]}}}""",
        ) as JsonObject
        val s = DeviceStatusSummary.parse(status, showsCone = false)
        assertEquals(1.2, s.iob)
        assertEquals(15.0, s.cob)
        assertEquals(0.3, s.recommendedBolus)
        assertEquals(WatchPredictionLine.Kind.LOOP, s.predictions.first().kind)
        assertEquals(listOf(120.0, 125.0, 130.0), s.predictions.first().points.map { it.v })
        assertEquals(DeviceStatusSummary.date(kotlinx.serialization.json.JsonPrimitive("2026-10-19T08:00:00.000Z")), s.loopAt)
    }

    @Test
    fun trioDeviceStatusGivesLinesOrCone() {
        val status = Json.parseToJsonElement(
            """{"openaps":{"iob":{"iob":1.5},"suggested":{"timestamp":"2026-10-19T08:00:00.000Z","COB":20.0,
               "predBGs":{"IOB":[140.0,138.0],"ZT":[140.0,130.0],"COB":[140.0,150.0]}}}}""",
        ) as JsonObject
        val lines = DeviceStatusSummary.parse(status, showsCone = false)
        assertEquals(1.5, lines.iob)
        assertEquals(20.0, lines.cob)
        assertEquals(setOf(WatchPredictionLine.Kind.IOB, WatchPredictionLine.Kind.ZT, WatchPredictionLine.Kind.COB), lines.predictions.map { it.kind }.toSet())
        val cone = DeviceStatusSummary.parse(status, showsCone = true)
        assertTrue(cone.predictions.isEmpty())
        assertEquals(listOf(139.0, 130.0), cone.cone.map { it.low })
        assertEquals(listOf(141.0, 150.0), cone.cone.map { it.high })
    }

    private fun state(alarm: WatchAlarm? = null) = WatchState(
        builtAt = now, source = WatchDataSource.PHONE, phoneBuiltAt = now,
        snapshot = WatchSnapshot(142.0, -3.0, WatchTrend.DOWN_SLIGHT, now, 1.2, 15.0, unit = WatchUnit.MMOL),
        readings = listOf(WatchReading(now - 300, 145.0), WatchReading(now, 142.0)),
        predictions = listOf(WatchPredictionLine(WatchPredictionLine.Kind.IOB, listOf(WatchReading(now + 300, 138.0)))),
        cone = listOf(WatchConePoint(now + 300, 120.0, 150.0)),
        boluses = listOf(WatchReading(now - 600, 2.5)),
        carbs = listOf(WatchReading(now - 600, 30.0)),
        overrides = listOf(WatchOverride(now - 7200, now - 3600, "Sleep", null), WatchOverride(now - 1800, now + 1800, "Exercise", 80)),
        lowMgdl = 70.0, highMgdl = 180.0,
        infoRows = listOf(WatchInfoRow("IOB", "1,2"), WatchInfoRow("SAGE", "9d 2h", InfoColorLevel.WARNING)),
        stats = WatchStats("2%", "80%", "18%", "8,1", "GMI:", "6,6", "Std Dev:", "2,3", 2.0, 80.0, 18.0),
        device = "Trio",
        alarm = alarm,
        snoozeAllUntil = now + 1800,
        remote = WatchRemoteConfig(
            WatchRemoteConfig.Kind.TRIO, 5.0, 0.05, 80.0, 30.0, 30.0, mealWithBolus = true, mealWithFatProtein = false,
            recommendedBolus = 0.4, recommendedBolusAt = now,
            overridePresets = listOf(WatchPreset("Exercise", "Exercise", "80 %, 1 h")),
            quickPickBoluses = listOf(1.0, 2.5), quickPickMeals = listOf(WatchMealPick(45.0, 0.0, 0.0, 0.0)),
        ),
    )

    @Test
    fun stateRoundTrips() {
        val original = state(WatchAlarm("A1", "Low"))
        assertEquals(original, WatchState.decode(original.encoded()))
    }

    @Test
    fun stateWithoutSnoozeAllDecodesAsNotSnoozed() {
        val json = state().copy(snoozeAllUntil = null).encoded().decodeToString()
        assertTrue(!json.contains("snoozeAllUntil"))
        assertNull(WatchState.decode(json.encodeToByteArray())?.snoozeAllUntil)
    }

    @Test
    fun activeOverrideIsThePeriodContainingTheTime() {
        val s = state()
        assertEquals("Exercise", s.activeOverride(now)?.name)
        assertEquals("Sleep", s.activeOverride(now - 5400)?.name)
        assertNull(s.activeOverride(now - 3000))
        assertNull(s.activeOverride(now + 1800))
    }

    @Test
    fun commandsRoundTrip() {
        val actions = listOf(
            WatchCommand.Action.Bolus(1.25), WatchCommand.Action.Meal(30.0, 10.0, 5.0, 2.0, now),
            WatchCommand.Action.StartOverride("Exercise"), WatchCommand.Action.CancelOverride,
            WatchCommand.Action.StartTempTarget("id"), WatchCommand.Action.CancelTempTarget, WatchCommand.Action.SnoozeAlarm,
            WatchCommand.Action.SnoozeAll(now), WatchCommand.Action.SnoozeAll(null),
        )
        for (action in actions) {
            val command = WatchCommand(action = action)
            assertEquals(command, WatchCommand.decode(command.encoded()))
        }
    }

    @Test
    fun glucoseFormattingFollowsUnit() {
        java.util.Locale.setDefault(java.util.Locale.US)
        assertEquals("142", WatchFormat.glucose(142.0, WatchUnit.MGDL))
        assertEquals("-3", WatchFormat.delta(-3.0, WatchUnit.MGDL))
        assertEquals("+4", WatchFormat.delta(4.0, WatchUnit.MGDL))
        assertEquals("0", WatchFormat.delta(0.4, WatchUnit.MGDL))
        assertEquals("+1.0", WatchFormat.delta(18.01559, WatchUnit.MMOL))
        assertTrue(!WatchFormat.delta(0.5, WatchUnit.MMOL).startsWith("+"))
    }

    @Test
    fun rangeMatchesPhoneWithReadingOnALineInRange() {
        assertEquals(GlucoseBand.LOW, WatchFormat.range(69.0, 70.0, 180.0, WatchUnit.MGDL))
        assertEquals(GlucoseBand.IN_RANGE, WatchFormat.range(70.0, 70.0, 180.0, WatchUnit.MGDL))
        assertEquals(GlucoseBand.IN_RANGE, WatchFormat.range(180.0, 70.0, 180.0, WatchUnit.MGDL))
        assertEquals(GlucoseBand.HIGH, WatchFormat.range(181.0, 70.0, 180.0, WatchUnit.MGDL))
    }

    @Test
    fun rangeComparesAtTheDisplayedMmolPrecision() {
        // 181 mg/dL displays 10.0, the high line; 182 displays 10.1.
        assertEquals(GlucoseBand.IN_RANGE, WatchFormat.range(181.0, 70.0, 180.0, WatchUnit.MMOL))
        assertEquals(GlucoseBand.HIGH, WatchFormat.range(182.0, 70.0, 180.0, WatchUnit.MMOL))
        assertEquals(GlucoseBand.LOW, WatchFormat.range(69.0, 70.0, 180.0, WatchUnit.MMOL))
    }
}
