package com.loopandlearn.loopfollow.remote

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class MealTimeTest {
    private val zone = TimeZone.getTimeZone("Europe/Stockholm")

    private fun date(day: Int, hour: Int, minute: Int, second: Int = 0): Long = Calendar.getInstance(zone).apply {
        clear()
        set(2026, Calendar.NOVEMBER, day, hour, minute, second)
    }.timeInMillis

    private fun resolve(hour: Int, minute: Int, now: Long) = MealTime.nearestDate(hour, minute, now, zone)

    @Test fun aLateEveningTimePickedJustAfterMidnightIsYesterday() {
        assertEquals(date(21, 23, 50), resolve(23, 50, date(22, 0, 10)))
    }

    @Test fun aTimeJustAfterMidnightPickedLateInTheEveningIsTomorrow() {
        assertEquals(date(23, 0, 10), resolve(0, 10, date(22, 23, 50)))
    }

    @Test fun anHourAheadStaysToday() {
        assertEquals(date(22, 13, 0), resolve(13, 0, date(22, 12, 0)))
    }

    @Test fun anHourBackStaysToday() {
        assertEquals(date(22, 11, 0), resolve(11, 0, date(22, 12, 0)))
    }

    @Test fun theSecondsComeFromNow() {
        assertEquals(date(22, 11, 0, 37), resolve(11, 0, date(22, 12, 0, 37)))
    }

    @Test fun theRepeatedHourWhenDaylightSavingTimeEndsIsItsFirstOccurrence() {
        val firstPass = Calendar.getInstance(zone).apply {
            clear()
            set(2026, Calendar.OCTOBER, 25, 0, 0, 0)
        }.timeInMillis + (2 * 3600 + 10 * 60 + 20) * 1000L
        assertEquals(firstPass, resolve(2, 10, firstPass))
    }

    @Test fun inTheSecondPassOfTheRepeatedHourThePickIsTheEarlierFirstOccurrence() {
        val midnight = Calendar.getInstance(zone).apply {
            clear()
            set(2026, Calendar.OCTOBER, 25, 0, 0, 0)
        }.timeInMillis
        val secondPass = midnight + (3 * 3600 + 10 * 60 + 20) * 1000L
        assertEquals(secondPass - 3600 * 1000L, resolve(2, 10, secondPass))
    }

    @Test fun aThirtyMinuteDaylightSavingShiftIsHandled() {
        val lordHowe = TimeZone.getTimeZone("Australia/Lord_Howe")
        val firstPass = Calendar.getInstance(lordHowe).apply {
            clear()
            set(2026, Calendar.APRIL, 5, 1, 40, 20)
            set(Calendar.DST_OFFSET, 30 * 60 * 1000)
        }.timeInMillis
        assertEquals(firstPass, MealTime.nearestDate(1, 40, firstPass, lordHowe))
    }

    @Test fun theDayRollIsDecidedOnTheFirstOccurrence() {
        val now = Calendar.getInstance(zone).apply {
            clear()
            set(2026, Calendar.OCTOBER, 25, 14, 0, 20)
        }.timeInMillis
        val next = Calendar.getInstance(zone).apply {
            clear()
            set(2026, Calendar.OCTOBER, 26, 2, 30, 20)
        }.timeInMillis
        assertEquals(next, resolve(2, 30, now))
    }
}
