package com.hyper.flow.ui.settings

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hyper.flow.data.SettingsRepository
import com.hyper.flow.data.ThresholdValidator
import com.hyper.flow.device.SimulatedDevice
import com.hyper.flow.device.TankConfig
import com.hyper.flow.BuildConfig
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
    init { viewModelScope.launch { config.collect { if (BuildConfig.DEBUG) SimulatedDevice.updateConfig(it) } } }
    fun save(value: TankConfig, onResult: (Boolean) -> Unit = {}) = viewModelScope.launch {
        _errors.value = ThresholdValidator.validate(value)
        if (_errors.value.isEmpty()) { repo.save(value); if (BuildConfig.DEBUG) SimulatedDevice.updateConfig(value); _saved.value = true; onResult(true) } else onResult(false)
    }
    fun reset() = viewModelScope.launch { repo.reset(); if (BuildConfig.DEBUG) { SimulatedDevice.updateConfig(TankConfig()); SimulatedDevice.setDemoMode(false) }; _errors.value = emptyMap(); _saved.value = true }
    fun setDemoMode(enabled: Boolean) = viewModelScope.launch {
        if (!BuildConfig.DEBUG) return@launch
        val updated = config.value.copy(demoMode = enabled)
        repo.save(updated)
        SimulatedDevice.updateConfig(updated)
        SimulatedDevice.setDemoMode(enabled)
    }
    fun changed() { _saved.value = false }
}
