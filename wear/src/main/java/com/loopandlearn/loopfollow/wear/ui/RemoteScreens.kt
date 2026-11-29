package com.loopandlearn.loopfollow.wear.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccessTime
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.Vaccines
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.runtime.rememberCoroutineScope
import androidx.wear.compose.foundation.rememberActiveFocusRequester
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.ScalingLazyListAnchorType
import androidx.wear.compose.foundation.lazy.ScalingLazyListScope
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.ListHeader
import androidx.wear.compose.material.Text
import com.loopandlearn.loopfollow.watch.WatchCommand
import com.loopandlearn.loopfollow.watch.WatchFormat
import com.loopandlearn.loopfollow.watch.WatchPreset
import com.loopandlearn.loopfollow.watch.WatchRemoteConfig
import com.loopandlearn.loopfollow.watch.WatchState
import com.loopandlearn.loopfollow.wear.Haptics
import com.loopandlearn.loopfollow.wear.WatchCommandSender
import com.loopandlearn.loopfollow.wear.WatchSession
import com.loopandlearn.loopfollow.wear.nowSeconds
import kotlin.math.floor
import kotlin.math.roundToLong

enum class PresetKind { OVERRIDE, TEMP_TARGET }

/** A scrolling screen with a title, sized for a round watch. */
@Composable
fun WatchList(title: String, content: ScalingLazyListScope.() -> Unit) {
    val state = rememberScalingLazyListState(initialCenterItemIndex = 0)
    val scope = rememberCoroutineScope()
    val focus = rememberActiveFocusRequester()
    ScalingLazyColumn(
        state = state,
        // The crown scrolls the list unless a field inside it has focus and takes the crown first.
        modifier = Modifier
            .fillMaxSize()
            .onRotaryScrollEvent { event ->
                scope.launch { state.scrollBy(event.verticalScrollPixels) }
                true
            }
            .focusRequester(focus)
            .focusable(),
        rotaryScrollableBehavior = null,
        autoCentering = null,
        anchorType = ScalingLazyListAnchorType.ItemStart,
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 28.dp, bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        item { ListHeader { Text(title, fontSize = 15.sp) } }
        content()
    }
}

