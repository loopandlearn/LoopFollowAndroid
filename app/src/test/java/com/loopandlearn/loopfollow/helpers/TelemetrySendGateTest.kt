package com.loopandlearn.loopfollow.helpers

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TelemetrySendGateTest {
    private val now = 1_800_000_000_000L
    private val day = 24 * 60 * 60 * 1000L
    private val hour = 60 * 60 * 1000L

    private data class Outcome(val ran: Boolean, val result: Boolean)

    private fun run(
        gate: TelemetrySendGate,
        lastSentAt: Long?,
        lastAttemptAt: Long? = null,
        force: Boolean = false,
        succeeds: Boolean = true,
    ): Outcome = runBlocking {
        var ran = false
        val result = gate.runIfEligible(
            now = now,
            lastSentAt = lastSentAt,
            lastAttemptAt = lastAttemptAt,
            minimumInterval = day,
            retryInterval = hour,
            force = force,
            operation = {
                ran = true
                succeeds
            },
        )
        Outcome(ran, result)
    }

    @Test
    fun neverSentIsOverdue() {
        val outcome = run(TelemetrySendGate(), lastSentAt = null)
        assertTrue(outcome.ran)
        assertTrue(outcome.result)
    }

    @Test
    fun sendWithinTheDailyIntervalIsSkipped() {
        assertFalse(run(TelemetrySendGate(), lastSentAt = now - day + 60_000).ran)
    }

    @Test
    fun sendAfterTheDailyIntervalRuns() {
        assertTrue(run(TelemetrySendGate(), lastSentAt = now - day).ran)
    }

    @Test
    fun forceRunsInsideTheDailyInterval() {
        assertTrue(run(TelemetrySendGate(), lastSentAt = now - 60_000, force = true).ran)
    }

    @Test
    fun attemptWithinTheLastHourBlocksEvenAForcedSend() {
        val outcome = run(TelemetrySendGate(), lastSentAt = now - 2 * day, lastAttemptAt = now - hour + 60_000, force = true)
        assertFalse(outcome.ran)
    }

    @Test
    fun attemptOverAnHourAgoAllowsARetry() {
        assertTrue(run(TelemetrySendGate(), lastSentAt = now - 2 * day, lastAttemptAt = now - hour).ran)
    }

    @Test
    fun callbacksReportAttemptAndSuccess() = runBlocking {
        val gate = TelemetrySendGate()
        var attempts = 0
        var successes = 0
        for (succeeds in listOf(false, true)) {
            gate.runIfEligible(
                now = now,
                lastSentAt = null,
                lastAttemptAt = null,
                minimumInterval = day,
                retryInterval = hour,
                operation = { succeeds },
                onAttempt = { attempts += 1 },
                onSuccess = { successes += 1 },
            )
        }
        assertEquals(2, attempts)
        assertEquals(1, successes)
    }

    @Test
    fun requestURLCarriesReasonAndFailureCategory() {
        val url = telemetryRequestURL("https://example.org/api/telemetry/checkin", TelemetryClient.SendReason.BUILD_CHANGE, "checkin_http_500")
        assertEquals("https://example.org/api/telemetry/checkin?reason=build_change&lastFailureReason=checkin_http_500", url.toString())

        val plain = telemetryRequestURL("https://example.org/api/telemetry/checkin", TelemetryClient.SendReason.TIMER, null)
        assertEquals("https://example.org/api/telemetry/checkin?reason=timer", plain.toString())
    }
}
