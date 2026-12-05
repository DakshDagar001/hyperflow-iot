package com.hyper.flow.device

import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Assert.*
import org.junit.Test

class SimulatedDeviceRulesTest {
    @Before fun enableExplicitDebugDemoForSimulatorRules() {
        SimulatedDevice.setDemoMode(true)
        SimulatedDevice.updateConfig(TankConfig())
    }

    @Test fun pumpThresholdChangesAreRecordedAsEvents() {
        SimulatedDevice.nudgeLevel(100f)
        SimulatedDevice.nudgeLevel(-90f)
        assertTrue(SimulatedDevice.state.value.events.any { it.code == "LOW_WATER" })
        assertTrue(SimulatedDevice.state.value.events.any { it.code == "CRITICAL_LOW_WATER" })
    }
    @Test fun autoThresholdsAreConfigurable() {
        val config = TankConfig(pumpOnPct = 25, pumpOffPct = 90)
        assertTrue(SimulatedDevice.autoPumpDecision(24f, false, config))
        assertFalse(SimulatedDevice.autoPumpDecision(90f, true, config))
        assertTrue(SimulatedDevice.autoPumpDecision(50f, true, config))
    }
    @Test fun stopIsAlwaysAccepted() = runBlocking {
        SimulatedDevice.setConnected(true); SimulatedDevice.setSensorOk(false)
        assertTrue(SimulatedDevice.requestPump(false) is CommandResult.Accepted)
    }
    @Test fun manualStartRefusedInAuto() = runBlocking {
        SimulatedDevice.setConnected(true); SimulatedDevice.setSensorOk(true); SimulatedDevice.setMode(PumpMode.AUTO)
        assertTrue(SimulatedDevice.requestPump(true) is CommandResult.Rejected)
    }
    @Test fun safetyTripForcesPumpOff() {
        val locked = DeviceState(pumpOn = true, sensorOk = false)
        assertFalse(SimulatedDevice.safetyAllowsStart(locked))
    }
}
