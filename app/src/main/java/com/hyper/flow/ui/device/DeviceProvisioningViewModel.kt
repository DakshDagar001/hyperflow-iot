package com.hyper.flow.ui.device

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hyper.flow.cloud.CloudState
import com.hyper.flow.cloud.CloudViewModel
import com.hyper.flow.cloud.DeviceProvisioning
import com.hyper.flow.data.SettingsRepository
import com.hyper.flow.device.DiscoveredEspDevice
import com.hyper.flow.device.EspUsbWifiStatus
import com.hyper.flow.device.HyperFlowDebugLog
import com.hyper.flow.device.ProvisioningInput
import com.hyper.flow.device.ProvisioningStep
import com.hyper.flow.device.SetupMode
import com.hyper.flow.device.TankCalculations
import com.hyper.flow.device.TankConfig
import com.hyper.flow.device.UsbActionMode
import com.hyper.flow.device.UsbSerialInfo
import com.hyper.flow.device.WifiUpdateInput
import com.hyper.flow.device.discoverEspDevices
import com.hyper.flow.device.evaluateUsbProvisioningReadiness
import com.hyper.flow.device.evaluateUsbWifiUpdateReadiness
import com.hyper.flow.device.formatCalibrationField
import com.hyper.flow.device.formatPostTimeoutUsbDiagnosis
import com.hyper.flow.device.hasUsbPermission
import com.hyper.flow.device.isRecentHeartbeat
import com.hyper.flow.device.isCompositionScopeCancellation
import com.hyper.flow.device.isFreshHardwareHeartbeat
import com.hyper.flow.device.localDeviceRequest
import com.hyper.flow.device.newSetupSecret
import com.hyper.flow.device.provisionUsb
import com.hyper.flow.device.queryEspWifiStatusOverUsb
import com.hyper.flow.device.requestUsbPermission
import com.hyper.flow.device.supportedUsbSerialDevices
import com.hyper.flow.device.updateWifiOverUsb
import com.hyper.flow.device.wifiDisconnectReasonLabel
import com.hyper.flow.device.wifiRawStatusLabel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.UUID

private const val PAIRING_PREFS = "hyperflow_pairing"
private const val PENDING_KEY_PREF = "pending_key"
private const val HEARTBEAT_TIMEOUT_MS = com.hyper.flow.device.DEFAULT_HEARTBEAT_TIMEOUT_MS
private const val HEARTBEAT_WAIT_WINDOW_MS = 120_000L
private const val STATUS_POLL_INTERVAL_TICKS = 4

data class DeviceProvisioningUiState(
    val mode: SetupMode = SetupMode.SAME_WIFI,
    val usbActionMode: UsbActionMode = UsbActionMode.INITIAL_SETUP,
    val controllerName: String = "HyperFlow Controller",
    val homeSsid: String = "",
    val homePassword: String = "",
    val emptyCm: String = "",
    val fullCm: String = "",
    val tankHeightCm: String = "",
    val savedTankConfig: TankConfig = TankConfig(),
    val step: ProvisioningStep = ProvisioningStep.IDLE,
    val stageMessage: String = ProvisioningStep.IDLE.defaultLabel,
    val errorMessage: String? = null,
    val successMessage: String? = null,
    val isScanningWifi: Boolean = false,
    val isRequestingPermission: Boolean = false,
    val availableUsb: List<UsbSerialInfo> = emptyList(),
    val selectedUsbDeviceId: Int? = null,
    val selectedUsbPortIndex: Int = 0,
    val discoveredDevices: List<DiscoveredEspDevice> = emptyList(),
    val selectedEspChipId: String? = null,
    val registeredDeviceId: String? = null,
    val lastFirmwareAck: String? = null,
    val espWifiStatus: EspUsbWifiStatus? = null,
) {
    val selectedUsbDevice: UsbSerialInfo?
        get() = availableUsb.firstOrNull { it.device.deviceId == selectedUsbDeviceId }

    val isProvisioning: Boolean
        get() = step.isProvisioningActive

    val isBusyForUsb: Boolean
        get() = isProvisioning || isRequestingPermission
}

/**
 * Owns all scanning, USB permission, serial transfer, Wi-Fi update, wireless claim, and backend
 * heartbeat coroutines on [viewModelScope] so leaving composition or switching modes never causes
 * LeftCompositionCancellationException or duplicate hardware connections.
 */
class DeviceProvisioningViewModel(app: Application) : AndroidViewModel(app) {

    private val settingsRepo = SettingsRepository(app)
    private val prefs = app.getSharedPreferences(PAIRING_PREFS, Context.MODE_PRIVATE)

    private val _uiState = MutableStateFlow(DeviceProvisioningUiState())
    val uiState: StateFlow<DeviceProvisioningUiState> = _uiState.asStateFlow()

    private var setupKey: String = prefs.getString(PENDING_KEY_PREF, null)
        ?: UUID.randomUUID().toString().also {
            prefs.edit().putString(PENDING_KEY_PREF, it).apply()
        }

