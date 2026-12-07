package com.hyper.flow.cloud

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class CloudViewModel(app: Application) : AndroidViewModel(app) {
    private val repository = CloudRepository(app)
    val state = repository.state.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), if (repository.isConfigured) CloudState.CONNECTING else CloudState.NOT_CONFIGURED)
    val signedIn = repository.signedIn().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    val accountEmail: String? get() = repository.currentEmail()
    val devices = repository.listenDevices().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    private val _selectedDeviceId = MutableStateFlow<String?>(null)
    val selectedDeviceId = _selectedDeviceId.asStateFlow()
    val selectedStatus = selectedDeviceId.flatMapLatest { id -> if (id.isNullOrBlank()) flowOf(null) else repository.listenDeviceStatus(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val hardwareHistory = selectedDeviceId.flatMapLatest { id -> if (id.isNullOrBlank()) flowOf(emptyList()) else repository.listenHardwareHistory(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val hardwareEvents = selectedDeviceId.flatMapLatest { id -> if (id.isNullOrBlank()) flowOf(emptyList()) else repository.listenHardwareEvents(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    private val _commandId = MutableStateFlow<String?>(null)
    val command = combine(selectedDeviceId, _commandId) { deviceId, commandId -> deviceId to commandId }
        .flatMapLatest { (deviceId, commandId) -> if (deviceId.isNullOrBlank() || commandId.isNullOrBlank()) flowOf(null) else repository.listenCommand(deviceId, commandId) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    private val _commandError = MutableStateFlow<String?>(null)
    val commandError = _commandError.asStateFlow()
    init {
        viewModelScope.launch { devices.collect { list -> if (list.none { it.id == _selectedDeviceId.value && !it.revoked }) _selectedDeviceId.value = list.firstOrNull { !it.revoked }?.id } }
    }
    fun create(name: String, email: String, password: String, onResult: (String?) -> Unit) = viewModelScope.launch {
        runCatching { repository.createAccount(name, email, password) }.onSuccess { onResult(null) }.onFailure { onResult(it.message ?: "Cloud account creation failed") }
    }
    fun signIn(email: String, password: String, onResult: (String?) -> Unit) = viewModelScope.launch {
        runCatching { repository.signIn(email, password) }.onSuccess { onResult(null) }.onFailure { onResult(it.message ?: "Cloud sign-in failed") }
    }
    fun signOut() = repository.signOut()
    fun updateDeviceConfig(deviceId: String, mode: String, on: Int, off: Int, runtime: Int, onResult: (String?) -> Unit) = viewModelScope.launch {
        runCatching { repository.updateDeviceConfiguration(deviceId, mode, on, off, runtime) }
            .onSuccess { onResult(null) }.onFailure { onResult(it.message ?: "Device configuration could not be saved") }
    }
    fun syncDeviceParameters(deviceId: String, parameters: org.json.JSONObject, onResult: (String?) -> Unit = {}) = viewModelScope.launch {
        runCatching { repository.sendConfigCommand(deviceId, parameters) }
            .onSuccess { _commandId.value = it.id; _commandError.value = null; onResult(null) }
            .onFailure { onResult(it.message ?: "Could not sync settings to ESP8266") }
    }
    fun renameDevice(deviceId: String, name: String, onResult: (String?) -> Unit) = viewModelScope.launch {
        runCatching { repository.renameCloudDevice(deviceId, name) }
            .onSuccess { onResult(null) }.onFailure { onResult(it.message ?: "Device name could not be saved") }
    }
    fun refreshDeviceStatus(deviceId: String, onResult: (String?) -> Unit) = viewModelScope.launch {
        runCatching { repository.deviceStatus(deviceId) }
            .onSuccess { onResult(null) }.onFailure { onResult(it.message ?: "Device status could not be refreshed") }
    }
    suspend fun refreshDeviceStatusAwait(deviceId: String): String = repository.deviceStatus(deviceId)
    fun selectDevice(id: String) { if (devices.value.any { it.id == id && !it.revoked }) _selectedDeviceId.value = id }
    fun registerDevice(name: String, idempotencyKey: String, onResult: (DeviceProvisioning?, String?) -> Unit) = viewModelScope.launch {
        runCatching { repository.registerDevice(name, idempotencyKey) }.onSuccess { _selectedDeviceId.value = it.id; onResult(it, null) }.onFailure { onResult(null, it.message ?: "Device pairing failed") }
    }
    suspend fun registerDeviceAwait(name: String, idempotencyKey: String): DeviceProvisioning {
        val provisioned = repository.registerDevice(name, idempotencyKey)
        _selectedDeviceId.value = provisioned.id
        return provisioned
    }
    fun rotateCredential(deviceId: String, onResult: (String?, String?) -> Unit) = viewModelScope.launch {
        runCatching { repository.rotateDeviceCredential(deviceId) }.onSuccess { onResult(it, null) }.onFailure { onResult(null, it.message ?: "Credential rotation failed") }
    }
    fun revokeDevice(deviceId: String, onResult: (String?) -> Unit) = viewModelScope.launch {
        runCatching { repository.revokeDevice(deviceId) }.onSuccess { if (_selectedDeviceId.value == deviceId) _selectedDeviceId.value = null; onResult(null) }.onFailure { onResult(it.message ?: "Device revocation failed") }
    }
    fun requestPump(start: Boolean) = viewModelScope.launch {
        val id = _selectedDeviceId.value ?: run { _commandError.value = "Select a paired device first"; return@launch }
        runCatching { repository.requestPump(id, start) }.onSuccess { _commandId.value = it.id; _commandError.value = null }.onFailure { _commandError.value = it.message ?: "Command request failed" }
    }
    fun requestMode(mode: String) = viewModelScope.launch {
        val id = _selectedDeviceId.value ?: run { _commandError.value = "Select a paired device first"; return@launch }
        runCatching { repository.requestPumpMode(id, mode) }.onSuccess { _commandId.value = it.id; _commandError.value = null }.onFailure { _commandError.value = it.message ?: "Mode request failed" }
    }
    override fun onCleared() { repository.close(); super.onCleared() }
}
