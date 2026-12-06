package com.loopandlearn.loopfollow.wear.ui

import androidx.compose.ui.graphics.Color
import com.loopandlearn.loopfollow.watch.GlucoseBand
import com.loopandlearn.loopfollow.watch.InfoColorLevel
import com.loopandlearn.loopfollow.watch.WatchFormat
import com.loopandlearn.loopfollow.watch.WatchPredictionLine
import com.loopandlearn.loopfollow.watch.WatchUnit

/** The phone's dark-mode colors. */
object WatchColors {
    val red = Color(0xFFFF453A)
    val yellow = Color(0xFFFFD60A)
    val green = Color(0xFF30D158)
    val purple = Color(0xFFBF5AF2)
    val gray = Color(0xFF8E8E93)
    val orange = Color(0xFFFF9F0A)
    val blue = Color(0xFF0A84FF)
    val primary = Color.White
    val secondary = Color(0x99EBEBF5)

    /**
     * Phone semantics: yellow above high, red below low, green in range, with a reading on a
     * line in range, compared at the precision shown in [unit]; white when "Color BG Text" is off.
     */
    fun bg(mgdl: Double, lowMgdl: Double, highMgdl: Double, unit: WatchUnit, colored: Boolean = true): Color {
        if (!colored) return primary
        return when (WatchFormat.range(mgdl, lowMgdl, highMgdl, unit)) {
            GlucoseBand.HIGH -> yellow
            GlucoseBand.LOW -> red
            GlucoseBand.IN_RANGE -> green
        }
    }

    /** Same colors as the phone's InfoColoring. */
    fun info(level: InfoColorLevel?): Color = when (level) {
        InfoColorLevel.URGENT -> red
        InfoColorLevel.WARNING -> yellow
        InfoColorLevel.NORMAL -> green
        null -> primary
    }

    fun prediction(kind: WatchPredictionLine.Kind): Color = when (kind) {
        WatchPredictionLine.Kind.LOOP -> purple
        WatchPredictionLine.Kind.ZT -> Color(0.443f, 0.380f, 0.937f)
        WatchPredictionLine.Kind.IOB -> Color(0.118f, 0.588f, 0.988f)
        WatchPredictionLine.Kind.COB -> orange
        WatchPredictionLine.Kind.UAM -> Color(0.820f, 0.169f, 0.969f)
    }
}
