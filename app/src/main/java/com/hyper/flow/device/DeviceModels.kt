package com.hyper.flow.device

import androidx.compose.runtime.Immutable

enum class PumpMode { AUTO, MANUAL }
enum class Severity { INFO, WARNING, CRITICAL }
enum class LevelBand { LOW, MEDIUM, HIGH }
enum class InterlockStatus { ARMED, TRIPPED }
enum class TankShape { RECTANGULAR, CYLINDRICAL }
enum class MeasurementUnits { METRIC, IMPERIAL }
enum class TimeFormat { TWELVE_HOUR, TWENTY_FOUR_HOUR }
fun demoModeEnabled(isDebugBuild: Boolean, storedPreference: Boolean): Boolean = isDebugBuild && storedPreference
sealed interface CommandResult {
    data class Accepted(val message: String) : CommandResult
    data class Rejected(val code: String, val reason: String) : CommandResult
}

@Immutable data class Alert(val severity: Severity, val title: String, val detail: String)
@Immutable data class DeviceEvent(val timeMs: Long, val title: String, val code: String, val severity: Severity)
@Immutable data class Interlock(val title: String, val code: String, val rule: String, val status: InterlockStatus)

@Immutable
data class TankConfig(
    val name: String = "Main Tank",
    val shape: TankShape = TankShape.RECTANGULAR,
    val capacityLitres: Float? = 500f,   // null = not configured, so litres are hidden
    val heightCm: Float = 30f,
    val widthCm: Float = 100f,
    val lengthCm: Float = 100f,
    val diameterCm: Float = 0f,
    val sensorMountingDistanceCm: Float = 5f,
    val calibrationEmptyCm: Float = 35f,
    val calibrationFullCm: Float = 5f,
    val pumpOnPct: Int = 25,
    val pumpOffPct: Int = 90,
    val lowWarnPct: Int = 20,
    val highWarnPct: Int = 95,
    val criticalLowPct: Int = 10,
    val automaticEnabled: Boolean = true,
    val maxRuntimeSec: Int = 45 * 60,
    val measurementUnits: MeasurementUnits = MeasurementUnits.METRIC,
    val timeFormat: TimeFormat = TimeFormat.TWENTY_FOUR_HOUR,
    val demoMode: Boolean = false
)

data class DeviceInfo(
    val id: String = "",
    val name: String = "Water Tank Controller",
    val connected: Boolean = false,
    val wifiRssi: Int = -54,
    val lastCommunicationMs: Long = 0L,
    val sensorOk: Boolean = false,
    val firmwareVersion: String = "Unknown",
    val reconnecting: Boolean = false,
    val type: String = "ESP8266 water controller"
)

@Immutable
data class DeviceState(
    val config: TankConfig = TankConfig(),
    val deviceName: String = "Water Tank Controller",
    val levelPct: Float = Float.NaN,
    val pumpOn: Boolean = false,
    val mode: PumpMode = PumpMode.AUTO,
    val connected: Boolean = false,
    val lastUpdateMs: Long = 0L,
    val overflowFloatTripped: Boolean = false,
    val sourceTankEmpty: Boolean = false,
    val sensorOk: Boolean = false,
    val simulated: Boolean = false,
    val inflowLpm: Float = 0f,
    val outflowLpm: Float = 0f,
    val motorAmps: Float = 0f,
    val motorLimitAmps: Float = 6f,
    val runSeconds: Int = 0,
    val maxRuntimeSec: Int = 45 * 60,
    val events: List<DeviceEvent> = emptyList()
) {
    val deviceInfo: DeviceInfo get() = DeviceInfo(
        name = deviceName, connected = connected, lastCommunicationMs = lastUpdateMs,
        sensorOk = sensorOk, firmwareVersion = if (simulated) "SIM 1.0.0" else "Unknown"
    )
    val litres: Float? get() = config.capacityLitres?.let { it * levelPct / 100f }
    val emptyLitres: Float? get() = config.capacityLitres?.let { it - (litres ?: 0f) }
    val waterCm: Float get() = config.heightCm * levelPct / 100f
    val sensorDistanceCm: Float get() = config.sensorMountingDistanceCm + config.heightCm - waterCm

    val band: LevelBand
        get() = when {
            levelPct <= config.lowWarnPct -> LevelBand.LOW
            levelPct >= config.highWarnPct -> LevelBand.HIGH
            else -> LevelBand.MEDIUM
        }

    val safetyLocked: Boolean get() = overflowFloatTripped || sourceTankEmpty || !sensorOk

    /** Minutes until the low-water warning at the current draw. Null if it can't be estimated. */
    val minutesToLowAlarm: Float?
        get() {
            val cap = config.capacityLitres ?: return null
            if (outflowLpm <= 0f || !sensorOk) return null
            val litresLeft = (levelPct - config.lowWarnPct).coerceAtLeast(0f) / 100f * cap
            return litresLeft / outflowLpm
        }

    val interlocks: List<Interlock>
        get() = listOf(
            Interlock("Dry-run protection", "ERR_DRY_RUN",
                "Source tank float switch empty: start requests are refused and a running pump is cut.",
                if (sourceTankEmpty) InterlockStatus.TRIPPED else InterlockStatus.ARMED),
            Interlock("High-level cutoff", "ERR_HIGH_LEVEL",
                "Overflow float at 98%: the device cuts the pump and refuses starts until the level drops.",
                if (overflowFloatTripped) InterlockStatus.TRIPPED else InterlockStatus.ARMED),
            Interlock("Sensor fault", "ERR_SENSOR",
                "No valid level reading: the pump is forced off and starts are refused.",
                if (!sensorOk) InterlockStatus.TRIPPED else InterlockStatus.ARMED),
            Interlock("Max continuous runtime", "ERR_MAX_RUNTIME",
                "The pump stops after ${maxRuntimeSec / 60} min of continuous running, even in manual mode.",
                InterlockStatus.ARMED),
            Interlock("Stop is never blocked", "STOP_ALWAYS",
                "A stop request is always accepted, in any mode and any state.",
                InterlockStatus.ARMED)
        )

    val alerts: List<Alert>
        get() = buildList {
            if (!connected) add(Alert(Severity.WARNING, "ESP8266 offline",
                "Showing last known values. The device keeps protecting the tank on its own."))
            if (overflowFloatTripped) add(Alert(Severity.CRITICAL, "Overflow protection active",
                "Tank is full. Pump forced OFF."))
            if (sourceTankEmpty) add(Alert(Severity.CRITICAL, "Source tank empty",
                "Dry-run protection active. Pump forced OFF."))
            if (!sensorOk) add(Alert(Severity.CRITICAL, "Level sensor error",
                "No valid reading. Pump forced OFF."))
            if (sensorOk && band == LevelBand.LOW) add(Alert(Severity.WARNING, "Tank nearly empty",
                "Water level is at ${levelPct.toInt()}%."))
            if (sensorOk && levelPct <= config.criticalLowPct) add(Alert(Severity.CRITICAL, "Critical low water",
                "Water level is at ${levelPct.toInt()}%. Refill is urgently needed."))
            if (sensorOk && band == LevelBand.HIGH && !overflowFloatTripped) add(Alert(Severity.WARNING,
                "Tank almost full", "Water level is at ${levelPct.toInt()}%."))
        }.sortedByDescending { it.severity }
}
