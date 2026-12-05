package com.hyper.flow.ui.main

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hyper.flow.data.AlertRecord
import com.hyper.flow.device.SimulatedDevice
import kotlinx.coroutines.flow.*

class AlertsViewModel(app: Application) : AndroidViewModel(app) {
    private val _severity = MutableStateFlow("All")
    val severity = _severity.asStateFlow()
    private val readIds = MutableStateFlow<Set<String>>(emptySet())
    val alerts: StateFlow<List<AlertRecord>> = SimulatedDevice.state.map { state ->
        if (!state.simulated) emptyList() else state.events.map { event ->
            AlertRecord(event.timeMs.toString(), event.code.lowercase(), event.title, event.title, event.timeMs, event.severity.name, simulated = true, isRead = event.timeMs.toString() in readIds.value)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val unreadCount: StateFlow<Int> = alerts.map { list -> list.count { !it.isRead } }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)
    val filtered: StateFlow<List<AlertRecord>> = combine(alerts, severity) { items, filter -> if (filter == "All") items else items.filter { it.severity == filter.uppercase() } }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    fun setFilter(value: String) { _severity.value = value }
    fun markRead(id: String) { readIds.update { it + id } }
    fun markAllRead() { readIds.value = alerts.value.map { it.id }.toSet() }
    fun clearResolved() { }
}
