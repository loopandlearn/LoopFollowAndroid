package com.loopandlearn.loopfollow.watch

import com.loopandlearn.loopfollow.alarm.AlarmManager
import com.loopandlearn.loopfollow.alarm.AlarmSound
import com.loopandlearn.loopfollow.engine.ProfileManager
import com.loopandlearn.loopfollow.helpers.DateTimeUtils
import com.loopandlearn.loopfollow.helpers.LogManager
import com.loopandlearn.loopfollow.helpers.nowSeconds
import com.loopandlearn.loopfollow.remote.BolusSteps
import com.loopandlearn.loopfollow.remote.QuickPickBoluses
import com.loopandlearn.loopfollow.remote.QuickPickMeals
import com.loopandlearn.loopfollow.remote.RemoteCommandMessage
import com.loopandlearn.loopfollow.remote.RemoteCommandOrigin
import com.loopandlearn.loopfollow.remote.TempTargetPresets
import com.loopandlearn.loopfollow.remote.TrioRemote
import com.loopandlearn.loopfollow.remote.loop.LoopAPNSPayload
import com.loopandlearn.loopfollow.remote.loop.LoopAPNSService
import com.loopandlearn.loopfollow.remote.loop.TOTPGenerator
import com.loopandlearn.loopfollow.remote.loop.TOTPService
import com.loopandlearn.loopfollow.remote.loop.dateUsingCurrentSeconds
import com.loopandlearn.loopfollow.remote.uninterruptedSend
import com.loopandlearn.loopfollow.storage.Observable
import com.loopandlearn.loopfollow.storage.Storage
import kotlin.math.abs

/** Executes commands from the watch with the same checks and send paths as the phone's Remote screens. Runs on the main thread. */
object WatchCommandHandler {
    private val handledIDs = ArrayDeque<String>()

    /** The guardrails from the phone's Remote settings. */
    fun limits() = WatchCommandValidator.Limits(
        maxBolus = Storage.maxBolus.value,
        bolusIncrement = BolusSteps.step,
        maxCarbs = Storage.maxCarbs.value,
        maxFat = Storage.maxFat.value,
        maxProtein = Storage.maxProtein.value,
        mealWithBolus = Storage.mealWithBolus.value,
        mealWithFatProtein = Storage.mealWithFatProtein.value,
    )

    private fun log(message: String) = LogManager.log(LogManager.Category.APNS, message)

    suspend fun handle(command: WatchCommand): WatchCommandReply {
        fun finish(success: Boolean, message: String): WatchCommandReply {
            log("Watch command ${command.action.name} finished: success=$success $message")
            return WatchCommandReply(success, message)
        }

        if (command.id in handledIDs) return finish(false, "This command was already handled.")
        handledIDs.addLast(command.id)
        if (handledIDs.size > 50) handledIDs.removeFirst()

        if (abs(nowSeconds() - command.createdAt) > WatchCommand.MAX_AGE_SECONDS) {
            return finish(false, "The command arrived too late and was not sent. Try again.")
        }
        log("Watch command received: ${command.action.name}")

        if (command.action == WatchCommand.Action.SnoozeAlarm) {
            if (Observable.currentAlarm.value == null) return finish(false, "No alarm is active.")
            AlarmManager.performSnooze()
            return finish(true, "Alarm snoozed.")
        }

        // Snoozing ahead needs no remote control: it changes LoopFollow's own alarms, like the
        // Snoozer's "Snooze all".
        (command.action as? WatchCommand.Action.SnoozeAll)?.let { action ->
            val until = action.until
            if (until != null) {
                val now = nowSeconds()
                if (until <= now || until > now + 24 * 3600) return finish(false, "Choose a snooze of up to 24 hours.")
                // As on the phone: an alarm sounding now is snoozed as well.
                if (Observable.currentAlarm.value != null || AlarmSound.isPlaying) AlarmManager.performSnooze()
                Storage.alarmConfiguration.value = Storage.alarmConfiguration.value.copy(snoozeUntil = until)
                return finish(true, "All alarms snoozed until ${DateTimeUtils.shortTime(until)}.")
            }
            Storage.alarmConfiguration.value = Storage.alarmConfiguration.value.copy(snoozeUntil = null)
            return finish(true, "Snooze ended. Alarms are active.")
        }

        if (!Storage.watchRemoteCommands.value) return finish(false, "Commands from the watch are turned off in LoopFollow's Remote settings.")
        val kind = WatchRemoteConfigBuilder.remoteKind() ?: return finish(false, "Remote control is not set up in LoopFollow.")

        return when (val result = WatchCommandValidator.validate(command.action, kind, limits())) {
            is WatchCommandValidator.Result.Failure -> finish(false, result.message)
            is WatchCommandValidator.Result.Success -> {
                val error = uninterruptedSend {
                    when (kind) {
                        WatchRemoteConfig.Kind.LOOP -> sendLoop(result.action)
                        WatchRemoteConfig.Kind.TRIO -> sendTrio(result.action)
                    }
                }
                if (error == null) finish(true, RemoteCommandMessage.SENT) else finish(false, error)
            }
        }
    }