/** A full-width button; prominent ones are filled with the blue tint. */
@Composable
fun WatchButton(label: String, enabled: Boolean = true, prominent: Boolean = false, color: Color? = null, secondary: String? = null, icon: androidx.compose.ui.graphics.vector.ImageVector? = null, onClick: () -> Unit) {
    Chip(
        onClick = onClick,
        enabled = enabled,
        label = { Text(label, color = color ?: Color.Unspecified, maxLines = 2) },
        secondaryLabel = secondary?.let { { Text(it, fontSize = 11.sp, color = WatchColors.secondary, maxLines = 2) } },
        icon = icon?.let { { Icon(it, contentDescription = null, tint = color ?: WatchColors.primary, modifier = Modifier.size(ChipDefaults.SmallIconSize)) } },
        colors = if (prominent) ChipDefaults.primaryChipColors(backgroundColor = WatchColors.blue, contentColor = Color.White) else ChipDefaults.secondaryChipColors(),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
fun TreatmentMenuScreen(navigator: WatchNavigator) {
    WatchList("Treatment") {
        item { WatchButton("Meal", icon = Icons.Outlined.Restaurant) { navigator.push(WatchRoute.MEAL) } }
        item { WatchButton("Bolus", icon = Icons.Outlined.Vaccines) { navigator.push(WatchRoute.BOLUS) } }
    }
}

/** Bolus rules shared by the amount, presets and confirmation screens. */
object BolusRules {
    /** Same cut-offs and warning as the phone's bolus screens. */
    const val RECOMMENDATION_MAX_AGE = 12 * 60.0
    const val RECOMMENDATION_WARN_AGE = 5 * 60.0
    const val OLD_CALCULATION_WARNING =
        "This recommended bolus was calculated more than 5 minutes ago. New treatments may have occurred since then. Proceed with caution."

    fun step(remote: WatchRemoteConfig) = maxOf(remote.bolusIncrement, 0.025)

    fun roundedDown(value: Double, step: Double): Double {
        val stepped = floor(value / step + 1e-10) * step
        return (stepped * 1000).roundToLong() / 1000.0
    }

    fun quickPicks(remote: WatchRemoteConfig) = remote.quickPickBoluses.filter { it > 0 && it <= remote.maxBolus }

    /**
     * The latest recommendation whatever its age, rounded down to the watch's step; null when the loop cycle carries
     * none, or ran before insulin was last sent from the watch and so leaves that insulin out.
     */
    fun latest(context: Context, remote: WatchRemoteConfig): BolusRecommendation? {
        val at = remote.recommendedBolusAt ?: return null
        val recommended = remote.recommendedBolus ?: return null
        val sent = WatchCommandSender.lastInsulinSentAt(context)
        if (sent != null && at <= sent) return null
        return BolusRecommendation(roundedDown(minOf(maxOf(recommended, 0.0), remote.maxBolus), step(remote)), at)
    }

    /** A recommendation recent enough to offer. */
    fun fresh(context: Context, remote: WatchRemoteConfig): BolusRecommendation? =
        latest(context, remote)?.takeIf { it.units > 0 && nowSeconds() - it.at < RECOMMENDATION_MAX_AGE }

    /** Under 5 minutes old the recommendation is already the starting amount, so it is only listed among the presets once it needs the warning. */
    fun presetRecommendation(context: Context, remote: WatchRemoteConfig): BolusRecommendation? =
        fresh(context, remote)?.takeIf { nowSeconds() - it.at >= RECOMMENDATION_WARN_AGE }

    fun hasPresets(context: Context, remote: WatchRemoteConfig) = presetRecommendation(context, remote) != null || quickPicks(remote).isNotEmpty()

    fun request(units: Double, recommendation: BolusRecommendation? = null) =
        CommandRequest("Bolus", listOf("${WatchFormat.insulin(units)} U"), WatchCommand.Action.Bolus(units), deliversInsulin = true, recommendation = recommendation)
}

/**
 * Any amount, set with the crown or − and +, starting at the AID's recommendation while it is under 5 minutes old.
 * Until the amount is changed by hand, a newer recommendation that is lower or the same replaces it, and a higher
 * one is offered with a tap. A starting recommendation past 12 minutes is cleared at Continue. Presets are one tap
 * away when the phone has any.
 */
@Composable
fun BolusAmountScreen(remote: WatchRemoteConfig, navigator: WatchNavigator) {
    val context = LocalContext.current
    val now by rememberNow(10_000)
    val state by WatchSession.state.collectAsStateWithLifecycle()
    var units by rememberSaveable { mutableStateOf(0.0) }
    // Seeded once, so coming back from the confirmation keeps the user's amount.
    var seeded by rememberSaveable { mutableStateOf(false) }
    var seededUnits by rememberSaveable { mutableStateOf<Double?>(null) }
    var seededAt by rememberSaveable { mutableStateOf<Double?>(null) }
    var followsRecommendation by rememberSaveable { mutableStateOf(true) }
    var higherUnits by rememberSaveable { mutableStateOf<Double?>(null) }
    var higherAt by rememberSaveable { mutableStateOf<Double?>(null) }
    var showOldWarning by remember { mutableStateOf(false) }
    var showExpired by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val seededRec = if (seededUnits != null && seededAt != null) BolusRecommendation(seededUnits!!, seededAt!!) else null
    val higher = if (higherUnits != null && higherAt != null) BolusRecommendation(higherUnits!!, higherAt!!) else null

    fun setSeeded(rec: BolusRecommendation?) {
        seededUnits = rec?.units
        seededAt = rec?.at
    }

    fun setHigher(rec: BolusRecommendation?) {
        higherUnits = rec?.units
        higherAt = rec?.at
    }

    /** An untouched amount moves down to a newer, lower recommendation; a higher one is only offered. */
    fun followNewer() {
        if (!followsRecommendation) return
        val latest = state?.remote?.let { BolusRules.latest(context, it) } ?: return
        if (latest == higher) return
        if (seededRec != null) {
            if (latest.at <= seededRec.at) return
        } else if (latest.units <= 0 || nowSeconds() - latest.at >= BolusRules.RECOMMENDATION_WARN_AGE) {
            return
        }
        val previous = units
        if (latest.units > units) {
            setHigher(latest)
        } else {
            setSeeded(latest)
            units = latest.units
            setHigher(null)
        }
        if (latest.units != previous) Haptics.notification(context)
    }

    LaunchedEffect(Unit) {
        if (seeded) {
            // Catches up on a cycle that came in while another screen was on top.
            followNewer()
            return@LaunchedEffect
        }
        seeded = true
        // The phone also sends new loop cycles as they come; this covers one it has not sent yet.
        WatchSession.requestState()
        BolusRules.fresh(context, remote)?.takeIf { nowSeconds() - it.at < BolusRules.RECOMMENDATION_WARN_AGE }?.let {
            setSeeded(it)
            units = it.units
        }
    }
    LaunchedEffect(state?.remote?.recommendedBolusAt) { followNewer() }

    /** Age of the starting recommendation while it is still the amount. */
    val startingAge = seededRec?.takeIf { units == it.units && higher == null }?.let { now - it.at }

    fun continueToConfirm() {
        val basis = seededRec?.takeIf { it.units == units }
        navigator.confirm(BolusRules.request(units, basis))
    }

    WatchList("Bolus") {
        item {
            AmountField(
                value = units,
                onValueChange = {
                    units = it
                    if (it != (seededRec?.units ?: 0.0)) followsRecommendation = false
                },
                unit = "U",
                step = BolusRules.step(remote),
                maximum = remote.maxBolus,
                focusRequester = focus,
                sensitivity = CrownSensitivity.LOW,
                autoFocus = true,
                format = WatchFormat::insulin,
            )
        }
        if (higher != null && higher.units != units) {
            item {
                WatchButton("New ${WatchFormat.insulin(higher.units)} U, tap to use", icon = Icons.Outlined.AutoFixHigh, color = WatchColors.blue) {
                    setSeeded(higher)
                    units = higher.units
                    followsRecommendation = true
                    setHigher(null)
                    runCatching { focus.requestFocus() }
                }
            }
        } else if (seededRec != null) {
            item {
                val age = now - seededRec.at
                IconValue(
                    Icons.Outlined.AutoFixHigh,
                    "${WatchFormat.insulin(seededRec.units)} U, ${(age / 60).toInt()} min ago",
                    if (age >= BolusRules.RECOMMENDATION_WARN_AGE) WatchColors.red else WatchColors.secondary,
                )
            }
        }
        item {
            WatchButton("Continue", enabled = units > 0, prominent = true) {
                val age = startingAge
                when {
                    age != null && age >= BolusRules.RECOMMENDATION_MAX_AGE -> showExpired = true
                    age != null && age >= BolusRules.RECOMMENDATION_WARN_AGE -> showOldWarning = true
                    else -> continueToConfirm()
                }
            }
        }
        if (BolusRules.hasPresets(context, remote)) {
            item { WatchButton("Presets") { navigator.push(WatchRoute.BOLUS_PRESETS) } }
        }
    }

    ChoiceDialog(
        show = showOldWarning,
        title = "Old Calculation Warning",
        message = BolusRules.OLD_CALCULATION_WARNING,
        choices = listOf("Use Anyway" to { continueToConfirm() }),
        onDismiss = { showOldWarning = false },
    )
    ChoiceDialog(
        show = showExpired,
        title = "Recommendation Expired",
        message = "This recommended bolus was calculated more than 12 minutes ago. Set the amount again.",
        choices = listOf("OK" to {
            setSeeded(null)
            units = 0.0
            followsRecommendation = true
        }),
        cancelLabel = null,
        onDismiss = { showExpired = false },
    )
}

/** The AID's recommendation and the phone's Quick-Pick boluses. Every choice still needs the confirmation. */
@Composable
fun BolusPresetsScreen(remote: WatchRemoteConfig, navigator: WatchNavigator) {
    val context = LocalContext.current
    val now by rememberNow(10_000)
    var stale by remember { mutableStateOf<BolusRecommendation?>(null) }
    WatchList("Presets") {
        BolusRules.presetRecommendation(context, remote)?.let { rec ->
            item {
                WatchButton(
                    "Recommended ${WatchFormat.insulin(rec.units)} U",
                    secondary = "Calculated ${((now - rec.at) / 60).toInt()} min ago",
                ) { stale = rec }
            }
        }
        for (units in BolusRules.quickPicks(remote)) {
            item { WatchButton("${WatchFormat.insulin(units)} U") { navigator.confirm(BolusRules.request(units)) } }
        }
    }
    ChoiceDialog(
        show = stale != null,
        title = "Old Calculation Warning",
        message = BolusRules.OLD_CALCULATION_WARNING,
        choices = listOf("Use Anyway" to { stale?.let { navigator.confirm(BolusRules.request(it.units, it)) } }),
        onDismiss = { stale = null },
    )
}

/**
 * Carbs, and for Trio fat, protein and a bolus per the phone's Meal settings, as on the phone; the time behind a
 * button. Everything goes as one command. The crown scrolls the page until a field is tapped.
 */
@Composable
fun MealEntryScreen(remote: WatchRemoteConfig, navigator: WatchNavigator) {
    var carbs by rememberSaveable { mutableStateOf(0.0) }
    var fat by rememberSaveable { mutableStateOf(0.0) }
    var protein by rememberSaveable { mutableStateOf(0.0) }
    var bolus by rememberSaveable { mutableStateOf(0.0) }
    var offsetMinutes by rememberSaveable { mutableStateOf(0.0) }
    var showTime by rememberSaveable { mutableStateOf(false) }
    val timeFocus = remember { FocusRequester() }
    var focusTime by remember { mutableStateOf(false) }
    val grams = { v: Double -> v.toInt().toString() }

    fun request(c: Double, f: Double, p: Double, b: Double, offset: Double): CommandRequest {
        val lines = mutableListOf<String>()
        if (c > 0) lines.add("Carbs ${c.toInt()} g")
        if (f > 0) lines.add("Fat ${f.toInt()} g")
        if (p > 0) lines.add("Protein ${p.toInt()} g")
        if (b > 0) lines.add("Bolus ${WatchFormat.insulin(b)} U")
        val at = nowSeconds() + offset * 60
        lines.add(if (offset == 0.0) "Now" else shortTime(at))
        // Same note as the phone's meal screen.
        if (b > 0 && offset != 0.0) lines.add("The meal will be scheduled, but the bolus is enacted immediately.")
        return CommandRequest("Meal", lines, WatchCommand.Action.Meal(c, f, p, b, at), deliversInsulin = b > 0)
    }

    WatchList("Meal") {
        // The phone's Quick-Pick meals, limited to what the phone's Meal settings allow.
        for (pick in remote.quickPickMeals.filter { it.carbs > 0 && it.carbs <= remote.maxCarbs }) {
            val f = if (remote.mealWithFatProtein) pick.fat else 0.0
            val p = if (remote.mealWithFatProtein) pick.protein else 0.0
            val b = if (remote.mealWithBolus && pick.bolus <= remote.maxBolus) pick.bolus else 0.0
            val parts = mutableListOf("${pick.carbs.toInt()} g")
            if (f > 0 || p > 0) parts.add("F ${f.toInt()} P ${p.toInt()}")
            if (b > 0) parts.add("${WatchFormat.insulin(b)} U")
            item { WatchButton(parts.joinToString(" · ")) { navigator.confirm(request(pick.carbs, f, p, b, 0.0)) } }
        }
        item { FieldLabel("Carbs") }
        item { AmountField(carbs, { carbs = it }, "g", 1.0, remote.maxCarbs, format = grams) }
        if (remote.mealWithFatProtein) {
            item { FieldLabel("Fat") }
            item { AmountField(fat, { fat = it }, "g", 1.0, remote.maxFat, format = grams) }
            item { FieldLabel("Protein") }
            item { AmountField(protein, { protein = it }, "g", 1.0, remote.maxProtein, format = grams) }
        }
        if (remote.mealWithBolus) {
            item { FieldLabel("Bolus") }
            item { AmountField(bolus, { bolus = it }, "U", BolusRules.step(remote), remote.maxBolus, sensitivity = CrownSensitivity.LOW, format = WatchFormat::insulin) }
        }
        if (showTime) {
            item { FieldLabel("Time") }
            item {
                AmountField(offsetMinutes, { offsetMinutes = it }, "min", 5.0, 60.0, minimum = -120.0, focusRequester = timeFocus) { m ->
                    val minutes = m.toInt()
                    when {
                        minutes == 0 -> "Now"
                        minutes > 0 -> "+$minutes"
                        else -> "$minutes"
                    }
                }
                LaunchedEffect(focusTime) {
                    if (focusTime) runCatching { timeFocus.requestFocus() }
                    focusTime = false
                }
            }
        } else {
            item {
                WatchButton("Time", icon = Icons.Outlined.AccessTime) {
                    showTime = true
                    focusTime = true
                }
            }
        }
        item {
            val title = if (bolus > 0) "Log ${carbs.toInt()} g + ${WatchFormat.insulin(bolus)} U" else "Log ${carbs.toInt()} g"
            WatchButton(title, enabled = carbs > 0 || fat > 0 || protein > 0, prominent = true) {
                navigator.confirm(request(carbs, fat, protein, bolus, offsetMinutes))
            }
        }
    }
}

@Composable
private fun FieldLabel(text: String) {
    Text(text, fontSize = 12.sp, color = WatchColors.secondary, modifier = Modifier.fillMaxWidth().padding(start = 6.dp))
}

/** Override or temp target presets synced from the phone, with a cancel row while one is active. */
@Composable
fun PresetListScreen(kind: PresetKind, state: WatchState, presets: List<WatchPreset>, navigator: WatchNavigator) {
    val snapshot = state.snapshot
    val activeText = when (kind) {
        PresetKind.OVERRIDE -> snapshot?.override
        PresetKind.TEMP_TARGET -> snapshot?.tempTargetMgdl?.let { WatchFormat.glucose(it, snapshot.unit) }
    }
    val title = if (kind == PresetKind.OVERRIDE) "Overrides" else "Temp Target"
    WatchList(title) {
        if (activeText != null) {
            item { Text("Active", fontSize = 12.sp, color = WatchColors.secondary, modifier = Modifier.fillMaxWidth().padding(start = 6.dp)) }
            item {
                WatchButton(activeText, color = WatchColors.red, icon = Icons.Outlined.Cancel) {
                    navigator.confirm(
                        CommandRequest(
                            title = if (kind == PresetKind.OVERRIDE) "Cancel Override" else "Cancel Temp Target",
                            lines = listOf("Cancel $activeText?"),
                            action = if (kind == PresetKind.OVERRIDE) WatchCommand.Action.CancelOverride else WatchCommand.Action.CancelTempTarget,
                            deliversInsulin = false,
                        ),
                    )
                }
            }
        }
        item { Text("Presets", fontSize = 12.sp, color = WatchColors.secondary, modifier = Modifier.fillMaxWidth().padding(start = 6.dp)) }
        if (presets.isEmpty()) {
            item {
                Text(
                    if (kind == PresetKind.OVERRIDE) "No override presets found." else "No temp target presets. Add them in LoopFollow on the phone.",
                    fontSize = 12.sp,
                    color = WatchColors.secondary,
                    textAlign = TextAlign.Center,
                )
            }
        }
        for (preset in presets) {
            item {
                WatchButton(preset.name, secondary = preset.detail) {
                    navigator.confirm(
                        CommandRequest(
                            title = title,
                            lines = listOf(preset.name, preset.detail),
                            action = if (kind == PresetKind.OVERRIDE) WatchCommand.Action.StartOverride(preset.id) else WatchCommand.Action.StartTempTarget(preset.id),
                            deliversInsulin = false,
                        ),
                    )
                }
            }
        }
    }
}
