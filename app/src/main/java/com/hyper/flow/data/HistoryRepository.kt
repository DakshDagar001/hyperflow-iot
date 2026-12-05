package com.hyper.flow.data

import java.util.Calendar

enum class HistoryRange(val label: String, val durationMs: Long) {
    TODAY("Today", 86_400_000L), LAST_7_DAYS("Last 7 days", 604_800_000L), LAST_30_DAYS("Last 30 days", 2_592_000_000L)
}

object HistoryFilter {
    fun since(range: HistoryRange, now: Long): Long = if (range == HistoryRange.TODAY) {
        Calendar.getInstance().apply { timeInMillis = now; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
    } else now - range.durationMs
}

data class HistorySample(val id: String, val timestamp: Long, val levelPct: Float, val simulated: Boolean = false)
data class HistoryEvent(val id: String, val timestamp: Long, val title: String, val code: String, val severity: String, val simulated: Boolean = false)
data class AlertRecord(val id: String, val eventType: String, val title: String, val description: String, val timestamp: Long, val severity: String, val simulated: Boolean = false, val isRead: Boolean = false, val resolved: Boolean = false)
