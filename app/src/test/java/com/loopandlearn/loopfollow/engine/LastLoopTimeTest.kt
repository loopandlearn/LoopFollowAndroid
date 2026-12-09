package com.loopandlearn.loopfollow.engine

import com.loopandlearn.loopfollow.nightscout.NightscoutUtils
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    private fun tempBasal(at: String, minutes: Double?): JsonObject = buildJsonObject {
        put("eventType", "Temp Basal")
        put("created_at", at)
        put("enteredBy", "Trio")
        put("rate", 0.0)
        if (minutes != null) put("duration", minutes)
    }

    @Test fun theNewestTrioTempBasalGivesTheRunningTempSpan() {
        val treatments = listOf(
            tempBasal("2026-12-03T09:50:00.000Z", 5.0),
            tempBasal("2026-12-03T09:55:00.000Z", 90.0),
            treatment("SMB", "2026-12-03T10:00:00.000Z"),
        )
        val span = LastLoopTime.trioRunningTemp(treatments, now)!!
        assertEquals(seconds("2026-12-03T09:55:00.000Z"), span.start, 0.0)
        assertEquals(seconds("2026-12-03T11:25:00.000Z"), span.endInclusive, 0.0)
    }

    @Test fun aTempBasalWithoutDurationGivesNoRunningTemp() {
        assertNull(LastLoopTime.trioRunningTemp(listOf(tempBasal("2026-12-03T09:55:00.000Z", 0.0)), now))
        assertNull(LastLoopTime.trioRunningTemp(listOf(tempBasal("2026-12-03T09:55:00.000Z", null)), now))
    }

    private fun idleStatus(
        reason: String = "minGuardBG 34<70 75m left and 0 ~ req 0U/hr: no temp required",
        duration: Double = 0.0,
        units: Double? = null,
        received: Boolean = true,
        device: String = "Trio",
    ): JsonObject = buildJsonObject {
        put("device", device)
        putJsonObject("openaps") {
            putJsonObject("suggested") {
                put("timestamp", suggestedAt)
                put("rate", 0.0)
                put("duration", duration)
                if (units != null) put("units", units)
                put("reason", reason)
            }
            put("enacted", enacted(enactedAt, received))
        }
    }

    private fun idleCycle(status: JsonObject, at: Double = now): Double? = LastLoopTime.trioIdleCycle(status, at)

    @Test fun aTrioDeterminationThatKeepsTheTempIsAnIdleCycle() {
        assertEquals(seconds(suggestedAt), idleCycle(idleStatus())!!, 0.0)
    }

    @Test fun determinationsThatAskForAChangeAreNoIdleCycle() {
        assertNull(idleCycle(idleStatus(duration = 30.0)))
        assertNull(idleCycle(idleStatus(units = 0.6)))
        assertNull(idleCycle(idleStatus(reason = "Eventual BG 180 > 120; canceling temp")))
        assertNull(idleCycle(idleStatus(reason = "Eventual BG 110 in range, a temp basal is active, canceling current temp")))
        assertNull(idleCycle(idleStatus(reason = "Eventual BG 110 in range, no temp basal is active, doing nothing")))
        assertNull(idleCycle(idleStatus(reason = "")))
    }

    @Test fun everyKeepTheTempWordingIsAnIdleCycle() {
        listOf(
            "minGuardBG 34<70 75m left and 0 ~ req 0U/hr: no temp required",
            "Eventual BG 92 < 120, temp 0 ~< req 0U/hr. ",
            "Eventual BG 92 &lt; 120, temp 0 ~&lt; req 0U/hr. ",
            "Eventual BG 232 >= 135,  insulinReq 0.4 temp 1.2 >~ req 1.1U/hr. ",
            "Eventual BG 232 &gt;= 135, temp 1.2 &gt;~ req 1.1U/hr. ",
            "100 in range: no temp required, temp 1 ~ req 1U/hr. ",
        ).forEach { reason ->
            assertEquals(reason, seconds(suggestedAt), idleCycle(idleStatus(reason = reason))!!, 0.0)
        }
    }

    @Test fun anIdleCycleDatedInTheFutureDoesNotCount() {
        assertNull(idleCycle(idleStatus(), at = seconds(suggestedAt) - 120))
    }

    @Test fun anIdleCycleAfterAnEnactThePumpMissedDoesNotCount() {
        assertNull(idleCycle(idleStatus(received = false)))
    }

    @Test fun otherUploadersHaveNoIdleCycle() {
        assertNull(idleCycle(idleStatus(device = "openaps://iPhone")))
    }

    @Test fun anIdleCycleCountsOnlyWhileTheTempIsPlannedToRun() {
        val temp = seconds("2026-12-03T10:00:00.000Z")..seconds("2026-12-03T10:30:00.000Z")
        val during = seconds("2026-12-03T10:20:00.000Z")
        val enacted = seconds("2026-12-03T10:00:04.000Z")
        fun cycle(idle: Double?, span: ClosedFloatingPointRange<Double>?) = LastLoopTime.trioCycleDuringTemp(idle, span, enacted, null)
        assertEquals(during, cycle(during, temp)!!, 0.0)
        assertNull(cycle(seconds("2026-12-03T10:30:00.000Z"), temp))
        assertNull(cycle(seconds("2026-12-03T09:59:00.000Z"), temp))
        assertNull(cycle(during, null))
        assertNull(cycle(null, temp))
    }

    private fun suggestionStatus(deliverAt: String?, timestamp: String?, duration: Double, device: String = "Trio"): JsonObject =
        buildJsonObject {
            put("device", device)
            putJsonObject("openaps") {
                putJsonObject("suggested") {
                    if (deliverAt != null) put("deliverAt", deliverAt)
                    if (timestamp != null) put("timestamp", timestamp)
                    put("duration", duration)
                }
            }
        }

    @Test fun aTrioDeterminationThatAsksForATempBasalGivesItsTime() {
        assertEquals(seconds(suggestedAt), LastLoopTime.trioTempRequest(suggestionStatus(suggestedAt, uploadedAt, 30.0))!!, 0.0)
        assertEquals(seconds(suggestedAt), LastLoopTime.trioTempRequest(suggestionStatus(null, suggestedAt, 30.0))!!, 0.0)
        assertNull(LastLoopTime.trioTempRequest(suggestionStatus(suggestedAt, null, 0.0)))
        assertNull(LastLoopTime.trioTempRequest(suggestionStatus(suggestedAt, null, 30.0, device = "openaps://iPhone")))
    }

    @Test fun trioEnactedTimeUnlessThePumpMissedTheEnact() {
        assertEquals(seconds(enactedAt), LastLoopTime.trioEnactedTime(idleStatus())!!, 0.0)
        assertNull(LastLoopTime.trioEnactedTime(idleStatus(received = false)))
        assertNull(LastLoopTime.trioEnactedTime(suggestionStatus(suggestedAt, null, 30.0)))
    }

    @Test fun trioSetTheTempWhenItEnactedSinceItsStartOrTheTempFollowedARequest() {
        val start = seconds("2026-12-03T10:00:00.000Z")
        assertTrue(LastLoopTime.trioSetTemp(start, start, null))
        assertFalse(LastLoopTime.trioSetTemp(start, start - 1, null))
        assertTrue(LastLoopTime.trioSetTemp(start, start - 600, start - 2))
        assertTrue(LastLoopTime.trioSetTemp(start, null, start - 15))
        assertFalse(LastLoopTime.trioSetTemp(start, null, start - 16))
        assertFalse(LastLoopTime.trioSetTemp(start, null, start + 1))
        assertFalse(LastLoopTime.trioSetTemp(start, null, null))
    }

    @Test fun idleCyclesDuringATempBasalSetByHandDoNotCount() {
        val temp = seconds("2026-12-03T10:00:00.000Z")..seconds("2026-12-03T11:00:00.000Z")
        val during = seconds("2026-12-03T10:20:00.000Z")
        val enactedBefore = seconds("2026-12-03T09:55:03.000Z")
        assertNull(LastLoopTime.trioCycleDuringTemp(during, temp, enactedBefore, null))
        assertNull(LastLoopTime.trioCycleDuringTemp(during, temp, enactedBefore, enactedBefore))
    }

    @Test fun idleCyclesCountAfterATempThatFollowedARequestWhoseEnactNeverReachedNightscout() {
        val start = seconds("2026-12-03T10:00:00.000Z")
        val temp = start..(start + 3600)
        for (minutes in 5..30 step 5) {
            val idle = start + minutes * 60
            assertEquals(idle, LastLoopTime.trioCycleDuringTemp(idle, temp, start - 600, start - 1)!!, 0.0)
        }
    }

    // Clocks running ahead

    @Test fun aLoopTimeUpToAMinuteAfterNowCountsALaterOneDoesNot() {
        val now = seconds("2026-12-03T10:00:00Z")
        for ((time, counts) in listOf("2026-12-03T10:00:59Z" to true, "2026-12-03T10:01:01Z" to false, "2037-01-01T00:00:00Z" to false)) {
            val expected = if (counts) seconds(time) else null
            val trio = trioStatus(enacted = enacted(time), clock = "2026-12-03T09:59:00Z")
            val loop = buildJsonObject {
                put("device", "loop://iPhone")
                putJsonObject("pump") { put("clock", time) }
            }
            val loopTimestamp = buildJsonObject {
                put("device", "loop://iPhone")
                putJsonObject("loop") { put("timestamp", time) }
            }
            val openAPS = trioStatus(clock = time, device = "openaps://AndroidAPS")
            for (status in listOf(trio, loop, loopTimestamp, openAPS)) {
                assertEquals(time, expected, LastLoopTime.resolve(status, now))
            }
            assertEquals(time, expected, LastLoopTime.trioEnactedTime(trio, now))
            val request = buildJsonObject {
                put("device", "Trio")
                putJsonObject("openaps") {
                    putJsonObject("suggested") {
                        put("deliverAt", time)
                        put("duration", 30)
                    }
                }
            }
            assertEquals(time, expected, LastLoopTime.trioTempRequest(request, now))
        }
    }
}

