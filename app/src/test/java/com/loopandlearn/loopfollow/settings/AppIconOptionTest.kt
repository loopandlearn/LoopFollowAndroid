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
        assertEquals("com.loopandlearn.loopfollow.ui.MainActivity", AppIconOption.CLASSIC.aliasClassName)
        assertEquals("com.loopandlearn.loopfollow.AppIconMidnight", AppIconOption.MIDNIGHT.aliasClassName)
    }

    @Test
    fun everyAliasIsInTheManifest() {
        val manifest = listOf("src/main/AndroidManifest.xml", "app/src/main/AndroidManifest.xml").map(::File).first { it.exists() }.readText()
        for (option in AppIconOption.entries) {
            val name = option.aliasClassName.removePrefix(AppIconOption.NAMESPACE)
            assertTrue(option.displayName, manifest.contains("android:name=\"$name\""))
        }
        assertEquals(1, Regex("android:enabled=\"true\"").findAll(manifest).count())
        assertEquals(AppIconOption.entries.size, Regex("android.intent.category.LAUNCHER").findAll(manifest).count())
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
    fun countsEnabledAliases() {
        assertEquals(1, AppIconOption.enabledCount { COMPONENT_ENABLED_STATE_DEFAULT })
        assertEquals(0, AppIconOption.enabledCount { COMPONENT_ENABLED_STATE_DISABLED })
        assertEquals(2, AppIconOption.enabledCount {
            if (it == AppIconOption.PINK.aliasClassName) COMPONENT_ENABLED_STATE_ENABLED else COMPONENT_ENABLED_STATE_DEFAULT
        })
    }

    @Test
    fun allDisabledFallsBackToClassic() {
        assertEquals(AppIconOption.CLASSIC, AppIconOption.fromEnabledStates { COMPONENT_ENABLED_STATE_DISABLED })
    }
}
