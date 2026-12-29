package com.loopandlearn.loopfollow.engine.stats

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StatsDataFetcherTest {
    @Test fun theGlucoseQueryFiltersOnDateInMillisecondsWithRoomForOneReadingPerMinute() {
        val query = bgQuery(days = 14, start = 1_796_308_000.0, end = 1_797_517_600.5)
        assertEquals("1796308000000", query["find[date][\$gte]"])
        assertEquals("1797517600500", query["find[date][\$lte]"])
        assertEquals("cal", query["find[type][\$ne]"])
        assertEquals("20160", query["count"])
        assertEquals(4, query.size)
    }

    @Test fun aTempBasalLengthComesFromTheMillisecondFieldWhenItIsThere() {
        val short = buildJsonObject {
            put("duration", 0)
            put("durationInMilliseconds", 24_000)
        }
        assertEquals(0.4, tempBasalMinutes(short)!!, 1e-9)
        assertEquals(30.0, tempBasalMinutes(buildJsonObject { put("duration", 30) })!!, 0.0)
        assertNull(tempBasalMinutes(buildJsonObject { put("absolute", 1.0) }))
    }

    @Test fun storedReadingsCoverARangeOnlyWhenTheyReachBothEnds() {
        val day = 24 * 60 * 60.0
        val now = 100 * day
        val week = (0 until 7 * 288).map { 80 * day + it * 300 }
        assertTrue(bgCoversRange(week, 80 * day, 87 * day - 1, 7, now))
        assertFalse("later end", bgCoversRange(week, 80 * day, 93 * day - 1, 13, now))
        assertFalse("one day later", bgCoversRange(week, 81 * day, 88 * day - 1, 7, now))
        assertFalse("earlier start", bgCoversRange(week, 78 * day, 87 * day - 1, 9, now))
        assertFalse("nothing stored", bgCoversRange(emptyList(), 80 * day, 87 * day - 1, 7, now))
        assertTrue("range ends after now", bgCoversRange(week, 80 * day, 88 * day, 8, 87 * day))
    }
}
