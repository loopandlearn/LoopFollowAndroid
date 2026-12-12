package com.loopandlearn.loopfollow.wear.ui

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.Vaccines
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.wear.compose.foundation.rememberActiveFocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.background
import androidx.wear.compose.material.Text
import com.loopandlearn.loopfollow.watch.WatchFormat
import com.loopandlearn.loopfollow.watch.WatchReading
import com.loopandlearn.loopfollow.watch.WatchState
import com.loopandlearn.loopfollow.watch.WatchUnit
import com.loopandlearn.loopfollow.wear.Haptics
import com.loopandlearn.loopfollow.wear.Rotary
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.roundToInt

/** Chart time spans in hours, stepped through by the button in the corner. */
val chartSpans = listOf(1.0, 3.0, 6.0, 12.0, 24.0)

private fun spanPrefs(context: Context) = context.getSharedPreferences("watch", Context.MODE_PRIVATE)

@Composable
private fun rememberSpan(): Pair<Double, (Double) -> Unit> {
    val context = LocalContext.current
    var span by remember { mutableDoubleStateOf(spanPrefs(context).getFloat("chartSpanHours", 3f).toDouble()) }
    return span to { value: Double ->
        span = value
        spanPrefs(context).edit().putFloat("chartSpanHours", value.toFloat()).apply()
    }
}

/** The full chart on its own page. Tap the chart to open it for scrubbing; the button at the top changes the time span. */
@Composable
fun ChartPage(state: WatchState, navigator: WatchNavigator) {
    val now by rememberNow(60_000)
    val (span, setSpan) = rememberSpan()
    Column(
        Modifier.fillMaxSize().padding(start = 14.dp, end = 18.dp, top = 8.dp, bottom = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SpanButton(span, setSpan)
        WatchChart(
            state, now, span, scrubOffset = null,
            modifier = Modifier.fillMaxWidth().weight(1f).clickable { navigator.push(WatchRoute.CHART_SCRUB) },
        )
        state.activeOverride(now)?.let { OverrideLine(it.name, it.percent) }
    }
}

/**
 * The chart on a screen of its own, where the crown (or a horizontal drag) moves the marker back in time.
 * The time, BG, carbs, insulin and override at the marker show below the chart. Tap the chart or swipe back to leave.
 */
@Composable
fun ChartScrubScreen(state: WatchState, onDismiss: () -> Unit) {
    val now by rememberNow(60_000)
    val (span, setSpan) = rememberSpan()
    val context = LocalContext.current
    // Five-minute steps, back to the start of the 24 hours the phone sends.
    val maxSteps = maxOf(0, ((24 - span * 0.75) * 12).toInt())
    var steps by remember { mutableIntStateOf(0) }
    var rotaryAccumulator by remember { mutableDoubleStateOf(0.0) }
    var dragAccumulator by remember { mutableDoubleStateOf(0.0) }
    val focus = rememberActiveFocusRequester()
    // About three hours of five-minute steps per turn of the crown.
    val stepPixels = remember { (Rotary.fullTurnPixels(context) ?: 640f) / 36 }
    LaunchedEffect(span) { steps = steps.coerceAtMost(maxSteps) }

    fun move(delta: Int) {
        val next = (steps + delta).coerceIn(0, maxSteps)
        if (next != steps) {
            steps = next
            Haptics.tick(context)
        }
    }

    val marker = markerDate(state, now, span, steps * 300.0)
    Column(
        Modifier
            .fillMaxSize()
            .onRotaryScrollEvent { event ->
                rotaryAccumulator += event.verticalScrollPixels
                val threshold = stepPixels.toDouble()
                while (abs(rotaryAccumulator) >= threshold) {
                    // Turning the crown away from you moves back in time.
                    move(if (rotaryAccumulator > 0) 1 else -1)
                    rotaryAccumulator -= threshold * if (rotaryAccumulator > 0) 1 else -1
                }
                true
            }
            .focusRequester(focus)
            .focusable()
            .padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SpanButton(span, setSpan)
        WatchChart(
            state, now, span, scrubOffset = steps * 300.0,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clickable { onDismiss() }
                .pointerInput(maxSteps) {
                    detectHorizontalDragGestures { _, dragAmount ->
                        dragAccumulator += dragAmount
                        val threshold = 12.dp.toPx()
                        while (abs(dragAccumulator) >= threshold) {
                            // Dragging right pulls older data into view.
                            move(if (dragAccumulator > 0) 1 else -1)
                            dragAccumulator -= threshold * if (dragAccumulator > 0) 1 else -1
                        }
                    }
                },
        )
        ScrubDetails(state, marker)
        state.activeOverride(marker)?.let { OverrideLine(it.name, it.percent) }
    }
}

/**
 * Time, BG, carbs and insulin at the marker. Carbs and boluses count when they fall within the marker's
 * five-minute step, so each entry shows at exactly one step.
 */
@Composable
private fun ScrubDetails(state: WatchState, marker: Double) {
    val nearest = state.readings.minByOrNull { abs(it.t - marker) }?.takeIf { abs(it.t - marker) <= 450 }
    val carbs = total(state.carbs, marker)
    val insulin = total(state.boluses, marker)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(shortTime(marker), fontSize = 12.sp, color = WatchColors.secondary, maxLines = 1)
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (nearest != null) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(WatchColors.bg(nearest.v, state.lowMgdl, state.highMgdl, state.snapshot?.unit ?: WatchUnit.MGDL)))
                Text(" " + WatchFormat.glucose(nearest.v, state.snapshot?.unit ?: WatchUnit.MGDL), fontSize = 12.sp, maxLines = 1)
            } else {
                Text("—", fontSize = 12.sp)
            }
        }
        carbs?.let { IconValue(Icons.Outlined.Restaurant, WatchFormat.cob(it), WatchColors.primary) }
        insulin?.let { IconValue(Icons.Outlined.Vaccines, "${WatchFormat.insulin(it)} U", WatchColors.primary) }
    }
}

