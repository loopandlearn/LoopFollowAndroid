package com.loopandlearn.loopfollow.watch

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Everything the watch shows, built by the phone and published on the Wear OS Data Layer.
 * The watch can also build one itself from Nightscout or Dexcom while the phone is out of reach.
 * Times are Unix epoch seconds.
 */
@Serializable
data class WatchState(
    /** When this state was built, by the phone or by the watch itself. */
    val builtAt: Double,
    val source: WatchDataSource,
    /** When the phone last built a state; info rows, presets and guardrails date from then. */
    val phoneBuiltAt: Double,
    /** Latest glucose state, read from the same values as the Live Activity card. */
    val snapshot: WatchSnapshot? = null,
    /** BG readings for the last 24 hours, oldest first. */
    val readings: List<WatchReading> = emptyList(),
    /** Prediction lines as drawn on the phone's main chart. */
    val predictions: List<WatchPredictionLine> = emptyList(),
    /** Trio/OpenAPS forecast drawn as a band when the phone shows the cone. */
    val cone: List<WatchConePoint> = emptyList(),
    val boluses: List<WatchReading> = emptyList(),
    val carbs: List<WatchReading> = emptyList(),
    /** Override periods in the last 24 hours, oldest first; null from the watch's own fetch. */
    val overrides: List<WatchOverride>? = null,
    /** Range thresholds used for coloring, in mg/dL (same as the phone). */
    val lowMgdl: Double,
    val highMgdl: Double,
    /** Mirrors the phone's "Color BG Text" setting. */
    val colorBGText: Boolean = true,
    /** The phone's visible info table rows, in its order and with its coloring. */
    val infoRows: List<WatchInfoRow> = emptyList(),
    /** The statistics shown under the phone's chart. */
    val stats: WatchStats? = null,
    /** "Loop", "Trio" or another uploader name; empty for CGM-only setups. */
    val device: String = "",
    /** The alarm currently sounding on the phone. */
    val alarm: WatchAlarm? = null,
    /** While all alarms are snoozed on the phone (its "Snooze all"): until when. */
    val snoozeAllUntil: Double? = null,
    /** Present when remote commands from the watch are enabled on the phone. */
    val remote: WatchRemoteConfig? = null,
) {
    /** The override running at [date], if any. */
    fun activeOverride(date: Double): WatchOverride? =
        overrides?.lastOrNull { it.start <= date && date < it.end }

    /** Equal apart from when the two states were built. */
    fun sameContent(other: WatchState): Boolean =
        copy(builtAt = other.builtAt, phoneBuiltAt = other.phoneBuiltAt) == other

    fun encoded(): ByteArray = WatchJson.encodeToString(serializer(), this).encodeToByteArray()

    companion object {
        fun decode(bytes: ByteArray): WatchState? =
            runCatching { WatchJson.decodeFromString(serializer(), bytes.decodeToString()) }.getOrNull()
    }
}

/** Tolerates unknown keys, so a phone and a watch on different builds still understand each other. */
val WatchJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
}

@Serializable
enum class WatchDataSource {
    /** Built and sent by the phone. */
    @SerialName("phone") PHONE,

    /** Fetched by the watch from Nightscout or Dexcom while the phone was out of reach. */
    @SerialName("watch") WATCH,
}

@Serializable
enum class WatchUnit {
    @SerialName("mgdl") MGDL,
    @SerialName("mmol") MMOL,
}

@Serializable
enum class WatchTrend {
    @SerialName("upFast") UP_FAST,
    @SerialName("up") UP,
    @SerialName("upSlight") UP_SLIGHT,
    @SerialName("flat") FLAT,
    @SerialName("downSlight") DOWN_SLIGHT,
    @SerialName("down") DOWN,
    @SerialName("downFast") DOWN_FAST,
    @SerialName("unknown") UNKNOWN,
    ;

    companion object {
        /** Maps a Nightscout or Dexcom direction string, e.g. "FortyFiveUp", as the phone does. */
        fun fromCode(code: String?): WatchTrend {
            val raw = code?.trim()?.lowercase() ?: ""
            return when {
                raw.contains("doubleup") || raw.contains("rapidrise") || raw == "up2" || raw == "upfast" -> UP_FAST
                raw.contains("fortyfiveup") -> UP_SLIGHT
                raw.contains("singleup") || raw == "up" || raw == "up1" || raw == "rising" -> UP
                raw.contains("flat") || raw == "steady" || raw == "none" -> FLAT
                raw.contains("doubledown") || raw.contains("rapidfall") || raw == "down2" || raw == "downfast" -> DOWN_FAST
                raw.contains("fortyfivedown") -> DOWN_SLIGHT
                raw.contains("singledown") || raw == "down" || raw == "down1" || raw == "falling" -> DOWN
                else -> UNKNOWN
            }
        }
    }
}

