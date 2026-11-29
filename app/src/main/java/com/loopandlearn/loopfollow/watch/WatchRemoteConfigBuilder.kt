package com.loopandlearn.loopfollow.watch

import com.loopandlearn.loopfollow.engine.ProfileManager
import com.loopandlearn.loopfollow.helpers.Localizer
import com.loopandlearn.loopfollow.helpers.nowSeconds
import com.loopandlearn.loopfollow.remote.BolusSteps
import com.loopandlearn.loopfollow.remote.QuickPickBoluses
import com.loopandlearn.loopfollow.remote.QuickPickMeals
import com.loopandlearn.loopfollow.remote.RecommendedBolus
import com.loopandlearn.loopfollow.remote.TempTargetPresets
import com.loopandlearn.loopfollow.storage.RemoteType
import com.loopandlearn.loopfollow.storage.Storage
import kotlin.math.roundToInt

/** The remote part of the watch state: guardrails, presets and suggestions, as the phone's Remote screens use them. */
object WatchRemoteConfigBuilder {
    fun remoteKind(): WatchRemoteConfig.Kind? = when (Storage.remoteType.value) {
        RemoteType.LOOP_APNS -> if (Storage.device.value == "Loop") WatchRemoteConfig.Kind.LOOP else null
        RemoteType.TRC -> if (Storage.device.value == "Trio") WatchRemoteConfig.Kind.TRIO else null
        RemoteType.NONE -> null
    }

    fun build(now: Double = nowSeconds()): WatchRemoteConfig? {
        if (!Storage.watchRemoteCommands.value) return null
        val kind = remoteKind() ?: return null
        val isTrio = kind == WatchRemoteConfig.Kind.TRIO
        val maxBolus = Storage.maxBolus.value
        val maxCarbs = Storage.maxCarbs.value
        val mealWithFatProtein = isTrio && Storage.mealWithFatProtein.value
        val recommended = RecommendedBolus.current()

        return WatchRemoteConfig(
            kind = kind,
            maxBolus = maxBolus,
            bolusIncrement = BolusSteps.step,
            maxCarbs = maxCarbs,
            maxFat = Storage.maxFat.value,
            maxProtein = Storage.maxProtein.value,
            mealWithBolus = isTrio && Storage.mealWithBolus.value,
            mealWithFatProtein = mealWithFatProtein,
            recommendedBolus = recommended?.first,
            recommendedBolusAt = recommended?.second,
            overridePresets = if (isTrio) trioOverridePresets() else loopOverridePresets(),
            tempTargetPresets = if (isTrio) tempTargetPresets() else emptyList(),
            quickPickBoluses = QuickPickBoluses.compute(maxBolus, now),
            quickPickMeals = QuickPickMeals.compute(maxCarbs, mealWithFatProtein, now).map { WatchMealPick(it.carbs, it.fat, it.protein, it.bolus) },
        )
    }

    private fun loopOverridePresets(): List<WatchPreset> = ProfileManager.loopOverrides.map { override ->
        val parts = mutableListOf<String>()
        if (override.insulinNeedsScaleFactor != 1.0) parts.add("${(override.insulinNeedsScaleFactor * 100).roundToInt()} %")
        if (override.targetRange.size >= 2) {
            val low = Localizer.formatQuantity(override.targetRange[0])
            val high = Localizer.formatQuantity(override.targetRange[1])
            parts.add(if (low == high) low else "$low–$high")
        }
        val seconds = (override.duration ?: 0).toDouble()
        parts.add(durationText(seconds))
        val symbol = if (override.symbol.isEmpty()) "" else "${override.symbol} "
        WatchPreset(id = override.name, name = symbol + override.name, detail = parts.joinToString(", "), durationSeconds = seconds)
    }

    private fun trioOverridePresets(): List<WatchPreset> = ProfileManager.trioOverrides.map { override ->
        val parts = mutableListOf<String>()
        override.percentage?.let { parts.add("${it.toInt()} %") }
        override.target?.let { parts.add(Localizer.formatQuantity(it)) }
        val seconds = (override.duration ?: 0.0) * 60
        parts.add(durationText(seconds))
        WatchPreset(id = override.name, name = override.name, detail = parts.joinToString(", "), durationSeconds = seconds)
    }

    private fun tempTargetPresets(): List<WatchPreset> = TempTargetPresets.presets.value.map { preset ->
        val seconds = preset.durationValue * 60
        WatchPreset(
            id = preset.id,
            name = preset.name,
            detail = "${Localizer.formatQuantity(preset.targetValue)}, ${durationText(seconds)}",
            durationSeconds = seconds,
            targetMgdl = preset.targetValue,
        )
    }

    fun durationText(seconds: Double): String {
        if (seconds <= 0) return "Indefinite"
        val hours = seconds.toInt() / 3600
        val minutes = (seconds.toInt() % 3600) / 60
        return when {
            hours > 0 && minutes > 0 -> "$hours h $minutes min"
            hours > 0 -> "$hours h"
            else -> "$minutes min"
        }
    }
}
