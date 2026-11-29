package com.loopandlearn.loopfollow.wear.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.Text
import com.loopandlearn.loopfollow.wear.Haptics
import com.loopandlearn.loopfollow.wear.Rotary
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** How many steps one turn of the crown moves an amount. */
enum class CrownSensitivity(val stepsPerTurn: Int) { LOW(20), MEDIUM(36) }

/**
 * A value edited with the crown or the − and + buttons, in fixed steps between a minimum and a maximum.
 * The crown moves the value only while the field has focus; tapping the value focuses it.
 */
@Composable
fun AmountField(
    value: Double,
    onValueChange: (Double) -> Unit,
    unit: String,
    step: Double,
    maximum: Double,
    minimum: Double = 0.0,
    focusRequester: FocusRequester = remember { FocusRequester() },
    sensitivity: CrownSensitivity = CrownSensitivity.MEDIUM,
    autoFocus: Boolean = false,
    format: (Double) -> String,
) {
    val context = LocalContext.current
    val maxSteps = maxOf(floor((maximum - minimum) / step + 1e-10), 0.0).toInt()
    val steps = ((value - minimum) / step).roundToInt()
    var focused by remember { mutableStateOf(false) }
    var accumulator by remember { mutableDoubleStateOf(0.0) }
    val stepPixels = remember { (Rotary.fullTurnPixels(context) ?: 640f) / sensitivity.stepsPerTurn }
    if (autoFocus) {
        LaunchedEffect(Unit) {
            // The field is in a lazy list; it takes focus once it has been laid out.
            delay(100)
            runCatching { focusRequester.requestFocus() }
        }
    }

    fun setSteps(newSteps: Int) {
        val clamped = newSteps.coerceIn(0, maxSteps)
        if (clamped == steps) return
        onValueChange(((minimum + clamped * step) * 1000).roundToLong() / 1000.0)
        Haptics.tick(context)
    }

    Row(
        Modifier
            .fillMaxWidth()
            .border(1.5.dp, if (focused) WatchColors.green else WatchColors.gray.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
            .onFocusChanged { focused = it.isFocused }
            .onRotaryScrollEvent { event ->
                accumulator += event.verticalScrollPixels
                var moved = 0
                while (abs(accumulator) >= stepPixels) {
                    val direction = if (accumulator > 0) 1 else -1
                    moved += direction
                    accumulator -= stepPixels * direction
                }
                if (moved != 0) setSteps(steps + moved)
                true
            }
            .focusRequester(focusRequester)
            .focusable()
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Nudge(Icons.Filled.Remove, "Less", enabled = steps > 0) {
            setSteps(steps - 1)
            Haptics.click(context)
        }
        Row(
            Modifier.weight(1f).clickable { focusRequester.requestFocus() },
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.Bottom,
        ) {
            Text(format(value), fontSize = 28.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Spacer(Modifier.width(4.dp))
            Text(unit, fontSize = 13.sp, color = WatchColors.secondary, modifier = Modifier.padding(bottom = 4.dp))
        }
        Nudge(Icons.Filled.Add, "More", enabled = steps < maxSteps) {
            setSteps(steps + 1)
            Haptics.click(context)
        }
    }
}

@Composable
private fun Nudge(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(34.dp).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = label, tint = if (enabled) WatchColors.green else WatchColors.gray.copy(alpha = 0.4f), modifier = Modifier.size(18.dp))
    }
}
