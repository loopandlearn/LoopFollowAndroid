package com.loopandlearn.loopfollow.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsPagesTest {
    private fun pages(nightscout: Boolean) = SettingsPage.menuSections(nightscout).flatMap { it.second }

    @Test
    fun nightscoutRowsShowOnlyWithNightscout() {
        assertFalse(SettingsPage.INFO_DISPLAY in pages(nightscout = false))
        assertFalse(SettingsPage.REMOTE in pages(nightscout = false))
        assertTrue(SettingsPage.INFO_DISPLAY in pages(nightscout = true))
        assertTrue(SettingsPage.REMOTE in pages(nightscout = true))
    }

    @Test
    fun everyPageIsListedOnceWithNightscout() {
        val listed = pages(nightscout = true)
        assertEquals(SettingsPage.entries.toSet(), listed.toSet())
        assertEquals(listed.size, listed.toSet().size)
    }

    @Test
    fun sectionsFollowIos() {
        assertEquals(
            listOf("Data Settings", "Display Settings", "App Settings", "Alarms", "Advanced Settings"),
            SettingsPage.menuSections(true).map { it.first.title },
        )
    }
}
