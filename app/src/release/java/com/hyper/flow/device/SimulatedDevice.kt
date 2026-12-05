package com.hyper.flow.device

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Release implementation intentionally contains no simulator or generated readings. */
object SimulatedDevice {
    private val _state = MutableStateFlow(DeviceState())
    val state: StateFlow<DeviceState> = _state.asStateFlow()
    internal fun autoPumpDecision(levelPct: Float, pumpOn: Boolean, config: TankConfig): Boolean = when {
        levelPct <= config.pumpOnPct -> true
        levelPct >= config.pumpOffPct -> false
        else -> pumpOn
    }
    internal fun safetyAllowsStart(state: DeviceState): Boolean = !state.safetyLocked
    fun updateConfig(config: TankConfig) { _state.value = _state.value.copy(config = config, maxRuntimeSec = config.maxRuntimeSec) }
    fun setDeviceName(name: String) { _state.value = _state.value.copy(deviceName = name) }
    fun setDemoMode(enabled: Boolean) { _state.value = _state.value.copy(simulated = false, connected = false, levelPct = Float.NaN, sensorOk = false, pumpOn = false) }
    fun start() = Unit
    fun setSourceEmpty(v: Boolean) = Unit
    fun setSensorOk(v: Boolean) = Unit
    fun setConnected(v: Boolean) = Unit
    fun reconnect() = Unit
    fun refreshStatus() = Unit
    fun nudgeLevel(delta: Float) = Unit
    suspend fun setMode(mode: PumpMode): CommandResult = CommandResult.Rejected("RELEASE", "Simulator is unavailable in release builds")
    suspend fun requestPump(on: Boolean): CommandResult = CommandResult.Rejected("RELEASE", "Simulator is unavailable in release builds")
}
