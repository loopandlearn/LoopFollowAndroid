package com.loopandlearn.loopfollow.remote

import java.util.Calendar
import java.util.TimeZone

object MealTime {
    /**
     * The picker gives only an hour and minute. The meal time is the occurrence of that time closest to now, at most
     * 12 hours before or after, so 23:50 picked at 00:10 is yesterday evening. The seconds come from now.
     */
    fun nearestDate(hour: Int, minute: Int, nowMillis: Long = System.currentTimeMillis(), timeZone: TimeZone = TimeZone.getDefault()): Long {
        val now = Calendar.getInstance(timeZone).apply { timeInMillis = nowMillis }
        val today = Calendar.getInstance(timeZone).apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, now.get(Calendar.SECOND))
            set(Calendar.MILLISECOND, 0)
        }
        val offset = today.timeInMillis - nowMillis
        if (offset > 12 * 3600 * 1000L) today.add(Calendar.DAY_OF_YEAR, -1)
        if (offset < -12 * 3600 * 1000L) today.add(Calendar.DAY_OF_YEAR, 1)
        return today.timeInMillis
    }
}
