package com.loopandlearn.loopfollow.watch

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.UUID

/**
 * A request from the watch. The phone validates it against its own settings and guardrails
 * and sends it with the same code path as its Remote screens.
 */
@Serializable
data class WatchCommand(
    val id: String = UUID.randomUUID().toString(),
    /** Unix epoch seconds. */
    val createdAt: Double = System.currentTimeMillis() / 1000.0,
    val action: Action,
) {
    @Serializable
    sealed class Action {
        @Serializable @SerialName("bolus")
        data class Bolus(val units: Double) : Action()

        /** Loop sends carbs only; Trio may add fat, protein and a bolus in the same command. */
        @Serializable @SerialName("meal")
        data class Meal(val carbs: Double, val fat: Double, val protein: Double, val bolus: Double, val consumedAt: Double) : Action()

        @Serializable @SerialName("startOverride")
        data class StartOverride(val presetID: String) : Action()

        @Serializable @SerialName("cancelOverride")
        data object CancelOverride : Action()

        @Serializable @SerialName("startTempTarget")
        data class StartTempTarget(val presetID: String) : Action()

        @Serializable @SerialName("cancelTempTarget")
        data object CancelTempTarget : Action()

        @Serializable @SerialName("snoozeAlarm")
        data object SnoozeAlarm : Action()

        /** Snoozes all alarms until [until] (Unix epoch seconds), as the phone's "Snooze all" does; null ends the snooze. */
        @Serializable @SerialName("snoozeAll")
        data class SnoozeAll(val until: Double?) : Action()

        /** Short name for logs. */
        val name: String
            get() = when (this) {
                is Bolus -> "bolus"
                is Meal -> "meal"
                is StartOverride -> "startOverride"
                CancelOverride -> "cancelOverride"
                is StartTempTarget -> "startTempTarget"
                CancelTempTarget -> "cancelTempTarget"
                SnoozeAlarm -> "snoozeAlarm"
                is SnoozeAll -> "snoozeAll"
            }

        /** Whether the command can deliver insulin. */
        val deliversInsulin: Boolean
            get() = when (this) {
                is Bolus -> true
                is Meal -> bolus > 0
                else -> false
            }
    }

    fun encoded(): ByteArray = WatchJson.encodeToString(serializer(), this).encodeToByteArray()

    companion object {
        /** The phone ignores commands older than this, so a delayed delivery is never acted on. */
        const val MAX_AGE_SECONDS = 60.0

        fun decode(bytes: ByteArray): WatchCommand? =
            runCatching { WatchJson.decodeFromString(serializer(), bytes.decodeToString()) }.getOrNull()
    }
}

@Serializable
data class WatchCommandReply(val success: Boolean, val message: String) {
    fun encoded(): ByteArray = WatchJson.encodeToString(serializer(), this).encodeToByteArray()

    companion object {
        fun decode(bytes: ByteArray): WatchCommandReply? =
            runCatching { WatchJson.decodeFromString(serializer(), bytes.decodeToString()) }.getOrNull()
    }
}

/** Data Layer paths and capabilities shared by the phone and the watch. */
object WatchPaths {
    /** Data item holding the latest [WatchState]. */
    const val STATE = "/loopfollow/state"

    /** Watch → phone request; the reply is the current [WatchState]. */
    const val REQUEST_STATE = "/loopfollow/request-state"

    /** Watch → phone request carrying a [WatchCommand]; the reply is a [WatchCommandReply]. */
    const val COMMAND = "/loopfollow/command"

    /** Watch → phone request for the credentials; the reply carries them. */
    const val REQUEST_CREDENTIALS = "/loopfollow/request-credentials"

    /** Phone → watch message carrying the credentials. */
    const val CREDENTIALS = "/loopfollow/credentials"

    /** Declared by the phone app, so the watch finds the phone running LoopFollow. */
    const val PHONE_CAPABILITY = "loopfollow_phone"

    /** Declared by the watch app, so the phone knows a watch with LoopFollow is paired. */
    const val WATCH_CAPABILITY = "loopfollow_watch"
}
