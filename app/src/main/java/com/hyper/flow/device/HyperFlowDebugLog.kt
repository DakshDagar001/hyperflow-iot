package com.hyper.flow.device

import android.util.Log
import com.hyper.flow.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** In-memory, bounded diagnostics for debug builds. Never record provisioning payloads. */
object HyperFlowDebugLog {
    private const val TAG = "HyperFlowDiag"
    private const val MAX_LINES = 300
    private val lock = Any()
    private val formatter = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private val jsonSecret = Regex(
        """(?i)("(?:ssid|password|deviceToken|setupSecret|token|authorization|api[_-]?key)"\s*:\s*)"[^"]*""",
    )
    private val assignmentSecret = Regex(
        """(?i)(ssid|password|deviceToken|setupSecret|token|authorization|api[_-]?key)(\s*[:=]\s*)([^\s,;]+)""",
    )
    private val mutableLines = MutableStateFlow<List<String>>(emptyList())
    val lines = mutableLines.asStateFlow()

    internal fun redact(message: String): String = message
        .replace(jsonSecret, "$1\"<redacted>\"")
        .replace(assignmentSecret, "$1$2<redacted>")

    fun add(area: String, message: String) {
        if (!BuildConfig.DEBUG) return
        val safeMessage = redact(message)
        val entry = synchronized(lock) {
            "${formatter.format(Date())} [$area] $safeMessage".also { line ->
                mutableLines.value = (mutableLines.value + line).takeLast(MAX_LINES)
            }
        }
        runCatching { Log.i(TAG, entry) }
    }

    fun clear() {
        synchronized(lock) { mutableLines.value = emptyList() }
    }
}
