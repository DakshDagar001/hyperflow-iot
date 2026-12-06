package com.hyper.flow.device

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.PI

class TankCalculationsTest {
    @Test fun percentageClampsAndHandlesInvalidHeight() {
        assertEquals(50f, TankCalculations.percentage(15f, 30f), 0.001f)
        assertEquals(100f, TankCalculations.percentage(40f, 30f), 0.001f)
        assertEquals(0f, TankCalculations.percentage(15f, 0f), 0.001f)
    }

    @Test fun rectangularTankCapacityVolumeAndRemainingUseHeightGeometry() {
        val config = TankConfig(shape = TankShape.RECTANGULAR, widthCm = 100f, lengthCm = 120f, heightCm = 50f)
        assertEquals(600f, TankCalculations.capacityLitres(config)!!, 0.001f)
        assertEquals(240f, TankCalculations.volumeLitres(config, 20f)!!, 0.001f)
        assertEquals(360f, TankCalculations.remainingCapacityLitres(config, 20f)!!, 0.001f)
    }

    @Test fun cylindricalTankCapacityVolumeAndRemainingUseInternalDiameter() {
        val config = TankConfig(shape = TankShape.CYLINDRICAL, diameterCm = 100f, heightCm = 30f)
        val expectedCap = (PI * 50.0 * 50.0 * 30.0 / 1000.0).toFloat()
        val expectedHalf = (PI * 50.0 * 50.0 * 15.0 / 1000.0).toFloat()
        assertEquals(expectedCap, TankCalculations.capacityLitres(config)!!, 0.01f)
        assertEquals(expectedHalf, TankCalculations.volumeLitres(config, 15f)!!, 0.01f)
        assertEquals(expectedCap - expectedHalf, TankCalculations.remainingCapacityLitres(config, 15f)!!, 0.01f)
    }

    @Test fun waterHeightFromSensorSubtractsMeasuredDistanceFromEmptyReference() {
        // Empty tank reference = 105 cm, usable height = 100 cm, sensor distance = 45 cm => water height = 60 cm
        assertEquals(60f, TankCalculations.waterHeightFromSensorCm(45f, 105f, 100f)!!, 0.001f)
        // Clamped at 0 when distance >= empty reference
        assertEquals(0f, TankCalculations.waterHeightFromSensorCm(120f, 105f, 100f)!!, 0.001f)
        // Clamped at usable tank height when distance is very small
        assertEquals(100f, TankCalculations.waterHeightFromSensorCm(2f, 105f, 100f)!!, 0.001f)
        // Invalid negative sensor distance or zero height rejected
        assertNull(TankCalculations.waterHeightFromSensorCm(-1f, 105f, 100f))
        assertNull(TankCalculations.waterHeightFromSensorCm(20f, 105f, 0f))
    }

    @Test fun invalidZeroOrNegativeDimensionsDoNotInventCapacityOrVolume() {
        assertNull(TankCalculations.capacityLitres(TankConfig(shape = TankShape.RECTANGULAR, widthCm = 0f)))
        assertNull(TankCalculations.capacityLitres(TankConfig(shape = TankShape.RECTANGULAR, lengthCm = -10f)))
        assertNull(TankCalculations.capacityLitres(TankConfig(shape = TankShape.CYLINDRICAL, diameterCm = 0f)))
        assertNull(TankCalculations.capacityLitres(TankConfig(shape = TankShape.CYLINDRICAL, diameterCm = -50f)))
        assertNull(TankCalculations.volumeLitres(TankConfig(shape = TankShape.CYLINDRICAL, diameterCm = 0f), 10f))
        assertNull(TankCalculations.volumeLitres(TankConfig(shape = TankShape.RECTANGULAR), -5f))
    }

    @Test fun sensorCalibrationMapsRawDistanceToLevel() {
        assertEquals(50f, TankCalculations.calibratedPercentage(20f, 35f, 5f)!!, 0.001f)
        assertEquals(100f, TankCalculations.calibratedPercentage(-2f, 35f, 5f)!!, 0.001f)
        assertNull(TankCalculations.calibratedPercentage(10f, 5f, 5f))
    }
}
