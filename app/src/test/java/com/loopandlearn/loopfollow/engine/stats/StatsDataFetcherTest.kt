package com.loopandlearn.loopfollow.engine.stats

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
}
