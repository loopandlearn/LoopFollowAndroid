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
 * cannot be reached. Trio marks a determination enacted after every cycle that reached the pump, including
 * cycles where no new temp basal or SMB was needed. Trio enacts nothing while the pump is suspended, so a
 * suspended pump counts as not looping.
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
}
