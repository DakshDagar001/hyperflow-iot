package com.hyper.flow.data

import com.hyper.flow.device.TankConfig
import com.hyper.flow.device.TankShape
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThresholdValidatorTest {
    @Test fun defaultsAreValid() {
        assertTrue(ThresholdValidator.validate(TankConfig()).isEmpty())
    }

    @Test fun cylindricalValidConfigPasses() {
        val cylindrical = TankConfig(shape = TankShape.CYLINDRICAL, diameterCm = 120f, heightCm = 100f, calibrationEmptyCm = 105f, calibrationFullCm = 5f)
        assertTrue(ThresholdValidator.validate(cylindrical).isEmpty())
    }

    @Test fun rejectsZeroAndNegativeDimensionsForBothShapes() {
        val rectErrors = ThresholdValidator.validate(TankConfig(shape = TankShape.RECTANGULAR, lengthCm = 0f, widthCm = -20f, heightCm = 0f))
        assertTrue(rectErrors.containsKey("lengthCm"))
        assertTrue(rectErrors.containsKey("widthCm"))
        assertTrue(rectErrors.containsKey("heightCm"))

        val cylZero = ThresholdValidator.validate(TankConfig(shape = TankShape.CYLINDRICAL, diameterCm = 0f, heightCm = -10f))
        assertTrue(cylZero.containsKey("diameterCm"))
        assertTrue(cylZero.containsKey("heightCm"))
    }

    @Test fun rejectsBadHeightAndOrdering() {
        val errors = ThresholdValidator.validate(TankConfig(heightCm = 9f, lowWarnPct = 30, pumpOnPct = 20))
        assertTrue(errors.containsKey("heightCm"))
        assertTrue(errors.containsKey("thresholds"))
    }

    @Test fun requiresTenPointPumpHysteresis() {
        assertTrue(ThresholdValidator.validate(TankConfig(pumpOnPct = 40, pumpOffPct = 45)).containsKey("pumpRange"))
    }

    @Test fun permitsUnconfiguredCapacity() {
        assertFalse(ThresholdValidator.validate(TankConfig(capacityLitres = null)).containsKey("capacityLitres"))
    }
}
