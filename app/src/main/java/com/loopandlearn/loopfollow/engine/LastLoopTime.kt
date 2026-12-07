package com.loopandlearn.loopfollow.engine

import com.loopandlearn.loopfollow.nightscout.NightscoutUtils
import com.loopandlearn.loopfollow.nightscout.bool
import com.loopandlearn.loopfollow.nightscout.double
import com.loopandlearn.loopfollow.nightscout.obj
import com.loopandlearn.loopfollow.nightscout.string
import kotlinx.serialization.json.JsonObject

/**
 * When the looping app last completed a loop cycle, read from one devicestatus.
 *
 * Trio uploads a devicestatus after every determination, also when the determination could not be enacted on
 * the pump, and stamps `pump.clock` with the upload time. For Trio the cycle time is therefore the timestamp of
 * `openaps.enacted`: Trio re-sends its last enacted determination, so that timestamp stays put while the pump
 * cannot be reached. Trio enacts nothing while the pump is suspended, so a suspended pump counts as not looping.
 *
 * The enacted timestamp in Nightscout can trail a working loop: Trio's devicestatus upload after an enact does
 * not always reach Nightscout, and cycles that need no pump change often leave the earlier enacted determination
 * in place. A temp basal or automatic bolus that Trio uploads as a treatment shows that the pump was reached at
 * that time, so for Trio the latest such treatment also counts as a loop cycle ([trioPumpDelivery]).
 *
 * `pump.clock` remains the cycle time when Trio leaves out `enacted` (open loop), and for every other uploader.
 * Loop records without `pump.clock` use the loop timestamp.
 */
object LastLoopTime {
    fun resolve(deviceStatus: JsonObject, parse: (String) -> Double? = NightscoutUtils::parseISO): Double? {
        val pump = deviceStatus.obj("pump")

        val enacted = deviceStatus.obj("openaps")?.obj("enacted")
        if (deviceStatus.string("device") == "Trio" && enacted != null) {
            if (enacted.bool("received") == false || enacted.double("received") == 0.0) return null
            enacted.string("timestamp")?.let(parse)?.let { return it }
        }

        pump?.string("clock")?.let { return parse(it) }
        deviceStatus.obj("loop")?.let { loop -> return loop.string("timestamp")?.let(parse) }
        return null
    }

    /**
     * The time of the newest temp basal or automatic bolus that Trio uploaded, ignoring entries dated more than
     * a minute after [now] (seconds).
     */
    fun trioPumpDelivery(treatments: List<JsonObject>, now: Double): Double? {
        val latest = now + 60
        return treatments
            .filter { entry ->
                entry.string("enteredBy") == "Trio" && when (entry.string("eventType")) {
                    "Temp Basal", "SMB" -> true
                    "Correction Bolus", "Bolus" -> entry.bool("automatic") == true
                    else -> false
                }
            }
            .mapNotNull { NightscoutUtils.treatmentDate(it) }
            .filter { it <= latest }
            .maxOrNull()
    }
}
