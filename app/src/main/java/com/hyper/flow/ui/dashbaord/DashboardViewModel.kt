package com.hyper.flow.ui.dashboard

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.google.firebase.auth.FirebaseAuth
import com.hyper.flow.device.DeviceState
import com.hyper.flow.device.SimulatedDevice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class DashboardViewModel(app: Application) : AndroidViewModel(app) {
    val device: StateFlow<DeviceState> = SimulatedDevice.state
    private val _userName = MutableStateFlow(FirebaseAuth.getInstance().currentUser?.displayName?.trim()?.substringBefore(' ')
        ?: FirebaseAuth.getInstance().currentUser?.email?.substringBefore('@').orEmpty())
    val userName: StateFlow<String> = _userName.asStateFlow()
    private val _unreadAlerts = MutableStateFlow(0)
    val unreadAlerts: StateFlow<Int> = _unreadAlerts.asStateFlow()

    fun setSourceEmpty(v: Boolean) { if (device.value.simulated) SimulatedDevice.setSourceEmpty(v) }
    fun setSensorOk(v: Boolean) { if (device.value.simulated) SimulatedDevice.setSensorOk(v) }
    fun setConnected(v: Boolean) { if (device.value.simulated) SimulatedDevice.setConnected(v) }
    fun nudgeLevel(delta: Float) { if (device.value.simulated) SimulatedDevice.nudgeLevel(delta) }
}
