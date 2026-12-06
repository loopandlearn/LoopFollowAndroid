package com.loopandlearn.loopfollow.engine

import com.loopandlearn.loopfollow.helpers.nowSeconds
import com.loopandlearn.loopfollow.info.InfoType
import com.loopandlearn.loopfollow.storage.LoopInsulinModel
import com.loopandlearn.loopfollow.storage.Storage
import kotlin.math.ceil
import kotlin.math.min

/**
 * Insulin activity for Loop, which uploads IOB but not activity. Computed from the boluses and temp basals in
 * Nightscout with the selected insulin model, the way Loop computes IOB: temp basals count net of the scheduled
 * basal, scaled by an active override's insulin needs, and are split into five-minute doses.
 */
object LoopInsulinActivity {
    data class Dose(val date: Double, val units: Double)

    data class Override(val start: Double, val end: Double, val insulinNeedsScaleFactor: Double)

    /** [value] in U/h. */
    data class Point(val date: Double, val value: Double)

    const val STEP = 5 * 60.0

    /**
     * Net basal doses from the delivered rates and the scheduled rates. Both are rate steps in chronological order:
     * each dot's rate holds until the next dot.
     */
    fun netBasalDoses(
        delivered: List<BasalGraphPoint>,
        scheduled: List<BasalGraphPoint>,
        overrides: List<Override> = emptyList(),
        until: Double,
    ): List<Dose> {
        if (scheduled.isEmpty()) return emptyList()
        val doses = mutableListOf<Dose>()
        var scheduleIndex = 0

        fun scheduledRate(time: Double): Double {
            while (scheduleIndex + 1 < scheduled.size && scheduled[scheduleIndex + 1].date <= time) scheduleIndex++
            val factor = overrides.lastOrNull { it.start <= time && time < it.end }?.insulinNeedsScaleFactor ?: 1.0
            return scheduled[scheduleIndex].basalRate * factor
        }

        for (i in delivered.indices) {
            val start = delivered[i].date
            val stop = min(if (i + 1 < delivered.size) delivered[i + 1].date else until, until)
            if (stop <= start) continue
            var time = start
            while (time < stop) {
                val next = min(time + STEP, stop)
                val units = (delivered[i].basalRate - scheduledRate(time)) * (next - time) / 3600
                if (units != 0.0) doses.add(Dose(time, units))
                time = next
            }
        }
        return doses
    }

    /** IOB and activity at each of [times] (ascending), from [doses] (any order). */
    fun evaluate(times: List<Double>, doses: List<Dose>, model: LoopInsulinModel): List<InsulinForecast.Point> {
        val sorted = doses.sortedBy { it.date }
        var first = 0
        return times.map { time ->
            while (first < sorted.size && sorted[first].date <= time - model.effectDuration) first++
            var iob = 0.0
            var activity = 0.0
            var index = first
            while (index < sorted.size && sorted[index].date <= time) {
                val age = time - sorted[index].date
                iob += sorted[index].units * model.percentEffectRemaining(age)
                activity += sorted[index].units * model.activity(age)
                index++
            }
            InsulinForecast.Point(time, iob, activity)
        }
    }

    /** Activity at each of [times] (ascending), from [doses] (any order). */
    fun activity(times: List<Double>, doses: List<Dose>, model: LoopInsulinModel): List<Point> =
        evaluate(times, doses, model).map { Point(it.date, it.activity) }

    /** Five-minute steps from [start] to [end], ending exactly at [end]. */
    fun times(start: Double, end: Double): List<Double> {
        if (end < start) return emptyList()
        val times = mutableListOf<Double>()
        var t = ceil(start / STEP) * STEP
        while (t < end) {
            times.add(t)
            t += STEP
        }
        times.add(end)
        return times
    }
}

/** Recomputes Loop's insulin activity and insulin forecast after the treatments, the basal schedule or the insulin model changed. */
fun MainEngine.updateLoopInsulinActivity() {
    if (Storage.device.value != "Loop") {
        if (loopInsulinActivity.isNotEmpty()) {
            loopInsulinActivity = emptyList()
            insulinForecast = null
            chartChanged()
        }
        return
    }

    if (!Storage.downloadTreatments.value || profileManager.basalSchedule.isEmpty()) {
        loopInsulinActivity = emptyList()
        insulinForecast = null
        infoManager.clear(InfoType.INSULIN_ACTIVITY)
        chartChanged()
        return
    }

    val model = Storage.loopInsulinModel.value
    val now = nowSeconds()
    // Treatments are fetched from this time on; earlier doses are unknown, so values start once those would have
    // stopped acting.
    val fetchStart = now - Storage.downloadDays.value * 24 * 3600.0
    val boluses = (bolusData + smbData).filter { it.date <= now }.map { LoopInsulinActivity.Dose(it.date, it.value) }
    val overrides = overrideGraphData.map { LoopInsulinActivity.Override(it.date, it.endDate, it.insulNeedsScaleFactor) }
    // The running temp basal counts until its set end.
    val basalEnd = maxOf(now, basalData.lastOrNull()?.date ?: now)
    val scheduled = profileManager.scheduledBasalSegments(basalData.firstOrNull()?.date ?: now, basalEnd)
        .map { BasalGraphPoint(it.rate, it.start) }
    val basal = LoopInsulinActivity.netBasalDoses(basalData, scheduled, overrides, basalEnd)
    val doses = boluses + basal

    val times = LoopInsulinActivity.times(fetchStart + model.effectDuration, now)
    loopInsulinActivity = LoopInsulinActivity.activity(times, doses, model)

    insulinForecast = if (loopInsulinActivity.isEmpty()) {
        null
    } else {
        val forecastTimes = generateSequence(now) { it + InsulinForecast.STEP }.takeWhile { it <= now + model.effectDuration }.toList()
        InsulinForecast(LoopInsulinActivity.evaluate(forecastTimes, doses, model))
    }

    val latest = loopInsulinActivity.lastOrNull()
    if (latest != null) infoManager.updateInsulinActivity(latest.value) else infoManager.clear(InfoType.INSULIN_ACTIVITY)
    chartChanged()
}
