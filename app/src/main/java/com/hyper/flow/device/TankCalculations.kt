package com.hyper.flow.device

import kotlin.math.PI

object TankCalculations {
    fun calibratedPercentage(sensorDistanceCm: Float, emptyReadingCm: Float, fullReadingCm: Float): Float? {
        if (!sensorDistanceCm.isFinite() || !emptyReadingCm.isFinite() || !fullReadingCm.isFinite() || emptyReadingCm <= fullReadingCm) return null
        return ((emptyReadingCm - sensorDistanceCm) / (emptyReadingCm - fullReadingCm) * 100f).coerceIn(0f, 100f)
    }

    fun percentage(waterHeightCm: Float, tankHeightCm: Float): Float {
        if (!waterHeightCm.isFinite() || !tankHeightCm.isFinite() || tankHeightCm <= 0f) return 0f
        return (waterHeightCm / tankHeightCm * 100f).coerceIn(0f, 100f)
    }

    fun capacityLitres(config: TankConfig): Float? = when (config.shape) {
        TankShape.RECTANGULAR -> if (config.widthCm > 0f && config.lengthCm > 0f && config.heightCm > 0f) config.widthCm * config.lengthCm * config.heightCm / 1000f else null
        TankShape.CYLINDRICAL -> if (config.diameterCm > 0f && config.heightCm > 0f) (PI * (config.diameterCm / 2f) * (config.diameterCm / 2f) * config.heightCm / 1000f).toFloat() else null
    }

    fun volumeLitres(config: TankConfig, waterHeightCm: Float): Float? {
        if (waterHeightCm < 0f || !waterHeightCm.isFinite()) return null
        return when (config.shape) {
            TankShape.RECTANGULAR -> if (config.widthCm > 0f && config.lengthCm > 0f) config.widthCm * config.lengthCm * waterHeightCm / 1000f else null
            TankShape.CYLINDRICAL -> if (config.diameterCm > 0f) (PI * (config.diameterCm / 2f) * (config.diameterCm / 2f) * waterHeightCm / 1000f).toFloat() else null
        }
    }
}
