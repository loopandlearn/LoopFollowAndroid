package com.loopandlearn.loopfollow.engine

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Test

class ExternalInsulinTreatmentTest {
    private val date = 0x6566A3C0.toDouble()

    private fun entry(eventType: String): JsonObject = buildJsonObject {
        put("_id", "a1")
        put("eventType", eventType)
        put("insulin", 2.0)
        put("enteredBy", "Trio")
    }

    @Test
    fun externalInsulinIsLabelledAsSuch() {
        val treatment = Treatment.bolus(entry("External Insulin"), date, 120)!!
        assertEquals(TreatmentType.BOLUS_MANUAL, treatment.type)
        assertEquals("External Insulin", treatment.subtitle)
    }

    @Test
    fun pumpBolusKeepsBolusLabel() {
        assertEquals("Bolus", Treatment.bolus(entry("Bolus"), date, 120)!!.subtitle)
        assertEquals("Bolus", Treatment.bolus(entry("Correction Bolus"), date, 120)!!.subtitle)
    }
}
