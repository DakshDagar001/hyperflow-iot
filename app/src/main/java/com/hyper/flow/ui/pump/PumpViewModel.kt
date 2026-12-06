package com.hyper.flow.ui.pump

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hyper.flow.device.CommandResult
import com.hyper.flow.device.DeviceState
import com.hyper.flow.device.PumpMode
import com.hyper.flow.device.SimulatedDevice
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class PumpUiState(val pending: String? = null, val result: CommandResult? = null)

class PumpViewModel(app: Application) : AndroidViewModel(app) {
    val device: StateFlow<DeviceState> = SimulatedDevice.state

    private val _ui = MutableStateFlow(PumpUiState())
    val ui: StateFlow<PumpUiState> = _ui.asStateFlow()
    private var clearJob: Job? = null

    init {
        if (SimulatedDevice.state.value.simulated) SimulatedDevice.start()
    }

    private fun send(label: String, urgent: Boolean = false, block: suspend () -> CommandResult) {
        if (_ui.value.pending != null && !urgent) return
        clearJob?.cancel()
        viewModelScope.launch {
            _ui.value = PumpUiState(pending = label)
            val result = block()
            _ui.value = PumpUiState(result = result)
            clearJob = launch {
                delay(3500)
                _ui.value = PumpUiState()
            }
        }
    }

    fun setMode(mode: PumpMode) = send("Updating operating mode…") { SimulatedDevice.setMode(mode) }
    fun startPump() = send("Sending start request…") { SimulatedDevice.requestPump(true) }
    fun stopPump() = send("Sending stop request…", urgent = true) { SimulatedDevice.requestPump(false) }
}