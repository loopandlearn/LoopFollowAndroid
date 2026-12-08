package com.loopandlearn.loopfollow.ui.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Scale
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SettingsInputAntenna
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.ViewWeek
import androidx.compose.material.icons.outlined.WifiTethering
import androidx.compose.ui.graphics.vector.ImageVector
import com.loopandlearn.loopfollow.info.InfoType
import com.loopandlearn.loopfollow.liveactivity.LiveUpdate
import com.loopandlearn.loopfollow.ui.Route

enum class SettingsSection(val title: String) {
    DATA("Data Settings"),
    DISPLAY("Display Settings"),
    APP("App Settings"),
    ALARMS("Alarms"),
    ADVANCED("Advanced Settings"),
}

/**
 * A single setting inside a settings screen, exposed to Menu search. A leaf is not a screen of its own:
 * a search hit opens the [SettingsPage] that contains it.
 */
data class SettingsLeaf(val title: String, val keywords: List<String> = emptyList())

/** The rows of the Settings screen. Its list and the Menu search are both built from these. */
enum class SettingsPage(val title: String, val icon: ImageVector, val keywords: List<String> = emptyList()) {
    NIGHTSCOUT("Nightscout", Icons.Outlined.Explore),
    DEXCOM("Dexcom", Icons.Outlined.Sensors),
    GENERAL("General", Icons.Outlined.Settings),
    GRAPH("Graph", Icons.AutoMirrored.Outlined.ShowChart, listOf("chart")),
    INFO_DISPLAY("Information Display", Icons.Outlined.Info, listOf("info")),
    UNITS("Units and Metrics", Icons.Outlined.Scale, listOf("mmol", "mgdl", "metrics")),
    TABS("Tabs", Icons.Outlined.ViewWeek),
    BACKGROUND_REFRESH("Background Refresh", Icons.Outlined.Refresh),
    IMPORT_EXPORT("Import/Export", Icons.Outlined.Download, listOf("import", "export", "backup")),
    LIVE_ACTIVITY("Live Activity", Icons.Outlined.WifiTethering, listOf("lock screen", "status bar")),
    REMOTE("Remote", Icons.Outlined.SettingsInputAntenna),
    ALARMS("Alarms", Icons.Outlined.NotificationsActive),
    ADVANCED("Advanced", Icons.Outlined.Shield),
    ;

    val route: Route
        get() = when (this) {
            NIGHTSCOUT -> Route.NightscoutSettings()
            DEXCOM -> Route.DexcomSettings()
            GENERAL -> Route.GeneralSettings
            GRAPH -> Route.GraphSettings
            INFO_DISPLAY -> Route.InfoDisplaySettings
            UNITS -> Route.UnitsSettings
            TABS -> Route.TabSettings
            BACKGROUND_REFRESH -> Route.BackgroundRefresh
            IMPORT_EXPORT -> Route.ImportExportSettings
            LIVE_ACTIVITY -> Route.LiveActivitySettings
            REMOTE -> Route.RemoteSettings
            ALARMS -> Route.AlarmSettings
            ADVANCED -> Route.AdvancedSettings
        }

