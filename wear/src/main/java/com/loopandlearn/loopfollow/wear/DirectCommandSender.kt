package com.loopandlearn.loopfollow.wear

import android.content.Context
import com.loopandlearn.loopfollow.remotecore.ApnsDelivery
import com.loopandlearn.loopfollow.remotecore.LoopAPNSPayload
import com.loopandlearn.loopfollow.remotecore.LoopCommandsCore
import com.loopandlearn.loopfollow.remotecore.SecureMessenger
import com.loopandlearn.loopfollow.remotecore.TOTPGenerator
import com.loopandlearn.loopfollow.remotecore.TRCCommandType
import com.loopandlearn.loopfollow.remotecore.TrioCommandsCore
import com.loopandlearn.loopfollow.watch.WatchCommand
import com.loopandlearn.loopfollow.watch.WatchCommandReply
import com.loopandlearn.loopfollow.watch.WatchCommandValidator
import com.loopandlearn.loopfollow.watch.WatchCredentials
import com.loopandlearn.loopfollow.watch.WatchRemoteConfig
import com.loopandlearn.loopfollow.watch.limits
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import java.math.BigDecimal
import java.util.Calendar
import java.util.concurrent.TimeUnit

/** Sends a command from the watch straight to Loop or Trio when the phone is out of reach, with the credentials and guardrails the phone last sent. */
object DirectCommandSender {
    /** At least this long between two insulin commands sent from the watch. */
    private const val INSULIN_INTERVAL_SECONDS = 60.0

    private const val LAST_INSULIN_KEY = "directLastInsulinAt"
    private const val LAST_LOOP_OTP_KEY = "directLastLoopOTP"
    /** ApnsDelivery's message when the request failed in transit, so APNs may or may not have accepted it. */
    private const val UNKNOWN_OUTCOME_PREFIX = "Failed to send push notification"
    private const val OTP_UNAVAILABLE = "No unused one-time code right now. Wait for the next code (up to 30 seconds) and try again."

    private val client = OkHttpClient.Builder().callTimeout(30, TimeUnit.SECONDS).build()

    private fun prefs(context: Context) = context.getSharedPreferences("watch", Context.MODE_PRIVATE)

    suspend fun send(context: Context, requested: WatchCommand.Action, credentials: WatchCredentials, config: WatchRemoteConfig): WatchCommandReply {
        val remote = credentials.remote
        if (remote == null || remote.kind != config.kind) {
            return WatchCommandReply(false, "Phone not reachable, and commands from the watch alone are not set up. Open LoopFollow on the phone once.")
        }
        val action = when (val result = WatchCommandValidator.validate(requested, remote.kind, config.limits)) {
            is WatchCommandValidator.Result.Failure -> return WatchCommandReply(false, result.message)
            is WatchCommandValidator.Result.Success -> result.action
        }
        val lastInsulin = prefs(context).getString(LAST_INSULIN_KEY, null)?.toDoubleOrNull()
        if (action.deliversInsulin && lastInsulin != null && nowSeconds() - lastInsulin < INSULIN_INTERVAL_SECONDS) {
            return WatchCommandReply(false, "Insulin was sent from the watch less than a minute ago. Check Loop or Trio before sending more.")
        }

        // ANDROID-DEVIATION: the block starts before the push and stays when its outcome is unknown, since such a push
        // may still deliver the insulin; iOS starts it after a successful push.
        if (action.deliversInsulin) prefs(context).edit().putString(LAST_INSULIN_KEY, nowSeconds().toString()).commit()
        val error = when (remote.kind) {
            WatchRemoteConfig.Kind.TRIO -> sendTrio(action, remote, config)
            WatchRemoteConfig.Kind.LOOP -> sendLoop(context, action, remote, config)
        }
        WatchLog.log("Direct command ${action.name} finished: success=${error == null} ${error ?: ""}")
        if (error != null) {
            // Only a request that never reached APNs, or one APNs answered with an error, is known not to have gone out.
            if (action.deliversInsulin && !error.startsWith(UNKNOWN_OUTCOME_PREFIX)) {
                prefs(context).edit().apply { if (lastInsulin != null) putString(LAST_INSULIN_KEY, lastInsulin.toString()) else remove(LAST_INSULIN_KEY) }.commit()
            }
            return WatchCommandReply(false, error)
        }
        return WatchCommandReply(true, "Sent from the watch without the phone. Check Loop or Trio for the result.")
    }

