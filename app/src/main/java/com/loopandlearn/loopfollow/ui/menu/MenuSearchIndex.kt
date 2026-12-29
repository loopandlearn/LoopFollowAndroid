package com.loopandlearn.loopfollow.ui.menu

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Book
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Plagiarism
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Share
import androidx.compose.ui.graphics.vector.ImageVector
import com.loopandlearn.loopfollow.alarm.Alarm
import com.loopandlearn.loopfollow.alarm.AlarmType
import com.loopandlearn.loopfollow.storage.TabItem
import com.loopandlearn.loopfollow.ui.Route
import com.loopandlearn.loopfollow.ui.alarms.icon
import com.loopandlearn.loopfollow.ui.icon
import com.loopandlearn.loopfollow.ui.remote.RemoteCommandEntry
import com.loopandlearn.loopfollow.ui.remote.RemoteCommandState
import com.loopandlearn.loopfollow.ui.remote.remoteCommandEntries
import com.loopandlearn.loopfollow.ui.settings.SettingsPage

/** External Support & Community links, shared by the menu and search so their titles live in one place. */
internal val supportLinks = listOf(
    Triple("LoopFollow Docs", Icons.Outlined.Book, "https://loopfollowdocs.org/"),
    Triple("Loop and Learn Discord", Icons.Outlined.Forum, "https://discord.gg/KQgk3gzuYU"),
    Triple("LoopFollow Facebook Group", Icons.Outlined.Groups, "https://www.facebook.com/groups/loopfollowlnl"),
)

/** One searchable menu entry; [kind] says what tapping it does, so results reuse the menu's own navigation. */
internal data class MenuSearchItem(
    val title: String,
    val icon: ImageVector,
    val keywords: List<String>,
    val kind: Kind,
    val subtitle: String? = null,
) {
    sealed class Kind {
        data class Settings(val route: Route) : Kind()
        data class Feature(val item: TabItem) : Kind()
        data class Remote(val entry: RemoteCommandEntry) : Kind()
        data class EditAlarm(val id: String) : Kind()
        data class AddAlarm(val type: AlarmType) : Kind()
        data object ViewLog : Kind()
        data object ShareLogs : Kind()
        data class Link(val url: String) : Kind()
    }

    fun matches(query: String): Boolean =
        title.contains(query, ignoreCase = true) || keywords.any { it.contains(query, ignoreCase = true) }
}

/**
 * Everything the Menu search covers, built from the same sources that draw the menu, the Settings screen, the Remote
 * tab and the alarm list. Screens, features, remote commands and alarms come before single settings, so they rank
 * above them.
 */
internal fun menuSearchItems(nightscoutConfigured: Boolean, remote: RemoteCommandState, alarms: List<Alarm>): List<MenuSearchItem> = buildList {
    add(MenuSearchItem("Settings", Icons.Outlined.Settings, emptyList(), MenuSearchItem.Kind.Settings(Route.Settings)))
    val sections = SettingsPage.menuSections(nightscoutConfigured)
    for ((_, pages) in sections) {
        for (page in pages) add(MenuSearchItem(page.title, page.icon, page.keywords, MenuSearchItem.Kind.Settings(page.route)))
    }
    for (item in TabItem.featureOrder) add(MenuSearchItem(item.displayName, item.icon, emptyList(), MenuSearchItem.Kind.Feature(item)))
    for (entry in remoteCommandEntries(remote)) {
        if (!entry.isAvailable) continue
        add(MenuSearchItem(entry.screen.title, entry.screen.icon, entry.screen.keywords, MenuSearchItem.Kind.Remote(entry), subtitle = "Remote"))
    }
    // One hit per configured alarm, and one per alarm type that has none, which opens Add Alarm.
    fun alarmKeywords(type: AlarmType) = listOf(type.raw, type.blurb, "alarm", "alert")
    for (alarm in alarms.sortedWith(Alarm.byPriorityThenSpec)) {
        add(MenuSearchItem(alarm.name, alarm.type.icon, alarmKeywords(alarm.type), MenuSearchItem.Kind.EditAlarm(alarm.id), subtitle = "Alarms"))
    }
    val configuredTypes = alarms.map { it.type }.toSet()
    for (type in AlarmType.entries) {
        if (type in configuredTypes) continue
        add(MenuSearchItem(type.raw, type.icon, alarmKeywords(type), MenuSearchItem.Kind.AddAlarm(type), subtitle = "Alarms → Add Alarm"))
    }
    add(MenuSearchItem("View Log", Icons.Outlined.Plagiarism, listOf("logging"), MenuSearchItem.Kind.ViewLog))
    add(MenuSearchItem("Share Logs", Icons.Outlined.Share, listOf("logging"), MenuSearchItem.Kind.ShareLogs))
    for ((title, icon, url) in supportLinks) add(MenuSearchItem(title, icon, listOf("support", "community"), MenuSearchItem.Kind.Link(url)))
    for ((_, pages) in sections) {
        for (page in pages) {
            for (leaf in page.leaves) {
                add(MenuSearchItem(leaf.title, page.icon, leaf.keywords, MenuSearchItem.Kind.Settings(page.route), subtitle = "Settings → ${page.title}"))
            }
        }
    }
}

internal fun List<MenuSearchItem>.matching(query: String): List<MenuSearchItem> {
    val trimmed = query.trim()
    return if (trimmed.isEmpty()) this else filter { it.matches(trimmed) }
}
