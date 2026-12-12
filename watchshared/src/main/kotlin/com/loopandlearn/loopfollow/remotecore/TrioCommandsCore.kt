package com.loopandlearn.loopfollow.remotecore

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.math.BigDecimal
import java.util.UUID

enum class TRCCommandType(val raw: String, val displayName: String) {
    BOLUS("bolus", "Bolus"),
    TEMP_TARGET("temp_target", "Temp Target"),
    CANCEL_TEMP_TARGET("cancel_temp_target", "Cancel Temp Target"),
    MEAL("meal", "Meal"),
    START_OVERRIDE("start_override", "Start Override"),
    CANCEL_OVERRIDE("cancel_override", "Cancel Override"),
    EDIT_MEAL("edit_meal", "Edit Meal"),
    DELETE_MEAL("delete_meal", "Delete Meal"),
    SWITCH_PROFILE("switch_profile", "Switch Profile"),
    SAVE_PROFILE("save_profile", "Save Profile"),
    DELETE_PROFILE("delete_profile", "Delete Profile"),
    SAVE_SCHEDULED_SWITCHES("save_scheduled_switches", "Save Scheduled Switches"),
}

/** Trio Remote Control payloads: the command JSON that is encrypted, and the push that carries it. */
// ANDROID-DEVIATION: No command carries a return_notification block; Android cannot receive APNs, and Trio
// applies every command without it. Results arrive through the Nightscout refresh.
object TrioCommandsCore {
    fun payload(user: String, type: TRCCommandType, timestamp: Double, build: JsonObjectBuilder.() -> Unit = {}): JsonObject = buildJsonObject {
        put("user", user)
        put("command_type", type.raw)
        put("timestamp", timestamp)
        build()
    }

    /** A bolus command with a command id of its own, so Trio enacts it at most once. */
    fun bolusPayload(
        user: String,
        bolusAmount: Double,
        knownThroughID: String?,
        now: Double,
        commandID: String = UUID.randomUUID().toString().uppercase(),
    ): JsonObject = payload(user, TRCCommandType.BOLUS, now) {
        put("bolus_amount", JsonPrimitive(BigDecimal.valueOf(bolusAmount)))
        put("command_id", commandID)
        knownThroughID?.let { put("known_through_id", it) }
    }

    /** A meal command with a command id of its own, so Trio enacts it at most once; null fields are left out. */
    fun mealPayload(
        user: String,
        bolusAmount: Double?,
        carbs: Int?,
        protein: Int?,
        fat: Int?,
        scheduledTime: Double?,
        knownThroughID: String?,
        now: Double,
        commandID: String = UUID.randomUUID().toString().uppercase(),
    ): JsonObject = payload(user, TRCCommandType.MEAL, now) {
        bolusAmount?.let { put("bolus_amount", JsonPrimitive(BigDecimal.valueOf(it))) }
        carbs?.let { put("carbs", it) }
        protein?.let { put("protein", it) }
        fat?.let { put("fat", it) }
        scheduledTime?.let { put("scheduled_time", it) }
        put("command_id", commandID)
        knownThroughID?.let { put("known_through_id", it) }
    }

    /** The push body carrying the encrypted command. */
    fun message(type: TRCCommandType, encrypted: String): String = buildJsonObject {
        put("aps", buildJsonObject {
            put("content-available", 1)
            put("interruption-level", "time-sensitive")
            put("alert", "Remote Command: ${type.displayName}")
        })
        put("encrypted_data", encrypted)
    }.toString()
}
