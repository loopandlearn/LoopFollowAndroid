package com.loopandlearn.loopfollow.wear.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.TrackChanges
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Vaccines
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.CurvedTextStyle
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import androidx.wear.compose.material.TimeTextDefaults
import androidx.wear.compose.material.curvedText
import com.loopandlearn.loopfollow.watch.WatchAlarm
import com.loopandlearn.loopfollow.watch.WatchCommand
import com.loopandlearn.loopfollow.watch.WatchDataSource
import com.loopandlearn.loopfollow.watch.WatchFormat
import com.loopandlearn.loopfollow.watch.WatchRemoteConfig
import com.loopandlearn.loopfollow.watch.WatchState
import com.loopandlearn.loopfollow.watch.WatchUnit
import com.loopandlearn.loopfollow.wear.MainActivity
import com.loopandlearn.loopfollow.wear.WatchCommandSender
import com.loopandlearn.loopfollow.wear.WatchSession
import kotlinx.coroutines.launch

/**
 * Main page: one large BG value with trend and delta, IOB and COB, the running override, a two-hour sparkline,
 * and the remote commands along the bottom.
 */
@Composable
fun GlucosePage(state: WatchState, navigator: WatchNavigator) {
    val now by rememberNow(30_000)
    val ambient by MainActivity.isAmbient.collectAsStateWithLifecycle()
    val reachable by WatchSession.isReachable.collectAsStateWithLifecycle()
    val snapshot = state.snapshot

    Box(Modifier.fillMaxSize()) {
        AgeTimeText(state, now, reachable)
        Column(
            Modifier.fillMaxSize().padding(top = 26.dp, start = 18.dp, end = 18.dp, bottom = if (state.remote != null && !ambient) 4.dp else 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(1.dp, Alignment.CenterVertically),
        ) {
            state.alarm?.let { AlarmBanner(it) }
            Glucose(state, now)
            if (!ambient && snapshot != null) {
                Details(state)
                val active = state.activeOverride(now)
                // The phone's periods end on time; the watch's own fetch only has the snapshot's name.
                val name = if (state.overrides == null) snapshot.override else active?.name
                if (name != null) OverrideLine(name, active?.percent)
                Sparkline(state, now, Modifier.fillMaxWidth(0.8f).weight(1f, fill = false).height(36.dp))
            }
            val remote = state.remote
            if (!ambient && remote != null) RemoteToolbar(state, remote, reachable, navigator)
        }
    }
}

/** The clock along the top edge, with the age of the reading and a marker while the watch fetches on its own or cannot reach the phone. */
@Composable
private fun AgeTimeText(state: WatchState, now: Double, reachable: Boolean) {
    val snapshot = state.snapshot
    val marker = when {
        state.source == WatchDataSource.WATCH -> "⌚"
        !reachable -> "⚠"
        else -> null
    }
    val markerColor = if (state.source == WatchDataSource.WATCH) WatchColors.blue else WatchColors.orange
    TimeText(
        startCurvedContent = {
            if (snapshot != null) {
                val stale = WatchFormat.isStale(snapshot.updatedAt, now)
                curvedText(
                    WatchFormat.minutesAgo(snapshot.updatedAt, now),
                    style = CurvedTextStyle(color = if (stale) WatchColors.red else WatchColors.secondary, fontSize = 13.sp),
                )
            }
            if (marker != null) {
                curvedText(" $marker", style = CurvedTextStyle(color = markerColor, fontSize = 13.sp))
            }
        },
        timeTextStyle = TimeTextDefaults.timeTextStyle(fontSize = 13.sp),
    )
}

@Composable
private fun Glucose(state: WatchState, now: Double) {
    val snapshot = state.snapshot
    if (snapshot == null) {
        Text("No BG data", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = WatchColors.secondary)
        return
    }
    val stale = WatchFormat.isStale(snapshot.updatedAt, now)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        // The arrow hangs off the number's trailing edge so the digits, and the delta under them, stay centered.
        Box(contentAlignment = Alignment.Center) {
            Text(
                WatchFormat.glucose(snapshot.glucose, snapshot.unit),
                fontSize = 50.sp,
                fontWeight = FontWeight.Black,
                color = WatchColors.bg(snapshot.glucose, state.lowMgdl, state.highMgdl, snapshot.unit, state.colorBGText),
                textDecoration = if (stale) TextDecoration.LineThrough else null,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 30.dp),
            )
            Text(
                WatchFormat.trendArrow(snapshot.trend),
                fontSize = 24.sp,
                fontWeight = FontWeight.Black,
                maxLines = 1,
                modifier = Modifier.align(Alignment.CenterEnd),
            )
        }
        Text(WatchFormat.delta(snapshot.delta, snapshot.unit), fontSize = 16.sp, color = WatchColors.secondary, modifier = Modifier.padding(top = 0.dp))
    }
}

