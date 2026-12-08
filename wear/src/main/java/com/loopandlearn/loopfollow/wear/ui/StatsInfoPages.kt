package com.loopandlearn.loopfollow.wear.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.ScalingLazyListAnchorType
import androidx.wear.compose.foundation.lazy.ScalingLazyListState
import androidx.wear.compose.material.Text
import com.loopandlearn.loopfollow.watch.WatchDataSource
import com.loopandlearn.loopfollow.watch.WatchState
import com.loopandlearn.loopfollow.watch.WatchStats

/** The statistics panel from under the phone's chart: the same pie and values. */
@Composable
fun StatsPage(state: WatchState, stats: WatchStats) {
    Column(
        Modifier.fillMaxSize().padding(start = 18.dp, end = 22.dp, top = 22.dp, bottom = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
    ) {
        Text("Statistics", fontSize = 13.sp, color = WatchColors.secondary)
        // Same colors as the phone's pie: red low, green in range, yellow high.
        val slices = listOf(
            maxOf(stats.pieLow, 0.1) to WatchColors.red,
            maxOf(stats.pieRange, 0.1) to WatchColors.green,
            maxOf(stats.pieHigh, 0.1) to WatchColors.yellow,
        )
        Canvas(Modifier.size(60.dp)) {
            val total = slices.sumOf { it.first }
            var start = -90f
            for ((value, color) in slices) {
                val sweep = (value / total * 360).toFloat()
                drawArc(color, start, sweep, useCenter = true)
                start += sweep
            }
        }
        Row(Modifier.fillMaxWidth()) {
            StatValue("Low:", stats.lowPercent)
            StatValue("In Range:", stats.inRangePercent)
            StatValue("High:", stats.highPercent)
        }
        Row(Modifier.fillMaxWidth()) {
            StatValue("Avg BG:", stats.avgBG)
            StatValue(stats.estA1CTitle, stats.estA1C)
            StatValue(stats.stdDevTitle, stats.stdDev)
        }
        if (state.source == WatchDataSource.WATCH) {
            Text("From the phone at ${shortTime(state.phoneBuiltAt)}", fontSize = 10.sp, color = WatchColors.orange)
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.StatValue(title: String, value: String) {
    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, fontSize = 10.sp, color = WatchColors.secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value.ifEmpty { "—" }, fontSize = 11.sp, maxLines = 1)
    }
}

/** The phone's info table: the same rows, order and threshold coloring. */
/** The info rows. The home pager owns [listState] and scrolls it with the crown before paging. */
@Composable
fun InfoPage(state: WatchState, listState: ScalingLazyListState) {
    ScalingLazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        rotaryScrollableBehavior = null,
        autoCentering = null,
        anchorType = ScalingLazyListAnchorType.ItemStart,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 14.dp, end = 20.dp, top = 24.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        item { Text("Info", fontSize = 13.sp, color = WatchColors.secondary) }
        if (state.source == WatchDataSource.WATCH && state.infoRows.isNotEmpty()) {
            item { Text("From the phone at ${shortTime(state.phoneBuiltAt)}", fontSize = 10.sp, color = WatchColors.orange) }
        }
        if (state.infoRows.isEmpty()) {
            item { Text("No info rows are shown on the phone.", fontSize = 12.sp, color = WatchColors.secondary, textAlign = TextAlign.Center) }
        }
        for (row in state.infoRows) {
            item {
                Column {
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(row.name, fontSize = 12.sp, color = WatchColors.secondary, maxLines = 1)
                        Spacer(Modifier.weight(1f).size(4.dp))
                        Text(row.value, fontSize = 12.sp, color = WatchColors.info(row.level), maxLines = 1, textAlign = TextAlign.End)
                    }
                    Box(Modifier.fillMaxWidth().height(0.5.dp).padding(0.dp)) {
                        Canvas(Modifier.fillMaxSize()) { drawRect(WatchColors.gray.copy(alpha = 0.4f)) }
                    }
                }
            }
        }
    }
}
