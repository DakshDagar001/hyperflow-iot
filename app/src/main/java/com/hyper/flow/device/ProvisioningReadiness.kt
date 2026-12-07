package com.hyper.flow.device

import com.hyper.flow.cloud.CloudState
import kotlinx.coroutines.CancellationException

enum class SetupMode(val label: String) {
    SAME_WIFI("Same Wi-Fi network"),
    PHONE_HOTSPOT("Phone hotspot"),
    USB("USB OTG cable"),
}

internal fun isFreshHardwareHeartbeat(
    dataSource: String?,
    timestampMs: Long?,
    afterMs: Long,
    nowMs: Long,
    timeoutMs: Long = DEFAULT_HEARTBEAT_TIMEOUT_MS,
): Boolean = dataSource.equals("HARDWARE", ignoreCase = true) &&
    timestampMs != null && timestampMs >= afterMs - 3_000L && isRecentHeartbeat(timestampMs, nowMs, timeoutMs)

enum class UsbActionMode(val label: String) {
    INITIAL_SETUP("First-Time Setup"),
    UPDATE_WIFI("Update Wi-Fi Only"),
}

/**
 * Real ESP8266 Wi-Fi & backend connectivity states shared across firmware (wifi_logic.h)
 * and Android UI. Never populated from simulated data when evaluating real devices.
 */
enum class WifiConnectionState(
    val wireCode: String,
    val label: String,
    val detail: String,
) {
    WIFI_NOT_CONFIGURED(
        wireCode = "WIFI_NOT_CONFIGURED",
        label = "Wi-Fi not configured",
        detail = "Connect your ESP8266 via USB OTG to configure a 2.4 GHz home router or mobile hotspot.",
    ),
    CONNECTING(
        wireCode = "CONNECTING",
        label = "Connecting",
        detail = "Controller is associating with the configured 2.4 GHz Wi-Fi network and authenticating with HyperFlow Cloud.",
    ),
    CONNECTED(
        wireCode = "CONNECTED",
        label = "Connected",
        detail = "Controller is connected to Wi-Fi and sending live heartbeats to HyperFlow Cloud.",
    ),
    AUTH_FAILED(
        wireCode = "AUTH_FAILED",
        label = "Authentication failed",
        detail = "Wi-Fi password was rejected or the controller credential is invalid. Update Wi-Fi credentials over USB OTG.",
    ),
    NETWORK_UNAVAILABLE(
        wireCode = "NETWORK_UNAVAILABLE",
        label = "Network unavailable",
        detail = "The configured network could not be found. Confirm the router or mobile hotspot is enabled on 2.4 GHz and in range.",
    ),
    RECONNECTING(
        wireCode = "RECONNECTING",
        label = "Reconnecting",
        detail = "Connection was interrupted or power restarted. The ESP8266 is reconnecting automatically.",
    );

    companion object {
        fun fromWire(code: String?): WifiConnectionState? =
            entries.firstOrNull { it.wireCode.equals(code?.trim(), ignoreCase = true) }
    }
}

enum class ProvisioningStep(val defaultLabel: String) {
    IDLE("Ready"),
    SCANNING_WIFI("Scanning local Wi-Fi"),
    CHECKING_WIFI_STATUS("Checking ESP8266 Wi-Fi status over USB"),
    REQUESTING_USB_PERMISSION("Requesting USB permission"),
    REGISTERING_DEVICE("Registering controller"),
    OPENING_USB("Opening USB serial port (115200 baud)"),
    SENDING_CONFIG("Sending configuration over USB"),
    UPDATING_WIFI("Updating Wi-Fi credentials over USB"),
    WAITING_ACK("Waiting for ESP8266 confirmation"),
    WAITING_HEARTBEAT("Waiting for ESP8266 Wi-Fi & cloud heartbeat"),
    PAIRING_WIRELESS("Pairing over Wi-Fi"),
    COMPLETED("Device connected"),
    FAILED("Setup failed");

    val isProvisioningActive: Boolean
        get() = this == CHECKING_WIFI_STATUS ||
            this == REQUESTING_USB_PERMISSION ||
            this == REGISTERING_DEVICE ||
            this == OPENING_USB ||
            this == SENDING_CONFIG ||
            this == UPDATING_WIFI ||
            this == WAITING_ACK ||
            this == WAITING_HEARTBEAT ||
            this == PAIRING_WIRELESS

    val holdsUsbConnection: Boolean
        get() = this == CHECKING_WIFI_STATUS ||
            this == REQUESTING_USB_PERMISSION ||
            this == OPENING_USB ||
            this == SENDING_CONFIG ||
            this == UPDATING_WIFI ||
            this == WAITING_ACK
}

data class UsbCalibrationValues(
    val emptyCm: Double,
    val fullCm: Double,
    val heightCm: Double,
)

