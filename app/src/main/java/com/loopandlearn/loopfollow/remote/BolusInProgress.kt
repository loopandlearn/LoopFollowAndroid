package com.loopandlearn.loopfollow.remote

import com.loopandlearn.loopfollow.engine.MainEngine
import com.loopandlearn.loopfollow.helpers.DateTimeUtils
import com.loopandlearn.loopfollow.helpers.InsulinFormatter
import kotlin.math.ceil
import kotlin.math.max

/**
 * A bolus the pump is probably still delivering. Trio uploads a bolus to Nightscout when it starts, with its
 * programmed amount and no duration, and does not upload the pump type. The end is estimated at 40 s per unit
 * (1.5 U/min), the rate the Omnipod, Medtrum and Minimed drivers use. Dana delivers at a user-set rate of 12, 30
 * or 60 s per unit.
 */
object BolusInProgress {
    data class Estimate(val start: Double, val units: Double, val estimatedEnd: Double) {
        fun remaining(now: Double): Double = max(0.0, estimatedEnd - now)
    }

    const val SECONDS_PER_UNIT = 40.0

    /** Boluses dated further ahead than this are not treated as started. */
    const val FUTURE_TOLERANCE = 60.0

    /** The latest pump bolus whose estimated end is still ahead of [now]; times in seconds. */
    fun estimate(boluses: List<Pair<Double, Double>>, now: Double): Estimate? =
        boluses
            .filter { (date, units) -> units > 0 && date <= now + FUTURE_TOLERANCE }
            .map { (date, units) -> Estimate(date, units, date + units * SECONDS_PER_UNIT) }
            .filter { it.estimatedEnd > now }
            .maxByOrNull { it.start }

    /** Pump boluses and SMBs from Nightscout. External insulin is not delivered by the pump and is left out. */
    fun current(now: Double = System.currentTimeMillis() / 1000.0): Estimate? {
        val boluses = (MainEngine.bolusData + MainEngine.smbData)
            .filter { !it.isExternal }
            .map { it.date to it.value }
        return estimate(boluses, now)
    }

    /** "1:05" for 65 seconds. */
    fun formatRemaining(seconds: Double): String {
        val s = ceil(seconds).toInt()
        return "%d:%02d".format(s / 60, s % 60)
    }

    fun sectionText(estimate: Estimate): String =
        "A ${InsulinFormatter.string(estimate.units)} U bolus started at ${DateTimeUtils.shortTime(estimate.start)} is probably still being delivered."

    fun alertMessage(estimate: Estimate, now: Double = System.currentTimeMillis() / 1000.0): String =
        "The pump is probably still delivering the ${InsulinFormatter.string(estimate.units)} U bolus that started at " +
            "${DateTimeUtils.shortTime(estimate.start)} (about ${formatRemaining(estimate.remaining(now))} left) and will " +
            "refuse a new bolus until it is done. Send anyway?"
}
