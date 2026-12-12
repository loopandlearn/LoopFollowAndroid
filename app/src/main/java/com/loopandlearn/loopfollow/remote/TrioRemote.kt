package com.loopandlearn.loopfollow.remote

import com.loopandlearn.loopfollow.helpers.LogManager
import com.loopandlearn.loopfollow.helpers.nowSeconds
import com.loopandlearn.loopfollow.remotecore.TrioCommandsCore
import com.loopandlearn.loopfollow.storage.Storage
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID

typealias TRCCommandType = com.loopandlearn.loopfollow.remotecore.TRCCommandType

/**
 * Sends Trio Remote Control commands: an encrypted payload in an APNs push to
 * the Trio phone, signed with the APNs key of Trio's team.
 */
object TrioRemote {
    private fun payload(type: TRCCommandType, build: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit = {}): JsonObject =
        TrioCommandsCore.payload(Storage.user.value, type, nowSeconds(), build)

    suspend fun startOverride(name: String) = send(TRCCommandType.START_OVERRIDE, payload(TRCCommandType.START_OVERRIDE) { put("overrideName", name) }, RemoteCommandRefresh.Change.Override)

    suspend fun cancelOverride() = send(TRCCommandType.CANCEL_OVERRIDE, payload(TRCCommandType.CANCEL_OVERRIDE), RemoteCommandRefresh.Change.Override)

    suspend fun bolus(units: Double, origin: RemoteCommandOrigin) = send(
        TRCCommandType.BOLUS,
        TrioCommandsCore.bolusPayload(Storage.user.value, units, origin.knownThroughID(), nowSeconds()),
        RemoteCommandRefresh.Change.Bolus(units),
    )

    /** [targetMgdl] in mg/dL, [durationMinutes] in minutes. */
    suspend fun tempTarget(targetMgdl: Double, durationMinutes: Double) = send(
        TRCCommandType.TEMP_TARGET,
        payload(TRCCommandType.TEMP_TARGET) {
            put("target", targetMgdl.toInt())
            put("duration", durationMinutes.toInt())
        },
        RemoteCommandRefresh.Change.TempTarget,
    )

    suspend fun cancelTempTarget() = send(TRCCommandType.CANCEL_TEMP_TARGET, payload(TRCCommandType.CANCEL_TEMP_TARGET), RemoteCommandRefresh.Change.TempTarget)

    /** Grams of zero are left out; at least one nutrient must be above zero. */
    suspend fun meal(carbs: Double, protein: Double, fat: Double, bolusUnits: Double, scheduledTime: Double?, origin: RemoteCommandOrigin): String? {
        val c = carbs.takeIf { it > 0 }?.toInt()
        val p = protein.takeIf { it > 0 }?.toInt()
        val f = fat.takeIf { it > 0 }?.toInt()
        if (c == null && p == null && f == null) return "No nutrient data provided. At least one of carbs, fat, or protein must be greater than 0."
        return send(
            TRCCommandType.MEAL,
            TrioCommandsCore.mealPayload(
                user = Storage.user.value,
                bolusAmount = bolusUnits.takeIf { it > 0 },
                carbs = c,
                protein = p,
                fat = f,
                scheduledTime = scheduledTime,
                knownThroughID = origin.knownThroughID(),
                now = nowSeconds(),
            ),
            RemoteCommandRefresh.Change.Meal((c ?: 0).toDouble(), bolusUnits),
        )
    }

    /** Deletes the Trio meal [mealID] (Trio's meal UUID), including the fat/protein entries Trio created from it. */
    suspend fun deleteMeal(mealID: String): String? {
        val commandID = UUID.randomUUID().toString().uppercase()
        return send(
            TRCCommandType.DELETE_MEAL,
            payload(TRCCommandType.DELETE_MEAL) {
                put("command_id", commandID)
                put("meal_id", mealID)
            },
            RemoteCommandRefresh.Change.CarbEntry,
            collapseID = commandID,
        ).also { logMealCommand(it, commandID, mealID) }
    }

    /** Replaces the Trio meal [mealID] with these values; [scheduledTime] in epoch seconds. */
    suspend fun editMeal(mealID: String, carbs: Int, fat: Int, protein: Int, scheduledTime: Double): String? {
        if (!(carbs >= 0 && fat >= 0 && protein >= 0 && (carbs > 0 || fat > 0 || protein > 0))) {
            return "No nutrient data provided. At least one of carbs, fat, or protein must be greater than 0."
        }
        val commandID = UUID.randomUUID().toString().uppercase()
        return send(
            TRCCommandType.EDIT_MEAL,
            payload(TRCCommandType.EDIT_MEAL) {
                put("carbs", carbs)
                put("protein", protein)
                put("fat", fat)
                put("scheduled_time", scheduledTime)
                put("command_id", commandID)
                put("meal_id", mealID)
            },
            RemoteCommandRefresh.Change.CarbEntry,
            collapseID = commandID,
        ).also { logMealCommand(it, commandID, mealID) }
    }