/** Sum of the entries within half a step of the marker, or null when there are none. */
private fun total(entries: List<WatchReading>, marker: Double): Double? {
    val matching = entries.filter { abs(it.t - marker) < 150 }
    return if (matching.isEmpty()) null else matching.sumOf { it.v }
}

@Composable
private fun SpanButton(span: Double, setSpan: (Double) -> Unit) {
    Text(
        "${span.toInt()} h",
        fontSize = 12.sp,
        color = WatchColors.primary,
        modifier = Modifier
            .clip(CircleShape)
            .background(WatchColors.gray.copy(alpha = 0.3f))
            .clickable {
                val index = chartSpans.indexOf(span).takeIf { it >= 0 } ?: 1
                setSpan(chartSpans[(index + 1) % chartSpans.size])
            }
            .padding(horizontal = 10.dp, vertical = 3.dp),
    )
}

/** The visible span ends a little after now so the prediction stays visible; while scrubbing it moves back by the offset. */
fun chartWindow(state: WatchState, now: Double, spanHours: Double, scrubOffset: Double): ClosedFloatingPointRange<Double> {
    val span = spanHours * 3600
    val lookAhead = if (state.predictions.isEmpty() && state.cone.isEmpty()) span * 0.05 else span * 0.25
    val end = now + lookAhead - scrubOffset
    return (end - span)..end
}

/** While scrubbing, the time the marker points at: three quarters across the chart. */
fun markerDate(state: WatchState, now: Double, spanHours: Double, scrubOffset: Double): Double =
    chartWindow(state, now, spanHours, scrubOffset).endInclusive - spanHours * 3600 * 0.25

/**
 * BG chart in the phone's colors: readings colored by range, dashed low/high lines, prediction lines or cone in
 * their phone colors, boluses and carbs as markers, and overrides as a green band along the top.
 */
