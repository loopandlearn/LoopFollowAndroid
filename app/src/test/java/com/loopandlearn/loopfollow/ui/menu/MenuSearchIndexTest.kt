package com.loopandlearn.loopfollow.ui.menu

import com.loopandlearn.loopfollow.alarm.Alarm
import com.loopandlearn.loopfollow.alarm.AlarmType
import com.loopandlearn.loopfollow.storage.RemoteType
import com.loopandlearn.loopfollow.ui.remote.RemoteCommandScreen
import com.loopandlearn.loopfollow.ui.remote.RemoteCommandScreen.BOLUS
import com.loopandlearn.loopfollow.ui.remote.RemoteCommandScreen.MEAL
import com.loopandlearn.loopfollow.ui.remote.RemoteCommandScreen.OVERRIDES
import com.loopandlearn.loopfollow.ui.remote.RemoteCommandScreen.PROFILES
import com.loopandlearn.loopfollow.ui.remote.RemoteCommandScreen.TEMP_TARGET
import com.loopandlearn.loopfollow.ui.remote.RemoteCommandState
import com.loopandlearn.loopfollow.ui.remote.remoteCommandEntries
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MenuSearchIndexTest {
    private fun remote(type: RemoteType, device: String = "Trio", apns: Boolean = true, profiles: Boolean = true) =
        RemoteCommandState(type, device, apns, profiles, profiles)

    private fun results(query: String, remote: RemoteCommandState, alarms: List<Alarm> = emptyList()) =
        menuSearchItems(nightscoutConfigured = true, remote = remote, alarms = alarms).matching(query)

    private fun remoteScreens(items: List<MenuSearchItem>) =
        items.mapNotNull { (it.kind as? MenuSearchItem.Kind.Remote)?.entry?.screen }

    @Test
    fun searchOffersTheSameRemoteScreensAsTheRemoteTab() {
        val states = listOf(
            remote(RemoteType.TRC), remote(RemoteType.TRC, profiles = false), remote(RemoteType.TRC, device = "Loop"),
            remote(RemoteType.LOOP_APNS), remote(RemoteType.LOOP_APNS, profiles = false), remote(RemoteType.LOOP_APNS, apns = false),
            remote(RemoteType.NONE),
        )
        for (state in states) {
            val offered = remoteCommandEntries(state).filter { it.isAvailable }.map { it.screen }
            assertEquals(offered, remoteScreens(menuSearchItems(true, state, emptyList())))
        }
    }

    @Test
    fun trioOffersTempTargetAndProfilesLoopOffersNoTempTarget() {
        fun screens(state: RemoteCommandState) = remoteCommandEntries(state).map { it.screen }
        assertEquals(listOf(MEAL, BOLUS, TEMP_TARGET, OVERRIDES, PROFILES), screens(remote(RemoteType.TRC)))
        assertEquals(listOf(MEAL, BOLUS, TEMP_TARGET, OVERRIDES), screens(remote(RemoteType.TRC, profiles = false)))
        assertEquals(emptyList<RemoteCommandScreen>(), screens(remote(RemoteType.TRC, device = "Loop")))
        assertEquals(listOf(MEAL, BOLUS, OVERRIDES, PROFILES), screens(remote(RemoteType.LOOP_APNS)))
        assertEquals(listOf(true, true, true, false), remoteCommandEntries(remote(RemoteType.LOOP_APNS, profiles = false)).map { it.isAvailable })
        assertEquals(emptyList<RemoteCommandScreen>(), screens(remote(RemoteType.LOOP_APNS, apns = false)))
        assertEquals(emptyList<RemoteCommandScreen>(), screens(remote(RemoteType.NONE)))
    }

    @Test
    fun tempFindsTempTargetAndTheTempTargetAlarms() {
        val found = results("temp", remote(RemoteType.TRC))
        assertEquals(listOf(TEMP_TARGET), remoteScreens(found))
        assertTrue(found.any { it.title == "Temp Target Started" })
        assertTrue(found.any { it.title == "Temp Target Ended" })
        assertEquals(listOf(TEMP_TARGET), remoteScreens(results("temp target", remote(RemoteType.TRC))))
        assertEquals(emptyList<RemoteCommandScreen>(), remoteScreens(results("temp", remote(RemoteType.LOOP_APNS))))
    }

    @Test
    fun profFindsProfilesOnlyWhenTheRemoteAcceptsProfileCommands() {
        for (query in listOf("prof", "profile", "profiles")) {
            assertEquals(listOf(PROFILES), remoteScreens(results(query, remote(RemoteType.TRC))))
            assertEquals(listOf(PROFILES), remoteScreens(results(query, remote(RemoteType.LOOP_APNS))))
            assertEquals(emptyList<RemoteCommandScreen>(), remoteScreens(results(query, remote(RemoteType.LOOP_APNS, profiles = false))))
        }
    }

    @Test
    fun overrideFindsTheOverridesScreen() {
        assertEquals(listOf(OVERRIDES), remoteScreens(results("override", remote(RemoteType.TRC))))
        assertEquals(listOf(OVERRIDES), remoteScreens(results("override", remote(RemoteType.LOOP_APNS))))
    }

    @Test
    fun aConfiguredAlarmOpensItselfATypeWithoutOneOpensAddAlarm() {
        val renamed = Alarm.create(AlarmType.NOT_LOOPING).copy(name = "Loop stopped")
        val found = results("not looping", remote(RemoteType.NONE), listOf(renamed))
        assertEquals(listOf(MenuSearchItem.Kind.EditAlarm(renamed.id)), found.map { it.kind }.filter { it is MenuSearchItem.Kind.EditAlarm || it is MenuSearchItem.Kind.AddAlarm })
        assertEquals(listOf("Loop stopped"), found.map { it.title })
        assertTrue(results("missed bolus", remote(RemoteType.NONE)).any { it.kind == MenuSearchItem.Kind.AddAlarm(AlarmType.MISSED_BOLUS) })
    }

    @Test
    fun everyAlarmTypeIsFindable() {
        val items = menuSearchItems(true, remote(RemoteType.TRC), listOf(Alarm.create(AlarmType.LOW), Alarm.create(AlarmType.LOW)))
        for (type in AlarmType.entries) assertTrue(type.raw, items.matching(type.raw).isNotEmpty())
    }

    @Test
    fun screensRankAboveSingleSettings() {
        val found = results("prof", remote(RemoteType.TRC))
        val profiles = found.indexOfFirst { it.kind is MenuSearchItem.Kind.Remote }
        val leaf = found.indexOfFirst { it.subtitle?.startsWith("Settings →") == true }
        assertTrue(profiles >= 0 && leaf >= 0 && profiles < leaf)
    }
}
