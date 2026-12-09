package com.loopandlearn.loopfollow.watch

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import java.time.Instant

fun JsonObject.num(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull
fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

/** The parts of the latest Nightscout devicestatus the watch shows when it fetches on its own. */
data class DeviceStatusSummary(
    val loopAt: Double? = null,
    val iob: Double? = null,
    val cob: Double? = null,
    val recommendedBolus: Double? = null,
    val predictions: List<WatchPredictionLine> = emptyList(),
    val cone: List<WatchConePoint> = emptyList(),
) {
    companion object {
        private const val PREDICTION_POINTS = 36

        /**
         * The newest devicestatus record from the last day with `loop` or `openaps` data. Other uploaders, such as
         * Nightscout Pro's LibreLinkUp connector, add records without loop data between the loop's own. A record
         * dated more than a minute ahead comes from a clock that runs ahead and is left out, so it cannot stay the
         * newest record.
         */
        fun loopRecordQuery(nowSeconds: Double): Map<String, String> = mapOf(
            "find[created_at][\$gte]" to ISO_MILLIS.format(Instant.ofEpochMilli(((nowSeconds - 24 * 60 * 60) * 1000).toLong())),
            "find[created_at][\$lte]" to ISO_MILLIS.format(Instant.ofEpochMilli(((nowSeconds + 60) * 1000).toLong())),
            "find[\$or][0][loop][\$exists]" to "true",
            "find[\$or][1][openaps][\$exists]" to "true",
            "count" to "1",
        )

        /** The newest devicestatus record of any kind, for setups without loop records. */
        val LATEST_RECORD_QUERY: Map<String, String> = mapOf("count" to "1")

        /** ISO 8601 in UTC with milliseconds, as `2026-12-02T14:26:40.000Z`. */
        private val ISO_MILLIS = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(java.time.ZoneOffset.UTC)

        /** Reads a devicestatus record the way the phone does: `loop` for Loop, `openaps` for Trio. */
        fun parse(status: JsonObject, showsCone: Boolean): DeviceStatusSummary {
            status.obj("loop")?.let { loop ->
                val predicted = loop.obj("predicted")
                val values = (predicted?.get("values") as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.doubleOrNull }
                val start = date(predicted?.get("startDate"))
                return DeviceStatusSummary(
                    loopAt = date(loop["timestamp"]),
                    iob = loop.obj("iob")?.num("iob"),
                    cob = loop.obj("cob")?.num("cob"),
                    recommendedBolus = loop.num("recommendedBolus"),
                    predictions = if (values != null && start != null) listOf(WatchPredictionLine(WatchPredictionLine.Kind.LOOP, points(values, start))) else emptyList(),
                )
            }
            val openaps = status.obj("openaps") ?: return DeviceStatusSummary()
            val suggested = openaps.obj("suggested") ?: openaps.obj("enacted") ?: JsonObject(emptyMap())
            val loopAt = date(suggested["deliverAt"] ?: suggested["timestamp"])
            val iobObject = openaps.obj("iob") ?: ((openaps["iob"] as? JsonArray)?.firstOrNull() as? JsonObject)
            var predictions = emptyList<WatchPredictionLine>()
            var cone = emptyList<WatchConePoint>()
            val predBGs = suggested.obj("predBGs")
            if (predBGs != null && loopAt != null) {
                val kinds = listOf(WatchPredictionLine.Kind.ZT to "ZT", WatchPredictionLine.Kind.IOB to "IOB", WatchPredictionLine.Kind.COB to "COB", WatchPredictionLine.Kind.UAM to "UAM")
                val series = kinds.mapNotNull { (kind, key) ->
                    (predBGs[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.doubleOrNull }?.let { kind to points(it, loopAt) }
                }
                // The phone shows Trio's forecast as a cone or as lines; keep what it showed last.
                if (showsCone) cone = cone(series.map { it.second }) else predictions = series.map { WatchPredictionLine(it.first, it.second) }
            }
            return DeviceStatusSummary(
                loopAt = loopAt,
                iob = iobObject?.num("iob") ?: suggested.num("IOB"),
                cob = suggested.num("COB"),
                recommendedBolus = openaps.num("recommendedBolus"),
                predictions = predictions,
                cone = cone,
            )
        }

        private fun points(values: List<Double>, start: Double) =
            values.take(PREDICTION_POINTS + 1).mapIndexed { i, v -> WatchReading(start + i * 300, v) }

        /** Same construction as the phone: the shortest series sets the length, min and max per step. */
        private fun cone(series: List<List<WatchReading>>): List<WatchConePoint> {
            val length = series.minOfOrNull { it.size } ?: return emptyList()
            return (0 until length).map { i ->
                val values = series.map { it[i].v }
                var low = values.min()
                var high = values.max()
                if (low == high) {
                    low -= 1
                    high += 1
                }
                WatchConePoint(series[0][i].t, low, high)
            }
        }

        /** Epoch seconds from a number (seconds or milliseconds) or an ISO 8601 string. */
        fun date(value: JsonElement?): Double? {
            val p = value as? JsonPrimitive ?: return null
            if (!p.isString) return p.doubleOrNull?.let { if (it > 1e11) it / 1000 else it }
            return runCatching { Instant.parse(p.content).toEpochMilli() / 1000.0 }.getOrNull()
        }
    }
}
