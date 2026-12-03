package com.loopandlearn.loopfollow.remotecore

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.math.BigDecimal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class LoopAPNSPayload(
    val type: Type,
    val carbsAmount: Double? = null,
    val absorptionTime: Double? = null,
    val foodType: String? = null,
    val bolusAmount: Double? = null,
    /** Epoch seconds. */
    val consumedDate: Double? = null,
    val otp: String,
) {
    enum class Type { CARBS, BOLUS }
}

private fun f1(value: Double) = String.format(Locale.US, "%.1f", value)
private fun f2(value: Double) = String.format(Locale.US, "%.2f", value)
private fun number(value: Double) = JsonPrimitive(BigDecimal.valueOf(value))

private fun nowSeconds() = System.currentTimeMillis() / 1000.0

/** Loop remote command payloads for bolus, carbs and overrides, matching Nightscout's loop.js format. */
// ANDROID-DEVIATION: No payload carries encrypted_return_notification or return_notification; Android cannot receive
// APNs, and Loop applies every command without it. Results arrive through the Nightscout refresh.
object LoopCommandsCore {
    /** How long Loop may accept a bolus or carb command after it is sent, in seconds. */
    const val TREATMENT_COMMAND_LIFETIME = 12 * 60.0

    /** Fields every Loop remote command carries; [lifetime] in seconds. */
    fun commandHeader(otp: String, alert: String, now: Double, lifetime: Double = 5 * 60.0): MutableMap<String, JsonElement> = linkedMapOf(
        "otp" to JsonPrimitive(otp),
        "remote-address" to JsonPrimitive("LoopFollow"),
        "notes" to JsonPrimitive("Sent via LoopFollow APNS"),
        "entered-by" to JsonPrimitive("LoopFollow"),
        "sent-at" to JsonPrimitive(formatDateForAPNS(now)),
        "expiration" to JsonPrimitive(formatDateForAPNS(now + lifetime)),
        "alert" to JsonPrimitive(alert),
    )

    /** [knownThroughID] is the newest Nightscout treatment `_id` the sender had seen; Loop rejects the command when newer insulin or carbs exist. */
    fun carbsCommandPayload(payload: LoopAPNSPayload, knownThroughID: String? = null, now: Double = nowSeconds()): MutableMap<String, JsonElement> {
        val carbsAmount = payload.carbsAmount ?: 0.0
        val absorptionTime = payload.absorptionTime ?: 3.0
        val fields = commandHeader(
            payload.otp,
            "Remote Carbs Entry: ${f1(carbsAmount)} grams\nAbsorption Time: ${f1(absorptionTime)} hours",
            now,
            TREATMENT_COMMAND_LIFETIME,
        )
        fields["carbs-entry"] = number(carbsAmount)
        fields["absorption-time"] = number(absorptionTime)
        fields["start-time"] = JsonPrimitive(formatDateForAPNS(payload.consumedDate ?: now))
        knownThroughID?.let { fields["known-through-id"] = JsonPrimitive(it) }
        return fields
    }

    fun bolusCommandPayload(payload: LoopAPNSPayload, knownThroughID: String? = null, now: Double = nowSeconds()): MutableMap<String, JsonElement> {
        val bolusAmount = payload.bolusAmount ?: 0.0
        val fields = commandHeader(payload.otp, "Remote Bolus Entry: ${f2(bolusAmount)} U", now, TREATMENT_COMMAND_LIFETIME)
        fields["bolus-entry"] = number(bolusAmount)
        knownThroughID?.let { fields["known-through-id"] = JsonPrimitive(it) }
        return fields
    }

    /** Override commands need no one-time code. [duration] in seconds; 0 is indefinite. */
    fun overridePayload(presetName: String, duration: Double?, now: Double = nowSeconds()): MutableMap<String, JsonElement> {
        var alertText = "$presetName Temporary Override"
        if (duration != null && duration > 0) {
            val hours = (duration / 3600).toInt()
            val minutes = ((duration % 3600) / 60).toInt()
            alertText += if (hours > 0) " (${hours}h ${minutes}m)" else " (${minutes}m)"
        }
        val payload = overrideHeader(alertText, now)
        payload["override-name"] = JsonPrimitive(presetName)
        if (duration != null) payload["override-duration-minutes"] = JsonPrimitive((duration / 60).toInt())
        return payload
    }

    fun cancelOverridePayload(now: Double = nowSeconds()): MutableMap<String, JsonElement> {
        val payload = overrideHeader("Cancel Temporary Override", now)
        payload["cancel-temporary-override"] = JsonPrimitive("true")
        return payload
    }

    private fun overrideHeader(alert: String, now: Double): MutableMap<String, JsonElement> = linkedMapOf(
        "remote-address" to JsonPrimitive("LoopFollow"),
        "entered-by" to JsonPrimitive("LoopFollow"),
        "sent-at" to JsonPrimitive(formatDateForAPNS(now)),
        "expiration" to JsonPrimitive(formatDateForAPNS(now + 5 * 60)),
        "alert" to JsonPrimitive(alert),
    )

    /** Wraps command fields in the push payload Loop expects (matching @parse/node-apn). */
    fun apnsBody(payload: Map<String, JsonElement>): String = buildJsonObject {
        put("aps", buildJsonObject {
            put("alert", (payload["alert"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: "")
            put("content-available", 1)
            put("interruption-level", "time-sensitive")
        })
        for ((key, value) in payload) {
            if (key != "alert" && key != "content-available" && key != "interruption-level") put(key, value)
        }
    }.toString()

    /** ISO 8601 in UTC with milliseconds, like "2022-12-24T21:34:02.090Z". */
    fun formatDateForAPNS(seconds: Double): String {
        val f = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        return f.format(Date((seconds * 1000).toLong()))
    }
}
