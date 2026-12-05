package com.hyper.flow.data

import kotlinx.coroutines.flow.Flow

class AlertsRepository(private val dao: AlertDao) {
    val unreadCount: Flow<Int> = dao.unreadCount()
    fun observeThirtyDays(): Flow<List<AlertEntity>> = dao.allSince(System.currentTimeMillis() - 30L * 24 * 60 * 60 * 1000)
    suspend fun markRead(id: String) = dao.markRead(id)
    suspend fun markAllRead() = dao.markAllRead()
    suspend fun clearResolved() = dao.clearResolved()
    suspend fun markResolved(types: List<String>) { if (types.isNotEmpty()) dao.markResolved(types) }
}
