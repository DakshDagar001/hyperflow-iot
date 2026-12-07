package com.hyper.flow.cloud

import com.hyper.flow.BuildConfig

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.UserProfileChangeRequest
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.QuerySnapshot
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.MutableStateFlow
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.tasks.await
import org.json.JSONObject
import java.util.UUID

enum class CloudState { NOT_CONFIGURED, SIGNED_OUT, CONNECTING, CONNECTED, OFFLINE, SYNCING, SYNC_FAILED }

internal fun resolveCloudState(configured: Boolean, online: Boolean, signedIn: Boolean, firestoreResponded: Boolean?): CloudState = when {
    !configured -> CloudState.NOT_CONFIGURED
    !signedIn -> CloudState.SIGNED_OUT
    !online -> CloudState.OFFLINE
    firestoreResponded == true -> CloudState.CONNECTED
    firestoreResponded == false -> CloudState.SYNC_FAILED
    else -> CloudState.CONNECTING
}

data class CloudDevice(val id: String, val name: String, val dataSource: String, val deviceKind: String = "HARDWARE", val lastSeenMs: Long? = null, val revoked: Boolean = false)
data class DeviceProvisioning(val id: String, val name: String, val token: String)
data class HardwareStatus(
    val updatedAtMs: Long?, val timestampMs: Long?, val firmwareVersion: String?, val levelPct: Double?,
    val distanceCm: Double?, val volumeLitres: Double?, val pumpMode: String?, val relayOutputState: String?,
    val pumpStatus: String?, val overflowFloatState: String?, val sourceLowFloatState: String?,
    val ultrasonicStatus: String?, val safetyState: String?, val faultCodes: List<String>, val wifiRssi: Long?,
    val floatSwitch: String? = null, val pumpRequestedState: String? = null, val uptimeSeconds: Long? = null
)
data class CloudCommand(val id: String, val status: String, val result: String?)
data class HardwareReading(val timestampMs: Long, val levelPct: Double?, val distanceCm: Double?, val relayOutputState: String?, val pumpStatus: String?, val sensorStatus: String?, val faultCodes: List<String>)
data class HardwareEvent(val id: String, val timestampMs: Long?, val category: String, val message: String, val isAlert: Boolean)