    /**
     * Sends a profile command with its own command id as collapse id. [tooLargeMessage] explains a push over the
     * APNs size limit; such a push is never sent.
     */
    suspend fun profileCommand(
        type: TRCCommandType,
        change: RemoteCommandRefresh.Change,
        tooLargeMessage: ((Int) -> String)?,
        build: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit,
    ): String? {
        val commandID = UUID.randomUUID().toString().uppercase()
        val payload = payload(type) {
            put("command_id", commandID)
            build()
        }
        return send(type, payload, change, collapseID = commandID, tooLargeMessage = tooLargeMessage)
    }

    /** The size of the push a profile command would send, or null when it can not be built (no shared secret). */
    fun profileCommandPushSize(type: TRCCommandType, build: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit): Int? {
        val sharedSecret = Storage.sharedSecret.value
        if (sharedSecret.isEmpty()) return null
        val payload = payload(type) {
            put("command_id", UUID.randomUUID().toString().uppercase())
            build()
        }
        return runCatching { message(type, SecureMessenger(sharedSecret).encrypt(payload.toString())).toByteArray(Charsets.UTF_8).size }.getOrNull()
    }

    private fun message(type: TRCCommandType, encrypted: String): String = TrioCommandsCore.message(type, encrypted)

    private fun logMealCommand(error: String?, commandID: String, mealID: String) {
        if (error == null) LogManager.log(LogManager.Category.APNS, "Meal command sent command_id=$commandID meal_id=$mealID")
    }

    private fun validateCredentials(keyId: String, teamId: String, apnsKey: String): List<String> {
        val errors = mutableListOf<String>()
        val pattern = Regex("^[A-Z0-9]{10}$")
        if (!pattern.matches(keyId)) errors.add("APNS Key ID ($keyId) must be 10 uppercase alphanumeric characters.")
        if (!pattern.matches(teamId)) errors.add("Team ID ($teamId) must be 10 uppercase alphanumeric characters.")
        if (!apnsKey.contains("-----BEGIN PRIVATE KEY-----") || !apnsKey.contains("-----END PRIVATE KEY-----")) {
            errors.add("APNS Key must be a valid PEM-formatted private key.")
        } else {
            val lines = apnsKey.split("\n")
            val start = lines.indexOf("-----BEGIN PRIVATE KEY-----")
            val end = lines.indexOf("-----END PRIVATE KEY-----")
            if (start < 0 || end <= start) {
                errors.add("APNS Key has invalid formatting.")
            } else if (runCatching { android.util.Base64.decode(lines.subList(start + 1, end).joinToString(""), android.util.Base64.DEFAULT) }.isFailure) {
                errors.add("APNS Key contains invalid Base64 key data.")
            }
        }
        return errors
    }

    /** Returns null when APNs accepted the push, else the error to show. */
    private suspend fun send(
        type: TRCCommandType,
        payload: JsonObject,
        change: RemoteCommandRefresh.Change,
        collapseID: String = type.raw,
        tooLargeMessage: ((Int) -> String)? = null,
    ): String? {
        val deviceToken = Storage.deviceToken.value
        val sharedSecret = Storage.sharedSecret.value
        val user = Storage.user.value
        val bundleId = Storage.bundleId.value
        val apnsKey = Storage.remoteApnsKey.value
        val keyId = Storage.remoteKeyId.value
        val teamId = Storage.teamId.value ?: ""

        val missing = RemoteSetupMessage.missing(
            app = "Trio",
            apnsKey = apnsKey.isNotEmpty() && keyId.isNotEmpty(),
            teamId = teamId.isNotEmpty(),
            device = deviceToken.isNotEmpty() && bundleId.isNotEmpty(),
            other = buildList {
                if (sharedSecret.isEmpty()) add("Shared Secret in Remote Settings")
                if (user.isEmpty()) add("User in Remote Settings")
            },
        )
        if (missing != null) return missing.also { LogManager.log(LogManager.Category.APNS, it) }
        val errors = validateCredentials(keyId, teamId, apnsKey)
        if (errors.isNotEmpty()) {
            return "Credential validation failed: ${errors.joinToString(", ")}".also { LogManager.log(LogManager.Category.APNS, it) }
        }

        val encrypted = try {
            SecureMessenger(sharedSecret).encrypt(payload.toString())
        } catch (e: Exception) {
            return "Failed to encode or encrypt push message: ${e.message}".also { LogManager.log(LogManager.Category.APNS, it) }
        }
        val body = message(type, encrypted)
        val size = body.toByteArray(Charsets.UTF_8).size
        if (tooLargeMessage != null && size > APNSDelivery.MAX_PAYLOAD_BYTES) {
            LogManager.log(LogManager.Category.APNS, "Command not sent: $size bytes")
            return tooLargeMessage(size)
        }
        return uninterruptedSend {
            val error = APNSDelivery.send(
                body, deviceToken, bundleId, Storage.productionEnvironment.value,
                keyId, teamId, apnsKey, expiration = "600", collapseID = collapseID,
            )
            if (error == null) RemoteCommandRefresh.commandSent(change)
            error
        }
    }
}
