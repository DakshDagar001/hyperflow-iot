package com.hyper.flow.device

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlin.random.Random

sealed interface CommandResult {
    data class Accepted(val message: String) : CommandResult
    data class Rejected(val code: String, val reason: String) : CommandResult
}

/** Stands in for the ESP8266 until the hardware arrives (Phase 2). The device decides; the app only requests. */
object SimulatedDevice {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var ticker: Job? = null

    private val _state = MutableStateFlow(
        DeviceState(events = listOf(DeviceEvent(System.currentTimeMillis(), "Simulator started", "SIM_START", Severity.INFO)))
    )
    val state: StateFlow<DeviceState> = _state.asStateFlow()

    internal fun autoPumpDecision(levelPct: Float, pumpOn: Boolean, config: TankConfig): Boolean = when {
        levelPct <= config.pumpOnPct -> true
        levelPct >= config.pumpOffPct -> false
        else -> pumpOn
    }

    internal fun safetyAllowsStart(state: DeviceState): Boolean = !state.safetyLocked

    fun updateConfig(config: TankConfig) = _state.update { it.copy(config = config, maxRuntimeSec = config.maxRuntimeSec) }
    fun setDeviceName(name: String) = _state.update { it.copy(deviceName = name) }
    fun setDemoMode(enabled: Boolean) = _state.update {
        val next = it.copy(simulated = enabled, connected = enabled, pumpOn = if (enabled) it.pumpOn else false, lastUpdateMs = if (enabled) System.currentTimeMillis() else it.lastUpdateMs)
        if (enabled) next.withEvent("Demo mode enabled", "DEMO_MODE", Severity.INFO) else next
    }

    fun start() {
        if (ticker?.isActive == true) return
        ticker = scope.launch {
            while (isActive) {
                delay(1000)
                tick()
            }
        }
    }

    private fun DeviceState.withEvent(title: String, code: String, severity: Severity = Severity.INFO) =
        copy(events = (listOf(DeviceEvent(System.currentTimeMillis(), title, code, severity)) + events).take(30))

    private fun tick() = _state.update { s ->
        if (!s.connected || !s.simulated) return@update s   // no live adapter is configured

        val now = System.currentTimeMillis()
        var events = s.events
        fun log(title: String, code: String, sev: Severity = Severity.INFO) {
            events = (listOf(DeviceEvent(now, title, code, sev)) + events).take(30)
        }

        var level = s.levelPct
        var pump = s.pumpOn
        var run = s.runSeconds
        val wasOn = s.pumpOn

        // Safety always overrides everything else
        if (s.safetyLocked) {
            pump = false
        } else if (s.mode == PumpMode.AUTO && s.config.automaticEnabled) {
            pump = autoPumpDecision(level, pump, s.config)
        }

        if (pump && run >= s.maxRuntimeSec) {
            pump = false
            log("Max runtime reached — pump stopped", "ERR_MAX_RUNTIME", Severity.WARNING)
        }

        if (pump) level += 0.9f                          // pumping in
        level -= 0.25f + Random.nextFloat() * 0.15f     // household usage
        level = level.coerceIn(0f, 100f)

        if (s.levelPct > s.config.lowWarnPct && level <= s.config.lowWarnPct) log("Low water warning", "LOW_WATER", Severity.WARNING)
        if (s.levelPct > s.config.criticalLowPct && level <= s.config.criticalLowPct) log("Critical low water", "CRITICAL_LOW_WATER", Severity.CRITICAL)
        if (s.levelPct < s.config.highWarnPct && level >= s.config.highWarnPct) log("High water warning", "HIGH_WATER", Severity.WARNING)

        val overflow = level >= 98f
        if (overflow && !s.overflowFloatTripped) {
            log("Overflow float triggered — pump cut", "ERR_HIGH_LEVEL", Severity.CRITICAL)
        }
        if (overflow) pump = false

        if (pump != wasOn) {
            when {
                pump && s.mode == PumpMode.AUTO -> log("Auto-start at ${s.config.pumpOnPct}% — level low", "pump_start")
                pump -> log("Pump started", "pump_start")
                s.safetyLocked || overflow -> log("Safety stop — pump cut", "pump_stop", Severity.WARNING)
                s.mode == PumpMode.AUTO && level >= s.config.pumpOffPct ->
                    log("Auto-stop at ${s.config.pumpOffPct}% — target level reached", "pump_stop")
                else -> log("Pump stopped", "pump_stop")
            }
        }

        run = if (pump) run + 1 else 0

        s.copy(
            levelPct = level,
            pumpOn = pump,
            overflowFloatTripped = overflow,
            lastUpdateMs = now,
            runSeconds = run,
            inflowLpm = if (pump) 18f else 0f,
            outflowLpm = (2 + Random.nextInt(4)) / 10f,
            motorAmps = if (pump) 3.8f + Random.nextFloat() * 0.6f else 0f,
            events = events
        )
    }

