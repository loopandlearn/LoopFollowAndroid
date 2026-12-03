package com.loopandlearn.loopfollow.wear.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.Text
import com.loopandlearn.loopfollow.watch.WatchCommand
import com.loopandlearn.loopfollow.watch.WatchDataSource
import com.loopandlearn.loopfollow.watch.WatchState
import com.loopandlearn.loopfollow.wear.Rotary
import com.loopandlearn.loopfollow.wear.WatchCommandSender
import com.loopandlearn.loopfollow.wear.nowSeconds
import kotlinx.coroutines.launch
import java.util.Calendar
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Snoozes all alarms ahead of time, as the phone's Snoozer does with "Snooze all":
 * shows whether alarms are snoozed and for how long, and opens the snooze choices.
 *
 * Modeled on Magnus Reintz's (t1dude) alarm snooze page for Trio's watch app
 * (nightscout/Trio: "Add alarm snooze page to watch app", "Address watch snooze
 * review feedback"): the bell in a circle with the minutes left, the snooze end
 * below it, and a list with End Snooze and the durations.
 */
@Composable
fun SnoozePage(state: WatchState, navigator: WatchNavigator) {
    // Measured from the current time on every tick (nightscout/Trio#1381).
    val now by rememberNow(15_000)
    val until = state.snoozeAllUntil?.takeIf { it > now }
    val minutesLeft = until?.let { SnoozeFormat.minutesLeft(it, now) } ?: 0

    Column(
        Modifier
            .fillMaxSize()
            .clickable(role = Role.Button, onClickLabel = "Opens snooze options") { navigator.push(WatchRoute.SNOOZE) }
            .semantics(mergeDescendants = true) {
                contentDescription = "Alarms"
                stateDescription = if (until == null) "active" else "snoozed, $minutesLeft minutes remaining"
            }
            .padding(horizontal = 18.dp, vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
    ) {
        Text("Snooze", fontSize = 13.sp, color = WatchColors.secondary)
        val tint = if (until == null) WatchColors.primary else WatchColors.secondary
        Box(
            Modifier.size(80.dp).border(2.dp, WatchColors.primary.copy(alpha = 0.4f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(if (until == null) Icons.Filled.Notifications else Icons.Filled.NotificationsOff, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
                if (until != null) {
                    Text(SnoozeFormat.remaining(minutesLeft), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = tint)
                }
            }
        }
        Text(until?.let { "Snoozed until ${shortTime(it)}" } ?: "Alarms active", fontSize = 13.sp, color = WatchColors.secondary, textAlign = TextAlign.Center)
        if (state.source == WatchDataSource.WATCH) {
            Text("Snoozing needs the phone", fontSize = 11.sp, color = WatchColors.orange, textAlign = TextAlign.Center)
        }
    }
}

/** Sends a snooze to the phone, which applies it and sends the new state back, so the page shows what the phone actually set. */
private class SnoozeSender {
    var sending by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
}

@Composable
private fun rememberSnoozeSender(navigator: WatchNavigator): Pair<SnoozeSender, (Double?) -> Unit> {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sender = remember { SnoozeSender() }
    return sender to { until ->
        scope.launch {
            sender.sending = true
            val reply = WatchCommandSender.send(context, WatchCommand.Action.SnoozeAll(until))
            sender.sending = false
            if (reply.success) navigator.popToRoot() else sender.error = reply.message
        }
    }
}

/** End Snooze while snoozed, then the snooze durations and a chosen end time. */
@Composable
fun SnoozeOptionsScreen(state: WatchState, navigator: WatchNavigator) {
    val now by rememberNow(15_000)
    val snoozedUntil = state.snoozeAllUntil
    val isSnoozed = (snoozedUntil ?: 0.0) > now
    val (sender, send) = rememberSnoozeSender(navigator)
    val enabled = !sender.sending

    WatchList(if (sender.sending) "Sending…" else "Snooze All") {
        if (isSnoozed) {
            item {
                EndSnoozeChip(
                    label = "End Snooze",
                    enabled = enabled,
                    onClick = { send(null) },
                )
            }
            // Like the phone's "+ 30m".
            item { WatchButton("+ 30 minutes", enabled = enabled) { send((snoozedUntil ?: nowSeconds()) + 30 * 60) } }
        }
        for ((label, minutes) in SNOOZE_DURATIONS) {
            item { WatchButton(label, enabled = enabled) { send(nowSeconds() + minutes * 60) } }
        }
        item { WatchButton("Until a time…", enabled = enabled) { navigator.push(WatchRoute.SNOOZE_UNTIL) } }
    }
    MessageDialog(title = "Snooze failed", message = sender.error, onDismiss = { sender.error = null })
}

private val SNOOZE_DURATIONS = listOf("30 minutes" to 30, "1 hour" to 60, "2 hours" to 120, "4 hours" to 240)

/** The red End Snooze row. */
@Composable
private fun EndSnoozeChip(label: String, enabled: Boolean, onClick: () -> Unit) {
    androidx.wear.compose.material.Chip(
        onClick = onClick,
        enabled = enabled,
        label = { Text(label, color = Color.White) },
        icon = { Icon(Icons.Filled.NotificationsActive, contentDescription = null, tint = Color.White, modifier = Modifier.size(androidx.wear.compose.material.ChipDefaults.SmallIconSize)) },
        colors = androidx.wear.compose.material.ChipDefaults.primaryChipColors(backgroundColor = WatchColors.red, contentColor = Color.White),
        modifier = Modifier.fillMaxWidth(),
    )
}

/**
 * Snoozes until a time set with the crown (or − and +), in quarter hours: like the
 * phone's snooze date and time, so 07:00 set in the evening means tomorrow morning. Turning
 * on past midnight goes on into the next day, up to 24 hours ahead.
 */
@Composable
fun SnoozeUntilTimeScreen(state: WatchState, navigator: WatchNavigator) {
    val context = LocalContext.current
    val now by rememberNow(15_000)
    // The quarter hour the choices count from: now, rounded up.
    val base = rememberSaveable { SnoozeFormat.roundedUpToQuarter(nowSeconds()) }
    // Minutes after base, in steps of 15: a running snooze's end, or an hour from now.
    var minutes by rememberSaveable {
        val start = state.snoozeAllUntil?.takeIf { it > nowSeconds() }?.let { (it - base) / 60 } ?: 60.0
        mutableStateOf(((start / 15).roundToInt() * 15.0).coerceIn(SnoozeFormat.MINIMUM_MINUTES, SnoozeFormat.MAXIMUM_MINUTES))
    }
    val hasCrown = remember { Rotary.hasRotaryInput(context) }
    val (sender, send) = rememberSnoozeSender(navigator)
    val end = base + minutes * 60

    WatchList("Until") {
        item {
            AmountField(
                value = minutes,
                onValueChange = { minutes = it },
                unit = "",
                step = 15.0,
                minimum = SnoozeFormat.MINIMUM_MINUTES,
                maximum = SnoozeFormat.MAXIMUM_MINUTES,
                autoFocus = true,
                format = { shortTime(base + it * 60) },
            )
        }
        item {
            Text(SnoozeFormat.describe(end, now), fontSize = 13.sp, color = WatchColors.secondary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        }
        // ANDROID-DEVIATION: the crown hint shows only on watches with a rotary input; without one the time is set with − and +.
        if (hasCrown) {
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Sync, contentDescription = null, tint = WatchColors.secondary, modifier = Modifier.size(12.dp))
                    Spacer(Modifier.width(3.dp))
                    Text("Turn to change", fontSize = 11.sp, color = WatchColors.secondary)
                }
            }
        }
        item { WatchButton(if (sender.sending) "Sending…" else "Snooze", enabled = !sender.sending, prominent = true) { send(end) } }
    }
    MessageDialog(title = "Snooze failed", message = sender.error, onDismiss = { sender.error = null })
}

object SnoozeFormat {
    const val MINIMUM_MINUTES = 15.0
    const val MAXIMUM_MINUTES = 24.0 * 60 - 15

    fun minutesLeft(until: Double, now: Double): Int = maxOf(ceil((until - now) / 60).toInt(), 0)

    /** "45 m" below an hour, "2 h 05" above. */
    fun remaining(minutes: Int): String =
        if (minutes < 60) "$minutes m" else String.format(java.util.Locale.ROOT, "%d h %02d", minutes / 60, minutes % 60)

    /** "Today 23:30 · in 1 h 15" or "Tomorrow 07:00 · in 8 h 30". */
    fun describe(end: Double, now: Double): String {
        val day = if (sameDay(end, now)) "Today" else "Tomorrow"
        return "$day ${shortTime(end)} · in ${remaining(minutesLeft(end, now))}"
    }

    fun roundedUpToQuarter(seconds: Double): Double {
        val quarter = 15 * 60.0
        return ceil(seconds / quarter) * quarter
    }

    private fun sameDay(a: Double, b: Double): Boolean {
        val ca = Calendar.getInstance().apply { timeInMillis = (a * 1000).toLong() }
        val cb = Calendar.getInstance().apply { timeInMillis = (b * 1000).toLong() }
        return ca.get(Calendar.YEAR) == cb.get(Calendar.YEAR) && ca.get(Calendar.DAY_OF_YEAR) == cb.get(Calendar.DAY_OF_YEAR)
    }
}
