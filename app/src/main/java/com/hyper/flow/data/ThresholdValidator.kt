package com.hyper.flow.data

import com.hyper.flow.device.TankConfig

object ThresholdValidator {
    fun validate(config: TankConfig): Map<String, String> = buildMap {
        if (config.name.isBlank()) put("name", "Enter a tank name.")
        if (config.heightCm !in 10f..500f) put("heightCm", "Tank height must be between 10 and 500 cm.")
        val capacity = config.capacityLitres
        if (capacity != null && capacity !in 1f..100000f) put("capacityLitres", "Capacity must be between 1 and 100,000 L, or left blank.")
        if (config.shape == com.hyper.flow.device.TankShape.RECTANGULAR) {
            if (config.widthCm !in 10f..1000f) put("widthCm", "Tank width must be between 10 and 1,000 cm.")
            if (config.lengthCm !in 10f..1000f) put("lengthCm", "Tank length must be between 10 and 1,000 cm.")
        } else if (config.diameterCm !in 10f..1000f) put("diameterCm", "Tank diameter must be between 10 and 1,000 cm.")
        if (config.sensorMountingDistanceCm !in 0f..500f || config.sensorMountingDistanceCm >= config.heightCm) put("sensorMountingDistanceCm", "Sensor distance must be non-negative and less than tank height.")
        if (config.calibrationEmptyCm <= config.calibrationFullCm || config.calibrationEmptyCm > config.heightCm + config.sensorMountingDistanceCm || config.calibrationFullCm < 0f) put("calibration", "Empty calibration must be above full calibration and within the sensor range.")
        val levels = listOf(config.criticalLowPct, config.lowWarnPct, config.pumpOnPct, config.pumpOffPct, config.highWarnPct)
        if (levels.any { it !in 5..100 } || !(config.criticalLowPct < config.lowWarnPct && config.lowWarnPct < config.pumpOnPct && config.pumpOnPct < config.pumpOffPct && config.pumpOffPct < config.highWarnPct)) {
            put("thresholds", "Set values so 5 ≤ critical low < low warning < pump ON < pump OFF < high warning ≤ 100.")
        }
        if (config.pumpOffPct - config.pumpOnPct < 10) put("pumpRange", "Pump OFF must be at least 10 percentage points above pump ON.")
        if (config.maxRuntimeSec !in 60..(8 * 60 * 60)) put("maxRuntimeSec", "Maximum pump runtime must be between 1 minute and 8 hours.")
    }
}
