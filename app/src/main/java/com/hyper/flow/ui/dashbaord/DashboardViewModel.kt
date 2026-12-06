package com.hyper.flow.ui.dashboard

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.auth.FirebaseAuth
import com.hyper.flow.BuildConfig
import com.hyper.flow.data.SettingsRepository
import com.hyper.flow.device.DeviceState
import com.hyper.flow.device.SimulatedDevice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class DashboardViewModel(app: Application) : AndroidViewModel(app) {
    private val settingsRepo = SettingsRepository(app)

    val device: StateFlow<DeviceState> = SimulatedDevice.state

    private val _userName = MutableStateFlow(
        runCatching {
            val user = FirebaseAuth.getInstance().currentUser
            user?.displayName?.trim()?.substringBefore(' ')?.takeIf { it.isNotEmpty() }
                ?: user?.email?.substringBefore('@').orEmpty()
        }.getOrDefault(""),
    )
    val userName: StateFlow<String> = _userName.asStateFlow()

    val unreadAlerts: StateFlow<Int> = SimulatedDevice.state
        .map { if (it.simulated) it.alerts.size else 0 }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    fun setSensorOk(v: Boolean) {
        if (device.value.simulated) SimulatedDevice.setSensorOk(v)
    }

    fun setConnected(v: Boolean) {
        if (device.value.simulated) SimulatedDevice.setConnected(v)
    }

    fun nudgeLevel(delta: Float) {
        if (device.value.simulated) SimulatedDevice.nudgeLevel(delta)
    }

    fun setDemoPreview(enabled: Boolean) {
        if (!BuildConfig.DEBUG) return
        viewModelScope.launch {
            val current = settingsRepo.config.first()
            val updated = current.copy(demoMode = enabled)
            settingsRepo.save(updated)
            SimulatedDevice.updateConfig(updated)
            SimulatedDevice.setDemoMode(enabled)
        }
    }
}
