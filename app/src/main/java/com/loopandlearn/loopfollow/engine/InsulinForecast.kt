package com.loopandlearn.loopfollow.engine

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

/**
 * Where IOB and insulin activity are heading for the insulin already delivered and the running temp basal until it
 * ends, with no further dosing. OpenAPS/Trio upload it as `openaps.iobForecast`; for Loop it is computed from
 * treatments (see [LoopInsulinActivity]).
 */
data class InsulinForecast(val points: List<Point>) {
    /** [activity] in U/h. */
    data class Point(val date: Double, val iob: Double, val activity: Double)

    /** The points up to [end]. */
    fun clipped(end: Double): InsulinForecast? {
        val kept = points.filter { it.date <= end }
        return if (kept.size > 1) InsulinForecast(kept) else null
    }

    companion object {
        const val STEP = 5 * 60.0

        /** Reads `openaps.iobForecast` (`iob` in U and `activity` in U/min, every five minutes from `openaps.iob.time`). */
        fun parseOpenAPS(openAPS: JsonObject): InsulinForecast? {
            val forecast = openAPS["iobForecast"] as? JsonObject ?: return null
            val iob = forecast["iob"] as? JsonArray ?: return null
            val activity = forecast["activity"] as? JsonArray ?: return null
            val time = ((openAPS["iob"] as? JsonObject)?.get("time") as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
            val start = DeviceStatusHistoryParser.parseDate(time) ?: return null
            val points = iob.zip(activity).mapIndexedNotNull { index, (i, a) ->
                val iobValue = (i as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull ?: return@mapIndexedNotNull null
                val activityValue = (a as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull ?: return@mapIndexedNotNull null
                if (!iobValue.isFinite() || !activityValue.isFinite()) return@mapIndexedNotNull null
                Point(start + index * STEP, iobValue, activityValue * 60)
            }
            return if (points.size > 1) InsulinForecast(points) else null
        }
    }
}
