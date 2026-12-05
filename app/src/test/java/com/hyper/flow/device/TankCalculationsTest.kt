package com.hyper.flow.device

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TankCalculationsTest {
    @Test fun percentageClampsAndHandlesInvalidHeight() {
        assertEquals(50f, TankCalculations.percentage(15f, 30f), 0.001f)
        assertEquals(100f, TankCalculations.percentage(40f, 30f), 0.001f)
        assertEquals(0f, TankCalculations.percentage(15f, 0f), 0.001f)
    }

    @Test fun rectangularTankVolumeUsesCentimetresToLitres() {
        val config = TankConfig(shape = TankShape.RECTANGULAR, widthCm = 100f, lengthCm = 100f, heightCm = 30f)
        assertEquals(300f, TankCalculations.capacityLitres(config)!!, 0.001f)
        assertEquals(150f, TankCalculations.volumeLitres(config, 15f)!!, 0.001f)
    }

    @Test fun cylindricalTankVolumeUsesCircularArea() {
        val config = TankConfig(shape = TankShape.CYLINDRICAL, diameterCm = 100f, heightCm = 30f)
        assertEquals(235.619f, TankCalculations.capacityLitres(config)!!, 0.01f)
        assertEquals(117.81f, TankCalculations.volumeLitres(config, 15f)!!, 0.01f)
    }

    @Test fun invalidDimensionDoesNotInventCapacity() {
        assertNull(TankCalculations.capacityLitres(TankConfig(widthCm = 0f)))
    }

    @Test fun sensorCalibrationMapsRawDistanceToLevel() {
        assertEquals(50f, TankCalculations.calibratedPercentage(20f, 35f, 5f)!!, 0.001f)
        assertEquals(100f, TankCalculations.calibratedPercentage(-2f, 35f, 5f)!!, 0.001f)
        assertNull(TankCalculations.calibratedPercentage(10f, 5f, 5f))
    }
}
