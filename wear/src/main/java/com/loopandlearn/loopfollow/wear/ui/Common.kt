package com.loopandlearn.loopfollow.wear.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.dialog.Alert
import androidx.wear.compose.material.dialog.Dialog
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.loopandlearn.loopfollow.wear.nowSeconds
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date

/** The current time, updated every [periodMillis] and whenever the screen resumes. */
@Composable
fun rememberNow(periodMillis: Long): State<Double> {
    val now = remember { mutableDoubleStateOf(nowSeconds()) }
    // delay() counts uptime, which stops while the watch sleeps.
    LifecycleResumeEffect(Unit) {
        now.doubleValue = nowSeconds()
        onPauseOrDispose { }
    }
    LaunchedEffect(periodMillis) {
        while (true) {
            now.doubleValue = nowSeconds()
            delay(periodMillis)
        }
    }
    return now
}

fun shortTime(seconds: Double): String =
    DateFormat.getTimeInstance(DateFormat.SHORT).format(Date((seconds * 1000).toLong()))

/** A message with an OK button, shown while [message] is not null. */
@Composable
fun MessageDialog(title: String, message: String?, onDismiss: () -> Unit) {
    Dialog(showDialog = message != null, onDismissRequest = onDismiss) {
        Alert(
            title = { Text(title, textAlign = TextAlign.Center) },
            message = { Text(message ?: "", textAlign = TextAlign.Center) },
        ) {
            item {
                Chip(
                    onClick = onDismiss,
                    label = { Text("OK") },
                    colors = ChipDefaults.secondaryChipColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/** A message with one or more choices and, unless [cancelLabel] is null, a Cancel button. Every choice also closes it. */
@Composable
fun ChoiceDialog(
    show: Boolean,
    title: String,
    message: String,
    choices: List<Pair<String, () -> Unit>>,
    cancelLabel: String? = "Cancel",
    onDismiss: () -> Unit,
) {
    Dialog(showDialog = show, onDismissRequest = onDismiss) {
        Alert(
            title = { Text(title, textAlign = TextAlign.Center) },
            message = { Text(message, textAlign = TextAlign.Center) },
        ) {
            for ((label, action) in choices) {
                item {
                    Chip(
                        onClick = {
                            onDismiss()
                            action()
                        },
                        label = { Text(label) },
                        colors = ChipDefaults.primaryChipColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            if (cancelLabel != null) {
                item {
                    Chip(
                        onClick = onDismiss,
                        label = { Text(cancelLabel) },
                        colors = ChipDefaults.secondaryChipColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}
