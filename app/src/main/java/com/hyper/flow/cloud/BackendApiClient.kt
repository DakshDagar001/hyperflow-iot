package com.hyper.flow.cloud

import com.hyper.flow.BuildConfig
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** User-facing API operations use Firebase ID tokens; device credentials never enter this client. */
class BackendApiClient(
    private val baseUrl: String = BuildConfig.BACKEND_BASE_URL,
    private val tokenProvider: suspend (forceRefresh: Boolean) -> String?,
) {
    suspend fun deviceStatus(deviceId: String): String = request("/v1/devices/${safeDeviceId(deviceId)}/status")

    /** Returns the server response; HTTP acceptance is not a pump execution confirmation. */
    suspend fun requestPumpCommand(deviceId: String, start: Boolean, idempotencyKey: String): String {
        require(idempotencyKey.length in 8..128)
        val body = JSONObject().put("type", if (start) "PUMP_START" else "PUMP_STOP").put("parameters", JSONObject()).toString()
        return request("/v1/devices/${safeDeviceId(deviceId)}/commands", "POST", body, idempotencyKey)
    }

    suspend fun requestPumpMode(deviceId: String, mode: String, idempotencyKey: String): String {
        require(mode == "AUTO" || mode == "MANUAL")
        require(idempotencyKey.length in 8..128)
        val body = JSONObject().put("type", "SET_MODE").put("parameters", JSONObject().put("mode", mode)).toString()
        return request("/v1/devices/${safeDeviceId(deviceId)}/commands", "POST", body, idempotencyKey)
    }

    suspend fun sendUpdateConfigCommand(deviceId: String, parameters: JSONObject, idempotencyKey: String): String {
        require(idempotencyKey.length in 8..128)
        val body = JSONObject().put("type", "UPDATE_CONFIG").put("parameters", parameters).toString()
        return request("/v1/devices/${safeDeviceId(deviceId)}/commands", "POST", body, idempotencyKey)
    }

    suspend fun registerDevice(name: String, idempotencyKey: String): String {
        require(idempotencyKey.length in 8..128)
        val body = JSONObject().put("name", name.trim()).toString()
        return request("/v1/devices", "POST", body, idempotencyKey)
    }

    suspend fun rotateDeviceCredential(deviceId: String): String = request("/v1/devices/${safeDeviceId(deviceId)}/credential/rotate", "POST", "{}")
    suspend fun revokeDevice(deviceId: String): String = request("/v1/devices/${safeDeviceId(deviceId)}/revoke", "POST", "{}")
    suspend fun updateDeviceName(deviceId: String, name: String): String = request("/v1/devices/${safeDeviceId(deviceId)}/name", "PUT", JSONObject().put("name", name.trim()).toString())
    suspend fun updateDeviceConfiguration(deviceId: String, mode: String, pumpOnPct: Int, pumpOffPct: Int, maxRuntimeSeconds: Int): String {
        require(mode == "AUTO" || mode == "MANUAL")
        val body = JSONObject().put("mode", mode).put("pumpOnPct", pumpOnPct).put("pumpOffPct", pumpOffPct).put("maxRuntimeSeconds", maxRuntimeSeconds).toString()
        return request("/v1/devices/${safeDeviceId(deviceId)}/config", "PUT", body)
    }

    private suspend fun request(path: String, method: String = "GET", body: String? = null, idempotencyKey: String? = null): String {
        val base = baseUrl.trimEnd('/')
        require(base.isNotBlank()) { "Backend URL is not configured" }
        val url = URL("$base$path")
        require(url.protocol == "https" || (BuildConfig.DEBUG && url.host in setOf("10.0.2.2", "localhost"))) { "Backend requests require HTTPS" }
        return withContext(Dispatchers.IO) {
            for (attempt in 0..1) {
                val token = tokenProvider(attempt == 1) ?: error("Sign in to a cloud account first")
                val connection = url.openConnection() as HttpURLConnection
                try {
                    connection.requestMethod = method
                    connection.connectTimeout = 10_000
                    connection.readTimeout = 10_000
                    connection.setRequestProperty("Authorization", "Bearer $token")
                    connection.setRequestProperty("Accept", "application/json")
                    idempotencyKey?.let { connection.setRequestProperty("Idempotency-Key", it) }
                    if (body != null) {
                        connection.setRequestProperty("Content-Type", "application/json")
                        connection.doOutput = true
                        connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                    }
                    val code = connection.responseCode
                    if (code == HttpURLConnection.HTTP_UNAUTHORIZED && attempt == 0) continue
                    val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                    val response = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                    check(code in 200..299) { "Backend request failed with HTTP $code" }
                    return@withContext response
                } finally { connection.disconnect() }
            }
            error("Backend authentication failed")
        }
    }

    private fun safeDeviceId(value: String): String {
        require(value.matches(Regex("[A-Za-z0-9_-]{1,100}"))) { "Invalid device ID" }
        return value
    }
}