/** The latest reading and the values shown around it. */
@Serializable
data class WatchSnapshot(
    val glucose: Double,
    val delta: Double,
    val trend: WatchTrend,
    val updatedAt: Double,
    val iob: Double? = null,
    val cob: Double? = null,
    val override: String? = null,
    val tempTargetMgdl: Double? = null,
    val unit: WatchUnit,
    val isNotLooping: Boolean = false,
)

@Serializable
data class WatchReading(
    /** Unix epoch seconds. */
    val t: Double,
    /** mg/dL for glucose, units for boluses, grams for carbs. */
    val v: Double,
)

/** One override period, as drawn in the band at the top of the phone's chart. */
@Serializable
data class WatchOverride(
    val start: Double,
    val end: Double,
    val name: String,
    /** Insulin needs as a percentage of normal; null when unchanged. */
    val percent: Int? = null,
)

/** The phone's statistics panel, formatted on the phone. */
@Serializable
data class WatchStats(
    val lowPercent: String,
    val inRangePercent: String,
    val highPercent: String,
    val avgBG: String,
    val estA1CTitle: String,
    val estA1C: String,
    val stdDevTitle: String,
    val stdDev: String,
    val pieLow: Double,
    val pieRange: Double,
    val pieHigh: Double,
)

@Serializable
data class WatchInfoRow(
    val name: String,
    val value: String,
    /** Threshold coloring from the phone's Info Display settings; null uses the default text color. */
    val level: InfoColorLevel? = null,
)

/** Threshold band of an info table value, shared by the phone and the watch. */
@Serializable
enum class InfoColorLevel {
    @SerialName("normal") NORMAL,
    @SerialName("warning") WARNING,
    @SerialName("urgent") URGENT,
}

@Serializable
data class WatchPredictionLine(val kind: Kind, val points: List<WatchReading>) {
    /** Matches the phone's chart series and colors. */
    @Serializable
    enum class Kind {
        @SerialName("loop") LOOP,
        @SerialName("zt") ZT,
        @SerialName("iob") IOB,
        @SerialName("cob") COB,
        @SerialName("uam") UAM,
    }
}

@Serializable
data class WatchConePoint(val t: Double, val low: Double, val high: Double)

@Serializable
data class WatchAlarm(val id: String, val name: String)

@Serializable
data class WatchPreset(
    val id: String,
    val name: String,
    /** Preformatted on the phone in the user's units, e.g. "120 %, 1 h". */
    val detail: String,
    /**
     * Raw values the watch needs to send the preset without the phone: the duration
     * (0 = indefinite) and, for temp targets, the target in mg/dL.
     */
    val durationSeconds: Double = 0.0,
    val targetMgdl: Double? = null,
)

@Serializable
data class WatchRemoteConfig(
    val kind: Kind,
    val maxBolus: Double,
    val bolusIncrement: Double,
    val maxCarbs: Double,
    val maxFat: Double,
    val maxProtein: Double,
    /** Trio only: a meal may carry a bolus. */
    val mealWithBolus: Boolean,
    /** Trio only: a meal may carry fat and protein. */
    val mealWithFatProtein: Boolean,
    /** The AID's own recommendation, as shown in the phone's bolus screen. */
    val recommendedBolus: Double? = null,
    val recommendedBolusAt: Double? = null,
    val overridePresets: List<WatchPreset> = emptyList(),
    /** Trio only. */
    val tempTargetPresets: List<WatchPreset> = emptyList(),
    /** The phone's Quick-Pick suggestions for this time of day. */
    val quickPickBoluses: List<Double> = emptyList(),
    val quickPickMeals: List<WatchMealPick> = emptyList(),
) {
    @Serializable
    enum class Kind {
        @SerialName("loop") LOOP,
        @SerialName("trio") TRIO,
    }
}

@Serializable
data class WatchMealPick(val carbs: Double, val fat: Double, val protein: Double, val bolus: Double)