    private const val LOOP_SETUP_INCOMPLETE = "Loop APNS setup is incomplete. Configure it in LoopFollow's Remote settings."

    /** Mirrors the one-time code checks in the phone's Loop bolus and carbs screens; returns the code or the error. */
    private fun loopOTP(): Pair<String?, String?> {
        val url = Storage.loopAPNSQrCodeURL.value
        val otp = TOTPGenerator.extractOTPFromURL(url) ?: return null to "Invalid QR code URL. Re-scan the QR code in LoopFollow's Remote settings."
        if (TOTPService.isTOTPBlocked(url)) {
            return null to "The current one-time code was already used. Wait for the next code (up to 30 seconds) and try again."
        }
        return otp to null
    }

    /** Null when the command was sent, else the error to show. */
    private suspend fun sendLoop(action: WatchCommand.Action): String? = when (action) {
        is WatchCommand.Action.Bolus -> {
            if (!LoopAPNSService.validateSetup()) {
                LOOP_SETUP_INCOMPLETE
            } else {
                val (otp, otpError) = loopOTP()
                if (otp == null) {
                    otpError
                } else {
                    LoopAPNSService.sendBolusViaAPNS(LoopAPNSPayload(LoopAPNSPayload.Type.BOLUS, bolusAmount = action.units, otp = otp), RemoteCommandOrigin.Watch).also {
                        if (it == null) {
                            TOTPService.markTOTPAsUsed(Storage.loopAPNSQrCodeURL.value)
                            QuickPickBoluses.record(action.units)
                        }
                    }
                }
            }
        }
        is WatchCommand.Action.Meal -> {
            if (!LoopAPNSService.validateSetup()) {
                LOOP_SETUP_INCOMPLETE
            } else {
                val (otp, otpError) = loopOTP()
                if (otp == null) {
                    otpError
                } else {
                    val payload = LoopAPNSPayload(
                        LoopAPNSPayload.Type.CARBS,
                        carbsAmount = action.carbs,
                        absorptionTime = WatchCommandValidator.LOOP_ABSORPTION_HOURS,
                        consumedDate = dateUsingCurrentSeconds(action.consumedAt),
                        otp = otp,
                    )
                    LoopAPNSService.sendCarbsViaAPNS(payload, RemoteCommandOrigin.Watch).also {
                        if (it == null) {
                            TOTPService.markTOTPAsUsed(Storage.loopAPNSQrCodeURL.value)
                            QuickPickMeals.record(action.carbs, 0.0, 0.0, 0.0)
                        }
                    }
                }
            }
        }
        is WatchCommand.Action.StartOverride -> {
            val preset = ProfileManager.loopOverrides.firstOrNull { it.name == action.presetID }
            if (preset == null) {
                "The override preset was not found."
            } else {
                val duration = (preset.duration ?: 0).toDouble()
                LoopAPNSService.sendOverrideNotification(preset.name, if (duration > 0) duration else null)
            }
        }
        WatchCommand.Action.CancelOverride -> LoopAPNSService.sendCancelOverrideNotification()
        else -> "This command is not available for Loop."
    }

    /** Null when the command was sent, else the error to show. */
    private suspend fun sendTrio(action: WatchCommand.Action): String? = when (action) {
        is WatchCommand.Action.Bolus -> TrioRemote.bolus(action.units, RemoteCommandOrigin.Watch).also {
            if (it == null) QuickPickBoluses.record(action.units)
        }
        is WatchCommand.Action.Meal -> TrioRemote.meal(
            carbs = action.carbs,
            protein = action.protein,
            fat = action.fat,
            bolusUnits = action.bolus,
            scheduledTime = WatchCommandValidator.trioScheduledTime(action.consumedAt)?.let(::dateUsingCurrentSeconds),
            origin = RemoteCommandOrigin.Watch,
        ).also {
            if (it == null && action.carbs > 0) QuickPickMeals.record(action.carbs, action.fat, action.protein, action.bolus)
        }
        is WatchCommand.Action.StartOverride -> {
            if (ProfileManager.trioOverrides.none { it.name == action.presetID }) {
                "The override preset was not found."
            } else {
                TrioRemote.startOverride(action.presetID)
            }
        }
        WatchCommand.Action.CancelOverride -> TrioRemote.cancelOverride()
        is WatchCommand.Action.StartTempTarget -> {
            val preset = TempTargetPresets.presets.value.firstOrNull { it.id == action.presetID }
            if (preset == null) "The temp target preset was not found." else TrioRemote.tempTarget(preset.targetValue, preset.durationValue)
        }
        WatchCommand.Action.CancelTempTarget -> TrioRemote.cancelTempTarget()
        WatchCommand.Action.SnoozeAlarm, is WatchCommand.Action.SnoozeAll -> "Unknown request."
    }
}
