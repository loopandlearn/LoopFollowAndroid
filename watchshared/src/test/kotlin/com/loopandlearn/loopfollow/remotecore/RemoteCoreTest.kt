package com.loopandlearn.loopfollow.remotecore

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class RemoteCoreTest {
    private val rfcSecret = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"

    @Test
    fun totpMatchesRfc6238Vectors() {
        assertEquals("287082", TOTPGenerator.generateTOTP(rfcSecret, 59_000L))
        assertEquals("081804", TOTPGenerator.generateTOTP(rfcSecret, 1_111_111_109_000L))
        assertEquals("005924", TOTPGenerator.generateTOTP(rfcSecret, 1_234_567_890_000L))
    }

    @Test
    fun extractsOtpFromUrls() {
        val now = 1_234_567_890_000L
        assertEquals("005924", TOTPGenerator.extractOTPFromURL("otpauth://totp/Loop?secret=$rfcSecret&issuer=Loop", now))
        assertEquals("123456", TOTPGenerator.extractOTPFromURL("https://example.com/path?otp=123456"))
        assertEquals("005924", TOTPGenerator.extractOTPFromURL("otpauth://totp/Jo's iPhone?secret=$rfcSecret&issuer=Loop", now))
        assertEquals("005924", TOTPGenerator.extractOTPFromURL("otpauth://totp/Loop|Jo {1}?secret=$rfcSecret&issuer=Loop", now))
        assertNull(TOTPGenerator.extractOTPFromURL(""))
        assertNull(TOTPGenerator.extractOTPFromURL("mailto:someone"))
        assertNull(TOTPGenerator.extractOTPFromURL("https://example.com/path"))
    }

    @Test
    fun secureMessengerRoundTrips() {
        val secret = "shared-secret"
        val encrypted = SecureMessenger(secret).encrypt("""{"a":1}""")
        val bytes = Base64.getDecoder().decode(encrypted)
        val key = SecretKeySpec(MessageDigest.getInstance("SHA-256").digest(secret.toByteArray()), "AES")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
        assertEquals("""{"a":1}""", String(cipher.doFinal(bytes.copyOfRange(12, bytes.size))))
    }

    @Test
    fun jwtVerifiesWithPublicKey() {
        val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val pem = "-----BEGIN PRIVATE KEY-----\n" + Base64.getMimeEncoder().encodeToString(pair.private.encoded) + "\n-----END PRIVATE KEY-----"
        val jwt = ApnsJwt.getOrGenerate("ABCDEFGHIJ", "TEAM${System.nanoTime() % 1000000}", pem)!!
        val parts = jwt.split(".")
        assertEquals(3, parts.size)
        val raw = Base64.getUrlDecoder().decode(parts[2])
        assertEquals(64, raw.size)
        fun derInt(b: ByteArray): ByteArray = BigInteger(1, b).toByteArray().let { byteArrayOf(0x02, it.size.toByte()) + it }
        val body = derInt(raw.copyOfRange(0, 32)) + derInt(raw.copyOfRange(32, 64))
        val der = byteArrayOf(0x30, body.size.toByte()) + body
        val verifier = Signature.getInstance("SHA256withECDSA")
        verifier.initVerify(pair.public)
        verifier.update("${parts[0]}.${parts[1]}".toByteArray())
        assertTrue(verifier.verify(der))
    }

    @Test
    fun loopPayloadsMatchExpectedJson() {
        val now = 1700000000.0
        assertEquals(
            """{"aps":{"alert":"Remote Bolus Entry: 1.25 U","content-available":1,"interruption-level":"time-sensitive"},"otp":"123456","remote-address":"LoopFollow","notes":"Sent via LoopFollow APNS","entered-by":"LoopFollow","sent-at":"2023-11-14T22:13:20.000Z","expiration":"2023-11-14T22:25:20.000Z","bolus-entry":1.25}""",
            LoopCommandsCore.apnsBody(LoopCommandsCore.bolusCommandPayload(LoopAPNSPayload(LoopAPNSPayload.Type.BOLUS, bolusAmount = 1.25, otp = "123456"), now = now)),
        )
        assertEquals(
            """{"aps":{"alert":"Remote Carbs Entry: 20.0 grams\nAbsorption Time: 3.0 hours","content-available":1,"interruption-level":"time-sensitive"},"otp":"654321","remote-address":"LoopFollow","notes":"Sent via LoopFollow APNS","entered-by":"LoopFollow","sent-at":"2023-11-14T22:13:20.000Z","expiration":"2023-11-14T22:25:20.000Z","carbs-entry":20.0,"absorption-time":3.0,"start-time":"2023-11-14T22:03:20.000Z"}""",
            LoopCommandsCore.apnsBody(LoopCommandsCore.carbsCommandPayload(LoopAPNSPayload(LoopAPNSPayload.Type.CARBS, carbsAmount = 20.0, absorptionTime = 3.0, consumedDate = now - 600, otp = "654321"), now = now)),
        )
        assertEquals(
            """{"aps":{"alert":"Exercise Temporary Override (1h 30m)","content-available":1,"interruption-level":"time-sensitive"},"remote-address":"LoopFollow","entered-by":"LoopFollow","sent-at":"2023-11-14T22:13:20.000Z","expiration":"2023-11-14T22:18:20.000Z","override-name":"Exercise","override-duration-minutes":90}""",
            LoopCommandsCore.apnsBody(LoopCommandsCore.overridePayload("Exercise", 5400.0, now)),
        )
        assertEquals(
            """{"aps":{"alert":"Cancel Temporary Override","content-available":1,"interruption-level":"time-sensitive"},"remote-address":"LoopFollow","entered-by":"LoopFollow","sent-at":"2023-11-14T22:13:20.000Z","expiration":"2023-11-14T22:18:20.000Z","cancel-temporary-override":"true"}""",
            LoopCommandsCore.apnsBody(LoopCommandsCore.cancelOverridePayload(now)),
        )
    }

    @Test
    fun loopBolusAndCarbsCarryTheKnownThroughIDWhenSet() {
        val marker = "6566a3c0a1b2c3d4e5f60718"
        val now = 1700000000.0
        val bolus = LoopCommandsCore.bolusCommandPayload(LoopAPNSPayload(LoopAPNSPayload.Type.BOLUS, bolusAmount = 1.0, otp = "123456"), marker, now)
        val carbs = LoopCommandsCore.carbsCommandPayload(LoopAPNSPayload(LoopAPNSPayload.Type.CARBS, carbsAmount = 20.0, otp = "123456"), marker, now)
        assertEquals(JsonPrimitive(marker), bolus["known-through-id"])
        assertEquals(JsonPrimitive(marker), carbs["known-through-id"])
        assertEquals(JsonPrimitive(marker), Json.parseToJsonElement(LoopCommandsCore.apnsBody(bolus)).jsonObject["known-through-id"])

        val unknown = LoopCommandsCore.bolusCommandPayload(LoopAPNSPayload(LoopAPNSPayload.Type.BOLUS, bolusAmount = 1.0, otp = "123456"), null, now)
        assertFalse(unknown.containsKey("known-through-id"))
    }

    @Test
    fun trioKnownThroughIDIsSentWhenSetAndOmittedWhenNull() {
        val marker = "6566a3c0a1b2c3d4e5f60718"
        val bolus = TrioCommandsCore.bolusPayload("u", 1.0, marker, 0.0)
        val meal = TrioCommandsCore.mealPayload("u", null, 10, null, null, null, marker, 0.0)
        val unknown = TrioCommandsCore.bolusPayload("u", 1.0, null, 0.0)
        assertEquals(JsonPrimitive(marker), bolus["known_through_id"])
        assertEquals(JsonPrimitive(marker), meal["known_through_id"])
        assertFalse(unknown.containsKey("known_through_id"))
    }

    @Test
    fun trioBolusAndMealCommandsCarryAFreshCommandIDAndTheMarker() {
        val marker = "6566a3c0a1b2c3d4e5f60718"
        val now = 1700000000.0
        fun bolus() = TrioCommandsCore.bolusPayload("u", 1.0, marker, now)
        fun meal() = TrioCommandsCore.mealPayload("u", 1.0, 10, null, null, null, marker, now)
        val ids = listOf(bolus(), bolus(), meal(), meal()).map { it["command_id"]!!.jsonPrimitive.content }
        assertEquals(4, ids.toSet().size)
        assertTrue(ids.all { UUID.fromString(it).toString().uppercase() == it })

        val first = bolus()
        assertEquals("bolus", first["command_type"]!!.jsonPrimitive.content)
        assertEquals(JsonPrimitive(marker), first["known_through_id"])
        assertEquals(1700000000.0, first["timestamp"]!!.jsonPrimitive.double, 0.0)
        val second = meal()
        assertEquals("meal", second["command_type"]!!.jsonPrimitive.content)
        assertEquals(JsonPrimitive(marker), second["known_through_id"])
        assertFalse(TrioCommandsCore.mealPayload("u", null, 10, null, null, null, null, now).containsKey("bolus_amount"))
    }

    @Test
    fun trioMessageAndPayload() {
        assertEquals(
            """{"aps":{"content-available":1,"interruption-level":"time-sensitive","alert":"Remote Command: Bolus"},"encrypted_data":"abc"}""",
            TrioCommandsCore.message(TRCCommandType.BOLUS, "abc"),
        )
        assertEquals(
            """{"user":"u","command_type":"cancel_override","timestamp":1.7E9}""",
            TrioCommandsCore.payload("u", TRCCommandType.CANCEL_OVERRIDE, 1700000000.0).toString(),
        )
    }
}
