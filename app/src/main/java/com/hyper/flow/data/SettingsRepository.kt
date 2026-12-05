package com.hyper.flow.data

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.hyper.flow.device.TankConfig
import com.hyper.flow.device.TankShape
import com.hyper.flow.device.MeasurementUnits
import com.hyper.flow.device.TimeFormat
import com.hyper.flow.BuildConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsStore by preferencesDataStore("tank_settings")

class SettingsRepository(private val context: Context) {
    private object Keys {
        val capacity = floatPreferencesKey("capacity_litres")
        val height = floatPreferencesKey("height_cm")
        val on = intPreferencesKey("pump_on_pct")
        val off = intPreferencesKey("pump_off_pct")
        val low = intPreferencesKey("low_warn_pct")
        val high = intPreferencesKey("high_warn_pct")
        val automatic = booleanPreferencesKey("automatic_enabled")
        val capacityConfigured = booleanPreferencesKey("capacity_configured")
        val name = stringPreferencesKey("tank_name")
        val shape = stringPreferencesKey("tank_shape")
        val width = floatPreferencesKey("tank_width_cm")
        val length = floatPreferencesKey("tank_length_cm")
        val diameter = floatPreferencesKey("tank_diameter_cm")
        val mount = floatPreferencesKey("sensor_mount_cm")
        val emptyCal = floatPreferencesKey("calibration_empty_cm")
        val fullCal = floatPreferencesKey("calibration_full_cm")
        val critical = intPreferencesKey("critical_low_pct")
        val maxRuntime = intPreferencesKey("max_runtime_sec")
        val units = stringPreferencesKey("measurement_units")
        val timeFormat = stringPreferencesKey("time_format")
        val demoMode = booleanPreferencesKey("demo_mode")
        val deviceName = stringPreferencesKey("device_name")
    }
    val config: Flow<TankConfig> = context.settingsStore.data.map { p ->
        TankConfig(
            capacityLitres = if (p[Keys.capacityConfigured] == false) null else p[Keys.capacity] ?: 500f,
            name = p[Keys.name] ?: "Main Tank",
            shape = runCatching { TankShape.valueOf(p[Keys.shape] ?: "RECTANGULAR") }.getOrDefault(TankShape.RECTANGULAR),
            heightCm = p[Keys.height] ?: 30f,
            widthCm = p[Keys.width] ?: 100f,
            lengthCm = p[Keys.length] ?: 100f,
            diameterCm = p[Keys.diameter] ?: 100f,
            sensorMountingDistanceCm = p[Keys.mount] ?: 5f,
            calibrationEmptyCm = p[Keys.emptyCal] ?: 35f,
            calibrationFullCm = p[Keys.fullCal] ?: 5f,
            pumpOnPct = p[Keys.on] ?: 25,
            pumpOffPct = p[Keys.off] ?: 90,
            lowWarnPct = p[Keys.low] ?: 20,
            highWarnPct = p[Keys.high] ?: 95,
            criticalLowPct = p[Keys.critical] ?: 10,
            automaticEnabled = p[Keys.automatic] ?: true,
            maxRuntimeSec = p[Keys.maxRuntime] ?: 2700,
            measurementUnits = runCatching { MeasurementUnits.valueOf(p[Keys.units] ?: "METRIC") }.getOrDefault(MeasurementUnits.METRIC),
            timeFormat = runCatching { TimeFormat.valueOf(p[Keys.timeFormat] ?: "TWENTY_FOUR_HOUR") }.getOrDefault(TimeFormat.TWENTY_FOUR_HOUR),
            demoMode = com.hyper.flow.device.demoModeEnabled(BuildConfig.DEBUG, p[Keys.demoMode] ?: false)
        )
    }
    suspend fun save(c: TankConfig) { context.settingsStore.edit { p ->
        if (c.capacityLitres == null) { p[Keys.capacityConfigured] = false; p.remove(Keys.capacity) }
        else { p[Keys.capacityConfigured] = true; p[Keys.capacity] = c.capacityLitres }
        p[Keys.name] = c.name; p[Keys.shape] = c.shape.name; p[Keys.height] = c.heightCm
        p[Keys.width] = c.widthCm; p[Keys.length] = c.lengthCm; p[Keys.diameter] = c.diameterCm
        p[Keys.mount] = c.sensorMountingDistanceCm; p[Keys.emptyCal] = c.calibrationEmptyCm; p[Keys.fullCal] = c.calibrationFullCm
        p[Keys.on] = c.pumpOnPct; p[Keys.off] = c.pumpOffPct; p[Keys.low] = c.lowWarnPct
        p[Keys.high] = c.highWarnPct; p[Keys.critical] = c.criticalLowPct; p[Keys.automatic] = c.automaticEnabled
        p[Keys.maxRuntime] = c.maxRuntimeSec; p[Keys.units] = c.measurementUnits.name; p[Keys.timeFormat] = c.timeFormat.name
        if (BuildConfig.DEBUG) p[Keys.demoMode] = c.demoMode else p.remove(Keys.demoMode)
    } }
    val deviceName: Flow<String> = context.settingsStore.data.map { it[Keys.deviceName] ?: "Water Tank Controller" }
    suspend fun renameDevice(value: String) { context.settingsStore.edit { it[Keys.deviceName] = value } }
    suspend fun reset() = save(TankConfig())
}
