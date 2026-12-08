package com.loopandlearn.loopfollow.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.loopandlearn.loopfollow.storage.Storage
import com.loopandlearn.loopfollow.ui.NavStack
import com.loopandlearn.loopfollow.ui.components.FormDivider
import com.loopandlearn.loopfollow.ui.components.FormList
import com.loopandlearn.loopfollow.ui.components.NavScreen
import com.loopandlearn.loopfollow.ui.components.NavigationRow
import com.loopandlearn.loopfollow.ui.components.formSection

@Composable
fun SettingsScreen(nav: NavStack) {
    val url by Storage.url.flow.collectAsStateWithLifecycle()
    NavScreen("Settings", onBack = { nav.pop() }) {
        FormList {
            for ((section, pages) in SettingsPage.menuSections(nightscoutConfigured = url.isNotEmpty())) {
                formSection(header = section.title) {
                    pages.forEachIndexed { index, page ->
                        if (index > 0) FormDivider()
                        NavigationRow(page.title, page.icon) { nav.push(page.route) }
                    }
                }
            }
        }
    }
}