@Composable
fun WatchChart(state: WatchState, now: Double, spanHours: Double, scrubOffset: Double?, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val unit = state.snapshot?.unit ?: WatchUnit.MGDL
    Canvas(modifier) {
        val window = chartWindow(state, now, spanHours, scrubOffset ?: 0.0)
        val inWindow = { t: Double -> t >= window.start && t <= window.endInclusive }
        val readings = state.readings.filter { inWindow(it.t) }
        val predictions = state.predictions.map { it.kind to it.points.filter { p -> inWindow(p.t) } }
        val cone = state.cone.filter { inWindow(it.t) }
        val overrides = (state.overrides ?: emptyList()).filter { it.end > window.start && it.start < window.endInclusive }
        val highest = maxOf(readings.maxOfOrNull { it.v } ?: 0.0, predictions.flatMap { it.second }.maxOfOrNull { it.v } ?: 0.0, cone.maxOfOrNull { it.high } ?: 0.0)
        val top = minOf(maxOf(250.0, highest + 20), 400.0)
        val bottom = 39.0

        val labelStyle = TextStyle(fontSize = 9.sp, color = WatchColors.secondary)
        val axisWidth = 22.dp.toPx()
        val axisHeight = 12.dp.toPx()
        val plot = Size(size.width - axisWidth, size.height - axisHeight)
        fun x(t: Double) = ((t - window.start) / (window.endInclusive - window.start)).toFloat() * plot.width
        fun y(v: Double) = (1 - ((v.coerceIn(bottom, top) - bottom) / (top - bottom))).toFloat() * plot.height
        val grid = WatchColors.gray.copy(alpha = 0.3f)

        // Y axis on the trailing side.
        val ySteps = if (unit == WatchUnit.MMOL) listOf(72.0, 144.0, 216.0, 288.0, 360.0) else listOf(100.0, 200.0, 300.0)
        for (v in ySteps.filter { it < top }) {
            drawLine(grid, Offset(0f, y(v)), Offset(plot.width, y(v)), 0.5.dp.toPx())
            drawLabel(measurer, WatchFormat.glucose(v, unit), Offset(plot.width + 3.dp.toPx(), y(v)), labelStyle, centerY = true)
        }
        // Hour ticks, leaving out those too close to an edge for their label to fit.
        for ((t, label) in hourTicks(window, spanHours)) {
            drawLine(grid, Offset(x(t), 0f), Offset(x(t), plot.height), 0.5.dp.toPx())
            drawLabel(measurer, label, Offset(x(t), plot.height + 1.dp.toPx()), labelStyle, centerX = true)
        }

        val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))
        drawLine(WatchColors.yellow.copy(alpha = 0.5f), Offset(0f, y(state.highMgdl)), Offset(plot.width, y(state.highMgdl)), 1.dp.toPx(), pathEffect = dash)
        drawLine(WatchColors.red.copy(alpha = 0.5f), Offset(0f, y(state.lowMgdl)), Offset(plot.width, y(state.lowMgdl)), 1.dp.toPx(), pathEffect = dash)
        if (inWindow(now)) drawLine(WatchColors.gray.copy(alpha = 0.5f), Offset(x(now), 0f), Offset(x(now), plot.height), 1.dp.toPx())

        if (cone.size >= 2) {
            val path = Path()
            cone.forEachIndexed { i, p -> if (i == 0) path.moveTo(x(p.t), y(minOf(p.high, top))) else path.lineTo(x(p.t), y(minOf(p.high, top))) }
            cone.asReversed().forEach { p -> path.lineTo(x(p.t), y(p.low)) }
            path.close()
            drawPath(path, WatchColors.blue.copy(alpha = 0.4f))
        }

        // A thin band along the top edge, like the override strip on the phone's chart.
        for (o in overrides) {
            val x1 = x(maxOf(o.start, window.start))
            val x2 = x(minOf(o.end, window.endInclusive))
            drawRect(WatchColors.green.copy(alpha = 0.8f), Offset(x1, 0f), Size(maxOf(x2 - x1, 1f), 4.dp.toPx()))
        }

        if (scrubOffset != null) {
            val m = markerDate(state, now, spanHours, scrubOffset)
            drawLine(WatchColors.primary.copy(alpha = 0.8f), Offset(x(m), 0f), Offset(x(m), plot.height), 1.dp.toPx())
        }

        for ((kind, points) in predictions) {
            if (points.size < 2) continue
            val path = Path()
            points.forEachIndexed { i, p -> if (i == 0) path.moveTo(x(p.t), y(minOf(p.v, top))) else path.lineTo(x(p.t), y(minOf(p.v, top))) }
            drawPath(path, WatchColors.prediction(kind), style = Stroke(1.5.dp.toPx()))
        }

        val radius = if (spanHours <= 3) 2.1.dp.toPx() else 1.4.dp.toPx()
        for (r in readings) {
            drawCircle(WatchColors.bg(r.v, state.lowMgdl, state.highMgdl, state.snapshot?.unit ?: WatchUnit.MGDL), radius, Offset(x(r.t), y(minOf(r.v, top))))
        }

        // Markers sit next to the BG reading closest in time: boluses above, carbs below, as on the phone.
        fun markerY(t: Double): Double = minOf(state.readings.minByOrNull { abs(it.t - t) }?.v ?: 100.0, top - 30)
        for (c in state.carbs.filter { inWindow(it.t) }) {
            drawCircle(WatchColors.orange.copy(alpha = 0.85f), 3.dp.toPx(), Offset(x(c.t), y(maxOf(markerY(c.t) - 30, 45.0))))
        }
        for (b in state.boluses.filter { inWindow(it.t) }) {
            val cx = x(b.t)
            val cy = y(markerY(b.t) + 30)
            val s = 3.dp.toPx()
            val path = Path().apply {
                moveTo(cx, cy + s)
                lineTo(cx - s, cy - s * 0.8f)
                lineTo(cx + s, cy - s * 0.8f)
                close()
            }
            drawPath(path, WatchColors.blue.copy(alpha = 0.85f))
        }
    }
}

private fun DrawScope.drawLabel(measurer: TextMeasurer, text: String, at: Offset, style: TextStyle, centerX: Boolean = false, centerY: Boolean = false) {
    val layout = measurer.measure(text, style)
    val dx = if (centerX) -layout.size.width / 2f else 0f
    val dy = if (centerY) -layout.size.height / 2f else 0f
    drawText(layout, topLeft = Offset(at.x + dx, at.y + dy))
}

/** Whole hours in the window at the span's step, leaving out those too close to an edge for their label to fit. */
private fun hourTicks(window: ClosedFloatingPointRange<Double>, spanHours: Double): List<Pair<Double, String>> {
    val step = if (spanHours > 6) 6 else if (spanHours > 3) 2 else 1
    val margin = (window.endInclusive - window.start) * 0.06
    val cal = Calendar.getInstance()
    cal.timeInMillis = (window.start * 1000).toLong()
    cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    cal.add(Calendar.HOUR_OF_DAY, 1)
    val ticks = mutableListOf<Pair<Double, String>>()
    while (cal.timeInMillis / 1000.0 < window.endInclusive) {
        val t = cal.timeInMillis / 1000.0
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        if (hour % step == 0 && t - window.start > margin && window.endInclusive - t > margin) {
            ticks.add(t to hour.toString())
        }
        cal.add(Calendar.HOUR_OF_DAY, 1)
    }
    return ticks
}

@Suppress("unused")
private fun Double.roundedPercent() = (this * 100).roundToInt()
