package com.hyper.flow.ui.dashboard

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hyper.flow.data.AppPrefs
import com.hyper.flow.data.HyperFlowDatabase
import com.hyper.flow.device.DeviceState
import com.hyper.flow.device.SimulatedDevice
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

class DashboardViewModel(app: Application) : AndroidViewModel(app) {
    val device: StateFlow<DeviceState> = SimulatedDevice.state

    private val _userName = MutableStateFlow("")
    val userName: StateFlow<String> = _userName.asStateFlow()
    private val _unreadAlerts = MutableStateFlow(0)
    val unreadAlerts: StateFlow<Int> = _unreadAlerts.asStateFlow()

    init {
        SimulatedDevice.start()
        viewModelScope.launch {
            HyperFlowDatabase.get(app).alertDao().unreadCount().collect { _unreadAlerts.value = it }
        }
        viewModelScope.launch {
            val id = AppPrefs(app).sessionUserId.first() ?: return@launch
            val user = HyperFlowDatabase.get(app).userDao().findById(id)
            _userName.value = user?.name?.trim()?.substringBefore(' ').orEmpty()
        }
    }

    fun setSourceEmpty(v: Boolean) = SimulatedDevice.setSourceEmpty(v)
    fun setSensorOk(v: Boolean) = SimulatedDevice.setSensorOk(v)
    fun setConnected(v: Boolean) = SimulatedDevice.setConnected(v)
    fun nudgeLevel(delta: Float) = SimulatedDevice.nudgeLevel(delta)
}