    // ---- Commands: requests that the "device" may refuse ----

    suspend fun setMode(mode: PumpMode): CommandResult {
        delay(500)   // simulated round trip
        if (!_state.value.connected) return CommandResult.Rejected("ERR_OFFLINE", "Device not reachable. Mode not changed.")
        val label = if (mode == PumpMode.AUTO) "Automatic" else "Manual"
        if (_state.value.mode != mode) {
            _state.update { it.copy(mode = mode).withEvent("Mode set to $label", "mode_change") }
        }
        return CommandResult.Accepted("Mode set to $label")
    }

    suspend fun requestPump(on: Boolean): CommandResult {
        delay(700)   // simulated round trip
        val s = _state.value
        if (!s.connected) return CommandResult.Rejected("ERR_OFFLINE", "Device not reachable. Nothing was sent to the pump.")

        if (!on) {
            _state.update { it.copy(pumpOn = false, runSeconds = 0).withEvent("Stop request accepted", "pump_stop") }
            return CommandResult.Accepted("Pump stopped")
        }

        val refusal: Pair<String, String>? = when {
            s.mode == PumpMode.AUTO && s.config.automaticEnabled -> "ERR_MODE_AUTO" to "Pump is in Automatic mode. Switch to Manual to start it yourself."
            !safetyAllowsStart(s) && s.sourceTankEmpty -> "ERR_DRY_RUN" to "Source tank is empty (dry-run protection)."
            !safetyAllowsStart(s) && s.overflowFloatTripped -> "ERR_HIGH_LEVEL" to "Tank is full (overflow float triggered)."
            !safetyAllowsStart(s) && !s.sensorOk -> "ERR_SENSOR" to "No valid level reading from the sensor."
            else -> null
        }
        if (refusal != null) {
            _state.update { it.withEvent("Start refused — ${refusal.second}", refusal.first, Severity.WARNING) }
            return CommandResult.Rejected(refusal.first, refusal.second)
        }

        _state.update { it.copy(pumpOn = true, runSeconds = 0).withEvent("Manual start accepted", "pump_start") }
        return CommandResult.Accepted("Pump started")
    }

    // ---- Simulator controls ----

    fun setSourceEmpty(v: Boolean) = _state.update {
        it.copy(sourceTankEmpty = v, pumpOn = if (v) false else it.pumpOn).withEvent(
            if (v) "Source tank empty — dry-run protection" else "Source tank refilled",
            if (v) "ERR_DRY_RUN" else "SOURCE_OK",
            if (v) Severity.CRITICAL else Severity.INFO
        )
    }

    fun setSensorOk(v: Boolean) = _state.update {
        it.copy(sensorOk = v, pumpOn = if (!v) false else it.pumpOn).withEvent(
            if (!v) "Level sensor fault — pump forced off" else "Level sensor recovered",
            if (!v) "ERR_SENSOR" else "SENSOR_OK",
            if (!v) Severity.CRITICAL else Severity.INFO
        )
    }

    fun setConnected(v: Boolean) = _state.update {
        if (v && !it.simulated) return@update it
        val updated = it.copy(connected = v, lastUpdateMs = if (v) System.currentTimeMillis() else it.lastUpdateMs)
        if (v == it.connected) updated else if (v) updated.withEvent("Device reconnected", "LINK_UP") else updated.withEvent("Device disconnected", "LINK_DOWN", Severity.WARNING)
    }

    fun reconnect() {
        if (!_state.value.simulated) return
        setConnected(false)
        scope.launch { delay(700); setConnected(true) }
    }

    fun refreshStatus() = _state.update { if (it.simulated && it.connected) it.copy(lastUpdateMs = System.currentTimeMillis()) else it }

    fun nudgeLevel(delta: Float) = _state.update {
        val l = (it.levelPct + delta).coerceIn(0f, 100f)
        val over = l >= 98f
        var events = it.events
        fun log(title: String, code: String, severity: Severity) { events = (listOf(DeviceEvent(System.currentTimeMillis(), title, code, severity)) + events).take(30) }
        if (it.levelPct > it.config.lowWarnPct && l <= it.config.lowWarnPct) log("Low water warning", "LOW_WATER", Severity.WARNING)
        if (it.levelPct > it.config.criticalLowPct && l <= it.config.criticalLowPct) log("Critical low water", "CRITICAL_LOW_WATER", Severity.CRITICAL)
        if (it.levelPct < it.config.highWarnPct && l >= it.config.highWarnPct) log("High water warning", "HIGH_WATER", Severity.WARNING)
        if (over && !it.overflowFloatTripped) log("Overflow float triggered — pump cut", "ERR_HIGH_LEVEL", Severity.CRITICAL)
        it.copy(levelPct = l, overflowFloatTripped = over, pumpOn = if (over) false else it.pumpOn, events = events)
    }
}
