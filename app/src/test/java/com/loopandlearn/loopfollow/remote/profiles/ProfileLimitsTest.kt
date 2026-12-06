package com.loopandlearn.loopfollow.remote.profiles

import com.loopandlearn.loopfollow.engine.NSProfile
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileLimitsTest {
    private val contractLimitsJSON = """
        {"units": "mg/dL", "maxBasal": 3.0, "basalRates": [0, 0.05, 0.1, 0.15, 3.0, 3.05],
         "carbRatio": {"min": 2, "max": 150, "step": 0.1, "recommendedMin": 4, "recommendedMax": 28},
         "sensitivity": {"min": 10, "max": 500, "step": 1, "recommendedMin": 16, "recommendedMax": 399},
         "target": {"min": 87, "max": 180, "step": 1, "recommendedMin": 100, "recommendedMax": 115},
         "maxSegments": 48, "segmentSeconds": 1800}
    """

    private fun limits(json: String = contractLimitsJSON): ProfileEditLimits =
        ProfileEditLimits.from(Json.parseToJsonElement(json).jsonObject)!!

    private fun range(json: String) = ProfileEditLimits.Range.from(Json.parseToJsonElement(json).jsonObject)

    private fun store(json: String) = NSProfile.Store(Json.parseToJsonElement(json).jsonObject)

    private fun storedProfile(name: String = "Stored", units: String = "mg/dL", basal: Double = 0.12, targetLow: Double = 80.0, targetHigh: Double = 110.0) = TherapyProfile(
        name,
        store(
            """{"timezone": "UTC", "units": "$units",
                "basal": [{"time": "00:00", "value": $basal, "timeAsSeconds": 0}],
                "carbratio": [{"time": "00:00", "value": 10, "timeAsSeconds": 0}],
                "sens": [{"time": "00:00", "value": 50, "timeAsSeconds": 0}],
                "target_low": [{"time": "00:00", "value": $targetLow, "timeAsSeconds": 0}],
                "target_high": [{"time": "00:00", "value": $targetHigh, "timeAsSeconds": 0}]}""",
        ),
    )

    private fun values(
        units: String = "mg/dL",
        basal: List<Pair<Int, Double>> = listOf(0 to 0.85, 21600 to 1.0),
        carbRatio: List<Pair<Int, Double>> = listOf(0 to 10.0),
        sens: List<Pair<Int, Double>> = listOf(0 to 50.0),
        target: List<Triple<Int, Double, Double>> = listOf(Triple(0, 100.0, 110.0)),
    ) = TherapyProfileValues(
        units,
        basal.map { ProfileScheduleItem(it.first, it.second) },
        carbRatio.map { ProfileScheduleItem(it.first, it.second) },
        sens.map { ProfileScheduleItem(it.first, it.second) },
        target.map { ProfileRangeItem(it.first, it.second, it.third) },
    )

    private fun ProfileDraft.withValue(kind: ProfileScheduleKind, value: Double) = with(kind, this[kind].mapIndexed { i, s -> if (i == 0) s.copy(value = value) else s })

    @Test
    fun rangeValuesAreTheBoundsAndTheMultiplesOfTheStepBetweenThem() {
        val target = range("""{"min": 87, "max": 180, "step": 5}""").values
        assertEquals(listOf(87.0, 90.0, 95.0), target.take(3))
        assertEquals(180.0, target.last(), 0.0)
        assertEquals(20, target.size)
        val suspendAbove = range("""{"min": 4.94, "max": 10, "step": 0.1}""").values
        assertEquals(listOf(4.94, 5.0), suspendAbove.take(2))
        assertEquals(10.0, suspendAbove.last(), 0.0)
    }

    @Test
    fun saveOfAnExistingProfileIsCheckedOnlyInTheSchedulesItChanges() {
        val limits = limits()
        val stored = storedProfile(name = "Old Sport")
        assertEquals(2, ProfileValidation.problems(stored.values, limits).size)
        assertTrue(ProfileValidation.problems(ProfileCommand.Save("Sport", stored, stored.values), limits).isEmpty())

        var draft = ProfileDraft.of(stored.values).withValue(ProfileScheduleKind.CARB_RATIO, 12.0)
        fun save() = ProfileCommand.Save("Old Sport", stored, draft.values)
        assertTrue(ProfileValidation.problems(save(), limits).isEmpty())
        draft = draft.withValue(ProfileScheduleKind.CARB_RATIO, 151.0)
        assertEquals(1, ProfileValidation.problems(save(), limits).size)
        draft = draft.withValue(ProfileScheduleKind.CARB_RATIO, 12.0).withValue(ProfileScheduleKind.BASAL, 0.15)
        assertTrue(ProfileValidation.problems(save(), limits).isEmpty())
        draft = draft.withValue(ProfileScheduleKind.BASAL, 3.05)
        assertEquals(1, ProfileValidation.problems(save(), limits).size)
        assertEquals(2, ProfileValidation.problems(ProfileCommand.Save("Copy", null, stored.values), limits).size)
        assertTrue(ProfileValidation.problems(ProfileCommand.Activate(stored), limits).isEmpty())
        assertEquals(2, ProfileValidation.activationProblems(stored, limits).size)
        assertTrue(ProfileValidation.activationProblems(stored, null).isEmpty())
        assertEquals(1, ProfileValidation.unchangedProblems(save(), limits).size)
        assertTrue(ProfileValidation.unchangedProblems(ProfileCommand.Save("Copy", null, stored.values), limits).isEmpty())
    }

    @Test
    fun activationProblemsAreLeftOutForUnusableLimitsUnitMismatchesAndProfilesNotReadCompletely() {
        val stored = storedProfile()
        val limits = limits()
        assertEquals(2, ProfileValidation.activationProblems(stored, limits).size)
        val badGrid = limits(contractLimitsJSON.replace("\"segmentSeconds\": 1800", "\"segmentSeconds\": 1700"))
        val badStep = limits(contractLimitsJSON.replace("\"step\": 0.1", "\"step\": 0"))
        val zeroGrid = limits(contractLimitsJSON.replace("\"segmentSeconds\": 1800", "\"segmentSeconds\": 0"))
        assertTrue(ProfileValidation.activationProblems(stored, badGrid).isEmpty())
        assertTrue(ProfileValidation.activationProblems(stored, badStep).isEmpty())
        assertTrue(ProfileValidation.activationProblems(stored, zeroGrid).isEmpty())
        assertFalse(zeroGrid.isUsable)
        assertEquals(0, zeroGrid.segmentLimit)
        assertTrue(ProfileValidation.scheduleProblems(listOf(0), ProfileScheduleKind.BASAL, zeroGrid).isNotEmpty())
        val mmol = storedProfile(units = "mmol/L", targetLow = 4.4, targetHigh = 6.1)
        assertTrue(ProfileValidation.activationProblems(mmol, limits).isEmpty())
        val malformed = store(
            """{"timezone": "UTC", "units": "mg/dL",
                "basal": [{"time": "00:00", "value": 0.12, "timeAsSeconds": 0}],
                "carbratio": [{"time": "00:00", "value": 10, "timeAsSeconds": 0}],
                "sens": [{"time": "00:00", "value": 50, "timeAsSeconds": 0}],
                "target_low": [{"time": "00:00", "value": 100, "timeAsSeconds": 0}, {"time": "06:00", "value": 100, "timeAsSeconds": 21600}],
                "target_high": [{"time": "00:00", "value": 110, "timeAsSeconds": 0}]}""",
        )
        val notReadable = TherapyProfile("Broken", malformed)
        assertFalse(notReadable.isWellFormed)
        assertTrue(ProfileValidation.activationProblems(notReadable, limits).isEmpty())
    }

    @Test
    fun unchangedOutOfLimitsTrioTargetIsNotCheckedWhileAnotherScheduleChanges() {
        val limits = limits()
        val stored = storedProfile(basal = 0.1, targetLow = 80.0, targetHigh = 120.0)
        val draft = ProfileDraft.of(stored.values, singleTarget = true).withValue(ProfileScheduleKind.SENSITIVITY, 60.0)
        assertEquals(setOf(ProfileScheduleKind.SENSITIVITY), ProfileValidation.changedSchedules(stored.values, draft.values, singleTarget = true))
        assertTrue(ProfileValidation.problems(ProfileCommand.Save("Stored", stored, draft.values), limits, singleTarget = true).isEmpty())
        assertEquals(1, ProfileValidation.problems(ProfileCommand.Save("Stored", stored, draft.values), limits).size)
    }

    @Test
    fun changedSchedulesAreFoundPerScheduleAndASingleTargetRangeShownAsLowOnlyIsUnchanged() {
        fun changed(from: TherapyProfileValues, to: TherapyProfileValues, singleTarget: Boolean = false) = ProfileValidation.changedSchedules(from, to, singleTarget)
        val t = listOf(Triple(0, 100.0, 110.0))
        val original = values(target = t)
        assertTrue(changed(original, original).isEmpty())
        assertEquals(setOf(ProfileScheduleKind.BASAL), changed(original, values(basal = listOf(0 to 0.85), target = t)))
        assertEquals(setOf(ProfileScheduleKind.SENSITIVITY), changed(original, values(sens = listOf(0 to 55.0), target = t)))
        assertEquals(setOf(ProfileScheduleKind.CORRECTION_RANGE), changed(original, values(target = listOf(Triple(0, 100.0, 100.0)))))
        assertTrue(changed(original, values(target = listOf(Triple(0, 100.0, 100.0))), singleTarget = true).isEmpty())
        assertEquals(setOf(ProfileScheduleKind.CORRECTION_RANGE), changed(original, values(target = listOf(Triple(0, 105.0, 105.0))), singleTarget = true))
        assertEquals(setOf(ProfileScheduleKind.CARB_RATIO), changed(original, values(carbRatio = listOf(0 to 12.0), target = t)))
        assertEquals(setOf(ProfileScheduleKind.BASAL), changed(original, values(basal = listOf(0 to 0.85, 23400 to 1.0), target = t)))
        assertEquals(setOf(ProfileScheduleKind.CARB_RATIO), changed(original, values(carbRatio = listOf(0 to 10.0, 43200 to 12.0), target = t)))
        assertEquals(setOf(ProfileScheduleKind.CORRECTION_RANGE), changed(original, values(target = t + Triple(43200, 100.0, 120.0))))
        assertEquals(
            setOf(ProfileScheduleKind.BASAL, ProfileScheduleKind.SENSITIVITY, ProfileScheduleKind.CORRECTION_RANGE),
            changed(original, values(basal = listOf(0 to 0.9, 21600 to 1.0), sens = listOf(0 to 45.0), target = listOf(Triple(0, 95.0, 110.0)))),
        )
        val mmol = values(units = "mmol/L", sens = listOf(0 to 2.8), target = listOf(Triple(0, 5.5, 6.1)))
        assertTrue(changed(mmol, mmol).isEmpty())
        assertEquals(setOf(ProfileScheduleKind.SENSITIVITY), changed(mmol, values(units = "mmol/L", sens = listOf(0 to 2.9), target = listOf(Triple(0, 5.5, 6.1)))))
    }

    @Test
    fun fingerprintTheUploaderSendsIsTheOneCommandsSendBack() {
        val sport = """{"timezone": "UTC", "units": "mg/dL",
            "basal": [{"time": "00:00", "value": 0.85, "timeAsSeconds": 0}, {"time": "06:00", "value": 1.1, "timeAsSeconds": 21600}],
            "carbratio": [{"time": "00:00", "value": 10, "timeAsSeconds": 0}],
            "sens": [{"time": "00:00", "value": 45, "timeAsSeconds": 0}],
            "target_low": [{"time": "00:00", "value": 100, "timeAsSeconds": 0}],
            "target_high": [{"time": "00:00", "value": 110, "timeAsSeconds": 0}]}"""
        val document = NSProfile(
            Json.parseToJsonElement(
                """{"defaultProfile": "Default", "units": "mg/dL", "store": {"Default": $sport, "Sport": $sport},
                    "profileFingerprints": {"Sport": "0123456789abcdef"}}""",
            ).jsonObject,
        )
        val profiles = TherapyProfile.profiles(document)
        assertEquals("0123456789abcdef", profiles.first { it.name == "Sport" }.fingerprint)
        assertEquals("fec4f066b5a54ecd", profiles.first { it.name == "Default" }.fingerprint)
    }
}
