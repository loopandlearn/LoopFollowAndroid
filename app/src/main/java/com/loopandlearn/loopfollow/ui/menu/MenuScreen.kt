package com.loopandlearn.loopfollow.ui.menu

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.composed
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.outlined.Search
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.loopandlearn.loopfollow.ui.settings.SettingsPage
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Book
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Plagiarism
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.loopandlearn.loopfollow.BuildConfig
import com.loopandlearn.loopfollow.helpers.LogManager
import com.loopandlearn.loopfollow.storage.Observable
import com.loopandlearn.loopfollow.storage.Storage
import com.loopandlearn.loopfollow.storage.TabItem
import com.loopandlearn.loopfollow.ui.NavStack
import com.loopandlearn.loopfollow.ui.Route
import com.loopandlearn.loopfollow.ui.components.FormDivider
import com.loopandlearn.loopfollow.ui.components.FormList
import com.loopandlearn.loopfollow.ui.components.FormRow
import com.loopandlearn.loopfollow.ui.components.FormText
import com.loopandlearn.loopfollow.ui.components.LabeledValueRow
import com.loopandlearn.loopfollow.ui.components.NavigationRow
import com.loopandlearn.loopfollow.ui.components.formSection
import com.loopandlearn.loopfollow.ui.icon
import com.loopandlearn.loopfollow.ui.theme.LocalAppColors

/** External Support & Community links, shared by the menu and search so their titles live in one place. */
private val supportLinks = listOf(
    Triple("LoopFollow Docs", Icons.Outlined.Book, "https://loopfollowdocs.org/"),
    Triple("Loop and Learn Discord", Icons.Outlined.Forum, "https://discord.gg/KQgk3gzuYU"),
    Triple("LoopFollow Facebook Group", Icons.Outlined.Groups, "https://www.facebook.com/groups/loopfollowlnl"),
)

/** One searchable menu entry; [kind] says what tapping it does, so results reuse the menu's own navigation. */
private data class MenuSearchItem(
    val title: String,
    val icon: ImageVector,
    val keywords: List<String>,
    val kind: Kind,
    val subtitle: String? = null,
) {
    sealed class Kind {
        data class Settings(val route: Route) : Kind()
        data class Feature(val item: TabItem) : Kind()
        data object ViewLog : Kind()
        data object ShareLogs : Kind()
        data class Link(val url: String) : Kind()
    }

    fun matches(query: String): Boolean =
        title.contains(query, ignoreCase = true) || keywords.any { it.contains(query, ignoreCase = true) }
}

/**
 * Everything the Menu search covers, built from the same sources that draw the menu and the Settings screen.
 * Single settings come last, so screens and features rank above them.
 */
private fun menuSearchItems(nightscoutConfigured: Boolean): List<MenuSearchItem> = buildList {
    add(MenuSearchItem("Settings", Icons.Outlined.Settings, emptyList(), MenuSearchItem.Kind.Settings(Route.Settings)))
    val sections = SettingsPage.menuSections(nightscoutConfigured)
    for ((_, pages) in sections) {
        for (page in pages) add(MenuSearchItem(page.title, page.icon, page.keywords, MenuSearchItem.Kind.Settings(page.route)))
    }
    for (item in TabItem.featureOrder) add(MenuSearchItem(item.displayName, item.icon, emptyList(), MenuSearchItem.Kind.Feature(item)))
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

/** [searchText] is held with the tab stacks, so it is still there after returning from a result. */
@Composable
fun MenuScreen(nav: NavStack, searchText: MutableState<String>) {
    val colors = LocalAppColors.current
    val context = LocalContext.current
    var noLogs by remember { mutableStateOf(false) }
    var searchText by searchText
    val url by Storage.url.flow.collectAsStateWithLifecycle()
    val query = searchText.trim()

    fun selectFeature(item: TabItem) {
        val tabIndex = Storage.orderedTabBarItems().indexOf(item)
        if (tabIndex >= 0) Observable.selectedTabIndex.value = tabIndex else nav.push(Route.Feature(item))
    }
    fun shareLogs() {
        if (LogManager.logFilesForTodayAndYesterday().isEmpty()) noLogs = true else nav.push(Route.ShareLogs)
    }
    fun openLink(url: String) = context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))

    Column(Modifier.fillMaxSize().background(colors.groupedBackground)) {
        Text(
            "Menu",
            fontSize = 34.sp,
            fontWeight = FontWeight.Bold,
            color = colors.primaryText,
            modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 4.dp),
        )
        MenuSearchField(searchText, { searchText = it })
        if (query.isNotEmpty()) {
            val results = menuSearchItems(nightscoutConfigured = url.isNotEmpty()).filter { it.matches(query) }
            if (results.isEmpty()) {
                NoResults(query)
            } else {
                FormList(Modifier.keyboardPadding()) {
                    formSection {
                        results.forEachIndexed { index, item ->
                            if (index > 0) FormDivider()
                            SearchResultRow(item) {
                                when (val kind = item.kind) {
                                    is MenuSearchItem.Kind.Settings -> nav.push(kind.route)
                                    is MenuSearchItem.Kind.Feature -> selectFeature(kind.item)
                                    MenuSearchItem.Kind.ViewLog -> nav.push(Route.Log)
                                    MenuSearchItem.Kind.ShareLogs -> shareLogs()
                                    is MenuSearchItem.Kind.Link -> openLink(kind.url)
                                }
                            }
                        }
                    }
                }
            }
        } else {
            FormList {
                formSection {
                    NavigationRow("Settings", Icons.Outlined.Settings) { nav.push(Route.Settings) }
                }
                formSection(header = "Features") {
                    TabItem.featureOrder.forEachIndexed { index, item ->
                        if (index > 0) FormDivider()
                        NavigationRow(item.displayName, item.icon) { selectFeature(item) }
                    }
                }
                formSection(header = "Logging") {
                    NavigationRow("View Log", Icons.Outlined.Plagiarism) { nav.push(Route.Log) }
                    FormDivider()
                    FormRow(onClick = { shareLogs() }) {
                        Icon(Icons.Outlined.Share, null, tint = colors.blue, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(12.dp))
                        FormText("Share Logs")
                    }
                }
                formSection(header = "Support & Community") {
                    supportLinks.forEachIndexed { index, (title, icon, url) ->
                        if (index > 0) FormDivider()
                        FormRow(onClick = { openLink(url) }) {
                            Icon(icon, null, tint = colors.blue, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(12.dp))
                            FormText(title, modifier = Modifier.weight(1f))
                            Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, tint = colors.gray, modifier = Modifier.size(18.dp))
                        }
                    }
                }
                formSection(header = "Build Information") {
                    LabeledValueRow("Version", BuildConfig.VERSION_NAME)
                    FormDivider()
                    LabeledValueRow("Platform", "Android ${android.os.Build.VERSION.RELEASE}")
                }
            }
        }
    }

    if (noLogs) {
        AlertDialog(
            onDismissRequest = { noLogs = false },
            title = { Text("No Logs Available") },
            text = { Text("There are no logs to share.") },
            confirmButton = { TextButton(onClick = { noLogs = false }) { Text("OK") } },
        )
    }
}

