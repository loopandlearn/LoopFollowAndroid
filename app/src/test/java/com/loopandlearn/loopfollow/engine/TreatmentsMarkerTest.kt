package com.loopandlearn.loopfollow.engine

import com.loopandlearn.loopfollow.remote.RemoteCommandOrigin
import com.loopandlearn.loopfollow.remote.RemoteCommandScreenOrigin
import com.loopandlearn.loopfollow.remote.loop.LoopAPNSCommands
import com.loopandlearn.loopfollow.remote.loop.LoopAPNSPayload
import com.loopandlearn.loopfollow.storage.Observable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class TreatmentsMarkerTest {
    private val marker = Observable.treatmentsKnownThroughID
    private var saved: String? = null
    private val noLog: (String) -> Unit = {}
    private val now = 0x6566A3C0.toDouble()

    private fun entry(id: String, eventType: String = "Correction Bolus"): JsonObject = buildJsonObject {
        put("_id", id)
        put("eventType", eventType)
    }

    @Before
    fun save() {
        saved = marker.value
    }

    @After
    fun restore() {
        marker.value = saved
    }

    @Test
    fun knownThroughIDIsTheGreatestValidIDOverAllEntries() {
        val entries = listOf(
            entry("6566a3c0a1b2c3d4e5f60718", "Temp Basal"),
            entry("6566a3c0a1b2c3d4e5f60719", "Note"),
            entry("6566a3c0a1b2c3d4e5f60719", "Note"),
            entry("6566a3c0a1b2c3d4e5f6071"),
            entry("ffffffffffffffffffffffffff"),
            entry("zz66a3c0a1b2c3d4e5f60718"),
            entry("NA"),
        )
        assertEquals("6566a3c0a1b2c3d4e5f60719", knownThroughID(entries))
        assertNull(knownThroughID(listOf(entry("NA"), entry(""))))
        assertNull(knownThroughID(emptyList()))
        assertEquals("6566a3c0a1b2c3d4e5f60719", knownThroughID(listOf(entry("6566A3C0A1B2C3D4E5F60719"))))
    }

    @Test
    fun knownThroughIDSkipsIDsDatedMoreThanFiveMinutesAhead() {
        val entries = listOf(
            entry("6566a3c0a1b2c3d4e5f60718"),
            entry("6566a4eca1b2c3d4e5f60718"),
            entry("6566a4eda1b2c3d4e5f60718"),
            entry("ffffffffa1b2c3d4e5f60718"),
        )
        assertEquals("6566a4eca1b2c3d4e5f60718", knownThroughID(entries, now))
        assertNull(knownThroughID(listOf(entry("6566a4eda1b2c3d4e5f60718")), now))
    }

    @Test
    fun aDownloadStoresItsMarkerOnlyWhileItsSiteIsCurrent() {
        val site = TreatmentsSite("https://a.example", "token-a")
        val entries = listOf(entry("6566a3c0a1b2c3d4e5f60718"))

        marker.value = null
        storeKnownThroughID(entries, site, current = site, downloadsTreatments = true, now = now, log = noLog)
        assertEquals("6566a3c0a1b2c3d4e5f60718", marker.value)

        for (current in listOf(TreatmentsSite("https://b.example", "token-a"), TreatmentsSite("https://a.example", "token-b"))) {
            marker.value = null
            storeKnownThroughID(entries, site, current = current, downloadsTreatments = true, now = now, log = noLog)
            assertNull(marker.value)
        }
    }

    @Test
    fun aDownloadStoresNoMarkerAfterTheTreatmentDownloadIsTurnedOff() {
        val site = TreatmentsSite("https://a.example", "t")
        marker.value = null
        storeKnownThroughID(listOf(entry("6566a3c0a1b2c3d4e5f60718")), site, current = site, downloadsTreatments = false, now = now, log = noLog)
        assertNull(marker.value)
    }

    @Test
    fun aPhoneCommandCarriesTheMarkerFromWhenItsScreenAppeared() {
        val site = TreatmentsSite("https://a.example", "t")
        val seen = "6566a3c0a1b2c3d4e5f60718"
        val otherCaregiversBolus = "6566a3dea1b2c3d4e5f60718"

        marker.value = seen
        val origin = RemoteCommandOrigin.phoneScreenAppeared(site = site)
        marker.value = otherCaregiversBolus
        assertEquals(seen, origin.knownThroughID(currentSite = site))
    }

    @Test
    fun aPhoneCommandCarriesTheOlderMarkerOrWhicheverOneExists() {
        val site = TreatmentsSite("https://a.example", "t")
        val seen = "6566a3c0a1b2c3d4e5f60718"
        val origin = RemoteCommandOrigin.Phone(seen, site)

        assertEquals(seen, origin.knownThroughID("6566a3dea1b2c3d4e5f60718", site))
        assertEquals("6566a3a0a1b2c3d4e5f60718", origin.knownThroughID("6566a3a0a1b2c3d4e5f60718", site))
        assertEquals(seen, origin.knownThroughID(null, site))
        assertEquals(seen, RemoteCommandOrigin.Phone(null, site).knownThroughID(seen, site))
        assertNull(RemoteCommandOrigin.Phone(null, site).knownThroughID(null, site))
    }

    @Test
    fun aPhoneCommandDropsTheMarkerFromWhenItsScreenAppearedOnceTheSiteChanged() {
        val site = TreatmentsSite("https://a.example", "t")
        val origin = RemoteCommandOrigin.Phone("6566a3c0a1b2c3d4e5f60718", site)
        for (current in listOf(TreatmentsSite("https://b.example", "t"), TreatmentsSite("https://a.example", "u"))) {
            assertNull(origin.knownThroughID(null, current))
            assertEquals("6566a3dea1b2c3d4e5f60718", origin.knownThroughID("6566a3dea1b2c3d4e5f60718", current))
        }
    }

    @Test
    fun aPhoneScreenThatOpenedWithAMarkerKeepsItWhenLaterMarkersArrive() {
        val site = TreatmentsSite("https://a.example", "t")
        val origin = RemoteCommandOrigin.Phone("6566a3c0a1b2c3d4e5f60718", site)
        assertEquals(origin, origin.adoptingFirstMarker("6566a3dea1b2c3d4e5f60718", site))
        assertEquals(origin, origin.adoptingFirstMarker(null, site))
    }

    @Test
    fun aPhoneScreenThatOpenedWithoutAMarkerTakesTheFirstOneAndKeepsIt() {
        val site = TreatmentsSite("https://a.example", "t")
        val first = "6566a3c0a1b2c3d4e5f60718"
        val later = "6566a3dea1b2c3d4e5f60718"
        val opened = RemoteCommandOrigin.Phone(null, site)

        assertEquals(opened, opened.adoptingFirstMarker(null, site))
        val adopted = opened.adoptingFirstMarker(first, site)
        assertEquals(RemoteCommandOrigin.Phone(first, site), adopted)
        assertEquals(adopted, adopted.adoptingFirstMarker(later, site))
        assertEquals(first, adopted.knownThroughID(later, site))
    }

    @Test
    fun aPhoneScreenWhoseMarkerIsFromAnotherSiteTakesTheFirstMarkerOfTheCurrentSite() {
        val site = TreatmentsSite("https://a.example", "t")
        val other = TreatmentsSite("https://b.example", "t")
        val origin = RemoteCommandOrigin.Phone("6566a3c0a1b2c3d4e5f60718", site)
        val first = "6566a3dea1b2c3d4e5f60718"

        assertEquals(origin, origin.adoptingFirstMarker(null, other))
        assertEquals(RemoteCommandOrigin.Phone(first, other), origin.adoptingFirstMarker(first, other))
    }

    @Test
    fun anOpenCommandScreenTakesTheFirstMarkerAStoredDownloadBrings() {
        val site = TreatmentsSite("https://a.example", "t")
        val screen = RemoteCommandScreenOrigin(RemoteCommandOrigin.Phone(null, site))

        storeKnownThroughID(listOf(entry("6566a3c0a1b2c3d4e5f60718")), site, current = site, downloadsTreatments = true, now = now, log = noLog)
        storeKnownThroughID(listOf(entry("6566a3dea1b2c3d4e5f60718")), site, current = site, downloadsTreatments = true, now = now, log = noLog)
        assertEquals(RemoteCommandOrigin.Phone("6566a3c0a1b2c3d4e5f60718", site), screen.origin)
        assertEquals("6566a3c0a1b2c3d4e5f60718", screen.origin.knownThroughID(marker.value, site))
    }

    @Test
    fun aWatchOriginTakesNoMarker() {
        val site = TreatmentsSite("https://a.example", "t")
        assertEquals(RemoteCommandOrigin.Watch, RemoteCommandOrigin.Watch.adoptingFirstMarker("6566a3c0a1b2c3d4e5f60718", site))
    }

    @Test
    fun commandsRelayedFromTheWatchCarryNoMarker() {
        val site = TreatmentsSite("https://a.example", "t")
        assertNull(RemoteCommandOrigin.Watch.knownThroughID("6566a3c0a1b2c3d4e5f60718", site))

        val relayed = LoopAPNSCommands.bolusCommandPayload(
            LoopAPNSPayload(LoopAPNSPayload.Type.BOLUS, bolusAmount = 1.0, otp = "123456"),
            knownThroughID = RemoteCommandOrigin.Watch.knownThroughID("6566a3c0a1b2c3d4e5f60718", site),
        )
        assertFalse(relayed.containsKey("known-through-id"))
    }

    @Test
    fun otherLoopCommandsKeepTheFiveMinuteExpiration() {
        val json = LoopAPNSCommands.carbsDeleteCommandPayload("SYNC-1", "123456", now = 1700000000.0)
        assertEquals(JsonPrimitive("2023-11-14T22:18:20.000Z"), json["expiration"])
    }
}
