package com.loopandlearn.loopfollow.wear.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.HierarchicalFocusCoordinator
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import com.loopandlearn.loopfollow.watch.WatchState
import com.loopandlearn.loopfollow.wear.WatchSession

/** Screens pushed on the main navigation stack. */
object WatchRoute {
    const val HOME = "home"
    const val CHART_SCRUB = "chartScrub"
    const val TREATMENTS = "treatments"
    const val MEAL = "meal"
    const val BOLUS = "bolus"
    const val BOLUS_PRESETS = "bolusPresets"
    const val OVERRIDES = "overrides"
    const val TEMP_TARGETS = "tempTargets"
    const val CONFIRM = "confirm"
    const val SNOOZE = "snooze"
    const val SNOOZE_UNTIL = "snoozeUntil"
}

@Composable
fun WatchRoot() {
    MaterialTheme {
        val state by WatchSession.state.collectAsStateWithLifecycle()
        val nav = rememberSwipeDismissableNavController()
        val navigator = WatchNavigator(nav)
        if (state == null) {
            WaitingForPhone()
            return@MaterialTheme
        }
        // The graph is built once, so each screen reads the latest state itself.
        SwipeDismissableNavHost(navController = nav, startDestination = WatchRoute.HOME) {
            composable(WatchRoute.HOME) { WithState { HomePager(it, navigator) } }
            composable(WatchRoute.CHART_SCRUB) { WithState { ChartScrubScreen(it, onDismiss = { nav.popBackStack() }) } }
            composable(WatchRoute.TREATMENTS) { WithState { s -> RemoteGate(s) { TreatmentMenuScreen(navigator) } } }
            composable(WatchRoute.MEAL) { WithState { s -> RemoteGate(s) { MealEntryScreen(it, navigator) } } }
            composable(WatchRoute.BOLUS) { WithState { s -> RemoteGate(s) { BolusAmountScreen(it, navigator) } } }
            composable(WatchRoute.BOLUS_PRESETS) { WithState { s -> RemoteGate(s) { BolusPresetsScreen(it, navigator) } } }
            composable(WatchRoute.OVERRIDES) { WithState { s -> RemoteGate(s) { PresetListScreen(PresetKind.OVERRIDE, s, it.overridePresets, navigator) } } }
            composable(WatchRoute.TEMP_TARGETS) { WithState { s -> RemoteGate(s) { PresetListScreen(PresetKind.TEMP_TARGET, s, it.tempTargetPresets, navigator) } } }
            composable(WatchRoute.SNOOZE) { WithState { SnoozeOptionsScreen(it, navigator) } }
            composable(WatchRoute.SNOOZE_UNTIL) { WithState { SnoozeUntilTimeScreen(it, navigator) } }
            composable(WatchRoute.CONFIRM) { navigator.pendingRequest?.let { CommandConfirmScreen(it, navigator) } }
        }
    }
}

@Composable
private fun WithState(content: @Composable (WatchState) -> Unit) {
    val state by WatchSession.state.collectAsStateWithLifecycle()
    state?.let { content(it) }
}

@Composable
private fun RemoteGate(state: WatchState, content: @Composable (com.loopandlearn.loopfollow.watch.WatchRemoteConfig) -> Unit) {
    val remote = state.remote
    if (remote != null) {
        content(remote)
    } else {
        Box(Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
            Text("Remote commands are turned off in LoopFollow on the phone.", textAlign = TextAlign.Center)
        }
    }
}

/** The watch pages, paged vertically like the phone's own order: BG, chart, snooze, statistics, info. */
@Composable
private fun HomePager(state: WatchState, navigator: WatchNavigator) {
    val pages = buildList {
        add("glucose")
        add("chart")
        add("snooze")
        if (state.stats != null) add("stats")
        add("info")
    }
    val pager = rememberPagerState { pages.size }
    Box(Modifier.fillMaxSize()) {
        VerticalPager(state = pager, modifier = Modifier.fillMaxSize()) { page ->
            // Only the page on screen takes the crown.
            HierarchicalFocusCoordinator(requiresFocus = { pager.currentPage == page }) {
                when (pages[page]) {
                    "glucose" -> GlucosePage(state, navigator)
                    "chart" -> ChartPage(state, navigator)
                    "snooze" -> SnoozePage(state, navigator)
                    "stats" -> state.stats?.let { StatsPage(state, it) }
                    "info" -> InfoPage(state)
                }
            }
        }
        VerticalPageIndicator(pages.size, pager.currentPage, Modifier.align(Alignment.CenterEnd))
    }
}

@Composable
private fun VerticalPageIndicator(count: Int, selected: Int, modifier: Modifier = Modifier) {
    if (count < 2) return
    Canvas(modifier.padding(end = 4.dp).width(6.dp).fillMaxHeight(0.25f)) {
        val radius = 2.5.dp.toPx()
        val gap = 8.dp.toPx()
        val total = (count - 1) * gap
        val startY = size.height / 2 - total / 2
        for (i in 0 until count) {
            drawCircle(
                color = if (i == selected) WatchColors.primary else WatchColors.gray.copy(alpha = 0.6f),
                radius = radius,
                center = Offset(size.width / 2, startY + i * gap),
            )
        }
    }
}

@Composable
private fun WaitingForPhone() {
    Column(
        Modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Outlined.PhoneAndroid, contentDescription = null, tint = WatchColors.secondary, modifier = Modifier.size(28.dp))
        Text("Waiting for LoopFollow on the phone", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Text("Open LoopFollow on the paired phone.", fontSize = 12.sp, color = WatchColors.secondary, textAlign = TextAlign.Center)
    }
}
