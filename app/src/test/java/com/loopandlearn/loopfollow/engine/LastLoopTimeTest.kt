package com.loopandlearn.loopfollow.engine

import com.loopandlearn.loopfollow.nightscout.NightscoutUtils
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LastLoopTimeTest {
    private val enactedAt = "2026-12-03T10:00:04.512Z"
    private val suggestedAt = "2026-12-03T10:30:01.208Z"
    private val uploadedAt = "2026-12-03T10:30:05.871Z"

    private fun seconds(iso: String): Double = NightscoutUtils.parseISO(iso)!!

    private fun enacted(timestamp: String, received: Boolean? = true): JsonObject = buildJsonObject {
        put("deliverAt", "2026-12-03T10:00:00.950Z")
        put("timestamp", timestamp)
        put("rate", 0.8)
        put("duration", 30)
        if (received != null) put("received", received)
    }

    private fun trioStatus(
        enacted: JsonObject? = null,
        suspended: Boolean = false,
        clock: String? = null,
        device: String = "Trio",
    ): JsonObject = buildJsonObject {
        put("device", device)
        putJsonObject("openaps") {
            putJsonObject("suggested") {
                put("deliverAt", suggestedAt)
                put("timestamp", suggestedAt)
                put("bg", 110)
                put("rate", 0.8)
                put("duration", 30)
            }
            if (enacted != null) put("enacted", enacted)
        }
        putJsonObject("pump") {
            putJsonObject("status") {
                put("status", if (suspended) "suspended" else "normal")
                put("suspended", suspended)
                put("bolusing", false)
            }
            put("clock", clock ?: uploadedAt)
        }
    }

    @Test fun trioUsesTheTimeTheLastDeterminationWasEnacted() {
        assertEquals(seconds(enactedAt), LastLoopTime.resolve(trioStatus(enacted(enactedAt)))!!, 0.0)
    }

    @Test fun trioUploadsAfterACycleThatMissedThePumpKeepTheOldEnactedTime() {
        val status = trioStatus(enacted(enactedAt), clock = "2026-12-03T11:30:05.000Z")
        assertEquals(seconds(enactedAt), LastLoopTime.resolve(status)!!, 0.0)
    }

    @Test fun trioWithoutEnactedUsesThePumpClock() {
        assertEquals(seconds(uploadedAt), LastLoopTime.resolve(trioStatus())!!, 0.0)
    }

    @Test fun trioWithASuspendedPumpKeepsTheOldEnactedTime() {
        assertEquals(seconds(enactedAt), LastLoopTime.resolve(trioStatus(enacted(enactedAt), suspended = true))!!, 0.0)
    }

    @Test fun trioEnactedThatWasNotReceivedGivesNoLoopTime() {
        assertNull(LastLoopTime.resolve(trioStatus(enacted(enactedAt, received = false))))
    }

    @Test fun trioEnactedWithReceivedZeroGivesNoLoopTime() {
        val enacted = buildJsonObject {
            put("timestamp", enactedAt)
            put("received", 0)
        }
        assertNull(LastLoopTime.resolve(trioStatus(enacted)))
    }

    @Test fun trioEnactedWithoutReceivedUsesItsTimestamp() {
        assertEquals(seconds(enactedAt), LastLoopTime.resolve(trioStatus(enacted(enactedAt, received = null)))!!, 0.0)
    }

    @Test fun trioEnactedWithoutAReadableTimestampUsesThePumpClock() {
        val enacted = buildJsonObject {
            put("rate", 0.8)
            put("received", true)
        }
        assertEquals(seconds(uploadedAt), LastLoopTime.resolve(trioStatus(enacted))!!, 0.0)
    }

    @Test fun otherOpenAPSUploadersUseThePumpClock() {
        val status = trioStatus(enacted(enactedAt), device = "openaps://AndroidAPS")
        assertEquals(seconds(uploadedAt), LastLoopTime.resolve(status)!!, 0.0)
    }

    @Test fun loopUsesThePumpClock() {
        val status = buildJsonObject {
            put("device", "loop://iPhone")
            putJsonObject("loop") { put("timestamp", "2026-12-03T10:29:00Z") }
            putJsonObject("pump") { put("clock", "2026-12-03T10:30:00Z") }
        }
        assertEquals(seconds("2026-12-03T10:30:00Z"), LastLoopTime.resolve(status)!!, 0.0)
    }

    @Test fun loopWithoutAPumpClockUsesTheLoopTimestamp() {
        val status = buildJsonObject {
            put("device", "loop://iPhone")
            putJsonObject("loop") { put("timestamp", "2026-12-03T10:29:00Z") }
            putJsonObject("pump") { put("reservoir", 120) }
        }
        assertEquals(seconds("2026-12-03T10:29:00Z"), LastLoopTime.resolve(status)!!, 0.0)
    }

    @Test fun aDevicestatusWithNeitherPumpClockNorLoopGivesNoLoopTime() {
        val status = buildJsonObject {
            put("device", "Trio")
            putJsonObject("openaps") { putJsonObject("suggested") { put("deliverAt", suggestedAt) } }
        }
        assertNull(LastLoopTime.resolve(status))
    }

    private val now = NightscoutUtils.parseISO("2026-12-03T10:40:00Z")!!

    private fun treatment(eventType: String, at: String, enteredBy: String = "Trio", automatic: Boolean? = null): JsonObject =
        buildJsonObject {
            put("eventType", eventType)
            put("created_at", at)
            put("enteredBy", enteredBy)
            if (automatic != null) put("automatic", automatic)
        }

    @Test fun theNewestTrioTempBasalOrSmbIsThePumpDeliveryTime() {
        val treatments = listOf(
            treatment("Temp Basal", "2026-12-03T10:20:00.000Z"),
            treatment("SMB", "2026-12-03T10:35:00.000Z"),
            treatment("Temp Basal", "2026-12-03T10:30:00.000Z"),
        )
        assertEquals(seconds("2026-12-03T10:35:00.000Z"), LastLoopTime.trioPumpDelivery(treatments, now)!!, 0.0)
    }

    @Test fun automaticBolusesCountManualBolusesDoNot() {
        val automatic = listOf(treatment("Correction Bolus", "2026-12-03T10:35:00.000Z", automatic = true))
        assertEquals(seconds("2026-12-03T10:35:00.000Z"), LastLoopTime.trioPumpDelivery(automatic, now)!!, 0.0)
        assertNull(LastLoopTime.trioPumpDelivery(listOf(treatment("Bolus", "2026-12-03T10:35:00.000Z")), now))
    }

    @Test fun treatmentsFromOtherUploadersAndOtherEventTypesDoNotCount() {
        val treatments = listOf(
            treatment("Temp Basal", "2026-12-03T10:35:00.000Z", enteredBy = "loop://iPhone"),
            treatment("Profile Switch", "2026-12-03T10:36:00.000Z"),
            treatment("Carb Correction", "2026-12-03T10:37:00.000Z"),
        )
        assertNull(LastLoopTime.trioPumpDelivery(treatments, now))
    }

    @Test fun treatmentsDatedInTheFutureDoNotCount() {
        val treatments = listOf(
            treatment("Temp Basal", "2026-12-03T10:30:00.000Z"),
            treatment("Temp Basal", "2161-05-04T23:10:26.570Z"),
        )
        assertEquals(seconds("2026-12-03T10:30:00.000Z"), LastLoopTime.trioPumpDelivery(treatments, now)!!, 0.0)
    }
}