    /** Null when sent, else the error to show. */
    private suspend fun sendTrio(action: WatchCommand.Action, remote: WatchCredentials.Remote, config: WatchRemoteConfig): String? {
        val type: TRCCommandType
        val payload = when (action) {
            is WatchCommand.Action.Bolus -> {
                type = TRCCommandType.BOLUS
                TrioCommandsCore.payload(remote.user, type, nowSeconds()) { put("bolus_amount", JsonPrimitive(BigDecimal.valueOf(action.units))) }
            }
            is WatchCommand.Action.Meal -> {
                type = TRCCommandType.MEAL
                TrioCommandsCore.payload(remote.user, type, nowSeconds()) {
                    if (action.bolus > 0) put("bolus_amount", JsonPrimitive(BigDecimal.valueOf(action.bolus)))
                    if (action.carbs > 0) put("carbs", action.carbs.toInt())
                    if (action.protein > 0) put("protein", action.protein.toInt())
                    if (action.fat > 0) put("fat", action.fat.toInt())
                    WatchCommandValidator.trioScheduledTime(action.consumedAt)?.let { put("scheduled_time", usingCurrentSeconds(it)) }
                }
            }
            is WatchCommand.Action.StartOverride -> {
                type = TRCCommandType.START_OVERRIDE
                TrioCommandsCore.payload(remote.user, type, nowSeconds()) { put("overrideName", action.presetID) }
            }
            WatchCommand.Action.CancelOverride -> {
                type = TRCCommandType.CANCEL_OVERRIDE
                TrioCommandsCore.payload(remote.user, type, nowSeconds())
            }
            is WatchCommand.Action.StartTempTarget -> {
                val preset = config.tempTargetPresets.firstOrNull { it.id == action.presetID }
                val target = preset?.targetMgdl ?: return "The temp target preset was not found."
                type = TRCCommandType.TEMP_TARGET
                TrioCommandsCore.payload(remote.user, type, nowSeconds()) {
                    put("target", target.toInt())
                    put("duration", (preset.durationSeconds / 60).toInt())
                }
            }
            WatchCommand.Action.CancelTempTarget -> {
                type = TRCCommandType.CANCEL_TEMP_TARGET
                TrioCommandsCore.payload(remote.user, type, nowSeconds())
            }
            WatchCommand.Action.SnoozeAlarm, is WatchCommand.Action.SnoozeAll -> return "Snoozing needs the phone."
        }
        val encrypted = runCatching { SecureMessenger(remote.sharedSecret).encrypt(payload.toString()) }
            .getOrElse { return "Failed to encode or encrypt push message: ${it.message}" }
        return deliver(TrioCommandsCore.message(type, encrypted), remote, expiration = "600", collapseID = type.raw)
    }

    /** Null when sent, else the error to show. */
    private suspend fun sendLoop(context: Context, action: WatchCommand.Action, remote: WatchCredentials.Remote, config: WatchRemoteConfig): String? {
        var usedOTP: String? = null
        val payload = when (action) {
            is WatchCommand.Action.Bolus -> {
                val otp = loopOTP(context, remote) ?: return OTP_UNAVAILABLE
                usedOTP = otp
                LoopCommandsCore.bolusCommandPayload(LoopAPNSPayload(LoopAPNSPayload.Type.BOLUS, bolusAmount = action.units, otp = otp))
            }
            is WatchCommand.Action.Meal -> {
                val otp = loopOTP(context, remote) ?: return OTP_UNAVAILABLE
                usedOTP = otp
                LoopCommandsCore.carbsCommandPayload(
                    LoopAPNSPayload(
                        LoopAPNSPayload.Type.CARBS,
                        carbsAmount = action.carbs,
                        absorptionTime = WatchCommandValidator.LOOP_ABSORPTION_HOURS,
                        consumedDate = usingCurrentSeconds(action.consumedAt),
                        otp = otp,
                    ),
                )
            }
            is WatchCommand.Action.StartOverride -> {
                val preset = config.overridePresets.firstOrNull { it.id == action.presetID } ?: return "The override preset was not found."
                LoopCommandsCore.overridePayload(action.presetID, if (preset.durationSeconds > 0) preset.durationSeconds else null)
            }
            WatchCommand.Action.CancelOverride -> LoopCommandsCore.cancelOverridePayload()
            else -> return "This command is not available for Loop."
        }
        val error = deliver(LoopCommandsCore.apnsBody(payload), remote)
        if (error == null && usedOTP != null) prefs(context).edit().putString(LAST_LOOP_OTP_KEY, usedOTP).apply()
        return error
    }

    /** The current one-time code, unless the watch already used it: Loop rejects a code it has seen. */
    private fun loopOTP(context: Context, remote: WatchCredentials.Remote): String? {
        val otp = TOTPGenerator.extractOTPFromURL(remote.loopQRCodeURL) ?: return null
        return if (otp == prefs(context).getString(LAST_LOOP_OTP_KEY, null)) null else otp
    }

    private suspend fun deliver(body: String, remote: WatchCredentials.Remote, expiration: String? = null, collapseID: String? = null): String? =
        ApnsDelivery.send(
            client = client,
            baseURL = DebugApns.baseURL() ?: if (remote.production) "https://api.push.apple.com" else "https://api.sandbox.push.apple.com",
            body = body,
            deviceToken = remote.deviceToken,
            topic = remote.bundleID,
            keyId = remote.keyID,
            teamId = remote.teamID,
            apnsKey = remote.apnsKey,
            expiration = expiration,
            collapseID = collapseID,
            log = { WatchLog.log("[APNS] $it") },
        )

    /** The same minute as [seconds], with the current second and millisecond, so Nightscout never sees two entries at the same instant. */
    private fun usingCurrentSeconds(seconds: Double): Double {
        val now = Calendar.getInstance()
        val c = Calendar.getInstance().apply { timeInMillis = (seconds * 1000).toLong() }
        c.set(Calendar.SECOND, now.get(Calendar.SECOND))
        c.set(Calendar.MILLISECOND, now.get(Calendar.MILLISECOND))
        return c.timeInMillis / 1000.0
    }
}
