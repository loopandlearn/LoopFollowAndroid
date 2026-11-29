package com.loopandlearn.loopfollow.wear.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.rememberActiveFocusRequester
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.Text
import com.loopandlearn.loopfollow.watch.WatchFormat
import com.loopandlearn.loopfollow.wear.Haptics
import com.loopandlearn.loopfollow.wear.Rotary
import com.loopandlearn.loopfollow.wear.WatchAuth
import com.loopandlearn.loopfollow.wear.WatchCommandSender
import com.loopandlearn.loopfollow.wear.WatchSession
import com.loopandlearn.loopfollow.wear.nowSeconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private sealed class Phase {
    data object Confirm : Phase()
    data object Sending : Phase()
    data class Done(val success: Boolean, val message: String) : Phase()
}

// ANDROID-DEVIATION: insulin needs a full crown turn on an unlocked watch with a screen lock (Wear OS locks it off the
// wrist), or the screen-lock prompt on a watch without a rotary input; iOS uses wrist-detection authentication.
/**
 * Final step for every command: shows what will be sent, asks for confirmation and shows the phone's reply.
 * Insulin needs a full turn of the crown on an unlocked watch with a screen lock; a watch without a crown asks
 * for its screen lock instead. A bolus taken from the recommendation says so, and is checked against the latest
 * one the watch has before sending.
 */
