package com.loopandlearn.loopfollow.wear

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationText
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.CountUpTimeReference
import androidx.wear.watchface.complications.data.LongTextComplicationData
import androidx.wear.watchface.complications.data.NoDataComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.data.TimeDifferenceComplicationText
import androidx.wear.watchface.complications.data.TimeDifferenceStyle
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService
import com.loopandlearn.loopfollow.watch.WatchFormat
import java.time.Instant
import java.util.concurrent.TimeUnit

object Complications {
    /** Asks the watch face to read the BG complication again; called only when something it shows has changed. */
    fun requestUpdate(context: Context) {
        runCatching {
            ComplicationDataSourceUpdateRequester.create(context, ComponentName(context, GlucoseComplicationService::class.java)).requestUpdateAll()
        }
    }
}

// ANDROID-DEVIATION: Wear OS complications carry no chart and take their colors from the watch face, so there is no
// sparkline, range color or strikethrough.
/**
 * The latest BG for watch faces: short text (BG, with trend and age as the title) and long text (BG, trend,
 * delta and age). The age counts up on its own between readings.
 */
class GlucoseComplicationService : SuspendingComplicationDataSourceService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        data(type, bg = "7.2", trend = "→", delta = "+0.1", updatedAt = System.currentTimeMillis() / 1000.0 - 180)

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        val snapshot = WatchStateStore.load(this)?.snapshot
        if (snapshot == null) {
            return when (request.complicationType) {
                ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(plain("--"), description).setTapAction(openApp()).build()
                ComplicationType.LONG_TEXT -> LongTextComplicationData.Builder(plain("LoopFollow --"), description).setTapAction(openApp()).build()
                else -> NoDataComplicationData()
            }
        }
        return data(
            request.complicationType,
            bg = WatchFormat.glucose(snapshot.glucose, snapshot.unit),
            trend = WatchFormat.trendArrow(snapshot.trend),
            delta = WatchFormat.delta(snapshot.delta, snapshot.unit),
            updatedAt = snapshot.updatedAt,
        )
    }

    private val description = PlainComplicationText.Builder("BG from LoopFollow").build()

    /** Tapping the complication opens the LoopFollow watch app. */
    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        this,
        0,
        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun plain(text: String) = PlainComplicationText.Builder(text).build()

    /** [template] with ^1 replaced by the minutes since [updatedAt], kept current by the watch face. */
    private fun withAge(template: String, updatedAt: Double): ComplicationText =
        TimeDifferenceComplicationText.Builder(TimeDifferenceStyle.SHORT_SINGLE_UNIT, CountUpTimeReference(Instant.ofEpochMilli((updatedAt * 1000).toLong())))
            .setMinimumTimeUnit(TimeUnit.MINUTES)
            .setText(template)
            .build()

    private fun data(type: ComplicationType, bg: String, trend: String, delta: String, updatedAt: Double): ComplicationData? = when (type) {
        ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(plain(bg), description)
            .setTitle(withAge("$trend ^1", updatedAt))
            .setTapAction(openApp())
            .build()
        ComplicationType.LONG_TEXT -> LongTextComplicationData.Builder(withAge("$bg $trend  $delta · ^1", updatedAt), description)
            .setTapAction(openApp())
            .build()
        else -> null
    }
}
