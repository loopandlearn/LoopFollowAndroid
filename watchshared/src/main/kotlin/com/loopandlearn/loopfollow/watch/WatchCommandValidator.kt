package com.loopandlearn.loopfollow.watch

import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToLong

/**
 * The guardrails for a watch command, applied by the phone before it sends one and by the watch before it
 * sends one directly. Same limits and messages as the phone's Remote screens.
 */
object WatchCommandValidator {
    data class Limits(
        val maxBolus: Double,
        val bolusIncrement: Double,
        val maxCarbs: Double,
        val maxFat: Double,
        val maxProtein: Double,
        val mealWithBolus: Boolean,
        val mealWithFatProtein: Boolean,
    )

    /** Loop rejects carb entries outside this window; same limits as the phone's Loop carbs screen. */
    const val LOOP_MAX_PAST_HOURS = 12.0
    const val LOOP_MAX_FUTURE_HOURS = 1.0

    /** Loop's default absorption time for a remote carb entry, in hours. */
    const val LOOP_ABSORPTION_HOURS = 3.0

    sealed class Result {
        data class Success(val action: WatchCommand.Action) : Result()
        data class Failure(val message: String) : Result()
    }

    /** Returns the action to send (Trio boluses rounded down to the increment) or the reason it is refused. */
    fun validate(action: WatchCommand.Action, kind: WatchRemoteConfig.Kind, limits: Limits, now: Double = System.currentTimeMillis() / 1000.0): Result {
        val loop = kind == WatchRemoteConfig.Kind.LOOP
        return when (action) {
            is WatchCommand.Action.Bolus -> {
                val units = if (loop) action.units else roundedToStep(action.units, limits.bolusIncrement)
                when {
                    units <= 0 -> Result.Failure("Enter an amount above zero.")
                    units > limits.maxBolus -> Result.Failure(exceedsMaxBolus(units, limits))
                    else -> Result.Success(if (loop) action else WatchCommand.Action.Bolus(units))
                }
            }
            is WatchCommand.Action.Meal -> if (loop) validateLoopMeal(action, limits, now) else validateTrioMeal(action, limits)
            is WatchCommand.Action.StartTempTarget, WatchCommand.Action.CancelTempTarget ->
                if (loop) Result.Failure("Temp targets are not available for Loop.") else Result.Success(action)
            else -> Result.Success(action)
        }
    }

    private fun validateLoopMeal(meal: WatchCommand.Action.Meal, limits: Limits, now: Double): Result = when {
        meal.fat != 0.0 || meal.protein != 0.0 || meal.bolus != 0.0 -> Result.Failure("Loop accepts carbs only from the watch.")
        meal.carbs <= 0 -> Result.Failure("Enter an amount above zero.")
        meal.carbs > limits.maxCarbs -> Result.Failure(exceeds("Carbs", meal.carbs, limits.maxCarbs))
        meal.consumedAt < now - LOOP_MAX_PAST_HOURS * 3600 -> Result.Failure("Time must be within the prior ${LOOP_MAX_PAST_HOURS.toInt()} hours.")
        meal.consumedAt > now + LOOP_MAX_FUTURE_HOURS * 3600 -> Result.Failure("Time must be within the next ${LOOP_MAX_FUTURE_HOURS.toInt()} hour.")
        else -> Result.Success(meal)
    }

    private fun validateTrioMeal(meal: WatchCommand.Action.Meal, limits: Limits): Result {
        if (!limits.mealWithFatProtein && (meal.fat != 0.0 || meal.protein != 0.0)) {
            return Result.Failure("Meal with Fat/Protein is turned off in LoopFollow's Remote settings.")
        }
        if (!limits.mealWithBolus && meal.bolus != 0.0) {
            return Result.Failure("Meal with Bolus is turned off in LoopFollow's Remote settings.")
        }
        if (meal.carbs < 0 || meal.fat < 0 || meal.protein < 0 || (meal.carbs <= 0 && meal.fat <= 0 && meal.protein <= 0)) {
            return Result.Failure("Enter carbs, fat or protein.")
        }
        if (meal.carbs > limits.maxCarbs) return Result.Failure(exceeds("Carbs", meal.carbs, limits.maxCarbs))
        if (meal.fat > limits.maxFat) return Result.Failure(exceeds("Fat", meal.fat, limits.maxFat))
        if (meal.protein > limits.maxProtein) return Result.Failure(exceeds("Protein", meal.protein, limits.maxProtein))
        val steppedBolus = roundedToStep(meal.bolus, limits.bolusIncrement)
        if (steppedBolus > limits.maxBolus) return Result.Failure(exceedsMaxBolus(steppedBolus, limits))
        return Result.Success(meal.copy(bolus = steppedBolus))
    }

    /** Rounds down to the bolus increment, as the phone's Trio bolus screen does. */
    fun roundedToStep(value: Double, step: Double): Double {
        val s = maxOf(0.001, step)
        val stepped = floor(value / s + 1e-10) * s
        return (stepped * 1000).roundToLong() / 1000.0
    }

    /** Trio treats a missing time as now; within a minute of now counts as now, as in the phone's meal screen. */
    fun trioScheduledTime(consumedAt: Double, now: Double = System.currentTimeMillis() / 1000.0): Double? =
        if (abs(consumedAt - now) < 60) null else consumedAt

    private fun exceedsMaxBolus(units: Double, limits: Limits) =
        "${format(units)} U exceeds the maximum bolus of ${format(limits.maxBolus)} U set in LoopFollow."

    private fun exceeds(what: String, grams: Double, max: Double) =
        "$what (${grams.toInt()} g) exceeds the maximum of ${max.toInt()} g set in LoopFollow."

    private fun format(units: Double): String = NumberFormat.getNumberInstance(Locale.getDefault()).apply {
        minimumFractionDigits = 0
        maximumFractionDigits = 3
    }.format(units)
}

/** The phone's guardrails as last sent to the watch. */
val WatchRemoteConfig.limits: WatchCommandValidator.Limits
    get() = WatchCommandValidator.Limits(maxBolus, bolusIncrement, maxCarbs, maxFat, maxProtein, mealWithBolus, mealWithFatProtein)
