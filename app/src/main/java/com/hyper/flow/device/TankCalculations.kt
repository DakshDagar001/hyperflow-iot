package com.hyper.flow.device

import kotlin.math.PI

object TankCalculations {
    fun calibratedPercentage(sensorDistanceCm: Float, emptyReadingCm: Float, fullReadingCm: Float): Float? {
        if (!sensorDistanceCm.isFinite() || !emptyReadingCm.isFinite() || !fullReadingCm.isFinite() || emptyReadingCm <= fullReadingCm) return null
        return ((emptyReadingCm - sensorDistanceCm) / (emptyReadingCm - fullReadingCm) * 100f).coerceIn(0f, 100f)
    }

    /**
     * Computes actual water height (cm) from an ultrasonic sensor mounted above the water surface.
     * Water height = configured empty-tank reference distance minus measured sensor-to-water distance,
     * clamped to [0, tankHeightCm].
     */
    fun waterHeightFromSensorCm(
        sensorDistanceCm: Float,
        emptyReferenceCm: Float,
        tankHeightCm: Float,
    ): Float? {
        if (!sensorDistanceCm.isFinite() || !emptyReferenceCm.isFinite() || !tankHeightCm.isFinite()) return null
        if (sensorDistanceCm < 0f || emptyReferenceCm <= 0f || tankHeightCm <= 0f) return null
        return (emptyReferenceCm - sensorDistanceCm).coerceIn(0f, tankHeightCm)
    }

    fun percentage(waterHeightCm: Float, tankHeightCm: Float): Float {
        if (!waterHeightCm.isFinite() || !tankHeightCm.isFinite() || tankHeightCm <= 0f) return 0f
        return (waterHeightCm / tankHeightCm * 100f).coerceIn(0f, 100f)
    }

    /**
     * Total internal capacity in litres:
     * - Rectangular: Length × Width × Height / 1000
     * - Cylindrical (vertical axis): π × (Internal Diameter / 2)² × Height / 1000
     */
    fun capacityLitres(config: TankConfig): Float? {
        if (!config.heightCm.isFinite() || config.heightCm <= 0f) return null
        return when (config.shape) {
            TankShape.RECTANGULAR -> {
                if (!config.widthCm.isFinite() || !config.lengthCm.isFinite()) return null
                if (config.widthCm > 0f && config.lengthCm > 0f) {
                    config.lengthCm * config.widthCm * config.heightCm / 1000f
                } else {
                    null
                }
            }
            TankShape.CYLINDRICAL -> {
                if (!config.diameterCm.isFinite() || config.diameterCm <= 0f) return null
                val radiusCm = config.diameterCm / 2.0
                (PI * radiusCm * radiusCm * config.heightCm / 1000.0).toFloat()
            }
        }
    }

    /**
     * Measured water volume in litres calculated directly from measured water height and tank geometry:
     * - Rectangular: Length × Width × waterHeightCm / 1000
     * - Cylindrical (vertical axis): π × (Internal Diameter / 2)² × waterHeightCm / 1000
     */
    fun volumeLitres(config: TankConfig, waterHeightCm: Float): Float? {
        if (!waterHeightCm.isFinite() || waterHeightCm < 0f) return null
        if (!config.heightCm.isFinite() || config.heightCm <= 0f) return null
        val clampedHeight = waterHeightCm.coerceAtMost(config.heightCm)
        return when (config.shape) {
            TankShape.RECTANGULAR -> {
                if (!config.widthCm.isFinite() || !config.lengthCm.isFinite()) return null
                if (config.widthCm > 0f && config.lengthCm > 0f) {
                    config.lengthCm * config.widthCm * clampedHeight / 1000f
                } else {
                    null
                }
            }
            TankShape.CYLINDRICAL -> {
                if (!config.diameterCm.isFinite() || config.diameterCm <= 0f) return null
                val radiusCm = config.diameterCm / 2.0
                (PI * radiusCm * radiusCm * clampedHeight / 1000.0).toFloat()
            }
        }
    }

    /** Remaining capacity in litres based on geometry capacity minus height-based water volume. */
    fun remainingCapacityLitres(config: TankConfig, waterHeightCm: Float): Float? {
        val total = capacityLitres(config) ?: return null
        val current = volumeLitres(config, waterHeightCm) ?: return null
        return (total - current).coerceAtLeast(0f)
    }
}
