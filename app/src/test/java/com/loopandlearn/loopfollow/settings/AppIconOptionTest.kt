package com.loopandlearn.loopfollow.settings

import android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
import android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED
import android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED
import com.loopandlearn.loopfollow.ui.settings.AppIconOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AppIconOptionTest {
    @Test
    fun ordersOptionsAsIOS() {
        assertEquals(
            listOf("Classic", "Pink", "Lavender", "Mint", "Midnight", "Spring", "Summer", "Autumn", "Winter"),
            AppIconOption.entries.map { it.displayName },
        )
    }

    @Test
    fun aliasNamesResolveAgainstTheNamespace() {
        assertEquals("com.loopandlearn.loopfollow.AppIconClassic", AppIconOption.CLASSIC.aliasClassName)
        assertEquals("com.loopandlearn.loopfollow.AppIconMidnight", AppIconOption.MIDNIGHT.aliasClassName)
    }

    @Test
    fun everyAliasIsInTheManifest() {
        val manifest = listOf("src/main/AndroidManifest.xml", "app/src/main/AndroidManifest.xml").map(::File).first { it.exists() }.readText()
        for (option in AppIconOption.entries) {
            assertTrue(option.displayName, manifest.contains("android:name=\".AppIcon${option.displayName}\""))
        }
    }

    @Test
    fun defaultStatesMeanClassic() {
        assertEquals(AppIconOption.CLASSIC, AppIconOption.fromEnabledStates { COMPONENT_ENABLED_STATE_DEFAULT })
    }

    @Test
    fun enabledAliasIsTheChoice() {
        val enabled = AppIconOption.SUMMER.aliasClassName
        val choice = AppIconOption.fromEnabledStates {
            when (it) {
                enabled -> COMPONENT_ENABLED_STATE_ENABLED
                AppIconOption.CLASSIC.aliasClassName -> COMPONENT_ENABLED_STATE_DISABLED
                else -> COMPONENT_ENABLED_STATE_DEFAULT
            }
        }
        assertEquals(AppIconOption.SUMMER, choice)
    }

    @Test
    fun allDisabledFallsBackToClassic() {
        assertEquals(AppIconOption.CLASSIC, AppIconOption.fromEnabledStates { COMPONENT_ENABLED_STATE_DISABLED })
    }
}
