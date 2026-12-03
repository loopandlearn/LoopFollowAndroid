package com.loopandlearn.loopfollow.wear

import com.loopandlearn.loopfollow.watch.DeviceStatusSummary
import com.loopandlearn.loopfollow.watch.num
import com.loopandlearn.loopfollow.watch.str
import com.loopandlearn.loopfollow.watch.WatchCredentials
import com.loopandlearn.loopfollow.watch.WatchDataSource
import com.loopandlearn.loopfollow.watch.WatchPredictionLine
import com.loopandlearn.loopfollow.watch.WatchReading
import com.loopandlearn.loopfollow.watch.WatchSnapshot
import com.loopandlearn.loopfollow.watch.WatchState
import com.loopandlearn.loopfollow.watch.WatchTrend
import com.loopandlearn.loopfollow.watch.WatchUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.text.SimpleDateFormat
import java.time.Instant
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/**
 * Builds the watch state straight from Nightscout or Dexcom while the phone is out of reach. What only the phone
 * knows (info rows, presets, guardrails, thresholds) is kept from the last state the phone sent.
 */
object StandaloneFetcher {
    private const val HISTORY_SECONDS = 24 * 3600.0

    private val client = OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS).build()
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun fetch(credentials: WatchCredentials, base: WatchState?, now: Double = nowSeconds()): WatchState {
        if (credentials.nightscoutURL.isNotEmpty()) return fetchNightscout(credentials, base, now)
        if (credentials.dexcomUsername.isNotEmpty() && credentials.dexcomPassword.isNotEmpty()) {
            val glucose = DexcomShareClient(client, credentials.dexcomUsername, credentials.dexcomPassword, credentials.dexcomServer).fetch(288)
            return build(glucose.sortedBy { it.date }, null, emptyList(), base, now)
        }
        error("No Nightscout or Dexcom account on the watch yet.")
    }

    private suspend fun fetchNightscout(credentials: WatchCredentials, base: WatchState?, now: Double): WatchState = coroutineScope {
        val since = now - HISTORY_SECONDS
        val entries = async {
            get(credentials, "/api/v1/entries.json", mapOf("find[date][\$gte]" to (since * 1000).toLong().toString(), "find[type][\$ne]" to "cal", "count" to "400"))
        }
        // Caught inside, so a failed device status or treatments request leaves the glucose fetch running.
        val deviceStatus = async { runCatching { get(credentials, "/api/v1/devicestatus.json", DeviceStatusSummary.loopRecordQuery(now)) }.getOrNull() }
        val treatments = async { runCatching { get(credentials, "/api/v1/treatments.json", mapOf("find[created_at][\$gte]" to iso(since), "count" to "500")) }.getOrNull() }

        // Nightscout dates are milliseconds; the rest of the app works in seconds, as on the phone.
        val glucose = (json.parseToJsonElement(entries.await()) as? JsonArray ?: JsonArray(emptyList())).mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val sgv = o.num("sgv")?.toInt() ?: return@mapNotNull null
            val date = o.num("date") ?: return@mapNotNull null
            if (sgv <= 0) null else GlucoseValue(sgv, date / 1000, o.str("direction"))
        }.sortedBy { it.date }
        val status = runCatching { (json.parseToJsonElement(deviceStatus.await()!!) as? JsonArray)?.firstOrNull() as? JsonObject }.getOrNull()
            ?: runCatching {
                (json.parseToJsonElement(get(credentials, "/api/v1/devicestatus.json", DeviceStatusSummary.LATEST_RECORD_QUERY)) as? JsonArray)?.firstOrNull() as? JsonObject
            }.getOrNull()
        val treatmentList = runCatching { (json.parseToJsonElement(treatments.await()!!) as? JsonArray)?.mapNotNull { it as? JsonObject } }.getOrNull() ?: emptyList()
        build(glucose, status?.let { DeviceStatusSummary.parse(it, showsCone = base?.cone?.isNotEmpty() == true) }, treatmentList, base, now)
    }

    private suspend fun get(credentials: WatchCredentials, path: String, parameters: Map<String, String>): String = withContext(Dispatchers.IO) {
        val url = credentials.nightscoutURL.trimEnd('/').toHttpUrlOrNull()?.newBuilder()?.encodedPath(path)?.apply {
            for ((k, v) in parameters) addQueryParameter(k, v)
            if (credentials.nightscoutToken.isNotEmpty()) addQueryParameter("token", credentials.nightscoutToken)
        }?.build() ?: error("Unexpected response from the data source.")
        client.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (response.code != 200) error("Unexpected response from the data source.")
            response.body?.string() ?: ""
        }
    }

    private fun build(glucose: List<GlucoseValue>, status: DeviceStatusSummary?, treatments: List<JsonObject>, base: WatchState?, now: Double): WatchState {
        val cutoff = now - HISTORY_SECONDS
        val readings = glucose.filter { it.date >= cutoff }.map { WatchReading(it.date, it.sgv.toDouble()) }
        val latest = glucose.lastOrNull()
        val previous = glucose.dropLast(1).lastOrNull()

        // As on the phone (RecommendedBolus), a recommendation from a loop cycle that ran before the latest manual
        // bolus leaves that bolus out, and offering it could double it. Insulin sent from the watch is left out on
        // the bolus screen.
        var recommendedBolus = status?.recommendedBolus
        val loopAt = status?.loopAt
        val lastBolus = lastManualBolus(treatments)
        if (loopAt != null && lastBolus != null && lastBolus >= loopAt) recommendedBolus = null

        val (override, tempTarget) = activeAdjustments(treatments, now)
        val snapshot = latest?.let {
            WatchSnapshot(
                glucose = it.sgv.toDouble(),
                delta = previous?.let { p -> (it.sgv - p.sgv).toDouble() } ?: 0.0,
                trend = WatchTrend.fromCode(it.direction),
                updatedAt = it.date,
                iob = status?.iob,
                cob = status?.cob,
                override = override,
                tempTargetMgdl = tempTarget,
                unit = base?.snapshot?.unit ?: WatchUnit.MGDL,
                isNotLooping = loopAt?.let { at -> now - at >= 15 * 60 } ?: false,
            )
        }
        val remote = base?.remote?.copy(recommendedBolus = recommendedBolus, recommendedBolusAt = loopAt)
        return WatchState(
            builtAt = now,
            source = WatchDataSource.WATCH,
            phoneBuiltAt = base?.phoneBuiltAt ?: 0.0,
            snapshot = snapshot,
            readings = readings,
            predictions = status?.predictions ?: emptyList(),
            cone = status?.cone ?: emptyList(),
            boluses = treatments.mapNotNull { reading(it, "insulin", cutoff) }.sortedBy { it.t },
            carbs = treatments.mapNotNull { reading(it, "carbs", cutoff) }.sortedBy { it.t },
            overrides = null,
            lowMgdl = base?.lowMgdl ?: 70.0,
            highMgdl = base?.highMgdl ?: 180.0,
            colorBGText = base?.colorBGText ?: true,
            infoRows = base?.infoRows ?: emptyList(),
            stats = base?.stats,
            device = base?.device ?: "",
            alarm = null,
            // The phone's snooze, as last heard, so the snooze page keeps it while the phone is away.
            snoozeAllUntil = base?.snoozeAllUntil,
            remote = remote,
        )
    }

    private fun reading(treatment: JsonObject, key: String, cutoff: Double): WatchReading? {
        val value = treatment.num(key)?.takeIf { it > 0 } ?: return null
        val at = DeviceStatusSummary.date(treatment["timestamp"] ?: treatment["created_at"])?.takeIf { it >= cutoff } ?: return null
        return WatchReading(at, value)
    }

    /** The latest manual bolus, classified as the phone does: automatic boluses and SMBs are left out. */
    private fun lastManualBolus(treatments: List<JsonObject>): Double? = treatments.mapNotNull { entry ->
        val insulin = entry.num("insulin") ?: return@mapNotNull null
        if (insulin <= 0) return@mapNotNull null
        when (entry.str("eventType")) {
            "Correction Bolus", "Bolus", "External Insulin" -> if ((entry["automatic"] as? JsonPrimitive)?.booleanOrNull == true) return@mapNotNull null
            "Meal Bolus" -> Unit
            else -> return@mapNotNull null
        }
        DeviceStatusSummary.date(entry["timestamp"] ?: entry["created_at"])
    }.maxOrNull()

    /** The override and temp target that are running now, from the latest of each in the treatments. */
    private fun activeAdjustments(treatments: List<JsonObject>, now: Double): Pair<String?, Double?> {
        fun latest(eventType: String): Pair<Double, JsonObject>? = treatments
            .filter { it.str("eventType") == eventType }
            .mapNotNull { e -> DeviceStatusSummary.date(e["timestamp"] ?: e["created_at"])?.let { it to e } }
            .maxByOrNull { it.first }

        var override: String? = null
        latest("Temporary Override")?.let { (start, entry) ->
            val minutes = entry.num("duration") ?: 0.0
            val indefinite = minutes == 0.0 || entry.str("durationType") == "indefinite"
            if (start <= now && (indefinite || now < start + minutes * 60)) {
                // Same order as the phone: Trio keeps the name in "notes", Loop in "reason".
                override = entry.str("notes") ?: entry.str("reason") ?: "Override"
            }
        }
        var tempTarget: Double? = null
        latest("Temporary Target")?.let { (start, entry) ->
            val minutes = entry.num("duration") ?: 0.0
            if (minutes > 0 && start <= now && now < start + minutes * 60) tempTarget = entry.num("targetTop") ?: entry.num("targetBottom")
        }
        return override to tempTarget
    }

    private fun iso(seconds: Double): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(java.util.Date((seconds * 1000).toLong()))
}
