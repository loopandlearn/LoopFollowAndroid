package com.loopandlearn.loopfollow.watch

import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Display formatting shared by the watch app and its complications. Values arrive in mg/dL
 * and are rendered in the unit chosen on the phone.
 */
object WatchFormat {
    /** A reading this old is shown struck through, as on the phone. */
    const val STALE_AFTER_SECONDS = 12 * 60.0

    private const val MMOL_TO_MGDL = 18.01559

    private fun formatter(minFraction: Int, maxFraction: Int): NumberFormat =
        NumberFormat.getNumberInstance(Locale.getDefault()).apply {
            minimumFractionDigits = minFraction
            maximumFractionDigits = maxFraction
        }

    fun toMmol(mgdl: Double) = mgdl / MMOL_TO_MGDL

    fun glucose(mgdl: Double, unit: WatchUnit): String = when (unit) {
        WatchUnit.MGDL -> formatter(0, 0).format(mgdl.roundToInt())
        WatchUnit.MMOL -> formatter(1, 1).format(toMmol(mgdl))
    }

    fun delta(mgdl: Double, unit: WatchUnit): String = when (unit) {
        WatchUnit.MGDL -> {
            val v = mgdl.roundToInt()
            when {
                v == 0 -> "0"
                v > 0 -> "+$v"
                else -> "$v"
            }
        }
        WatchUnit.MMOL -> {
            val mmol = toMmol(mgdl)
            val d = if (abs(mmol) < 0.05) 0.0 else mmol
            val formatted = formatter(1, 1).format(abs(d))
            when {
                d == 0.0 -> formatted
                d > 0 -> "+$formatted"
                else -> "-$formatted"
            }
        }
    }

    fun trendArrow(trend: WatchTrend): String = when (trend) {
        WatchTrend.UP_FAST -> "↑↑"
        WatchTrend.UP -> "↑"
        WatchTrend.UP_SLIGHT -> "↗"
        WatchTrend.FLAT -> "→"
        WatchTrend.DOWN_SLIGHT -> "↘"
        WatchTrend.DOWN -> "↓"
        WatchTrend.DOWN_FAST -> "↓↓"
        WatchTrend.UNKNOWN -> "–"
    }

    fun insulin(units: Double): String = formatter(0, 2).format(units)

    fun iob(units: Double?): String = if (units == null) "—" else formatter(1, 1).format(units) + " U"

    fun cob(grams: Double?): String = if (grams == null) "—" else "${grams.roundToInt()} g"

    fun minutesAgo(date: Double, now: Double): String {
        val minutes = maxOf(0, ((now - date) / 60).toInt())
        return "$minutes min"
    }

    fun isStale(updatedAt: Double, now: Double) = now - updatedAt >= STALE_AFTER_SECONDS

    /**
     * Phone semantics: high above high, low below low, a reading on a line in range.
     * Compared at the precision shown in [unit], so the band matches the displayed number.
     */
    fun range(mgdl: Double, lowMgdl: Double, highMgdl: Double, unit: WatchUnit): GlucoseBand =
        GlucoseBand.of(mgdl, lowMgdl, highMgdl, mmol = unit == WatchUnit.MMOL)
}
