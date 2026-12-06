package com.hyper.flow.ui.main

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hyper.flow.data.AlertRecord
import com.hyper.flow.device.SimulatedDevice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

class AlertsViewModel(app: Application) : AndroidViewModel(app) {
    private val _severity = MutableStateFlow("All")
    val severity: StateFlow<String> = _severity.asStateFlow()

    private val readIds = MutableStateFlow<Set<String>>(emptySet())
    private val dismissedIds = MutableStateFlow<Set<String>>(emptySet())

    val alerts: StateFlow<List<AlertRecord>> = combine(
        SimulatedDevice.state,
        readIds,
        dismissedIds,
    ) { state, read, dismissed ->
        if (!state.simulated) {
            emptyList()
        } else {
            state.events
                .filterNot { it.code == "ERR_DRY_RUN" || it.code == "SOURCE_OK" }
                .map { event ->
                    val id = "${event.timeMs}_${event.code}"
                    AlertRecord(
                        id = id,
                        eventType = event.code.lowercase(),
                        title = event.title,
                        description = eventDescription(event.code, event.title),
                        timestamp = event.timeMs,
                        severity = event.severity.name,
                        simulated = true,
                        isRead = id in read,
                        resolved = event.severity.name == "INFO",
                    )
                }
                .filterNot { it.id in dismissed }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val unreadCount: StateFlow<Int> = alerts
        .map { list -> list.count { !it.isRead } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val filtered: StateFlow<List<AlertRecord>> = combine(alerts, severity) { items, filter ->
        if (filter == "All") items else items.filter { it.severity == filter.uppercase() }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun setFilter(value: String) {
        _severity.value = value
    }

    fun markRead(id: String) {
        readIds.update { it + id }
    }

    fun markAllRead() {
        readIds.value = readIds.value + alerts.value.map { it.id }
    }

    fun clearRead() {
        dismissedIds.update { current ->
            current + alerts.value.filter { it.isRead }.map { it.id }
        }
    }

    private fun eventDescription(code: String, fallback: String): String = when (code) {
        "LOW_WATER" -> "Tank level dropped below your low-water warning threshold."
        "CRITICAL_LOW_WATER" -> "Tank level is critically low. Refill recommended soon."
        "HIGH_WATER", "ERR_HIGH_LEVEL" -> "Tank reached full level and pump was stopped."
        "ERR_SENSOR" -> "Ultrasonic sensor reading unavailable. Pump safely stopped."
        "SENSOR_OK" -> "Ultrasonic sensor readings restored."
        "ERR_MAX_RUNTIME" -> "Pump reached its maximum continuous runtime limit and shut off."
        "LINK_DOWN" -> "Controller lost connectivity. Local automation remains active."
        "LINK_UP" -> "Controller reconnected and resumed normal reporting."
        "pump_start" -> "Water pump turned ON."
        "pump_stop" -> "Water pump turned OFF."
        else -> fallback
    }
}