@Composable
fun CommandConfirmScreen(initial: CommandRequest, navigator: WatchNavigator) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by WatchSession.state.collectAsStateWithLifecycle()
    val now by rememberNow(10_000)
    // Replaced when the user switches to a lowered recommendation.
    var request by remember { mutableStateOf(initial) }
    var phase by remember { mutableStateOf<Phase>(Phase.Confirm) }
    var progress by remember { mutableFloatStateOf(0f) }
    var lastCrownChange by remember { mutableDoubleStateOf(0.0) }
    var lower by remember { mutableStateOf<BolusRecommendation?>(null) }
    // Set the moment the user confirms, so a crown event or tap arriving before the send starts cannot confirm twice.
    var confirmed by remember { mutableStateOf(false) }
    var turnDirection by remember { mutableFloatStateOf(0f) }
    val fullTurn = remember { Rotary.fullTurnPixels(context) }

    BackHandler(enabled = phase != Phase.Confirm) {}
    LaunchedEffect(Unit) { if (request.recommendation != null) WatchSession.requestState() }

    /** Shows "Sending" at once; the send itself runs to completion in [WatchCommandSender] even if this screen goes away. */
    fun send() {
        phase = Phase.Sending
        val action = request.action
        scope.launch {
            val reply = WatchCommandSender.send(context, action)
            phase = Phase.Done(reply.success, reply.message)
            if (reply.success) Haptics.success(context) else Haptics.failure(context)
            if (reply.success) {
                delay(3000)
                navigator.popToRoot()
            }
        }
    }

    fun fail(message: String) {
        progress = 0f
        phase = Phase.Done(false, message)
        Haptics.failure(context)
    }

    val credential = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) send() else fail("Authentication failed.")
    }

    fun promptCredential() {
        val intent = WatchAuth.credentialIntent(context)
        if (intent == null) fail(WatchAuth.NO_LOCK) else credential.launch(intent)
    }

    /**
     * A watch known to be on the wrist and unlocked sends right after the crown turn; otherwise the screen-lock
     * prompt confirms that the wearer is the one sending.
     */
    fun authenticateAndSend() {
        if (fullTurn == null) {
            promptCredential()
            return
        }
        when (val outcome = WatchAuth.checkUnlocked(context)) {
            is WatchAuth.Outcome.Failure -> fail(outcome.message)
            WatchAuth.Outcome.Success -> scope.launch {
                if (WatchAuth.isOnWrist(context) == true) send() else promptCredential()
            }
        }
    }

    /** Stops before sending when a newer loop cycle lowered the recommendation this amount came from. */
    fun checkRecommendationThenSend() {
        val basis = request.recommendation
        if (basis != null) {
            val latest = state?.remote?.let { BolusRules.latest(context, it) }
            if (latest != null && latest.at > basis.at && latest.units < basis.units) {
                progress = 0f
                confirmed = false
                lower = latest
                Haptics.notification(context)
                return
            }
        }
        authenticateAndSend()
    }

    WatchList(request.title) {
        when (val p = phase) {
            Phase.Confirm -> {
                for (line in request.lines) {
                    item { Text(line, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center) }
                }
                request.recommendation?.let { rec ->
                    item {
                        val age = now - rec.at
                        IconValue(
                            Icons.Outlined.AutoFixHigh,
                            "Recommended, ${(age / 60).toInt()} min ago",
                            if (age >= BolusRules.RECOMMENDATION_WARN_AGE) WatchColors.red else WatchColors.secondary,
                        )
                    }
                }
                if (request.deliversInsulin && fullTurn != null) {
                    item {
                        CrownConfirm(progress, fullTurn) { delta ->
                            if (phase != Phase.Confirm || confirmed) return@CrownConfirm
                            // The first movement sets the direction; turning back takes progress away.
                            if (progress == 0f && delta != 0f) turnDirection = if (delta > 0) 1f else -1f
                            progress = (progress + delta * turnDirection).coerceIn(0f, 1f)
                            lastCrownChange = nowSeconds()
                            if (progress >= 1f) {
                                confirmed = true
                                Haptics.success(context)
                                checkRecommendationThenSend()
                            }
                        }
                    }
                } else if (request.deliversInsulin) {
                    item { Text("Your screen lock confirms the insulin.", fontSize = 12.sp, color = WatchColors.secondary, textAlign = TextAlign.Center) }
                    item {
                        WatchButton("Send", enabled = !confirmed, prominent = true) {
                            confirmed = true
                            checkRecommendationThenSend()
                        }
                    }
                } else {
                    item {
                        WatchButton("Send", enabled = !confirmed, prominent = true) {
                            confirmed = true
                            send()
                        }
                    }
                }
            }
            Phase.Sending -> {
                item { CircularProgressIndicator(Modifier.size(28.dp)) }
                item { Text("Sending…", color = WatchColors.secondary) }
            }
            is Phase.Done -> if (p.success) {
                item { Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = null, tint = WatchColors.blue, modifier = Modifier.size(30.dp)) }
                item { Text("Sent", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
                item { Text(p.message, fontSize = 12.sp, color = WatchColors.secondary, textAlign = TextAlign.Center) }
            } else {
                item { Icon(Icons.Outlined.Cancel, contentDescription = null, tint = WatchColors.red, modifier = Modifier.size(30.dp)) }
                item { Text(p.message, fontSize = 13.sp, textAlign = TextAlign.Center) }
                item { WatchButton("OK") { navigator.pop() } }
            }
        }
    }

    // Partial turns reset after a pause, so a bump of the crown never adds up to a confirmation.
    LaunchedEffect(lastCrownChange) {
        if (lastCrownChange == 0.0) return@LaunchedEffect
        delay(3000)
        if (phase == Phase.Confirm && progress < 1f) progress = 0f
    }

    val lowered = lower
    val choices = buildList<Pair<String, () -> Unit>> {
        if (lowered != null && lowered.units > 0) {
            // A new amount needs its own confirmation.
            add("Change to ${WatchFormat.insulin(lowered.units)} U" to { request = BolusRules.request(lowered.units, lowered) })
        }
        add("Send Anyway" to {
            confirmed = true
            authenticateAndSend()
        })
    }
    ChoiceDialog(
        show = lowered != null,
        title = "Recommendation Lowered",
        message = "The recommendation is now ${WatchFormat.insulin(lowered?.units ?: 0.0)} U, down from ${WatchFormat.insulin(request.recommendation?.units ?: 0.0)} U. New treatments may have occurred.",
        choices = choices,
        onDismiss = { lower = null },
    )
}

/** A ring that fills as the crown turns; a full turn confirms. */
@Composable
private fun CrownConfirm(progress: Float, fullTurn: Float, onTurn: (Float) -> Unit) {
    val focus = rememberActiveFocusRequester()
    Box(
        Modifier
            .onRotaryScrollEvent { event ->
                onTurn(event.verticalScrollPixels / fullTurn)
                true
            }
            .focusRequester(focus)
            .focusable(),
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.foundation.layout.Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(56.dp)) {
                    val stroke = 6.dp.toPx()
                    val inset = stroke / 2
                    val arcSize = Size(size.width - stroke, size.height - stroke)
                    drawArc(WatchColors.gray.copy(alpha = 0.3f), 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
                    drawArc(WatchColors.blue, -90f, 360f * progress, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
                }
                Icon(Icons.Outlined.Sync, contentDescription = null, modifier = Modifier.size(22.dp))
            }
            Text("Turn the crown to confirm", fontSize = 12.sp, color = WatchColors.secondary, textAlign = TextAlign.Center)
        }
    }
}
