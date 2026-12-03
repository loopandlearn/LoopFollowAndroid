package com.loopandlearn.loopfollow.watch

import com.loopandlearn.loopfollow.engine.MainEngine
import com.loopandlearn.loopfollow.engine.OverrideSpan
import com.loopandlearn.loopfollow.engine.PredictionStore
import com.loopandlearn.loopfollow.engine.ProfileManager
import com.loopandlearn.loopfollow.engine.ShareGlucoseData
import com.loopandlearn.loopfollow.engine.StatsDisplayModel
import com.loopandlearn.loopfollow.helpers.UnitSettingsStore
import com.loopandlearn.loopfollow.helpers.nowSeconds
import com.loopandlearn.loopfollow.info.item
import com.loopandlearn.loopfollow.liveactivity.GlucoseSnapshot
import com.loopandlearn.loopfollow.storage.GlucoseDisplayUnit
import com.loopandlearn.loopfollow.storage.Observable
import com.loopandlearn.loopfollow.storage.Storage
import kotlin.math.roundToInt
import com.loopandlearn.loopfollow.info.InfoColorLevel as PhoneInfoColorLevel

/** Collects the phone's current data into the state the watch renders. */
object WatchStateBuilder {
    /** History sent to the watch; the watch chart scrolls back this far. */
    const val HISTORY_WINDOW_SECONDS = 24 * 3600.0

    fun build(now: Double = nowSeconds()): WatchState {
        val (low, high) = UnitSettingsStore.effectiveThresholds()
        val e = MainEngine
        val cutoff = now - HISTORY_WINDOW_SECONDS

        val readings = e.bgData.filter { it.date >= cutoff && it.sgv > 0 }.map { WatchReading(it.date, it.sgv.toDouble()) }
        val boluses = (e.bolusData + e.smbData).filter { it.date >= cutoff }.map { WatchReading(it.date, it.value) }.sortedBy { it.t }
        val carbs = e.carbData.filter { it.date >= cutoff }.map { WatchReading(it.date, it.value) }
        val overrides = e.overrideGraphData.filter { it.endDate >= cutoff }.map {
            WatchOverride(it.date, it.endDate, it.reason.ifEmpty { "Override" }, overridePercent(it))
        }

        val predictions = listOf(
            WatchPredictionLine.Kind.LOOP to e.predictionData,
            WatchPredictionLine.Kind.ZT to PredictionStore.zt,
            WatchPredictionLine.Kind.IOB to PredictionStore.iob,
            WatchPredictionLine.Kind.COB to PredictionStore.cob,
            WatchPredictionLine.Kind.UAM to PredictionStore.uam,
        ).filter { it.second.isNotEmpty() }.map { (kind, data) -> WatchPredictionLine(kind, data.map(::reading)) }

        val cone = PredictionStore.cone.map { WatchConePoint(it.date, it.yMin, it.yMax) }

        return WatchState(
            builtAt = now,
            source = WatchDataSource.PHONE,
            phoneBuiltAt = now,
            snapshot = GlucoseSnapshot.current()?.let(::snapshot),
            readings = readings,
            predictions = predictions,
            cone = cone,
            boluses = boluses,
            carbs = carbs,
            overrides = overrides,
            lowMgdl = low,
            highMgdl = high,
            colorBGText = Storage.colorBGText.value,
            infoRows = infoRows(),
            stats = stats(),
            device = Storage.device.value,
            alarm = currentAlarm(),
            snoozeAllUntil = Storage.alarmConfiguration.value.snoozeUntil?.takeIf { it > now },
            remote = WatchRemoteConfigBuilder.build(),
        )
    }

    private fun reading(data: ShareGlucoseData) = WatchReading(data.date, data.sgv.toDouble())

