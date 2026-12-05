package com.hyper.flow.ui.settings

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hyper.flow.data.SettingsRepository
import com.hyper.flow.data.ThresholdValidator
import com.hyper.flow.device.SimulatedDevice
import com.hyper.flow.device.TankConfig
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

class SettingsViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = SettingsRepository(app)
    val config = repo.config.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TankConfig())
    private val _saved = MutableStateFlow(true)
    val saved: StateFlow<Boolean> = _saved.asStateFlow()
    private val _errors = MutableStateFlow<Map<String, String>>(emptyMap())
    val errors: StateFlow<Map<String, String>> = _errors.asStateFlow()
    val deviceName = repo.deviceName.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "Water Tank Controller")
    init { viewModelScope.launch { config.collect { SimulatedDevice.updateConfig(it) } } }
    fun save(value: TankConfig) = viewModelScope.launch {
        _errors.value = ThresholdValidator.validate(value)
        if (_errors.value.isEmpty()) { repo.save(value); SimulatedDevice.updateConfig(value); SimulatedDevice.setDemoMode(value.demoMode); _saved.value = true }
    }
    fun reset() = viewModelScope.launch { repo.reset(); SimulatedDevice.updateConfig(TankConfig()); SimulatedDevice.setDemoMode(true); _errors.value = emptyMap(); _saved.value = true }
    fun changed() { _saved.value = false }
    fun renameDevice(name: String) = viewModelScope.launch { if (name.isNotBlank()) { repo.renameDevice(name.trim()); SimulatedDevice.setDeviceName(name.trim()) } }
    fun refreshDevice() = SimulatedDevice.refreshStatus()
    fun disconnectDevice() = SimulatedDevice.setConnected(false)
}
