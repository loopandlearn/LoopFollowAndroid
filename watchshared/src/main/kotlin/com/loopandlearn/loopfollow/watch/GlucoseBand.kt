package com.loopandlearn.loopfollow.watch

import kotlin.math.floor

/** Rounding of mg/dL values to the precision they are shown at. */
object GlucoseDisplayPrecision {
    private const val MMOL_TO_MGDL = 18.01559

    /** Converts mg/dL to mmol/L rounded to the one-decimal precision used for display. */
    fun toDisplayedMmol(mgdl: Double): Double = roundHalfAwayFromZero(mgdl / MMOL_TO_MGDL * 10) / 10

    /**
     * Rounds a mg/dL value to the precision it is shown at: whole mg/dL, or one-decimal mmol/L.
     * Lines picked in mmol/L are stored as fractional mg/dL, so both units need rounding.
     */
    fun toDisplayPrecision(mgdl: Double, mmol: Boolean): Double = if (mmol) toDisplayedMmol(mgdl) else roundHalfAwayFromZero(mgdl)

    /** Halves round away from zero, as Swift's `rounded()` does. */
    private fun roundHalfAwayFromZero(value: Double): Double = if (value < 0) -floor(-value + 0.5) else floor(value + 0.5)
}

/** Which side of the low/high lines a reading falls on. */
enum class GlucoseBand {
    LOW,
    IN_RANGE,
    HIGH,
    ;

    companion object {
        /**
         * Classifies a mg/dL reading at the precision shown to the user, so the result
         * always matches the displayed number. A reading on a line is in range.
         */
        fun of(mgdl: Double, low: Double, high: Double, mmol: Boolean): GlucoseBand {
            val value = GlucoseDisplayPrecision.toDisplayPrecision(mgdl, mmol)
            val lowLimit = GlucoseDisplayPrecision.toDisplayPrecision(low, mmol)
            val highLimit = GlucoseDisplayPrecision.toDisplayPrecision(high, mmol)
            return when {
                value < lowLimit -> LOW
                value > highLimit -> HIGH
                else -> IN_RANGE
            }
        }
    }
}