    private var pendingProvisioning: DeviceProvisioning? = null
    private var activeUsbDeviceId: Int? = null
    private var calibrationEditedByUser = false
    private var initialLaunchApplied = false
    private var scanJob: Job? = null
    private var scanGeneration = 0L
    private var permissionJob: Job? = null
    private var provisioningJob: Job? = null

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            if (action == UsbManager.ACTION_USB_DEVICE_DETACHED) {
                val detached = IntentCompat.getParcelableExtra(intent, UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                val detachedId = detached?.deviceId
                refreshUsbDevices()
                val current = _uiState.value
                if (detachedId != null && detachedId == activeUsbDeviceId && current.step.holdsUsbConnection) {
                    provisioningJob?.cancel()
                    provisioningJob = null
                    permissionJob?.cancel()
                    permissionJob = null
                    activeUsbDeviceId = null
                    _uiState.update {
                        it.copy(
                            step = ProvisioningStep.FAILED,
                            stageMessage = "USB disconnected",
                            isRequestingPermission = false,
                            errorMessage = "USB adapter was disconnected during setup. Reconnect via OTG and retry.",
                        )
                    }
                }
            } else if (action == UsbManager.ACTION_USB_DEVICE_ATTACHED) {
                refreshUsbDevices()
            }
        }
    }

    init {
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(app, usbReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)

        viewModelScope.launch {
            runCatching { settingsRepo.config.first() }.onSuccess { saved ->
                _uiState.update { state ->
                    if (calibrationEditedByUser) {
                        state.copy(savedTankConfig = saved)
                    } else {
                        state.copy(
                            savedTankConfig = saved,
                            emptyCm = state.emptyCm.ifBlank { formatCalibrationField(saved.calibrationEmptyCm) },
                            fullCm = state.fullCm.ifBlank { formatCalibrationField(saved.calibrationFullCm) },
                            tankHeightCm = state.tankHeightCm.ifBlank { formatCalibrationField(saved.heightCm) },
                        )
                    }
                }
            }
        }

        refreshUsbDevices()
    }

    /** Applies route-level initial mode once when the destination first enters composition. */
    fun initializeForLaunch(initialMode: SetupMode, initialUsbAction: UsbActionMode) {
        if (initialLaunchApplied) return
        initialLaunchApplied = true
        _uiState.update { it.copy(mode = initialMode, usbActionMode = initialUsbAction) }
        if (initialMode == SetupMode.USB) {
            refreshUsbDevices()
        } else {
            scanForEsp()
        }
    }

    fun selectMode(mode: SetupMode) {
        if (_uiState.value.isProvisioning) return
        if (_uiState.value.mode == mode) {
            if (mode == SetupMode.USB) refreshUsbDevices()
            return
        }
        cancelScan()
        _uiState.update {
            it.copy(
                mode = mode,
                isScanningWifi = false,
                discoveredDevices = emptyList(),
                selectedEspChipId = null,
                errorMessage = null,
                successMessage = null,
                step = if (it.step == ProvisioningStep.SCANNING_WIFI || it.step == ProvisioningStep.FAILED) ProvisioningStep.IDLE else it.step,
                stageMessage = ProvisioningStep.IDLE.defaultLabel,
            )
        }
        if (mode == SetupMode.USB) {
            refreshUsbDevices()
        } else {
            scanForEsp()
        }
    }

    fun selectUsbActionMode(actionMode: UsbActionMode) {
        if (_uiState.value.isProvisioning) return
        _uiState.update {
            it.copy(
                usbActionMode = actionMode,
                errorMessage = null,
                successMessage = null,
            )
        }
    }

    fun updateControllerName(value: String) {
        _uiState.update { it.copy(controllerName = value, errorMessage = null) }
    }

    fun updateHomeSsid(value: String) {
        _uiState.update { it.copy(homeSsid = value, errorMessage = null) }
    }

    fun updateHomePassword(value: String) {
        _uiState.update { it.copy(homePassword = value, errorMessage = null) }
    }

    fun updateEmptyCm(value: String) {
        calibrationEditedByUser = true
        _uiState.update { it.copy(emptyCm = value, errorMessage = null) }
    }

    fun updateFullCm(value: String) {
        calibrationEditedByUser = true
        _uiState.update { it.copy(fullCm = value, errorMessage = null) }
    }

    fun updateTankHeightCm(value: String) {
        calibrationEditedByUser = true
        _uiState.update { it.copy(tankHeightCm = value, errorMessage = null) }
    }

    fun selectEspDevice(chipId: String) {
        _uiState.update { it.copy(selectedEspChipId = chipId, errorMessage = null) }
    }

    fun selectUsbDevice(deviceId: Int) {
        _uiState.update { state ->
            val info = state.availableUsb.firstOrNull { it.device.deviceId == deviceId }
            val clampedPort = if (info != null && state.selectedUsbPortIndex in 0 until info.portCount) {
                state.selectedUsbPortIndex
            } else {
                0
            }
            state.copy(
                selectedUsbDeviceId = deviceId,
                selectedUsbPortIndex = clampedPort,
                errorMessage = null,
            )
        }
    }

    fun selectUsbPort(portIndex: Int) {
        _uiState.update { state ->
            val count = state.selectedUsbDevice?.portCount ?: 0
            if (portIndex in 0 until count) {
                state.copy(selectedUsbPortIndex = portIndex, errorMessage = null)
            } else {
                state
            }
        }
    }

    fun refreshUsbDevices() {
        val found = runCatching { supportedUsbSerialDevices(getApplication()) }.getOrDefault(emptyList())
        _uiState.update { state ->
            val existing = found.firstOrNull { it.device.deviceId == state.selectedUsbDeviceId }
            val chosen = existing ?: found.firstOrNull()
            val clampedPort = when {
                chosen == null -> 0
                state.selectedUsbPortIndex in 0 until chosen.portCount -> state.selectedUsbPortIndex
                else -> 0
            }
            state.copy(
                availableUsb = found,
                selectedUsbDeviceId = chosen?.device?.deviceId,
                selectedUsbPortIndex = clampedPort,
            )
        }
    }

    fun scanForEsp() {
        if (_uiState.value.isProvisioning) return
        cancelScan()
        val requestGeneration = ++scanGeneration
        scanJob = viewModelScope.launch {
            HyperFlowDebugLog.add("Discovery", "Controller scan requested (mode=${_uiState.value.mode.name})")
            _uiState.update {
                it.copy(
                    isScanningWifi = true,
                    step = ProvisioningStep.SCANNING_WIFI,
                    stageMessage = ProvisioningStep.SCANNING_WIFI.defaultLabel,
                    errorMessage = null,
                )
            }
            try {
                val found = discoverEspDevices(
                    context = getApplication(),
                    preferHotspot = _uiState.value.mode == SetupMode.PHONE_HOTSPOT,
                )
                if (requestGeneration != scanGeneration) return@launch
                HyperFlowDebugLog.add("Discovery", "Controller scan completed (controllers=${found.size})")
                _uiState.update { state ->
                    val nextChip = if (found.any { it.chipId == state.selectedEspChipId }) {
                        state.selectedEspChipId
                    } else {
                        found.firstOrNull()?.chipId
                    }
                    state.copy(
                        isScanningWifi = false,
                        discoveredDevices = found,
                        selectedEspChipId = nextChip,
                        step = ProvisioningStep.IDLE,
                        stageMessage = if (found.isEmpty()) "No controller found" else "${found.size} controller(s) found",
                    )
                }
            } catch (cancelled: CancellationException) {
                val description = if (isCompositionScopeCancellation(cancelled)) {
                    "Controller scan ended with composition; scan state reset without an error"
                } else {
                    "Controller scan cancelled"
                }
                HyperFlowDebugLog.add("Discovery", description)
                if (requestGeneration == scanGeneration) {
                    _uiState.update { state ->
                        if (state.step == ProvisioningStep.SCANNING_WIFI) {
                            state.copy(isScanningWifi = false, step = ProvisioningStep.IDLE, stageMessage = "Scan cancelled", errorMessage = null)
                        } else state
                    }
                }
                throw cancelled
            } catch (t: Throwable) {
                if (isCompositionScopeCancellation(t)) {
                    HyperFlowDebugLog.add("Discovery", "Ignored composition cancellation; ending scan cleanly")
                    if (requestGeneration == scanGeneration) {
                        _uiState.update { state ->
                            if (state.step == ProvisioningStep.SCANNING_WIFI) {
                                state.copy(isScanningWifi = false, step = ProvisioningStep.IDLE, stageMessage = "Scan cancelled", errorMessage = null)
                            } else state
                        }
                    }
                } else if (requestGeneration == scanGeneration) {
                    HyperFlowDebugLog.add("Discovery", "Controller scan failed (${t.javaClass.simpleName}): ${t.message ?: "no detail"}")
                    _uiState.update {
                        it.copy(
                            isScanningWifi = false,
                            step = ProvisioningStep.IDLE,
                            stageMessage = "Scan interrupted",
                            errorMessage = t.message ?: "Could not scan the current Wi-Fi network.",
                        )
                    }
                }
            } finally {
                if (requestGeneration == scanGeneration) {
                    _uiState.update { state ->
                        if (state.isScanningWifi && state.step == ProvisioningStep.SCANNING_WIFI) {
                            state.copy(isScanningWifi = false, step = ProvisioningStep.IDLE, stageMessage = "Scan stopped")
                        } else state
                    }
                }
            }
        }
    }

    private fun cancelScan() {
        scanGeneration++
        scanJob?.cancel()
        scanJob = null
    }

    fun requestSelectedUsbPermission() {
        if (permissionJob?.isActive == true || provisioningJob?.isActive == true) return
        val selected = _uiState.value.selectedUsbDevice ?: run {
            refreshUsbDevices()
            _uiState.value.selectedUsbDevice
        } ?: return

        activeUsbDeviceId = selected.device.deviceId
        permissionJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isRequestingPermission = true,
                    step = ProvisioningStep.REQUESTING_USB_PERMISSION,
                    stageMessage = ProvisioningStep.REQUESTING_USB_PERMISSION.defaultLabel,
                    errorMessage = null,
                )
            }
            try {
                val granted = requestUsbPermission(getApplication(), selected.device)
                refreshUsbDevices()
                _uiState.update {
                    it.copy(
                        isRequestingPermission = false,
                        step = if (granted) ProvisioningStep.IDLE else ProvisioningStep.FAILED,
                        stageMessage = if (granted) "USB permission granted" else "USB permission denied",
                        errorMessage = if (granted) null else "USB permission was denied. Tap 'Grant USB Permission' and select Allow.",
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Throwable) {
                refreshUsbDevices()
                _uiState.update {
                    it.copy(
                        isRequestingPermission = false,
                        step = ProvisioningStep.FAILED,
                        stageMessage = "USB permission failed",
                        errorMessage = t.message ?: "Could not obtain USB permission.",
                    )
                }
            } finally {
                if (provisioningJob?.isActive != true) {
                    activeUsbDeviceId = null
                }
            }
        }
    }

    /** Queries real non-sensitive Wi-Fi & backend status directly from the ESP8266 over USB OTG. */
    fun checkEspWifiStatusOverUsb() {
        if (provisioningJob?.isActive == true || permissionJob?.isActive == true) return
        refreshUsbDevices()
        val snapshot = _uiState.value
        val selectedUsb = snapshot.selectedUsbDevice ?: run {
            _uiState.update { it.copy(errorMessage = "Connect the ESP8266 via USB OTG first to read live Wi-Fi status.") }
            return
        }
        val portIndex = snapshot.selectedUsbPortIndex
        val app = getApplication<Application>()
        HyperFlowDebugLog.add("USB", "Status check started (port=$portIndex)")
        activeUsbDeviceId = selectedUsb.device.deviceId

        provisioningJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    errorMessage = null,
                    successMessage = null,
                    step = ProvisioningStep.CHECKING_WIFI_STATUS,
                    stageMessage = ProvisioningStep.CHECKING_WIFI_STATUS.defaultLabel,
                )
            }
            try {
                val status = queryEspWifiStatusOverUsb(
                    context = app,
                    device = selectedUsb.device,
                    portIndex = portIndex,
                ) { stage ->
                    HyperFlowDebugLog.add("USB", "Status check stage: $stage")
                    _uiState.update { it.copy(stageMessage = stage) }
                }
                HyperFlowDebugLog.add(
                    "USB",
                    "Status check succeeded: wifi=${status.wifiState.wireCode}, provisioned=${status.provisioned}, " +
                        "backendAuthenticated=${status.backendAuthenticated}, timeSynced=${status.timeSynced}, " +
                        "telemetry=${status.telemetryState}, telemetryHttp=${status.lastTelemetryHttpStatus}, " +
                        "sslErr=${status.lastSslErrorCode}, checks=${status.telemetryChecks}, attempts=${status.telemetryAttempts}, wifiRaw=${status.wifiRawStatus}, " +
                        "rssi=${status.rssi ?: "unknown"}, firmware=${status.firmwareVersion}",
                )
                _uiState.update {
                    it.copy(
                        espWifiStatus = status,
                        step = ProvisioningStep.IDLE,
                        stageMessage = "ESP8266 reports: ${status.wifiState.label}",
                        errorMessage = null,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Throwable) {
                HyperFlowDebugLog.add("USB", "Status check failed (${t.javaClass.simpleName}): ${t.message ?: "no detail"}")
                _uiState.update {
                    it.copy(
                        step = ProvisioningStep.FAILED,
                        stageMessage = "Status check failed",
                        errorMessage = t.message ?: "Could not read Wi-Fi status from the ESP8266.",
                    )
                }
            } finally {
                activeUsbDeviceId = null
                refreshUsbDevices()
            }
        }
    }

    /**
     * Updates 2.4 GHz Wi-Fi credentials on an already-provisioned ESP8266 without re-registering
     * the device in cloud or replacing its existing deviceId/deviceToken.
     */
    fun startUsbWifiUpdate(cloudVm: CloudViewModel, expectedDeviceId: String?) {
        if (provisioningJob?.isActive == true) return
        cancelScan()
        permissionJob?.cancel()
        permissionJob = null

        refreshUsbDevices()
        val snapshot = _uiState.value
        val selectedUsb = snapshot.selectedUsbDevice
        val readiness = evaluateUsbWifiUpdateReadiness(
            selectedUsbDeviceId = selectedUsb?.device?.deviceId,
            selectedUsbPortIndex = snapshot.selectedUsbPortIndex,
            selectedUsbPortCount = selectedUsb?.portCount ?: 0,
            usbPermissionGranted = selectedUsb?.hasPermission == true,
            wifiSsid = snapshot.homeSsid,
            wifiPassword = snapshot.homePassword,
            isBusy = false,
        )
        if (!readiness.canUpdateWifi || selectedUsb == null) {
            _uiState.update {
                it.copy(errorMessage = readiness.blockingReasons.firstOrNull() ?: "Complete the required Wi-Fi fields first.")
            }
            return
        }

        val portIndex = snapshot.selectedUsbPortIndex
        val ssid = snapshot.homeSsid.trim()
        val password = snapshot.homePassword
        val app = getApplication<Application>()

        activeUsbDeviceId = selectedUsb.device.deviceId
        provisioningJob = viewModelScope.launch {
            var boardDeviceId: String? = null
            _uiState.update {
                it.copy(
                    isScanningWifi = false,
                    isRequestingPermission = false,
                    errorMessage = null,
                    successMessage = null,
                    lastFirmwareAck = null,
                )
            }
            try {
                if (!hasUsbPermission(app, selectedUsb.device)) {
                    setStep(ProvisioningStep.REQUESTING_USB_PERMISSION)
                    val granted = requestUsbPermission(app, selectedUsb.device)
                    refreshUsbDevices()
                    if (!granted) {
                        error("USB permission was denied. Tap Allow on the Android USB prompt and retry.")
                    }
                }

                setStep(ProvisioningStep.CHECKING_WIFI_STATUS)
                val boardStatus = queryEspWifiStatusOverUsb(
                    context = app,
                    device = selectedUsb.device,
                    portIndex = portIndex,
                ) { stage ->
                    HyperFlowDebugLog.add("USB", "Wi-Fi update preflight: $stage")
                    _uiState.update { it.copy(stageMessage = stage) }
                }
                if (!boardStatus.provisioned || boardStatus.deviceId.isBlank()) {
                    error("The connected ESP8266 is not provisioned. Use First-Time Setup over USB before updating Wi-Fi.")
                }
                boardDeviceId = boardStatus.deviceId
                val selectedMatchesBoard = expectedDeviceId == boardDeviceId
                HyperFlowDebugLog.add(
                    "Wi-Fi update",
                    "USB board identity verified (deviceId=$boardDeviceId, selectedCloudIdMatched=$selectedMatchesBoard)",
                )
                if (cloudVm.devices.value.any { it.id == boardDeviceId && !it.revoked }) {
                    cloudVm.selectDevice(boardDeviceId!!)
                }
                _uiState.update { it.copy(espWifiStatus = boardStatus) }

                setStep(ProvisioningStep.UPDATING_WIFI)
                val input = WifiUpdateInput(
                    ssid = ssid,
                    password = password,
                    // The board is authoritative. Never reject a physical USB update because a
                    // different controller happened to be selected in the cloud device picker.
                    expectedDeviceId = boardDeviceId,
                )
                val ack = updateWifiOverUsb(
                    context = app,
                    device = selectedUsb.device,
                    input = input,
                    portIndex = portIndex,
                ) { stage ->
                    val nextStep = when {
                        stage.contains("permission", ignoreCase = true) -> ProvisioningStep.REQUESTING_USB_PERMISSION
                        stage.contains("Opening", ignoreCase = true) -> ProvisioningStep.OPENING_USB
                        stage.contains("Updating", ignoreCase = true) -> ProvisioningStep.UPDATING_WIFI
                        stage.contains("Waiting", ignoreCase = true) -> ProvisioningStep.WAITING_ACK
                        else -> _uiState.value.step
                    }
                    _uiState.update { it.copy(step = nextStep, stageMessage = stage) }
                }

                if (ack.isBlank()) {
                    error("Controller did not confirm the Wi-Fi update.")
                }

                activeUsbDeviceId = null
                _uiState.update { it.copy(lastFirmwareAck = ack, espWifiStatus = null) }

                val trackDeviceId = boardDeviceId
                if (!trackDeviceId.isNullOrBlank() && cloudVm.state.value == CloudState.CONNECTED) {
                    val heartbeatAfter = System.currentTimeMillis()
                    awaitLiveHeartbeat(cloudVm, trackDeviceId, heartbeatAfter)
                    cloudVm.selectDevice(trackDeviceId)
                    _uiState.update {
                        it.copy(
                            step = ProvisioningStep.COMPLETED,
                            stageMessage = ProvisioningStep.COMPLETED.defaultLabel,
                            errorMessage = null,
                            successMessage = "Wi-Fi updated to '$ssid' and controller reconnected to HyperFlow Cloud without re-registration.",
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            step = ProvisioningStep.COMPLETED,
                            stageMessage = "Wi-Fi updated on controller",
                            errorMessage = null,
                            successMessage = "Wi-Fi updated to '$ssid'. Existing device ID and credentials were preserved.",
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Throwable) {
                HyperFlowDebugLog.add("Wi-Fi update", "USB Wi-Fi update failed (${t.javaClass.simpleName}): ${t.message ?: "no detail"}")
                _uiState.update {
                    it.copy(
                        step = ProvisioningStep.FAILED,
                        stageMessage = ProvisioningStep.FAILED.defaultLabel,
                        errorMessage = t.message ?: "Wi-Fi update over USB failed.",
                    )
                }
            } finally {
                activeUsbDeviceId = null
                refreshUsbDevices()
            }
        }
    }

    fun startUsbProvisioning(cloudVm: CloudViewModel) {
        if (provisioningJob?.isActive == true) return

        cancelScan()
        permissionJob?.cancel()
        permissionJob = null

        refreshUsbDevices()
        val snapshot = _uiState.value
        val selectedUsb = snapshot.selectedUsbDevice
        val readiness = evaluateUsbProvisioningReadiness(
            cloudState = cloudVm.state.value,
            controllerName = snapshot.controllerName,
            selectedUsbDeviceId = selectedUsb?.device?.deviceId,
            selectedUsbPortIndex = snapshot.selectedUsbPortIndex,
            selectedUsbPortCount = selectedUsb?.portCount ?: 0,
            usbPermissionGranted = selectedUsb?.hasPermission == true,
            wifiSsid = snapshot.homeSsid,
            wifiPassword = snapshot.homePassword,
            emptyDistanceCmText = snapshot.emptyCm,
            fullDistanceCmText = snapshot.fullCm,
            tankHeightCmText = snapshot.tankHeightCm,
            isBusy = false,
        )

        if (!readiness.canConfigureOverUsb || selectedUsb == null || readiness.parsedCalibration == null) {
            _uiState.update {
                it.copy(
                    errorMessage = readiness.blockingReasons.firstOrNull() ?: "Complete the required USB setup fields first.",
                )
            }
            return
        }

        val calibration = readiness.parsedCalibration
        val portIndex = snapshot.selectedUsbPortIndex
        val controllerName = snapshot.controllerName.trim()
        val ssid = snapshot.homeSsid.trim()
        val password = snapshot.homePassword
        val tankConfig = snapshot.savedTankConfig
        val app = getApplication<Application>()

        HyperFlowDebugLog.add("Provisioning", "USB setup started (port=$portIndex)")
        activeUsbDeviceId = selectedUsb.device.deviceId
        provisioningJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isScanningWifi = false,
                    isRequestingPermission = false,
                    errorMessage = null,
                    successMessage = null,
                    lastFirmwareAck = null,
                )
            }

            try {
                if (!hasUsbPermission(app, selectedUsb.device)) {
                    setStep(ProvisioningStep.REQUESTING_USB_PERMISSION)
                    val granted = requestUsbPermission(app, selectedUsb.device)
                    refreshUsbDevices()
                    if (!granted) {
                        error("USB permission was denied. Tap Allow on the Android USB prompt and retry.")
                    }
                }

                setStep(ProvisioningStep.REGISTERING_DEVICE)
                val device = registerOrReuse(cloudVm, controllerName)
                HyperFlowDebugLog.add("Cloud", "Device registration completed; credential prepared for USB transfer")
                _uiState.update { it.copy(registeredDeviceId = device.id) }

                val computedCapacity = tankConfig.capacityLitres?.toDouble()
                    ?: TankCalculations.capacityLitres(tankConfig)?.toDouble()
                val input = ProvisioningInput(
                    ssid = ssid,
                    password = password,
                    deviceId = device.id,
                    deviceToken = device.token,
                    setupSecret = newSetupSecret(),
                    nextSetupSecret = newSetupSecret(),
                    emptyCm = calibration.emptyCm,
                    fullCm = calibration.fullCm,
                    heightCm = calibration.heightCm,
                    capacityLitres = computedCapacity,
                    pumpOnPct = tankConfig.pumpOnPct.coerceIn(5, 90),
                    pumpOffPct = tankConfig.pumpOffPct.coerceIn(10, 99),
                    maxRuntimeSeconds = tankConfig.maxRuntimeSec.coerceIn(60, 86400),
                )

                setStep(ProvisioningStep.OPENING_USB)
                val ack = provisionUsb(
                    context = app,
                    device = selectedUsb.device,
                    input = input,
                    portIndex = portIndex,
                ) { stage ->
                    HyperFlowDebugLog.add("USB", "Provisioning transport stage: $stage")
                    val nextStep = when {
                        stage.contains("permission", ignoreCase = true) -> ProvisioningStep.REQUESTING_USB_PERMISSION
                        stage.contains("Opening", ignoreCase = true) -> ProvisioningStep.OPENING_USB
                        stage.contains("Sending", ignoreCase = true) -> ProvisioningStep.SENDING_CONFIG
                        stage.contains("Waiting", ignoreCase = true) -> ProvisioningStep.WAITING_ACK
                        else -> _uiState.value.step
                    }
                    _uiState.update { it.copy(step = nextStep, stageMessage = stage) }
                }

                if (ack.isBlank()) {
                    error("Controller did not confirm provisioning.")
                }

                // Keep local TankConfig aligned with the ultrasonic calibration flashed to ESP8266.
                val updatedLocalConfig = tankConfig.copy(
                    calibrationEmptyCm = calibration.emptyCm.toFloat(),
                    calibrationFullCm = calibration.fullCm.toFloat(),
                    heightCm = calibration.heightCm.toFloat(),
                )
                if (updatedLocalConfig != tankConfig) {
                    runCatching { settingsRepo.save(updatedLocalConfig) }
                    calibrationEditedByUser = false
                }

                activeUsbDeviceId = null
                HyperFlowDebugLog.add("USB", "Firmware acknowledged provisioning; waiting for reboot and cloud heartbeat")
                _uiState.update { it.copy(lastFirmwareAck = ack, espWifiStatus = null) }
                cloudVm.selectDevice(device.id)

                val heartbeatAfter = System.currentTimeMillis()
                awaitLiveHeartbeat(cloudVm, device.id, heartbeatAfter)

                cloudVm.selectDevice(device.id)
                rotateSetupKey()
                _uiState.update {
                    it.copy(
                        step = ProvisioningStep.COMPLETED,
                        stageMessage = ProvisioningStep.COMPLETED.defaultLabel,
                        errorMessage = null,
                        successMessage = "Controller configured over USB and connected to HyperFlow Cloud.",
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Throwable) {
                HyperFlowDebugLog.add("Provisioning", "Setup failed (${t.javaClass.simpleName}): ${t.message ?: "no detail"}")
                var failureMessage = t.message ?: "USB provisioning failed."
                if (failureMessage.contains("has not reported online yet", ignoreCase = true)) {
                    try {
                        setStep(ProvisioningStep.CHECKING_WIFI_STATUS, "Reading ESP8266 Wi-Fi diagnostics over USB")
                        val status = queryEspWifiStatusOverUsb(app, selectedUsb.device, portIndex) { stage ->
                            HyperFlowDebugLog.add("USB", "Automatic post-heartbeat status check: $stage")
                            _uiState.update { it.copy(stageMessage = stage) }
                        }
                        _uiState.update { it.copy(espWifiStatus = status) }
                        failureMessage = "$failureMessage ${formatPostTimeoutUsbDiagnosis(status)}"
                        HyperFlowDebugLog.add(
                            "USB",
                            "Automatic heartbeat diagnosis: wifi=${status.wifiState.wireCode}, raw=${status.wifiRawStatus}, " +
                                "disconnectReason=${status.wifiDisconnectReason}, timeSynced=${status.timeSynced}, " +
                                "telemetryState=${status.telemetryState}, telemetryAttempts=${status.telemetryAttempts}, " +
                                "telemetryHttp=${status.lastTelemetryHttpStatus}, sslErr=${status.lastSslErrorCode}",
                        )
                    } catch (diagnosticFailure: Throwable) {
                        if (diagnosticFailure is CancellationException) throw diagnosticFailure
                        HyperFlowDebugLog.add("USB", "Automatic Wi-Fi diagnosis failed (${diagnosticFailure.javaClass.simpleName})")
                    }
                }
                _uiState.update {
                    it.copy(
                        step = ProvisioningStep.FAILED,
                        stageMessage = ProvisioningStep.FAILED.defaultLabel,
                        errorMessage = failureMessage,
                    )
                }
            } finally {
                activeUsbDeviceId = null
                refreshUsbDevices()
            }
        }
    }

    fun startWirelessPairing(cloudVm: CloudViewModel) {
        if (provisioningJob?.isActive == true) return
        val snapshot = _uiState.value
        val esp = snapshot.discoveredDevices.firstOrNull { it.chipId == snapshot.selectedEspChipId }
            ?: run {
                _uiState.update { it.copy(errorMessage = "Select an ESP8266 controller or scan your Wi-Fi again.") }
                return
            }

        if (!esp.pairingReady) {
            _uiState.update {
                it.copy(errorMessage = "Controller ${esp.chipId} found, but its wireless claim window is closed. Power-cycle/re-open Wi-Fi pairing or configure via USB, then scan again.")
            }
            return
        }
        if (cloudVm.state.value != CloudState.CONNECTED) {
            _uiState.update { it.copy(errorMessage = "Waiting for cloud connection before pairing.") }
            return
        }

        cancelScan()
        val controllerName = snapshot.controllerName.trim().ifBlank { "HyperFlow Controller" }

        provisioningJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isScanningWifi = false,
                    errorMessage = null,
                    successMessage = null,
                )
            }
            try {
                setStep(ProvisioningStep.REGISTERING_DEVICE)
                val device = registerOrReuse(cloudVm, controllerName)
                _uiState.update { it.copy(registeredDeviceId = device.id) }

                setStep(ProvisioningStep.PAIRING_WIRELESS)
                HyperFlowDebugLog.add(
                    "Pairing",
                    "Opening claim for controller ${esp.chipId} on ${esp.ipAddress} via ${esp.wifiNetwork ?: "bound local interface"}",
                )
                val claimStartedAt = System.currentTimeMillis()
                val accepted = withContext(Dispatchers.IO) {
                    JSONObject(
                        localDeviceRequest(
                            esp.ipAddress,
                            "/claim",
                            "POST",
                            JSONObject().put("deviceId", device.id).put("deviceToken", device.token).toString(),
                            wifiNetwork = esp.wifiNetwork,
                            localInterfaceAddress = esp.localInterfaceAddress,
                        ),
                    )
                }
                require(accepted.optBoolean("accepted")) {
                    "Controller rejected pairing. Hold its pairing button for 3 seconds and retry."
                }
                HyperFlowDebugLog.add("Pairing", "ESP8266 accepted the local claim")
                cloudVm.selectDevice(device.id)

                awaitLiveHeartbeat(cloudVm, device.id, claimStartedAt)

                val finished = withContext(Dispatchers.IO) {
                    JSONObject(
                        localDeviceRequest(
                            esp.ipAddress,
                            "/finish",
                            "POST",
                            "{}",
                            wifiNetwork = esp.wifiNetwork,
                            localInterfaceAddress = esp.localInterfaceAddress,
                        ),
                    )
                }
                require(finished.optBoolean("accepted")) { "Controller could not finalize setup." }
                HyperFlowDebugLog.add("Pairing", "ESP8266 finalized pairing after backend heartbeat")

                cloudVm.selectDevice(device.id)
                rotateSetupKey()
                _uiState.update {
                    it.copy(
                        step = ProvisioningStep.COMPLETED,
                        stageMessage = ProvisioningStep.COMPLETED.defaultLabel,
                        errorMessage = null,
                        successMessage = "Controller paired over Wi-Fi and connected to HyperFlow Cloud.",
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Throwable) {
                HyperFlowDebugLog.add("Pairing", "Wireless pairing failed (${t.javaClass.simpleName}): ${t.message ?: "no detail"}")
                _uiState.update {
                    it.copy(
                        step = ProvisioningStep.FAILED,
                        stageMessage = ProvisioningStep.FAILED.defaultLabel,
                        errorMessage = t.message ?: "Wireless pairing failed.",
                    )
                }
            }
        }
    }

    fun cancelActiveOperation() {
        provisioningJob?.cancel()
        provisioningJob = null
        permissionJob?.cancel()
        permissionJob = null
        activeUsbDeviceId = null
        _uiState.update {
            it.copy(
                isRequestingPermission = false,
                step = ProvisioningStep.IDLE,
                stageMessage = "Cancelled — ready to retry",
                errorMessage = null,
            )
        }
        refreshUsbDevices()
    }

    private fun setStep(step: ProvisioningStep, customMessage: String? = null) {
        HyperFlowDebugLog.add("Provisioning", "Stage ${step.name}")
        _uiState.update {
            it.copy(
                step = step,
                stageMessage = customMessage ?: step.defaultLabel,
            )
        }
    }

    private suspend fun registerOrReuse(cloudVm: CloudViewModel, controllerName: String): DeviceProvisioning {
        pendingProvisioning?.let {
            HyperFlowDebugLog.add("Cloud", "Reusing pending device registration (deviceId=${it.id})")
            return it
        }
        HyperFlowDebugLog.add("Cloud", "Requesting authenticated device registration")
        return cloudVm.registerDeviceAwait(controllerName, setupKey).also {
            pendingProvisioning = it
            HyperFlowDebugLog.add("Cloud", "Authenticated device registration response received")
        }
    }

    private suspend fun awaitLiveHeartbeat(cloudVm: CloudViewModel, deviceId: String, afterMs: Long) {
        setStep(ProvisioningStep.WAITING_HEARTBEAT)
        val deadline = System.currentTimeMillis() + HEARTBEAT_WAIT_WINDOW_MS
        var tick = 0
        HyperFlowDebugLog.add("Cloud", "Waiting up to ${HEARTBEAT_WAIT_WINDOW_MS / 1_000}s for the first device heartbeat")
        while (System.currentTimeMillis() < deadline) {
            val now = System.currentTimeMillis()
            val fromList = cloudVm.devices.value.firstOrNull { it.id == deviceId }?.lastSeenMs
            val status = if (cloudVm.selectedDeviceId.value == deviceId) cloudVm.selectedStatus.value else null
            val fromStatus = status?.updatedAtMs ?: status?.timestampMs
            val latestSeen = listOfNotNull(fromList, fromStatus).maxOrNull()
            if (latestSeen != null && latestSeen >= afterMs - 3_000L && isRecentHeartbeat(latestSeen, now, HEARTBEAT_TIMEOUT_MS)) {
                HyperFlowDebugLog.add("Cloud", "Fresh hardware heartbeat observed (ageMs=${now - latestSeen})")
                return
            }
            if (tick > 0 && tick % STATUS_POLL_INTERVAL_TICKS == 0) {
                try {
                    val response = JSONObject(cloudVm.refreshDeviceStatusAwait(deviceId))
                    val backendStatus = response.optJSONObject("status")
                    val backendSource = backendStatus?.optString("dataSource")?.ifBlank { null }
                    val backendTimestamp = backendStatus?.optLong("timestamp")?.takeIf { it > 0L }
                    HyperFlowDebugLog.add(
                        "Cloud",
                        "Backend status at ${tick}s: telemetry=${backendSource ?: "none"}, timestampMs=${backendTimestamp ?: "none"}, " +
                            "firestoreLastSeen=${fromList != null}, selectedStatusBeforePoll=${status != null}",
                    )
                    if (isFreshHardwareHeartbeat(backendSource, backendTimestamp, afterMs, now, HEARTBEAT_TIMEOUT_MS)) {
                        HyperFlowDebugLog.add("Cloud", "Fresh hardware telemetry confirmed by backend status (ageMs=${now - backendTimestamp!!})")
                        return
                    }
                } catch (t: Throwable) {
                    if (t is CancellationException) throw t
                    HyperFlowDebugLog.add("Cloud", "Status refresh failed at ${tick}s (${t.javaClass.simpleName})")
                }
            }
            tick++
            if (tick % 15 == 0) {
                val listAge = fromList?.let { now - it }
                val statusAge = fromStatus?.let { now - it }
                HyperFlowDebugLog.add("Cloud", "Heartbeat pending at ${tick}s (listAgeMs=$listAge, statusAgeMs=$statusAge)")
            }
            delay(1_000L)
        }
        HyperFlowDebugLog.add("Cloud", "No fresh heartbeat arrived within ${HEARTBEAT_WAIT_WINDOW_MS / 1_000}s")
        error("Configuration was saved on the ESP8266, but the device has not reported online yet. Confirm your Wi-Fi is 2.4 GHz with the correct password, or tap 'Check ESP8266 Status Over USB' to inspect the board's exact Wi-Fi state.")
    }

    private fun rotateSetupKey() {
        pendingProvisioning = null
        setupKey = UUID.randomUUID().toString()
        prefs.edit().putString(PENDING_KEY_PREF, setupKey).apply()
        _uiState.update { it.copy(registeredDeviceId = null) }
    }

    override fun onCleared() {
        cancelScan()
        permissionJob?.cancel()
        provisioningJob?.cancel()
        runCatching { getApplication<Application>().unregisterReceiver(usbReceiver) }
        super.onCleared()
    }
}
