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
        val first = firstOccurrence(today.timeInMillis, timeZone)
        val offset = first - nowMillis
        if (offset > 12 * 3600 * 1000L) today.add(Calendar.DAY_OF_YEAR, -1)
        if (offset < -12 * 3600 * 1000L) today.add(Calendar.DAY_OF_YEAR, 1)
        return if (offset in -12 * 3600 * 1000L..12 * 3600 * 1000L) first else firstOccurrence(today.timeInMillis, timeZone)
    }

    /** A wall time that occurs twice, in the hour repeated when daylight saving time ends, is its first occurrence. */
    private fun firstOccurrence(millis: Long, timeZone: TimeZone): Long {
        val shift = timeZone.getOffset(millis - 6 * 3600 * 1000L) - timeZone.getOffset(millis)
        if (shift <= 0) return millis
        val earlier = millis - shift
        val wall = { t: Long -> Calendar.getInstance(timeZone).apply { timeInMillis = t }.let { it.get(Calendar.HOUR_OF_DAY) to it.get(Calendar.MINUTE) } }
        return if (timeZone.getOffset(earlier) != timeZone.getOffset(millis) && wall(earlier) == wall(millis)) earlier else millis
    }
}