data class UsbProvisioningReadiness(
    val canConfigureOverUsb: Boolean,
    val blockingReasons: List<String>,
    val parsedCalibration: UsbCalibrationValues?,
    val cloudReady: Boolean,
    val usbDeviceReady: Boolean,
    val usbPortReady: Boolean,
    val usbPermissionGranted: Boolean,
    val controllerNameReady: Boolean,
    val wifiCredentialsReady: Boolean,
    val tankConfigReady: Boolean,
)

data class UsbWifiUpdateReadiness(
    val canUpdateWifi: Boolean,
    val blockingReasons: List<String>,
    val usbDeviceReady: Boolean,
    val usbPortReady: Boolean,
    val usbPermissionGranted: Boolean,
    val wifiCredentialsReady: Boolean,
)

/**
 * Validates 2.4 GHz Wi-Fi credentials using the exact same rules enforced in
 * firmware/esp8266/src/wifi_logic.cpp validateWifiCredentials().
 */
fun validateWifiCredentials(ssid: String, password: String): String? {
    val trimmedSsid = ssid.trim()
    if (trimmedSsid.isEmpty() || trimmedSsid.length > 32) {
        return "Enter the 2.4 GHz Wi-Fi network name (1–32 characters)."
    }
    if (trimmedSsid.any { it.code < 0x20 || it.code == 0x7F }) {
        return "Wi-Fi network name contains unsupported control characters."
    }
    if (password.isNotEmpty() && (password.length < 8 || password.length > 63)) {
        return "WPA2 Wi-Fi password must be 8–63 characters (or leave blank for an open network)."
    }
    if (password.any { it.code < 0x20 || it.code == 0x7F }) {
        return "Wi-Fi password contains unsupported control characters."
    }
    return null
}

/**
 * Validates sensor and tank calibration against the exact constraints enforced by
 * firmware/esp8266/src/main.cpp validProvision().
 */
fun validateUsbCalibration(
    emptyCmText: String,
    fullCmText: String,
    tankHeightCmText: String,
): Pair<UsbCalibrationValues?, List<String>> {
    val errors = mutableListOf<String>()
    val empty = emptyCmText.trim().toDoubleOrNull()
    val full = fullCmText.trim().toDoubleOrNull()
    val height = tankHeightCmText.trim().toDoubleOrNull()

    if (empty == null || !empty.isFinite()) {
        errors += "Enter the sensor distance when the tank is empty (cm)."
    } else if (empty <= 0.0 || empty > 450.0) {
        errors += "Empty tank distance must be between 5 and 450 cm."
    }

    if (full == null || !full.isFinite()) {
        errors += "Enter the sensor distance when the tank is full (cm)."
    } else if (full < 2.0 || full > 400.0) {
        errors += "Full tank distance must be between 2 and 400 cm."
    }

    if (empty != null && full != null && empty.isFinite() && full.isFinite()) {
        if (empty <= full || empty - full < 3.0) {
            errors += "Empty tank distance must exceed full tank distance by at least 3 cm."
        }
    }

    if (height == null || !height.isFinite() || height < 1.0 || height > 400.0) {
        errors += "Usable tank height must be between 1 and 400 cm."
    }

    return if (errors.isEmpty() && empty != null && full != null && height != null) {
        UsbCalibrationValues(emptyCm = empty, fullCm = full, heightCm = height) to emptyList()
    } else {
        null to errors
    }
}

/**
 * Computes deterministic enablement and clear user-facing blocking reasons for
 * first-time "Configure Over USB" setup.
 */
fun evaluateUsbProvisioningReadiness(
    cloudState: CloudState,
    controllerName: String,
    selectedUsbDeviceId: Int?,
    selectedUsbPortIndex: Int,
    selectedUsbPortCount: Int,
    usbPermissionGranted: Boolean,
    wifiSsid: String,
    wifiPassword: String,
    emptyDistanceCmText: String,
    fullDistanceCmText: String,
    tankHeightCmText: String,
    isBusy: Boolean,
): UsbProvisioningReadiness {
    val reasons = mutableListOf<String>()

    val cloudReady = cloudState == CloudState.CONNECTED
    if (!cloudReady) {
        reasons += when (cloudState) {
            CloudState.NOT_CONFIGURED -> "Cloud services are not configured in this build."
            CloudState.SIGNED_OUT -> "Sign in to your HyperFlow account before pairing."
            CloudState.OFFLINE -> "Phone is offline. Reconnect to the internet to register the controller."
            CloudState.CONNECTING, CloudState.SYNCING -> "Waiting for cloud connection to finish syncing."
            CloudState.SYNC_FAILED -> "Cloud sync failed. Check your internet connection and retry."
            CloudState.CONNECTED -> ""
        }
    }

    val usbDeviceReady = selectedUsbDeviceId != null
    if (!usbDeviceReady) {
        reasons += "Connect a supported USB-UART adapter via OTG and select it."
    }

    val usbPortReady = usbDeviceReady && selectedUsbPortCount > 0 && selectedUsbPortIndex in 0 until selectedUsbPortCount
    if (usbDeviceReady && !usbPortReady) {
        reasons += "Select an available USB serial port on the detected adapter."
    }

    val controllerNameReady = controllerName.trim().isNotEmpty()
    if (!controllerNameReady) {
        reasons += "Enter a controller name."
    }

    val wifiError = validateWifiCredentials(wifiSsid, wifiPassword)
    val wifiCredentialsReady = wifiError == null
    if (wifiError != null) {
        reasons += wifiError
    }

    val (calibration, calibrationErrors) = validateUsbCalibration(
        emptyCmText = emptyDistanceCmText,
        fullCmText = fullDistanceCmText,
        tankHeightCmText = tankHeightCmText,
    )
    val tankConfigReady = calibration != null
    reasons += calibrationErrors

    if (isBusy) {
        reasons.add(0, "Provisioning or USB permission request is already in progress.")
    }

    return UsbProvisioningReadiness(
        canConfigureOverUsb = reasons.isEmpty(),
        blockingReasons = reasons,
        parsedCalibration = calibration,
        cloudReady = cloudReady,
        usbDeviceReady = usbDeviceReady,
        usbPortReady = usbPortReady,
        usbPermissionGranted = usbPermissionGranted,
        controllerNameReady = controllerNameReady,
        wifiCredentialsReady = wifiCredentialsReady,
        tankConfigReady = tankConfigReady,
    )
}

