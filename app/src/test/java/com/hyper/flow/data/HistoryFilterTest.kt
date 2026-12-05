package com.hyper.flow.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar

class HistoryFilterTest {
    @Test fun todayStartsAtLocalMidnight() {
        val now = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, 5, 15, 45, 20); set(Calendar.MILLISECOND, 0) }.timeInMillis
        val start = Calendar.getInstance().apply { timeInMillis = now; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0) }.timeInMillis
        assertEquals(start, HistoryFilter.since(HistoryRange.TODAY, now))
    }
    @Test fun relativeRangesUseRequestedDuration() {
        val now = 1_000_000_000L
        assertEquals(now - HistoryRange.LAST_7_DAYS.durationMs, HistoryFilter.since(HistoryRange.LAST_7_DAYS, now))
        assertEquals(now - HistoryRange.LAST_30_DAYS.durationMs, HistoryFilter.since(HistoryRange.LAST_30_DAYS, now))
    }
}
