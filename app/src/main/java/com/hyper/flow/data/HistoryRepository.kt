package com.hyper.flow.data

import kotlinx.coroutines.flow.Flow
import java.util.Calendar

enum class HistoryRange(val label: String, val durationMs: Long) {
    TODAY("Today", 86_400_000L), LAST_7_DAYS("Last 7 days", 604_800_000L), LAST_30_DAYS("Last 30 days", 2_592_000_000L)
}

object HistoryFilter {
    fun since(range: HistoryRange, now: Long): Long = if (range == HistoryRange.TODAY) {
        Calendar.getInstance().apply { timeInMillis = now; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
    } else now - range.durationMs
}

class HistoryRepository(private val dao: HistoryDao) {
    fun observeSamplesSince(from: Long): Flow<List<LevelSampleEntity>> = dao.samplesSince(from)
    fun observeEventsSince(from: Long): Flow<List<DeviceEventEntity>> = dao.eventsSince(from)
}