/**
 * Computes deterministic enablement for updating Wi-Fi credentials on an already-provisioned
 * ESP8266 without re-registering the controller or erasing its device ID/token.
 */
fun evaluateUsbWifiUpdateReadiness(
    selectedUsbDeviceId: Int?,
    selectedUsbPortIndex: Int,
    selectedUsbPortCount: Int,
    usbPermissionGranted: Boolean,
    wifiSsid: String,
    wifiPassword: String,
    isBusy: Boolean,
): UsbWifiUpdateReadiness {
    val reasons = mutableListOf<String>()

    val usbDeviceReady = selectedUsbDeviceId != null
    if (!usbDeviceReady) {
        reasons += "Connect your provisioned ESP8266 via USB OTG and select the adapter."
    }

    val usbPortReady = usbDeviceReady && selectedUsbPortCount > 0 && selectedUsbPortIndex in 0 until selectedUsbPortCount
    if (usbDeviceReady && !usbPortReady) {
        reasons += "Select an available USB serial port on the detected adapter."
    }

    val wifiError = validateWifiCredentials(wifiSsid, wifiPassword)
    val wifiCredentialsReady = wifiError == null
    if (wifiError != null) {
        reasons += wifiError
    }

    if (isBusy) {
        reasons.add(0, "USB operation is already in progress.")
    }

    return UsbWifiUpdateReadiness(
        canUpdateWifi = reasons.isEmpty(),
        blockingReasons = reasons,
        usbDeviceReady = usbDeviceReady,
        usbPortReady = usbPortReady,
        usbPermissionGranted = usbPermissionGranted,
        wifiCredentialsReady = wifiCredentialsReady,
    )
}

/**
 * Resolves the real ESP8266 Wi-Fi connectivity state from hardware USB status, cloud state,
 * and backend heartbeats. Never fakes connectivity.
 */
fun resolveDeviceWifiState(
    hasPairedDevice: Boolean,
    deviceRevoked: Boolean,
    lastSeenMs: Long?,
    nowMs: Long,
    cloudState: CloudState,
    usbReportedState: WifiConnectionState? = null,
    heartbeatTimeoutMs: Long = DEFAULT_HEARTBEAT_TIMEOUT_MS,
): WifiConnectionState {
    val heartbeatFresh = hasPairedDevice && !deviceRevoked && isRecentHeartbeat(lastSeenMs, nowMs, heartbeatTimeoutMs)
    if (heartbeatFresh) return WifiConnectionState.CONNECTED
    if (usbReportedState != null) return usbReportedState
    if (!hasPairedDevice) return WifiConnectionState.WIFI_NOT_CONFIGURED
    if (deviceRevoked || cloudState == CloudState.SIGNED_OUT) return WifiConnectionState.AUTH_FAILED
    if (cloudState == CloudState.OFFLINE) return WifiConnectionState.NETWORK_UNAVAILABLE
    return if (lastSeenMs != null) WifiConnectionState.RECONNECTING else WifiConnectionState.CONNECTING
}

fun formatCalibrationField(value: Float): String {
    if (!value.isFinite() || value <= 0f) return ""
    val rounded = value.toInt()
    return if (kotlin.math.abs(value - rounded.toFloat()) < 0.01f) {
        rounded.toString()
    } else {
        "%.1f".format(value)
    }
}

/** Never treat coroutine cancellation as a user-facing provisioning failure. */
fun isCancellationThrowable(throwable: Throwable): Boolean = throwable is CancellationException
