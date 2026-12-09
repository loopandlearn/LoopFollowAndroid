package com.loopandlearn.loopfollow.watch

import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceStatusQueryTest {
    @Test fun theLoopRecordQueryAsksForOneRecordWithLoopOrOpenapsDataFromTheLastDay() {
        val query = DeviceStatusSummary.loopRecordQuery(1_796_308_000.0)
        assertEquals("1", query["count"])
        assertEquals("true", query["find[\$or][0][loop][\$exists]"])
        assertEquals("true", query["find[\$or][1][openaps][\$exists]"])
        assertEquals("2026-12-02T14:26:40.000Z", query["find[created_at][\$gte]"])
        assertEquals("2026-12-03T14:27:40.000Z", query["find[created_at][\$lte]"])
        assertEquals(5, query.size)
    }

    @Test fun theFallbackQueryAsksForTheNewestRecordOfAnyKind() {
        assertEquals(mapOf("count" to "1"), DeviceStatusSummary.LATEST_RECORD_QUERY)
    }
}