    private fun snapshot(s: GlucoseSnapshot) = WatchSnapshot(
        glucose = s.glucose,
        delta = s.delta,
        trend = when (s.trend) {
            GlucoseSnapshot.Trend.UP_FAST -> WatchTrend.UP_FAST
            GlucoseSnapshot.Trend.UP -> WatchTrend.UP
            GlucoseSnapshot.Trend.UP_SLIGHT -> WatchTrend.UP_SLIGHT
            GlucoseSnapshot.Trend.FLAT -> WatchTrend.FLAT
            GlucoseSnapshot.Trend.DOWN_SLIGHT -> WatchTrend.DOWN_SLIGHT
            GlucoseSnapshot.Trend.DOWN -> WatchTrend.DOWN
            GlucoseSnapshot.Trend.DOWN_FAST -> WatchTrend.DOWN_FAST
            GlucoseSnapshot.Trend.UNKNOWN -> WatchTrend.UNKNOWN
        },
        updatedAt = s.updatedAt,
        iob = s.iob,
        cob = s.cob,
        override = s.override,
        tempTargetMgdl = s.tempTargetMgdl,
        unit = if (s.unit == GlucoseDisplayUnit.MMOLL) WatchUnit.MMOL else WatchUnit.MGDL,
        isNotLooping = s.isNotLooping,
    )

    /** Same rows, order and coloring as the phone's info table (InfoTable). */
    private fun infoRows(): List<WatchInfoRow> {
        val rows = mutableListOf<WatchInfoRow>()
        if (Storage.graphTimeZoneEnabled.value) {
            rows.add(WatchInfoRow("Time Zone", Storage.graphTimeZoneIdentifier.value))
        }
        val items = Storage.infoDisplayItems.value
        val table = MainEngine.infoManager.tableData.value
        for (item in items.filter { it.isVisible }) {
            val row = table[item.type.ordinal]
            val config = item.type.colorConfig
            val level = if (row.numericValue != null && config != null) {
                items.item(item.type)?.coloring?.level(row.numericValue, config.direction)
            } else {
                null
            }
            rows.add(WatchInfoRow(item.type.displayName, row.value.ifEmpty { "—" }, level?.let(::infoLevel)))
        }
        return rows
    }

    private fun infoLevel(level: PhoneInfoColorLevel) = when (level) {
        PhoneInfoColorLevel.NORMAL -> InfoColorLevel.NORMAL
        PhoneInfoColorLevel.WARNING -> InfoColorLevel.WARNING
        PhoneInfoColorLevel.URGENT -> InfoColorLevel.URGENT
    }

    private fun stats(): WatchStats {
        val s = StatsDisplayModel.flow.value
        return WatchStats(
            lowPercent = s.lowPercent,
            inRangePercent = s.inRangePercent,
            highPercent = s.highPercent,
            avgBG = s.avgBG,
            estA1CTitle = s.estA1CTitle,
            estA1C = s.estA1C,
            stdDevTitle = s.stdDevTitle,
            stdDev = s.stdDev,
            pieLow = s.pieLow,
            pieRange = s.pieRange,
            pieHigh = s.pieHigh,
        )
    }

    private fun currentAlarm(): WatchAlarm? {
        val id = Observable.currentAlarm.value ?: return null
        val alarm = Storage.alarms.value.firstOrNull { it.id == id } ?: return null
        return WatchAlarm(id, alarm.name)
    }

    /**
     * Insulin needs of an override, from its Nightscout entry or else from the preset of the same name,
     * since Trio does not upload the factor with the override.
     */
    private fun overridePercent(override: OverrideSpan): Int? {
        var factor = override.insulNeedsScaleFactor
        if (factor == 1.0) {
            val loop = ProfileManager.loopOverrides.firstOrNull { it.name == override.reason }
            val trio = ProfileManager.trioOverrides.firstOrNull { it.name == override.reason }?.percentage
            if (loop != null) {
                factor = loop.insulinNeedsScaleFactor
            } else if (trio != null) {
                factor = trio / 100
            }
        }
        return if (factor == 1.0) null else (factor * 100).roundToInt()
    }
}
