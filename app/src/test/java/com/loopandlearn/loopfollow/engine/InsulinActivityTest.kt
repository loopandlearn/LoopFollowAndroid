package com.loopandlearn.loopfollow.engine

import com.loopandlearn.loopfollow.info.InfoManager
import com.loopandlearn.loopfollow.storage.LoopInsulinModel
import com.loopandlearn.loopfollow.ui.charts.ChartHistory
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class InsulinActivityTest {
    private fun json(text: String) = Json.parseToJsonElement(text).jsonObject

    private fun near(expected: Double, actual: Double?, tolerance: Double = 1e-9) {
        assertNotNull(actual)
        assertTrue("expected $expected, got $actual", abs(expected - actual!!) < tolerance)
    }

    @Test
    fun trioRecordYieldsInsulinActivityInUnitsPerHour() {
        val record = json(
            """{"created_at": "2026-09-27T10:00:30.000Z", "device": "Trio",
                "openaps": {"iob": {"iob": 2.5, "activity": 0.0425, "time": "2026-09-27T10:00:00Z"},
                            "suggested": {"deliverAt": "2026-09-27T10:00:10.123Z", "bg": 142, "COB": 12.5}}}""",
        )
        val (sample, _) = DeviceStatusHistoryParser.parse(record)!!
        assertEquals(2.5, sample.iob!!, 0.0)
        near(2.55, sample.insulinActivity)
    }

    @Test
    fun openAPSArrayRecordTakesTheFirstActivity() {
        val record = json(
            """{"created_at": "2026-09-27T10:00:30Z",
                "openaps": {"iob": [{"iob": 0.8, "activity": -0.01}, {"iob": 0.6, "activity": 0.02}],
                            "enacted": {"timestamp": "2026-09-27T10:00:00Z", "reason": "COB: 7.5"}}}""",
        )
        val (sample, _) = DeviceStatusHistoryParser.parse(record)!!
        assertEquals(0.8, sample.iob!!, 0.0)
        near(-0.6, sample.insulinActivity)
    }

    @Test
    fun loopRecordHasNoInsulinActivity() {
        val record = json(
            """{"created_at": "2026-09-27T10:00:30.000Z",
                "loop": {"timestamp": "2026-09-27T10:00:05Z", "iob": {"iob": 1.25}, "cob": {"cob": 20}}}""",
        )
        val (sample, _) = DeviceStatusHistoryParser.parse(record)!!
        assertNull(sample.insulinActivity)
    }

    @Test
    fun overlayMirrorsNegativeInsulinActivity() {
        val samples = listOf(0.0 to 1.5, 5.0 to -0.8).map { DeviceStatusHistorySample(1_000_000.0 + it.first * 60, insulinActivity = it.second) }
        val overlay = ChartHistory.overlay(listOf(ChartHistory.PaneKind.IOB, ChartHistory.PaneKind.INSULIN_ACTIVITY), samples, 60.0)
        assertEquals(listOf(false, true), overlay.map { it.isNegative })
        assertTrue(overlay.flatMap { it.points }.all { it.value in 0.0..60.0 })
    }

    @Test
    fun activityIsTheRateAtWhichInsulinOnBoardFalls() {
        for (model in LoopInsulinModel.entries) {
            val dt = 10.0
            var acted = 0.0
            var time = 0.0
            while (time < model.effectDuration + 600) {
                acted += model.activity(time + dt / 2) * dt / 3600
                time += dt
                near(1 - model.percentEffectRemaining(time), acted, 1e-4)
            }
            near(1.0, acted, 1e-4)
        }
    }

    @Test
    fun activityStartsAfterTheDelayAndPeaksAtTheModelsPeak() {
        val model = LoopInsulinModel.RAPID_ACTING_ADULT
        assertEquals(0.0, model.activity(0.0), 0.0)
        assertEquals(0.0, model.activity(model.delay), 0.0)
        val peak = model.delay + model.peakActivity
        assertTrue(model.activity(peak) > model.activity(peak - 60))
        assertTrue(model.activity(peak) > model.activity(peak + 60))
        assertEquals(0.0, model.activity(model.effectDuration), 0.0)
    }

    @Test
    fun tempBasalsCountNetOfTheScheduledRateInFiveMinuteDoses() {
        val scheduled = listOf(BasalGraphPoint(1.0, 0.0), BasalGraphPoint(1.0, 7200.0))
        val delivered = listOf(
            BasalGraphPoint(3.0, 600.0), BasalGraphPoint(3.0, 1200.0),
            BasalGraphPoint(0.0, 1200.0), BasalGraphPoint(0.0, 1620.0),
            BasalGraphPoint(1.0, 1620.0),
        )
        val doses = LoopInsulinActivity.netBasalDoses(delivered, scheduled, until = 3600.0)
        val expected = listOf(600.0 to 2.0 / 12, 900.0 to 2.0 / 12, 1200.0 to -1.0 / 12, 1500.0 to -1.0 * 120 / 3600)
        assertEquals(expected.size, doses.size)
        for ((dose, want) in doses.zip(expected)) {
            assertEquals(want.first, dose.date, 0.0)
            near(want.second, dose.units)
        }
    }

    @Test
    fun aScheduledRateChangeAppliesFromItsTimeOn() {
        val scheduled = listOf(BasalGraphPoint(1.0, 0.0), BasalGraphPoint(1.0, 900.0), BasalGraphPoint(2.0, 900.0), BasalGraphPoint(2.0, 7200.0))
        val delivered = listOf(BasalGraphPoint(2.0, 600.0), BasalGraphPoint(2.0, 1200.0))
        assertEquals(listOf(LoopInsulinActivity.Dose(600.0, 1.0 / 12)), LoopInsulinActivity.netBasalDoses(delivered, scheduled, until = 3600.0))
    }

    @Test
    fun anOverridesInsulinNeedsScaleTheScheduledRate() {
        val scheduled = listOf(BasalGraphPoint(1.0, 0.0), BasalGraphPoint(1.0, 7200.0))
        val delivered = listOf(BasalGraphPoint(1.0, 0.0), BasalGraphPoint(1.0, 1200.0))
        val overrides = listOf(LoopInsulinActivity.Override(600.0, 900.0, 1.5))
        val doses = LoopInsulinActivity.netBasalDoses(delivered, scheduled, overrides, 3600.0)
        assertEquals(1, doses.size)
        assertEquals(600.0, doses.first().date, 0.0)
        near(-0.5 / 12, doses.first().units)
    }

    @Test
    fun activitySumsTheDosesActingAtEachTime() {
        val model = LoopInsulinModel.FIASP
        val doses = listOf(LoopInsulinActivity.Dose(0.0, 2.0), LoopInsulinActivity.Dose(1800.0, -0.5), LoopInsulinActivity.Dose(99999.0, 5.0))
        val times = listOf(0.0, 3600.0, model.effectDuration + 1800)
        val points = LoopInsulinActivity.activity(times, doses, model)
        assertEquals(times, points.map { it.date })
        assertEquals(0.0, points[0].value, 0.0)
        near(2 * model.activity(3600.0) - 0.5 * model.activity(1800.0), points[1].value, 1e-12)
        near(-0.5 * model.activity(model.effectDuration), points[2].value, 1e-12)
    }

    @Test
    fun theForecastCarriesIOBAndActivityOfTheDosesAlreadyGiven() {
        val model = LoopInsulinModel.RAPID_ACTING_ADULT
        val doses = listOf(LoopInsulinActivity.Dose(0.0, 2.0), LoopInsulinActivity.Dose(3600.0, 1.0))
        val points = LoopInsulinActivity.evaluate(listOf(1800.0, 7200.0), doses, model)
        near(2 * model.percentEffectRemaining(1800.0), points[0].iob, 1e-12)
        near(2 * model.percentEffectRemaining(7200.0) + model.percentEffectRemaining(3600.0), points[1].iob, 1e-12)
        near(2 * model.activity(7200.0) + model.activity(3600.0), points[1].activity, 1e-12)
    }

    @Test
    fun triosUploadedForecastIsReadEveryFiveMinutesFromTheIOBTime() {
        val iob = """{"iob": 2.0, "activity": 0.01, "time": "2026-10-28T12:00:00.000Z"}"""
        val record = json("""{"iob": $iob, "iobForecast": {"iob": [2.0, 1.9, 1.8], "activity": [0.01, 0.02, 0.03]}}""")
        val forecast = InsulinForecast.parseOpenAPS(record)!!
        val start = DeviceStatusHistoryParser.parseDate("2026-10-28T12:00:00.000Z")!!
        assertEquals(listOf(start, start + 300, start + 600), forecast.points.map { it.date })
        assertEquals(listOf(2.0, 1.9, 1.8), forecast.points.map { it.iob })
        near(1.8, forecast.points[2].activity)
        assertEquals(2, forecast.clipped(start + 300)?.points?.size)
        assertNull(forecast.clipped(start))
        assertNull(InsulinForecast.parseOpenAPS(json("""{"iob": $iob}""")))
    }

    @Test
    fun aPanesRangeAndForecastIncludeTheForecastValues() {
        val sample = DeviceStatusHistorySample(0.0, insulinActivity = 1.0)
        val forecast = InsulinForecast(listOf(InsulinForecast.Point(0.0, 1.0, 1.0), InsulinForecast.Point(300.0, 1.0, 3.4)))
        val pane = ChartHistory.pane(ChartHistory.PaneKind.INSULIN_ACTIVITY, listOf(sample), forecast)!!
        assertEquals(listOf(1.0, 3.4), pane.forecast.map { it.value })
        assertEquals(listOf(0.0, 4.0), pane.ticks)
        assertNull(ChartHistory.pane(ChartHistory.PaneKind.COB, emptyList(), forecast))
    }

    @Test
    fun theInfoRowRoundsToOneDecimalAndNeverShowsMinusZero() {
        assertEquals(InfoManager.insulinActivityText(0.0), InfoManager.insulinActivityText(-0.04))
        assertEquals(InfoManager.insulinActivityText(1.4), InfoManager.insulinActivityText(1.37))
        assertTrue(InfoManager.insulinActivityText(0.0).endsWith("U/h"))
    }

    @Test
    fun timesStepEveryFiveMinutesAndEndAtTheEndTime() {
        assertEquals(listOf(300.0, 600.0, 700.0), LoopInsulinActivity.times(100.0, 700.0))
        assertTrue(LoopInsulinActivity.times(700.0, 100.0).isEmpty())
    }
}
