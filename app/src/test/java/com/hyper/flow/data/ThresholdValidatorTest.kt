package com.hyper.flow.data

import com.hyper.flow.device.TankConfig
import org.junit.Assert.*
import org.junit.Test

class ThresholdValidatorTest {
    @Test fun defaultsAreValid() { assertTrue(ThresholdValidator.validate(TankConfig()).isEmpty()) }
    @Test fun rejectsBadHeightAndOrdering() {
        val errors = ThresholdValidator.validate(TankConfig(heightCm = 9f, lowWarnPct = 30, pumpOnPct = 20))
        assertTrue(errors.containsKey("heightCm")); assertTrue(errors.containsKey("thresholds"))
    }
    @Test fun requiresTenPointPumpHysteresis() {
        assertTrue(ThresholdValidator.validate(TankConfig(pumpOnPct = 40, pumpOffPct = 45)).containsKey("pumpRange"))
    }
    @Test fun permitsUnconfiguredCapacity() { assertFalse(ThresholdValidator.validate(TankConfig(capacityLitres = null)).containsKey("capacityLitres")) }
}
