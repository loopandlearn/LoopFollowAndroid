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
 * A determination that keeps the running temp basal and gives no bolus needs nothing from the pump, so it often
 * leaves no newer enacted time or treatment behind. While the newest temp basal that Trio uploaded is within its
 * planned duration, such a determination also counts as a loop cycle ([trioIdleCycle], [trioCycleDuringTemp]).
 * It does not show that the pump was reached: a pump that cannot be reached shows Not Looping once Trio needs a
 * change from it or the temp basal's planned duration is over. A determination that asks for a change counts only
 * once an enacted time or a treatment shows it. Trio uploads a temp basal set by hand like its own and keeps
 * uploading determinations while it runs, but enacts none, so these determinations count only while Trio set the
 * running temp basal ([trioSetTemp]).
 *
 * `pump.clock` remains the cycle time when Trio leaves out `enacted` (open loop), and for every other uploader.
 * Loop records without `pump.clock` use the loop timestamp.
 *
 * A time more than [FUTURE_TOLERANCE] seconds after now comes from a clock that runs ahead and does not count:
 * taken as the last loop, it would hold off Not Looping until real time caught up with it.
 */
object LastLoopTime {
    const val FUTURE_TOLERANCE = 60.0

    private fun currentSeconds() = System.currentTimeMillis() / 1000.0

    private fun Double.notAhead(now: Double) = takeIf { it <= now + FUTURE_TOLERANCE }

    fun resolve(
        deviceStatus: JsonObject,
        now: Double = currentSeconds(),
        parse: (String) -> Double? = NightscoutUtils::parseISO,
    ): Double? = recordedTime(deviceStatus, parse)?.notAhead(now)

    private fun recordedTime(deviceStatus: JsonObject, parse: (String) -> Double?): Double? {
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
        val latest = now + FUTURE_TOLERANCE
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

    /**
     * The planned span of the newest temp basal that Trio uploaded, ignoring entries dated more than a minute
     * after [now] (seconds). Trio 1.0 uploads a temp basal with its planned duration and shortens it once the next
     * one starts or the pump is suspended.
     */
    fun trioRunningTemp(treatments: List<JsonObject>, now: Double): ClosedFloatingPointRange<Double>? {
        val latest = now + FUTURE_TOLERANCE
        val (start, entry) = treatments
            .filter { it.string("enteredBy") == "Trio" && it.string("eventType") == "Temp Basal" }
            .mapNotNull { entry -> NightscoutUtils.treatmentDate(entry)?.let { it to entry } }
            .filter { it.first <= latest }
            .maxByOrNull { it.first } ?: return null
        val minutes = entry.double("duration") ?: return null
        if (minutes <= 0) return null
        return start..(start + minutes * 60)
    }

    /** The wordings oref uses for a determination that keeps the running temp basal. */
    private val keepTempReason = Regex("""no temp required|temp -?[\d.]+ (~|>~|~<|&gt;~|~&lt;) req""")

    /**
     * The time of the Trio determination in [deviceStatus] when it keeps the running temp basal and gives no
     * bolus, or null. Its reason must use one of the wordings for keeping the temp, since Trio uploads a request
     * to cancel the temp with the same rate and duration. Times more than a minute after [now] (seconds) give null.
     */
    fun trioIdleCycle(
        deviceStatus: JsonObject,
        now: Double,
        parse: (String) -> Double? = NightscoutUtils::parseISO,
    ): Double? {
        if (deviceStatus.string("device") != "Trio") return null
        val openaps = deviceStatus.obj("openaps") ?: return null
        val enacted = openaps.obj("enacted")
        if (enacted != null && (enacted.bool("received") == false || enacted.double("received") == 0.0)) return null
        val suggested = openaps.obj("suggested") ?: return null
        if ((suggested.double("units") ?: 0.0) > 0) return null
        if ((suggested.double("duration") ?: 0.0) > 0) return null
        val reason = suggested.string("reason") ?: return null
        if (!keepTempReason.containsMatchIn(reason) || reason.contains("cancel", ignoreCase = true)) return null
        return suggested.string("timestamp")?.let(parse)?.notAhead(now)
    }

    /** The time of the Trio determination in [deviceStatus] when it asks for a temp basal, or null. */
    fun trioTempRequest(
        deviceStatus: JsonObject,
        now: Double = currentSeconds(),
        parse: (String) -> Double? = NightscoutUtils::parseISO,
    ): Double? {
        if (deviceStatus.string("device") != "Trio") return null
        val suggested = deviceStatus.obj("openaps")?.obj("suggested") ?: return null
        if ((suggested.double("duration") ?: 0.0) <= 0) return null
        return (suggested.string("deliverAt") ?: suggested.string("timestamp"))?.let(parse)?.notAhead(now)
    }

    /** The time of Trio's enacted determination in [deviceStatus], or null. */
    fun trioEnactedTime(
        deviceStatus: JsonObject,
        now: Double = currentSeconds(),
        parse: (String) -> Double? = NightscoutUtils::parseISO,
    ): Double? {
        if (deviceStatus.string("device") != "Trio") return null
        val enacted = deviceStatus.obj("openaps")?.obj("enacted") ?: return null
        if (enacted.bool("received") == false || enacted.double("received") == 0.0) return null
        return enacted.string("timestamp")?.let(parse)?.notAhead(now)
    }

    /**
     * Whether Trio set the temp basal that started at [start]: Trio has enacted a determination since then, or the
     * temp basal started within 15 seconds after a determination that asked for one.
     */
    fun trioSetTemp(start: Double, enacted: Double?, request: Double?): Boolean {
        if (enacted != null && enacted >= start) return true
        return request != null && start >= request && start - request <= 15
    }

    /** [idleCycle] when it ran while [runningTemp] was planned to run and Trio set that temp basal, otherwise null. */
    fun trioCycleDuringTemp(
        idleCycle: Double?,
        runningTemp: ClosedFloatingPointRange<Double>?,
        enacted: Double?,
        request: Double?,
    ): Double? {
        if (idleCycle == null || runningTemp == null) return null
        if (idleCycle < runningTemp.start || idleCycle >= runningTemp.endInclusive) return null
        return idleCycle.takeIf { trioSetTemp(runningTemp.start, enacted, request) }
    }
}