@Composable
private fun MenuSearchField(text: String, onChange: (String) -> Unit) {
    val colors = LocalAppColors.current
    val focusManager = LocalFocusManager.current
    Row(
        Modifier
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .fillMaxWidth()
            .background(colors.cell, RoundedCornerShape(10.dp))
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Search, null, tint = colors.gray, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(6.dp))
        Box(Modifier.weight(1f)) {
            if (text.isEmpty()) Text("Search", fontSize = 17.sp, color = colors.gray)
            BasicTextField(
                value = text,
                onValueChange = onChange,
                singleLine = true,
                textStyle = TextStyle(fontSize = 17.sp, color = colors.primaryText),
                cursorBrush = SolidColor(colors.blue),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, autoCorrectEnabled = false),
                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (text.isNotEmpty()) {
            Spacer(Modifier.width(6.dp))
            Icon(
                Icons.Filled.Cancel,
                contentDescription = "Clear",
                tint = colors.gray,
                modifier = Modifier.size(20.dp).clickable { onChange("") },
            )
        }
    }
}

@Composable
private fun SearchResultRow(item: MenuSearchItem, onClick: () -> Unit) {
    val colors = LocalAppColors.current
    FormRow(onClick = onClick) {
        Icon(item.icon, null, tint = colors.blue, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            FormText(item.title)
            item.subtitle?.let { Text(it, fontSize = 13.sp, color = colors.secondaryText) }
        }
        if (item.kind is MenuSearchItem.Kind.Link) {
            Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, tint = colors.gray, modifier = Modifier.size(18.dp))
        } else if (item.kind != MenuSearchItem.Kind.ShareLogs) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = colors.gray.copy(alpha = 0.6f))
        }
    }
}

@Composable
private fun NoResults(query: String) {
    val colors = LocalAppColors.current
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Outlined.Search, null, tint = colors.secondaryText, modifier = Modifier.size(40.dp))
        Spacer(Modifier.height(8.dp))
        Text("No Results", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = colors.primaryText)
        Text("No matches for “$query”.", fontSize = 15.sp, color = colors.secondaryText, textAlign = TextAlign.Center)
    }
}

/**
 * Bottom padding for the part of the keyboard that covers this element. The tab bar sits between the Menu and
 * the bottom of the window, so the full keyboard height would leave a gap above the keyboard.
 */
private fun Modifier.keyboardPadding(): Modifier = composed {
    val density = LocalDensity.current
    val view = LocalView.current
    val keyboard = WindowInsets.ime.getBottom(density)
    var belowElement by remember { mutableIntStateOf(0) }
    this
        .onGloballyPositioned { belowElement = view.height - it.boundsInWindow().bottom.toInt() }
        .padding(bottom = with(density) { maxOf(0, keyboard - belowElement).toDp() })
}
