package com.hyper.flow.device

import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProvisioningStateTest {
    @Test fun setupSecretsAreUniqueHighEntropyUrlSafeValues() {
        val first = newSetupSecret()
        val second = newSetupSecret()
        assertEquals(32, first.length)
        assertTrue(first.matches(Regex("[A-Za-z0-9_-]+")))
        assertNotEquals(first, second)
    }

    @Test fun onlyFreshBackendHeartbeatsCountAsOnline() {
        val now = 100_000L
        assertFalse(isRecentHeartbeat(null, now))
        assertTrue(isRecentHeartbeat(now - 20_000L, now))
        assertFalse(isRecentHeartbeat(now - 20_001L, now))
        assertFalse(isRecentHeartbeat(now + 1L, now))
    }

    @Test fun wirelessStagesComeOnlyFromRecognizedFirmwareEvents() {
        assertEquals("Setup network available", DeviceProvisioningStage.fromFirmware("SETUP_NETWORK_AVAILABLE").label)
        assertEquals("Authenticating with backend", DeviceProvisioningStage.fromFirmware("AUTHENTICATING_WITH_BACKEND").label)
        assertEquals("Backend heartbeat accepted", DeviceProvisioningStage.fromFirmware("AUTHENTICATED").label)
        assertEquals(DeviceProvisioningStage.UNKNOWN, DeviceProvisioningStage.fromFirmware("ANIMATION_TICK"))
    }

    @Test fun usbSuccessRequiresFirmwareAckAndFirmwareErrorsAreShown() {
        assertEquals(null, serialProvisioningAck("HyperFlow booted"))
        assertTrue(serialProvisioningAck("Provisioning saved. Restarting controller.")!!.contains("Provisioning saved"))
        try {
            serialProvisioningAck("Provisioning rejected: invalid JSON")
            throw AssertionError("Expected firmware rejection")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message!!.contains("Provisioning rejected"))
        }
    }
}
