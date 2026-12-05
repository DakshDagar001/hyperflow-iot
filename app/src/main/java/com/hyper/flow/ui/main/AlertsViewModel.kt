package com.hyper.flow.ui.main

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hyper.flow.data.AlertsRepository
import com.hyper.flow.data.HyperFlowDatabase
import com.hyper.flow.data.AlertEntity
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

class AlertsViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = AlertsRepository(HyperFlowDatabase.get(app).alertDao())
    val alerts: StateFlow<List<AlertEntity>> = repo.observeThirtyDays().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val unreadCount: StateFlow<Int> = repo.unreadCount.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)
    private val _severity = MutableStateFlow("All")
    val severity = _severity.asStateFlow()
    val filtered: StateFlow<List<AlertEntity>> = combine(alerts, severity) { items, filter -> if (filter == "All") items else items.filter { it.severity == filter.uppercase() } }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    fun setFilter(value: String) { _severity.value = value }
    fun markRead(id: String) = viewModelScope.launch { repo.markRead(id) }
    fun markAllRead() = viewModelScope.launch { repo.markAllRead() }
    fun clearResolved() = viewModelScope.launch { repo.clearResolved() }
}