    /**
     * ANDROID-DEVIATION: titles and keywords follow the Android screens, which have no LF Hub, APN, Calendar or
     * Contact pages and have some settings of their own (App Icon, Battery Optimization, alarm permissions,
     * the watch toggle, the history graphs).
     *
     * The settings inside this screen, so Menu search can find a setting (e.g. "Graph Basal") and open the
     * screen that holds it. Titles follow the row or section titles in each screen.
     */
    val leaves: List<SettingsLeaf>
        get() = when (this) {
            NIGHTSCOUT -> listOf(
                SettingsLeaf("URL"),
                SettingsLeaf("Access Token", listOf("token")),
                SettingsLeaf("Enable WebSocket", listOf("websocket", "real-time")),
            )
            DEXCOM -> listOf(
                SettingsLeaf("Username", listOf("user name")),
                SettingsLeaf("Password"),
                SettingsLeaf("Server", listOf("outside us", "non-us")),
            )
            GENERAL -> listOf(
                SettingsLeaf("Persistent Notification"),
                SettingsLeaf("Appearance", listOf("dark mode", "light mode", "theme")),
                SettingsLeaf("App Icon", listOf("icon")),
                SettingsLeaf("Display Small Graph"),
                SettingsLeaf("Color BG Text"),
                SettingsLeaf("Keep Screen Active", listOf("screen lock", "screenlock")),
                SettingsLeaf("Show Display Name"),
                SettingsLeaf("Snoozer emoji"),
                SettingsLeaf("Force portrait mode", listOf("orientation", "landscape")),
                SettingsLeaf("Display Stats", listOf("statistics")),
                SettingsLeaf("Stats Style", listOf("time in range band", "statistics box", "tir band", "progress bar")),
                SettingsLeaf("Stats Period", listOf("statistics period", "last 24 hours", "since midnight", "today", "midnight")),
                SettingsLeaf("Time Zone Override", listOf("timezone")),
                SettingsLeaf("Speak BG", listOf("voice", "speech")),
                SettingsLeaf("Send anonymous usage stats", listOf("telemetry", "diagnostics")),
            )
            GRAPH -> listOf(
                SettingsLeaf("Display Dots"),
                SettingsLeaf("Display Lines"),
                SettingsLeaf("Show DIA Lines", listOf("dia")),
                SettingsLeaf("Show −30 min Line", listOf("-30")),
                SettingsLeaf("Show −90 min Line", listOf("-90")),
                SettingsLeaf("Show Yesterday's BG", listOf("yesterday")),
                SettingsLeaf("Show Midnight Lines"),
                SettingsLeaf("Show Prior Day Time Lines", listOf("prior day", "same time", "yesterday")),
                SettingsLeaf("Show Carb/Bolus Values", listOf("carbs")),
                SettingsLeaf("Show Carb Absorption"),
                SettingsLeaf("Treatments on Small Graph"),
                SettingsLeaf("Show IOB Graph", listOf("history graphs")),
                SettingsLeaf("Show COB Graph", listOf("history graphs")),
                SettingsLeaf("Show Insulin Activity Graph", listOf("history graphs")),
                SettingsLeaf("Insulin Model"),
                SettingsLeaf("Show Smoothed BG"),
                SettingsLeaf("Show Sensitivity Ratio Graph", listOf("autosens")),
                SettingsLeaf("Curve Placement"),
                SettingsLeaf("Small Graph Height", listOf("height")),
                SettingsLeaf("Hours of Prediction", listOf("prediction")),
                SettingsLeaf("Prediction Style"),
                SettingsLeaf("Min Basal", listOf("basal scale")),
                SettingsLeaf("Min BG Scale"),
                SettingsLeaf("Show Days Back", listOf("history", "days back")),
            )
            INFO_DISPLAY -> listOf(SettingsLeaf("Hide Information Table")) + InfoType.entries.map { SettingsLeaf(it.displayName) }
            UNITS -> listOf(
                SettingsLeaf("Glucose Unit"),
                SettingsLeaf("Range Mode", listOf("tir", "titr", "ting", "time in range", "extended")),
                SettingsLeaf("Glycemic Metrics", listOf("hba1c", "ehba1c", "gmi")),
                SettingsLeaf("Variability", listOf("standard deviation", "cv")),
            )
            BACKGROUND_REFRESH -> listOf(
                SettingsLeaf("Background Refresh Mode", listOf("background service")),
                SettingsLeaf("Battery Optimization", listOf("battery", "unrestricted")),
                SettingsLeaf("Alarm Notifications", listOf("notifications", "permission")),
                SettingsLeaf("Full-screen alerts", listOf("full screen", "lock screen", "permission")),
            )
            IMPORT_EXPORT -> listOf(
                SettingsLeaf("Scan QR Code to Import Settings", listOf("qr")),
                SettingsLeaf("Export Settings To QR Code", listOf("qr")),
            )
            LIVE_ACTIVITY -> buildList {
                add(SettingsLeaf("Enable Live Activity"))
                add(SettingsLeaf("Restart Live Activity"))
                if (LiveUpdate.supported) add(SettingsLeaf("Show in Status Bar"))
                add(SettingsLeaf("Grid Slots"))
            }
            REMOTE -> listOf(
                SettingsLeaf("Loop Remote Control"),
                SettingsLeaf("Trio Remote Control", listOf("trc")),
                SettingsLeaf("Meal with Bolus"),
                SettingsLeaf("Meal with Fat/Protein"),
                SettingsLeaf("Guardrails", listOf("max bolus", "max carbs", "max fat", "max protein")),
                SettingsLeaf("Bolus Increment"),
                SettingsLeaf("Allow Commands from the Watch", listOf("watch")),
                SettingsLeaf("Shared Secret"),
                SettingsLeaf("APNS Key ID", listOf("apns")),
                SettingsLeaf("APNS Key", listOf("apns", "p8")),
                SettingsLeaf("QR Code URL", listOf("qr")),
            )
            ALARMS -> listOf(
                SettingsLeaf("All Alerts Snoozed", listOf("snooze all")),
                SettingsLeaf("All Sounds Muted", listOf("mute all")),
                SettingsLeaf("Day starts", listOf("schedule", "day/night")),
                SettingsLeaf("Night starts", listOf("schedule", "day/night")),
                SettingsLeaf("Override System Volume", listOf("volume")),
                SettingsLeaf("Audio During Calls"),
                SettingsLeaf("Ignore Zero BG"),
                SettingsLeaf("Auto-Snooze CGM Start", listOf("autosnooze")),
                SettingsLeaf("Volume Buttons Snooze Alarms"),
            )
            ADVANCED -> listOf(
                SettingsLeaf("Download Treatments"),
                SettingsLeaf("Graph Basal"),
                SettingsLeaf("Graph Bolus"),
                SettingsLeaf("Graph Carbs"),
                SettingsLeaf("Graph Other Treatments"),
                SettingsLeaf("BG Update Delay", listOf("delay")),
                SettingsLeaf("Debug Log Level", listOf("logging")),
            )
            TABS -> emptyList()
        }

    companion object {
        /** The Settings rows in order and grouped, with the rows that need Nightscout left out without it. */
        fun menuSections(nightscoutConfigured: Boolean): List<Pair<SettingsSection, List<SettingsPage>>> {
            val display = buildList {
                add(GENERAL)
                add(GRAPH)
                if (nightscoutConfigured) add(INFO_DISPLAY)
                add(UNITS)
                add(TABS)
            }
            val app = buildList {
                add(BACKGROUND_REFRESH)
                add(IMPORT_EXPORT)
                add(LIVE_ACTIVITY)
                if (nightscoutConfigured) add(REMOTE)
            }
            return listOf(
                SettingsSection.DATA to listOf(NIGHTSCOUT, DEXCOM),
                SettingsSection.DISPLAY to display,
                SettingsSection.APP to app,
                SettingsSection.ALARMS to listOf(ALARMS),
                SettingsSection.ADVANCED to listOf(ADVANCED),
            )
        }
    }
}