@Composable
private fun Details(state: WatchState) {
    val snapshot = state.snapshot ?: return
    if (snapshot.isNotLooping) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Warning, contentDescription = null, tint = WatchColors.red, modifier = Modifier.size(13.dp))
            Spacer(Modifier.width(3.dp))
            Text("Not looping", fontSize = 12.sp, color = WatchColors.red)
        }
    } else if (snapshot.iob != null || snapshot.cob != null) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            snapshot.iob?.let { IconValue(Icons.Outlined.Vaccines, WatchFormat.iob(it)) }
            snapshot.cob?.let { IconValue(Icons.Outlined.Restaurant, WatchFormat.cob(it)) }
        }
    }
}

@Composable
fun IconValue(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, color: Color = WatchColors.secondary, fontSize: Int = 12) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size((fontSize + 1).dp))
        Spacer(Modifier.width(2.dp))
        Text(text, fontSize = fontSize.sp, color = color, maxLines = 1)
    }
}

/** An override's name and insulin needs, in the green of the overrides button and chart band. */
@Composable
fun OverrideLine(name: String, percent: Int?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.Tune, contentDescription = null, tint = WatchColors.green, modifier = Modifier.size(12.dp))
        Spacer(Modifier.width(3.dp))
        Text(
            name + (percent?.let { "  ·  $it %" } ?: ""),
            fontSize = 12.sp,
            color = WatchColors.green,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Overrides, meal or bolus, and temp target. */
@Composable
private fun RemoteToolbar(state: WatchState, remote: WatchRemoteConfig, reachable: Boolean, navigator: WatchNavigator) {
    val canSend = WatchCommandSender.canSendCommands(reachable)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        ToolbarButton(Icons.Outlined.Tune, "Overrides", if (state.snapshot?.override != null) WatchColors.green else null, canSend) {
            navigator.push(WatchRoute.OVERRIDES)
        }
        ToolbarButton(Icons.Filled.Add, "Meal or bolus", WatchColors.blue, canSend, prominent = true) {
            navigator.push(WatchRoute.TREATMENTS)
        }
        if (remote.kind == WatchRemoteConfig.Kind.TRIO) {
            ToolbarButton(Icons.Outlined.TrackChanges, "Temp Target", if (state.snapshot?.tempTargetMgdl != null) WatchColors.green else null, canSend) {
                navigator.push(WatchRoute.TEMP_TARGETS)
            }
        } else {
            // Holds the trailing slot so + stays centered.
            Spacer(Modifier.size(ButtonDefaults.ExtraSmallButtonSize))
        }
    }
}

@Composable
private fun ToolbarButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color?,
    enabled: Boolean,
    prominent: Boolean = false,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        colors = if (prominent) {
            ButtonDefaults.primaryButtonColors(backgroundColor = tint ?: WatchColors.blue, contentColor = Color.White)
        } else {
            ButtonDefaults.secondaryButtonColors(contentColor = tint ?: WatchColors.primary)
        },
        modifier = Modifier.size(ButtonDefaults.ExtraSmallButtonSize),
    ) {
        Icon(icon, contentDescription = label, modifier = Modifier.size(18.dp))
    }
}

/** The last two hours in range colors, without axes, scaled to the readings and the range lines. */
@Composable
fun Sparkline(state: WatchState, now: Double, modifier: Modifier = Modifier) {
    val start = now - 2 * 3600
    val readings = state.readings.filter { it.t >= start }
    val values = readings.map { it.v }
    val bottom = minOf(values.minOrNull() ?: state.lowMgdl, state.lowMgdl) - 10
    val top = maxOf(values.maxOrNull() ?: state.highMgdl, state.highMgdl) + 10
    Canvas(modifier) {
        fun x(t: Double) = ((t - start) / (now - start)).toFloat() * size.width
        fun y(v: Double) = (1 - ((v - bottom) / (top - bottom))).toFloat() * size.height
        val dash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()))
        drawLine(WatchColors.yellow.copy(alpha = 0.5f), Offset(0f, y(state.highMgdl)), Offset(size.width, y(state.highMgdl)), 1.dp.toPx(), pathEffect = dash)
        drawLine(WatchColors.red.copy(alpha = 0.5f), Offset(0f, y(state.lowMgdl)), Offset(size.width, y(state.lowMgdl)), 1.dp.toPx(), pathEffect = dash)
        for (r in readings) {
            drawCircle(WatchColors.bg(r.v, state.lowMgdl, state.highMgdl, state.snapshot?.unit ?: WatchUnit.MGDL), radius = 1.6.dp.toPx(), center = Offset(x(r.t), y(r.v)))
        }
    }
}

/** Shown while an alarm is sounding on the phone. */
@Composable
private fun AlarmBanner(alarm: WatchAlarm) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    Button(
        onClick = {
            scope.launch {
                sending = true
                val reply = WatchCommandSender.send(context, WatchCommand.Action.SnoozeAlarm)
                sending = false
                error = if (reply.success) null else reply.message
            }
        },
        enabled = !sending,
        colors = ButtonDefaults.primaryButtonColors(backgroundColor = WatchColors.red, contentColor = Color.White),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().height(40.dp),
    ) {
        Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Notifications, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Column(Modifier.weight(1f)) {
                Text(alarm.name, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (sending) "Snoozing…" else "Tap to snooze", fontSize = 10.sp, modifier = Modifier.alpha(0.8f))
            }
        }
    }
    MessageDialog(title = "Snooze failed", message = error, onDismiss = { error = null })
}