class CloudRepository(context: Context) {
    private val appContext = context.applicationContext
    private val backendApi = BackendApiClient { forceRefresh -> idToken(forceRefresh) }
    val isConfigured: Boolean get() = FirebaseApp.getApps(appContext).isNotEmpty()
    private val auth: FirebaseAuth? get() = if (isConfigured) FirebaseAuth.getInstance() else null
    private val firestore: FirebaseFirestore? get() = if (isConfigured) FirebaseFirestore.getInstance() else null
    private val online = MutableStateFlow(isOnline())
    private val connectivityManager = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val connectivityCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) { online.value = isOnline() }
        override fun onLost(network: Network) { online.value = isOnline() }
    }
    private val firestoreReachable = MutableStateFlow<Boolean?>(null)
    val state: Flow<CloudState> = combine(online, authState(), firestoreReachable) { connected, signedIn, serverResponded ->
        resolveCloudState(isConfigured, connected, signedIn, serverResponded)
    }

    init {
        connectivityManager.registerNetworkCallback(NetworkRequest.Builder().build(), connectivityCallback)
    }

    fun close() { runCatching { connectivityManager.unregisterNetworkCallback(connectivityCallback) } }

    private fun isOnline(): Boolean {
        val manager = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = manager.activeNetwork ?: return false
        return manager.getNetworkCapabilities(network)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }

    fun signedIn(): Flow<Boolean> = authState()

    private fun authState(): Flow<Boolean> = callbackFlow {
        val firebaseAuth = auth
        if (firebaseAuth == null) { trySend(false); close(); return@callbackFlow }
        val listener = FirebaseAuth.AuthStateListener { trySend(it.currentUser != null) }
        firebaseAuth.addAuthStateListener(listener)
        awaitClose { firebaseAuth.removeAuthStateListener(listener) }
    }

    suspend fun createAccount(name: String, email: String, password: String) {
        requireConfigured()
        val result = auth!!.createUserWithEmailAndPassword(email.trim(), password).await()
        result.user?.updateProfile(UserProfileChangeRequest.Builder().setDisplayName(name.trim()).build())?.await()
        upsertProfile()
        runCatching { registerToken() }
    }

    suspend fun signIn(email: String, password: String) {
        requireConfigured()
        auth!!.signInWithEmailAndPassword(email.trim(), password).await()
        upsertProfile()
        runCatching { registerToken() }
    }

    suspend fun idToken(forceRefresh: Boolean = false): String? = auth?.currentUser?.getIdToken(forceRefresh)?.await()?.token

    fun signOut() { auth?.signOut() }

    suspend fun sendPasswordReset(email: String) {
        requireConfigured()
        auth!!.sendPasswordResetEmail(email.trim()).await()
    }

    fun currentEmail(): String? = auth?.currentUser?.email

    suspend fun updateDeviceConfiguration(deviceId: String, mode: String, pumpOnPct: Int, pumpOffPct: Int, maxRuntimeSeconds: Int) {
        val response = JSONObject(backendApi.updateDeviceConfiguration(deviceId, mode, pumpOnPct, pumpOffPct, maxRuntimeSeconds))
        check(response.optBoolean("accepted")) { "Device configuration was not accepted" }
    }

    suspend fun renameCloudDevice(deviceId: String, name: String) {
        backendApi.updateDeviceName(deviceId, name)
    }

    suspend fun deviceStatus(deviceId: String): String = backendApi.deviceStatus(deviceId)

    suspend fun requestPumpCommand(deviceId: String, start: Boolean, idempotencyKey: String): String =
        backendApi.requestPumpCommand(deviceId, start, idempotencyKey)

    suspend fun requestPumpMode(deviceId: String, mode: String): CloudCommand {
        val response = JSONObject(backendApi.requestPumpMode(deviceId, mode, UUID.randomUUID().toString()))
        return response.getJSONObject("command").let { CloudCommand(it.getString("id"), it.getString("status"), it.optString("result").ifBlank { null }) }
    }

    suspend fun requestPump(deviceId: String, start: Boolean): CloudCommand {
        val response = JSONObject(backendApi.requestPumpCommand(deviceId, start, UUID.randomUUID().toString()))
        return response.getJSONObject("command").let { CloudCommand(it.getString("id"), it.getString("status"), it.optString("result").ifBlank { null }) }
    }

    suspend fun sendConfigCommand(deviceId: String, parameters: JSONObject): CloudCommand {
        val response = JSONObject(backendApi.sendUpdateConfigCommand(deviceId, parameters, UUID.randomUUID().toString()))
        return response.getJSONObject("command").let { CloudCommand(it.getString("id"), it.getString("status"), it.optString("result").ifBlank { null }) }
    }

    suspend fun registerDevice(name: String, idempotencyKey: String): DeviceProvisioning {
        val response = JSONObject(backendApi.registerDevice(name, idempotencyKey))
        val device = response.getJSONObject("device")
        return DeviceProvisioning(device.getString("id"), device.getString("name"), response.getJSONObject("provisioning").getString("deviceToken"))
    }

    suspend fun rotateDeviceCredential(deviceId: String): String = JSONObject(backendApi.rotateDeviceCredential(deviceId)).getJSONObject("provisioning").getString("deviceToken")
    suspend fun revokeDevice(deviceId: String) { backendApi.revokeDevice(deviceId) }

    suspend fun registerToken() = registerToken(FirebaseMessaging.getInstance().token.await())

    suspend fun registerToken(token: String) {
        val baseUrl = com.hyper.flow.BuildConfig.BACKEND_BASE_URL.trimEnd('/')
        val idToken = idToken() ?: return
        if (baseUrl.isBlank()) return
        withContext(Dispatchers.IO) {
            val connection = (URL("$baseUrl/v1/me/tokens").openConnection() as HttpURLConnection)
            try {
                connection.requestMethod = "POST"
                connection.connectTimeout = 8_000
                connection.readTimeout = 8_000
                connection.setRequestProperty("Authorization", "Bearer $idToken")
                connection.setRequestProperty("Content-Type", "application/json")
                connection.doOutput = true
                connection.outputStream.use { it.write("{\"token\":\"$token\"}".toByteArray()) }
                check(connection.responseCode in 200..299) { "Notification token registration failed (${connection.responseCode})" }
            } finally { connection.disconnect() }
        }
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun listenDevices(): Flow<List<CloudDevice>> = combine(authState(), online) { signedIn, connected -> signedIn to connected }.flatMapLatest { (signedIn, connected) -> callbackFlow {
        firestoreReachable.value = null
        if (!connected) { trySend(emptyList()); close(); return@callbackFlow }
        val uid = if (signedIn) auth?.currentUser?.uid else null
        val store = firestore
        if (uid == null || store == null) { trySend(emptyList()); close(); return@callbackFlow }
        val registration: ListenerRegistration = store.collection("devices").whereEqualTo("ownerUid", uid)
            .addSnapshotListener { snapshot: QuerySnapshot?, error ->
                if (error != null) { firestoreReachable.value = false; trySend(emptyList()) }
                else {
                    firestoreReachable.value = true
                    val devices = snapshot?.documents.orEmpty().map { d -> CloudDevice(d.id, d.getString("name") ?: d.id, d.getString("dataSource") ?: "HARDWARE", d.getString("deviceKind") ?: "HARDWARE", d.getTimestamp("lastSeenAt")?.toDate()?.time, d.get("revokedAt") != null) }
                        .filter { BuildConfig.DEBUG || it.deviceKind != "VIRTUAL" }
                    trySend(devices)
                }
            }
        awaitClose { registration.remove() }
    } }

    fun listenDeviceStatus(deviceId: String): Flow<HardwareStatus?> = callbackFlow {
        val user = auth?.currentUser
        val store = firestore
        if (user == null || store == null || !deviceId.matches(Regex("[A-Za-z0-9_-]{1,100}"))) { trySend(null); close(); return@callbackFlow }
        val registration = store.collection("devices").document(deviceId).collection("status").document("latest")
            .addSnapshotListener { snapshot, error ->
                if (error != null) { firestoreReachable.value = false; trySend(null) }
                else {
                    firestoreReachable.value = true
                    val d = snapshot?.data
                    val source = d?.get("dataSource")
                    // The backend writes SIMULATED only after authenticating a provisioned virtual device;
                    // status documents intentionally carry the data source, not the root device kind.
                    val trustedVirtual = BuildConfig.DEBUG && source == "SIMULATED"
                    if (d == null || (source != "HARDWARE" && !trustedVirtual)) trySend(null)
                    else trySend(HardwareStatus(
                        updatedAtMs = (d["updatedAt"] as? com.google.firebase.Timestamp)?.toDate()?.time,
                        timestampMs = (d["timestamp"] as? Number)?.toLong(),
                        firmwareVersion = d["firmwareVersion"] as? String,
                        levelPct = (d["levelPct"] as? Number)?.toDouble(),
                        distanceCm = (d["waterDistanceCm"] as? Number)?.toDouble(),
                        volumeLitres = (d["tankVolumeLitres"] as? Number)?.toDouble(),
                        pumpMode = d["mode"] as? String, relayOutputState = d["relayOutputState"] as? String,
                        pumpStatus = d["pumpStatus"] as? String, overflowFloatState = d["overflowFloatState"] as? String,
                        sourceLowFloatState = d["sourceLowFloatState"] as? String, ultrasonicStatus = d["ultrasonicStatus"] as? String,
                        safetyState = d["safetyState"] as? String, faultCodes = (d["faultCodes"] as? List<*>)?.mapNotNull { it as? String }.orEmpty(),
                        wifiRssi = (d["wifiRssi"] as? Number)?.toLong(),
                        floatSwitch = d["floatSwitch"] as? String,
                        pumpRequestedState = d["pumpRequestedState"] as? String,
                        uptimeSeconds = (d["uptimeSeconds"] as? Number)?.toLong()
                    ))
                }
            }
        awaitClose { registration.remove() }
    }

    fun listenCommand(deviceId: String, commandId: String): Flow<CloudCommand?> = callbackFlow {
        val store = firestore
        if (auth?.currentUser == null || store == null) { trySend(null); close(); return@callbackFlow }
        val registration = store.collection("devices").document(deviceId).collection("commands").document(commandId)
            .addSnapshotListener { snapshot, error ->
                if (error != null) { firestoreReachable.value = false; trySend(null) }
                else if (snapshot?.exists() != true) trySend(null)
                else trySend(CloudCommand(snapshot.id, snapshot.getString("status") ?: "UNKNOWN", snapshot.getString("result")))
            }
        awaitClose { registration.remove() }
    }

    fun listenHardwareHistory(deviceId: String): Flow<List<HardwareReading>> = callbackFlow {
        val store = firestore
        if (auth?.currentUser == null || store == null) { trySend(emptyList()); close(); return@callbackFlow }
        val registration = store.collection("devices").document(deviceId).collection("readings")
            .orderBy("timestamp", com.google.firebase.firestore.Query.Direction.DESCENDING).limit(100)
            .addSnapshotListener { snapshot, error ->
                if (error != null) { firestoreReachable.value = false; trySend(emptyList()) }
                else {
                    firestoreReachable.value = true
                    trySend(snapshot?.documents.orEmpty().filter { it.getString("dataSource") == "HARDWARE" || (BuildConfig.DEBUG && it.getString("dataSource") == "SIMULATED") }.mapNotNull { d ->
                        val timestamp = (d.get("timestamp") as? Number)?.toLong() ?: return@mapNotNull null
                        HardwareReading(timestamp, (d.get("levelPct") as? Number)?.toDouble(), (d.get("waterDistanceCm") as? Number)?.toDouble(), d.getString("relayOutputState"), d.getString("pumpStatus"), d.getString("ultrasonicStatus"), (d.get("faultCodes") as? List<*>)?.mapNotNull { it as? String }.orEmpty())
                    })
                }
            }
        awaitClose { registration.remove() }
    }

    fun listenHardwareEvents(deviceId: String): Flow<List<HardwareEvent>> = callbackFlow {
        val store = firestore
        if (auth?.currentUser == null || store == null) { trySend(emptyList()); close(); return@callbackFlow }
        val registration = store.collection("devices").document(deviceId).collection("events")
            .orderBy("createdAt", com.google.firebase.firestore.Query.Direction.DESCENDING).limit(100)
            .addSnapshotListener { snapshot, error ->
                if (error != null) { firestoreReachable.value = false; trySend(emptyList()) }
                else {
                    firestoreReachable.value = true
                    trySend(snapshot?.documents.orEmpty().filter { it.getString("dataSource") == "HARDWARE" || (BuildConfig.DEBUG && it.getString("dataSource") == "SIMULATED") }.map { d ->
                        HardwareEvent(d.id, d.getTimestamp("createdAt")?.toDate()?.time, d.getString("category") ?: "SAFETY_EVENT", d.getString("message") ?: "", d.getBoolean("isAlert") == true)
                    })
                }
            }
        awaitClose { registration.remove() }
    }

    private suspend fun upsertProfile() {
        val user = auth?.currentUser ?: return
        firestore!!.collection("users").document(user.uid).set(mapOf(
            "displayName" to (user.displayName ?: user.email?.substringBefore('@').orEmpty()),
            "email" to user.email,
            "schemaVersion" to 1,
            "updatedAt" to com.google.firebase.firestore.FieldValue.serverTimestamp()
        ), com.google.firebase.firestore.SetOptions.merge()).await()
    }

    private fun requireConfigured() { check(isConfigured) { "Firebase cloud configuration is unavailable" } }
}
