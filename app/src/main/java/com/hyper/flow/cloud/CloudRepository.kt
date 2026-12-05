package com.hyper.flow.cloud

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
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

enum class CloudState { NOT_CONFIGURED, SIGNED_OUT, CONNECTING, CONNECTED, OFFLINE, SYNCING, SYNC_FAILED }

internal fun resolveCloudState(configured: Boolean, online: Boolean, signedIn: Boolean, firestoreResponded: Boolean?): CloudState = when {
    !configured -> CloudState.NOT_CONFIGURED
    !signedIn -> CloudState.SIGNED_OUT
    !online -> CloudState.OFFLINE
    firestoreResponded == true -> CloudState.CONNECTED
    firestoreResponded == false -> CloudState.SYNC_FAILED
    else -> CloudState.CONNECTING
}

data class CloudDevice(val id: String, val name: String, val dataSource: String)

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

    private fun authState(): Flow<Boolean> = callbackFlow {
        val firebaseAuth = auth
        if (firebaseAuth == null) { trySend(false); close(); return@callbackFlow }
        val listener = FirebaseAuth.AuthStateListener { trySend(it.currentUser != null) }
        firebaseAuth.addAuthStateListener(listener)
        awaitClose { firebaseAuth.removeAuthStateListener(listener) }
    }

    suspend fun createAccount(email: String, password: String) {
        requireConfigured()
        auth!!.createUserWithEmailAndPassword(email.trim(), password).await()
        upsertProfile()
        registerToken()
    }

    suspend fun signIn(email: String, password: String) {
        requireConfigured()
        auth!!.signInWithEmailAndPassword(email.trim(), password).await()
        upsertProfile()
        registerToken()
    }

    suspend fun idToken(forceRefresh: Boolean = false): String? = auth?.currentUser?.getIdToken(forceRefresh)?.await()?.token

    fun signOut() { auth?.signOut() }

    suspend fun deviceStatus(deviceId: String): String = backendApi.deviceStatus(deviceId)

    suspend fun requestPumpCommand(deviceId: String, start: Boolean, idempotencyKey: String): String =
        backendApi.requestPumpCommand(deviceId, start, idempotencyKey)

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
                else { firestoreReachable.value = true; trySend(snapshot?.documents.orEmpty().map { d -> CloudDevice(d.id, d.getString("name") ?: d.id, d.getString("dataSource") ?: "HARDWARE") }) }
            }
        awaitClose { registration.remove() }
    } }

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
