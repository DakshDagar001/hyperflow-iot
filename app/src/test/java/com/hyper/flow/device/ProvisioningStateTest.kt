package com.hyper.flow.device

import com.hyper.flow.cloud.CloudState
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
        assertTrue(isRecentHeartbeat(now - 45_000L, now))
        assertFalse(isRecentHeartbeat(now - 45_001L, now))
        assertFalse(isRecentHeartbeat(now + 1L, now))
    }

    @Test fun backendStatusHeartbeatRequiresFreshHardwareTelemetry() {
        val now = 100_000L
        assertTrue(isFreshHardwareHeartbeat("HARDWARE", now - 2_000L, now - 3_000L, now))
        assertFalse(isFreshHardwareHeartbeat("SIMULATED", now - 2_000L, now - 3_000L, now))
        assertFalse(isFreshHardwareHeartbeat("HARDWARE", now - 45_001L, now - 50_000L, now))
        assertFalse(isFreshHardwareHeartbeat("HARDWARE", now - 5_000L, now, now))
        assertFalse(isFreshHardwareHeartbeat(null, null, now, now))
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

    @Test fun usbWifiUpdateAckAndRejectionsMatchFirmwareProtocol() {
        assertNull(serialWifiUpdateAck("HyperFlow 1.0.0: provision loaded"))
        assertTrue(
            serialWifiUpdateAck("Wi-Fi updated. Device: HyperFlow-12AB34. Restarting controller.")!!
                .contains("Wi-Fi updated"),
        )
        try {
            serialWifiUpdateAck("Wi-Fi update rejected: device is not provisioned yet.")
            throw AssertionError("Expected Wi-Fi update rejection")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message!!.contains("Wi-Fi update rejected"))
        }
    }

    @Test fun usbWifiDiagnosticsExplainRawDisconnectAndSafeFirmwareLineKinds() {
        assertEquals("disconnected / not associated", wifiRawStatusLabel(7))
        assertEquals("wrong password", wifiRawStatusLabel(6))
        assertEquals("access point not found", wifiDisconnectReasonLabel(201))
        assertEquals("authentication/handshake rejected", wifiDisconnectReasonLabel(202))
        assertEquals("wifi_update_ack", classifyWifiUpdateSerialLine("Wi-Fi updated. Device: HyperFlow-123456. Restarting controller."))
        assertEquals("wifi_state_change", classifyWifiUpdateSerialLine("HyperFlow Wi-Fi: state=CONNECTING ssid=private-name"))
    }

    @Test fun wifiCredentialValidationMatchesEsp8266FirmwareRules() {
        assertNull(validateWifiCredentials("HomeRouter_2.4G", "MyHomePass123"))
        assertNull(validateWifiCredentials("PixelHotspot", "12345678"))
        assertNull(validateWifiCredentials("OpenCafeWifi", ""))
        assertNotNull(validateWifiCredentials("", "MyHomePass123"))
        assertNotNull(validateWifiCredentials("a".repeat(33), "MyHomePass123"))
        assertNotNull(validateWifiCredentials("HomeRouter", "short77")) // 7 chars invalid for WPA2
        assertNotNull(validateWifiCredentials("HomeRouter", "p".repeat(64)))
        assertNotNull(validateWifiCredentials("Bad\nSsid", "MyHomePass123"))
        assertNotNull(validateWifiCredentials("HomeRouter", "Bad\rPass123"))
    }

    @Test fun usbReadinessEnablesButtonWhenAllRequirementsAreMet() {
        val readiness = evaluateUsbProvisioningReadiness(
            cloudState = CloudState.CONNECTED,
            controllerName = "HyperFlow Controller",
            selectedUsbDeviceId = 1001,
            selectedUsbPortIndex = 0,
            selectedUsbPortCount = 1,
            usbPermissionGranted = true,
            wifiSsid = "HomeWiFi_2G",
            wifiPassword = "super-secret-password",
            emptyDistanceCmText = "120",
            fullDistanceCmText = "15",
            tankHeightCmText = "105",
            isBusy = false,
        )
        assertTrue(readiness.canConfigureOverUsb)
        assertTrue(readiness.blockingReasons.isEmpty())
        assertNotNull(readiness.parsedCalibration)
        assertEquals(120.0, readiness.parsedCalibration!!.emptyCm, 0.001)
        assertEquals(15.0, readiness.parsedCalibration!!.fullCm, 0.001)
        assertEquals(105.0, readiness.parsedCalibration!!.heightCm, 0.001)
    }

    @Test fun usbReadinessExplainsEveryUnmetConditionWhenDisabled() {
        val readiness = evaluateUsbProvisioningReadiness(
            cloudState = CloudState.OFFLINE,
            controllerName = "   ",
            selectedUsbDeviceId = null,
            selectedUsbPortIndex = 0,
            selectedUsbPortCount = 0,
            usbPermissionGranted = false,
            wifiSsid = "",
            wifiPassword = "",
            emptyDistanceCmText = "10",
            fullDistanceCmText = "12",
            tankHeightCmText = "0",
            isBusy = false,
        )
        assertFalse(readiness.canConfigureOverUsb)
        assertFalse(readiness.cloudReady)
        assertFalse(readiness.usbDeviceReady)
        assertFalse(readiness.controllerNameReady)
        assertFalse(readiness.wifiCredentialsReady)
        assertFalse(readiness.tankConfigReady)
        assertNull(readiness.parsedCalibration)
        assertTrue(readiness.blockingReasons.any { it.contains("offline", ignoreCase = true) })
        assertTrue(readiness.blockingReasons.any { it.contains("USB-UART", ignoreCase = true) })
        assertTrue(readiness.blockingReasons.any { it.contains("controller name", ignoreCase = true) })
        assertTrue(readiness.blockingReasons.any { it.contains("Wi-Fi network name", ignoreCase = true) })
        assertTrue(readiness.blockingReasons.any { it.contains("exceed full tank distance", ignoreCase = true) })
        assertTrue(readiness.blockingReasons.any { it.contains("tank height", ignoreCase = true) })
    }

    @Test fun usbReadinessBlocksWhileProvisioningBusyOrInvalidPortOrShortPassword() {
        val busyReadiness = evaluateUsbProvisioningReadiness(
            cloudState = CloudState.CONNECTED,
            controllerName = "Roof Tank",
            selectedUsbDeviceId = 42,
            selectedUsbPortIndex = 0,
            selectedUsbPortCount = 1,
            usbPermissionGranted = true,
            wifiSsid = "HomeNet",
            wifiPassword = "password123",
            emptyDistanceCmText = "100",
            fullDistanceCmText = "10",
            tankHeightCmText = "90",
            isBusy = true,
        )
        assertFalse(busyReadiness.canConfigureOverUsb)
        assertTrue(busyReadiness.blockingReasons.first().contains("already in progress", ignoreCase = true))

        val shortPass = evaluateUsbProvisioningReadiness(
            cloudState = CloudState.CONNECTED,
            controllerName = "Roof Tank",
            selectedUsbDeviceId = 42,
            selectedUsbPortIndex = 0,
            selectedUsbPortCount = 1,
            usbPermissionGranted = true,
            wifiSsid = "HomeNet",
            wifiPassword = "1234",
            emptyDistanceCmText = "100",
            fullDistanceCmText = "10",
            tankHeightCmText = "90",
            isBusy = false,
        )
        assertFalse(shortPass.canConfigureOverUsb)
        assertFalse(shortPass.wifiCredentialsReady)
        assertTrue(shortPass.blockingReasons.any { it.contains("8–63", ignoreCase = true) })
    }

    @Test fun usbWifiUpdateReadinessDoesNotRequireReRegistrationOrCalibration() {
        val ready = evaluateUsbWifiUpdateReadiness(
            selectedUsbDeviceId = 77,
            selectedUsbPortIndex = 0,
            selectedUsbPortCount = 1,
            usbPermissionGranted = false,
            wifiSsid = "AndroidHotspot24",
            wifiPassword = "hotspotpassword",
            isBusy = false,
        )
        assertTrue(ready.canUpdateWifi)
        assertTrue(ready.blockingReasons.isEmpty())

        val missingUsb = evaluateUsbWifiUpdateReadiness(
            selectedUsbDeviceId = null,
            selectedUsbPortIndex = 0,
            selectedUsbPortCount = 0,
            usbPermissionGranted = false,
            wifiSsid = "AndroidHotspot24",
            wifiPassword = "short",
            isBusy = false,
        )
        assertFalse(missingUsb.canUpdateWifi)
        assertEquals(2, missingUsb.blockingReasons.size)
    }

    @Test fun sixWifiConnectionStatesResolveAccuratelyWithoutSimulation() {
        val now = 200_000L
        assertEquals(
            WifiConnectionState.WIFI_NOT_CONFIGURED,
            resolveDeviceWifiState(false, false, null, now, CloudState.CONNECTED),
        )
        assertEquals(
            WifiConnectionState.CONNECTING,
            resolveDeviceWifiState(true, false, null, now, CloudState.CONNECTED),
        )
        assertEquals(
            WifiConnectionState.CONNECTED,
            resolveDeviceWifiState(true, false, now - 5_000L, now, CloudState.CONNECTED),
        )
        assertEquals(
            WifiConnectionState.RECONNECTING,
            resolveDeviceWifiState(true, false, now - 46_000L, now, CloudState.CONNECTED),
        )
        assertEquals(
            WifiConnectionState.AUTH_FAILED,
            resolveDeviceWifiState(true, true, null, now, CloudState.CONNECTED),
        )
        assertEquals(
            WifiConnectionState.NETWORK_UNAVAILABLE,
            resolveDeviceWifiState(true, false, null, now, CloudState.OFFLINE),
        )
        // Direct ESP8266 USB diagnostic states take precedence when no fresh heartbeat exists.
        assertEquals(
            WifiConnectionState.AUTH_FAILED,
            resolveDeviceWifiState(true, false, null, now, CloudState.CONNECTED, usbReportedState = WifiConnectionState.AUTH_FAILED),
        )
        assertEquals(
            WifiConnectionState.NETWORK_UNAVAILABLE,
            resolveDeviceWifiState(true, false, null, now, CloudState.CONNECTED, usbReportedState = WifiConnectionState.NETWORK_UNAVAILABLE),
        )
        // Fresh verified heartbeat always resolves to CONNECTED even if an older USB check ran earlier.
        assertEquals(
            WifiConnectionState.CONNECTED,
            resolveDeviceWifiState(true, false, now - 2_000L, now, CloudState.CONNECTED, usbReportedState = WifiConnectionState.CONNECTING),
        )
        // Wire code round-trip matches firmware wifi_logic.cpp strings.
        WifiConnectionState.entries.forEach { state ->
            assertEquals(state, WifiConnectionState.fromWire(state.wireCode))
        }
    }

    @Test fun provisioningAndWifiUpdateInputsRedactSecretsInToString() {
        val token = "a".repeat(48)
        val secret = "s".repeat(24)
        val nextSecret = "n".repeat(24)
        val input = ProvisioningInput(
            ssid = "TankWiFi",
            password = "TopSecretWifiPassword123!",
            deviceId = "dev-123",
            deviceToken = token,
            setupSecret = secret,
            nextSetupSecret = nextSecret,
            emptyCm = 120.0,
            fullCm = 15.0,
            heightCm = 105.0,
            capacityLitres = 1000.0,
        )
        val safeString = input.toString()
        assertFalse(safeString.contains("TopSecretWifiPassword123!"))
        assertFalse(safeString.contains(token))
        assertFalse(safeString.contains(secret))
        assertFalse(safeString.contains(nextSecret))
        assertTrue(safeString.contains("TankWiFi"))
        assertTrue(safeString.contains("dev-123"))

        val wifiUpdate = WifiUpdateInput(
            ssid = "MobileHotspot2G",
            password = "AnotherSecretPassword99!",
            expectedDeviceId = "dev-123",
        )
        val safeUpdate = wifiUpdate.toString()
        assertFalse(safeUpdate.contains("AnotherSecretPassword99!"))
        assertTrue(safeUpdate.contains("MobileHotspot2G"))
        assertTrue(safeUpdate.contains("dev-123"))
    }

    @Test fun ch340IdentifiersAndStepsAreRecognizedProperly() {
        assertEquals("0x1A86", formatUsbHex(0x1A86))
        assertEquals("0x7523", formatUsbHex(0x7523))
        assertEquals("CH340 USB-Serial", usbChipsetDisplayName(0x1A86, 0x7523))
        assertEquals("35", formatCalibrationField(35.0f))
        assertEquals("35.5", formatCalibrationField(35.5f))

        assertTrue(ProvisioningStep.SENDING_CONFIG.holdsUsbConnection)
        assertTrue(ProvisioningStep.UPDATING_WIFI.holdsUsbConnection)
        assertTrue(ProvisioningStep.CHECKING_WIFI_STATUS.holdsUsbConnection)
        assertTrue(ProvisioningStep.WAITING_ACK.holdsUsbConnection)
        // After firmware ACK, USB is closed so unplugging cable during Wi-Fi wait must not fail setup.
        assertFalse(ProvisioningStep.WAITING_HEARTBEAT.holdsUsbConnection)
        assertTrue(ProvisioningStep.WAITING_HEARTBEAT.isProvisioningActive)
        assertFalse(ProvisioningStep.IDLE.isProvisioningActive)
        assertTrue(isCancellationThrowable(CancellationException("The coroutine scope left the composition")))
        assertFalse(isCancellationThrowable(IllegalStateException("USB permission was denied.")))
    }

    @Test fun serialLineBufferHandlesPartialReadsAcrossChunks() {
        val framer = SerialLineBuffer()
        val p1 = "HyperFlow 1.0.0: boot\r\nProvis".toByteArray(Charsets.UTF_8)
        val p2 = "ioning saved. Device: HyperFlow-12AB34.\n".toByteArray(Charsets.UTF_8)
        assertEquals(listOf("HyperFlow 1.0.0: boot"), framer.append(p1, p1.size))
        assertEquals(listOf("Provisioning saved. Device: HyperFlow-12AB34."), framer.append(p2, p2.size))

        val noisy = byteArrayOf(0x00) + "{\"action\":\"pong\",\"protocolVersion\":1,\"chipId\":\"33064A\"}\n".toByteArray(Charsets.UTF_8)
        val parsed = framer.append(noisy, noisy.size)
        assertEquals(listOf("{\"action\":\"pong\",\"protocolVersion\":1,\"chipId\":\"33064A\"}"), parsed)
    }

    @Test fun usbHandshakeRecoveryReopensOnSilentFirstPassAndResetsOnlyWhenAllowed() {
        assertEquals(
            UsbHandshakeRecoveryAction.REOPEN_SESSION,
            decideUsbHandshakeRecovery(passIndex = 0, sawBootloader = false, sawOlderHyperFlowFirmware = false, totalRxBytes = 0, allowResetRecovery = true),
        )
        assertEquals(
            UsbHandshakeRecoveryAction.REOPEN_SESSION,
            decideUsbHandshakeRecovery(passIndex = 0, sawBootloader = false, sawOlderHyperFlowFirmware = false, totalRxBytes = 0, allowResetRecovery = false),
        )
        assertEquals(
            UsbHandshakeRecoveryAction.PULSE_RTS_RESET,
            decideUsbHandshakeRecovery(passIndex = 1, sawBootloader = false, sawOlderHyperFlowFirmware = false, totalRxBytes = 0, allowResetRecovery = true),
        )
        assertEquals(
            UsbHandshakeRecoveryAction.FAIL,
            decideUsbHandshakeRecovery(passIndex = 1, sawBootloader = false, sawOlderHyperFlowFirmware = false, totalRxBytes = 0, allowResetRecovery = false),
        )
        assertEquals(
            UsbHandshakeRecoveryAction.FAIL,
            decideUsbHandshakeRecovery(passIndex = 2, sawBootloader = false, sawOlderHyperFlowFirmware = false, totalRxBytes = 0, allowResetRecovery = true),
        )
        assertEquals(
            UsbHandshakeRecoveryAction.FAIL,
            decideUsbHandshakeRecovery(passIndex = 0, sawBootloader = true, sawOlderHyperFlowFirmware = false, totalRxBytes = 12, allowResetRecovery = true),
        )
        assertEquals(
            UsbHandshakeRecoveryAction.FAIL,
            decideUsbHandshakeRecovery(passIndex = 0, sawBootloader = false, sawOlderHyperFlowFirmware = true, totalRxBytes = 12, allowResetRecovery = true),
        )
        assertEquals(
            UsbHandshakeRecoveryAction.FAIL,
            decideUsbHandshakeRecovery(passIndex = 0, sawBootloader = false, sawOlderHyperFlowFirmware = false, totalRxBytes = 5, allowResetRecovery = true),
        )
    }

    @Test fun postTimeoutUsbDiagnosisReportsTlsAndNtpStatesAccurately() {
        val tlsFailure = EspUsbWifiStatus(
            wifiState = WifiConnectionState.CONNECTED,
            ssid = "Home2G",
            rssi = -58,
            provisioned = true,
            deviceId = "hf-1",
            backendAuthenticated = false,
            timeSynced = true,
            firmwareVersion = "1.0.0",
            telemetryState = "TLS_ERROR",
            lastTelemetryHttpStatus = -1,
            telemetryChecks = 4,
            telemetryAttempts = 3,
            wifiRawStatus = 3,
            wifiDisconnectReason = 0,
            lastSslErrorCode = 5,
            lastSslError = "Incoming record is too large",
        )
        val tlsMsg = formatPostTimeoutUsbDiagnosis(tlsFailure)
        assertTrue(tlsMsg.contains("attempted telemetry 3 time(s)"))
        assertTrue(tlsMsg.contains("TLS error 5: Incoming record is too large"))

        val ntpPending = tlsFailure.copy(
            timeSynced = false,
            telemetryState = "WAITING_FOR_TIME_SYNC",
            lastTelemetryHttpStatus = 0,
            telemetryAttempts = 0,
            lastSslErrorCode = 0,
            lastSslError = "",
        )
        val ntpMsg = formatPostTimeoutUsbDiagnosis(ntpPending)
        assertTrue(ntpMsg.contains("joined Wi-Fi, but NTP time sync has not completed"))
        assertFalse(ntpMsg.contains("has not joined Wi-Fi"))
    }

    @Test fun splitSerialChunksPreservesPayloadAndBoundsChunkSize() {
        val payload = ("{\"action\":\"provision\",\"ssid\":\"Home2G\"}" + "x".repeat(150) + "\n").toByteArray(Charsets.UTF_8)
        val chunks = splitSerialChunks(payload, 64)
        assertTrue(chunks.size >= 3)
        assertTrue(chunks.all { it.size <= 64 })
        val reassembled = chunks.fold(ByteArray(0)) { acc, next -> acc + next }
        assertTrue(payload.contentEquals(reassembled))
    }

    @Test fun handshakeClassifierDetectsBootloaderAndLegacyFirmware() {
        assertEquals(EspHandshakeSignal.BOOTLOADER_MODE, classifyHandshakeLine("ets Jan  8 2013,rst cause:2, boot mode:(1,6)"))
        assertEquals(EspHandshakeSignal.LEGACY_FIRMWARE_CONFIRMED, classifyHandshakeLine("HyperFlow 1.0.0: unprovisioned"))
        assertEquals(EspHandshakeSignal.LEGACY_FIRMWARE_CONFIRMED, classifyHandshakeLine("Provisioning rejected: fields or calibration invalid"))
        assertEquals(EspHandshakeSignal.NONE, classifyHandshakeLine("random gibberish line"))
    }

    @Test fun usbProvisioningRequiresCurrentProtocolPongBeforeSendingCredentials() {
        assertTrue(supportsUsbProvisioningProtocol(1))
        assertFalse(supportsUsbProvisioningProtocol(null))
        assertFalse(supportsUsbProvisioningProtocol(0))
        assertFalse(supportsUsbProvisioningProtocol(2))
        assertTrue(usbHandshakeFailureReason(false, true, 24).contains("older HyperFlow firmware"))
        assertTrue(usbHandshakeFailureReason(false, false, 0).contains("No serial response"))
        assertTrue(usbHandshakeFailureReason(true, false, 24).contains("bootloader mode"))
    }

    @Test fun compositionScopeCancellationIsHandledAsCancelledScan() {
        assertTrue(isCompositionScopeCancellation(IllegalStateException("The coroutine scope left the composition")))
        assertTrue(isCompositionScopeCancellation(IllegalStateException("outer", RuntimeException("The coroutine scope left the composition"))))
        assertFalse(isCompositionScopeCancellation(IllegalStateException("Wi-Fi permission missing")))
    }

    @Test fun wifiDiscoveryCalculatesTheLocalSubnetBroadcastAddress() {
        val broadcast = ipv4DirectedBroadcast(byteArrayOf(192.toByte(), 168.toByte(), 43, 17), 24)
        assertEquals("192.168.43.255", broadcast?.hostAddress)
        assertNull(ipv4DirectedBroadcast(byteArrayOf(192.toByte(), 168.toByte(), 43, 17), 31))
        assertNull(ipv4DirectedBroadcast(byteArrayOf(192.toByte(), 168.toByte(), 43), 24))
    }

    @Test fun wifiDiscoveryBuildsBoundedUnicastSubnetProbesAndExcludesSelf() {
        val slash30 = ipv4SubnetProbeTargets(byteArrayOf(192.toByte(), 168.toByte(), 43, 1), 30)
        assertEquals(listOf("192.168.43.2"), slash30.map { it.hostAddress })

        val slash24 = ipv4SubnetProbeTargets(byteArrayOf(192.toByte(), 168.toByte(), 43, 1), 24)
        assertEquals(253, slash24.size)
        assertFalse(slash24.any { it.hostAddress == "192.168.43.1" || it.hostAddress == "192.168.43.0" || it.hostAddress == "192.168.43.255" })

        // Large LANs (e.g. /16) cap unicast fallback to the local /24 instead of flooding 65k hosts.
        val slash16 = ipv4SubnetProbeTargets(byteArrayOf(10, 0, 5, 22), 16)
        assertEquals(253, slash16.size)
        assertTrue(slash16.all { it.hostAddress!!.startsWith("10.0.5.") })
        assertFalse(slash16.any { it.hostAddress == "10.0.5.22" })
    }

    @Test fun wifiDiscoveryRanksHotspotAndStaInterfacesCorrectly() {
        assertTrue(isWifiInterfaceName("wlan0"))
        assertTrue(isWifiInterfaceName("wlan1"))
        assertTrue(isWifiInterfaceName("ap_br_wlan2"))
        assertTrue(isWifiInterfaceName("swlan0"))
        assertTrue(isWifiInterfaceName("tether0"))
        assertFalse(isWifiInterfaceName("p2p0"))
        assertFalse(isWifiInterfaceName("p2p-wlan0-0"))

        assertTrue(isHotspotInterfaceName("ap0"))
        assertTrue(isHotspotInterfaceName("ap_br_wlan2"))
        assertTrue(isHotspotInterfaceName("swlan0"))
        assertTrue(isHotspotInterfaceName("tether0"))
        assertFalse(isHotspotInterfaceName("wlan0"))

        // Hotspot mode prioritizes AP interfaces first, then non-STA wlan1, then STA wlan0.
        val apRank = routePriority("ap0", hasWifiNetwork = false, preferHotspot = true)
        val wlan1Rank = routePriority("wlan1", hasWifiNetwork = false, preferHotspot = true)
        val staRank = routePriority("wlan0", hasWifiNetwork = true, preferHotspot = true)
        assertTrue(apRank < wlan1Rank && wlan1Rank < staRank)

        // Same-Wi-Fi mode prioritizes the active TRANSPORT_WIFI STA network first.
        val sameWifiSta = routePriority("wlan0", hasWifiNetwork = true, preferHotspot = false)
        val sameWifiWlan1 = routePriority("wlan1", hasWifiNetwork = false, preferHotspot = false)
        val sameWifiAp = routePriority("ap0", hasWifiNetwork = false, preferHotspot = false)
        assertTrue(sameWifiSta < sameWifiWlan1 && sameWifiWlan1 < sameWifiAp)
    }

    @Test fun debugLogsRedactWifiAndDeviceCredentials() {
        val rawAssignment =
            "ssid=HomeNet password=wifi-secret deviceToken=device-secret setupSecret=setup-secret token=bearer-secret"
        val redactedAssignment = HyperFlowDebugLog.redact(rawAssignment)
        assertTrue(redactedAssignment.contains("<redacted>"))
        assertFalse(redactedAssignment.contains("HomeNet"))
        assertFalse(redactedAssignment.contains("wifi-secret"))
        assertFalse(redactedAssignment.contains("device-secret"))
        assertFalse(redactedAssignment.contains("setup-secret"))
        assertFalse(redactedAssignment.contains("bearer-secret"))

        val rawJson = """{"ssid":"HomeNet","password":"wifi-secret","deviceToken":"device-secret"}"""
        val redactedJson = HyperFlowDebugLog.redact(rawJson)
        assertFalse(redactedJson.contains("HomeNet"))
        assertFalse(redactedJson.contains("wifi-secret"))
        assertFalse(redactedJson.contains("device-secret"))

        HyperFlowDebugLog.clear()
        HyperFlowDebugLog.add("test", rawAssignment)
        if (com.hyper.flow.BuildConfig.DEBUG) {
            val stored = HyperFlowDebugLog.lines.value.joinToString("\n")
            assertTrue(stored.contains("<redacted>"))
            assertFalse(stored.contains("wifi-secret"))
        } else {
            assertTrue(HyperFlowDebugLog.lines.value.isEmpty())
        }
        HyperFlowDebugLog.clear()
    }
}
