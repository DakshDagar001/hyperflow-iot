package com.hyper.flow.data

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.security.MessageDigest
import java.security.SecureRandom

/** Pure Kotlin salted SHA-256 PIN hashing & verification utilities (no plaintext PIN storage). */
object SafetyPinCrypto {
    const val PIN_LENGTH = 4
    private val random = SecureRandom()

    fun isValidPin(pin: String): Boolean =
        pin.length == PIN_LENGTH && pin.all { it in '0'..'9' }

    fun generateSalt(): String {
        val bytes = ByteArray(16)
        random.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun hashPin(pin: String, salt: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$salt:$pin".toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun verifyPin(pin: String, expectedHash: String?, salt: String?): Boolean {
        if (!isValidPin(pin) || expectedHash.isNullOrBlank() || salt.isNullOrBlank()) return false
        val actual = hashPin(pin, salt).toByteArray(Charsets.UTF_8)
        val expected = expectedHash.toByteArray(Charsets.UTF_8)
        return MessageDigest.isEqual(actual, expected)
    }
}

data class SafetyPinState(
    val hasPin: Boolean = false,
    val enabled: Boolean = true,
    val loaded: Boolean = false,
)

class SafetyPinViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = AppPrefs(app)

    val state: StateFlow<SafetyPinState> = combine(
        prefs.safetyPinHash,
        prefs.safetyPinSalt,
        prefs.safetyPinEnabled,
    ) { hash, salt, enabled ->
        SafetyPinState(
            hasPin = !hash.isNullOrBlank() && !salt.isNullOrBlank(),
            enabled = enabled,
            loaded = true,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SafetyPinState())

    fun setupPin(pin: String, onDone: (Boolean) -> Unit = {}) {
        if (!SafetyPinCrypto.isValidPin(pin)) {
            onDone(false)
            return
        }
        viewModelScope.launch {
            val salt = SafetyPinCrypto.generateSalt()
            val hash = SafetyPinCrypto.hashPin(pin, salt)
            prefs.saveSafetyPin(hash = hash, salt = salt)
            onDone(true)
        }
    }

    fun verifyPin(pin: String, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val hash = prefs.safetyPinHash.first()
            val salt = prefs.safetyPinSalt.first()
            onResult(SafetyPinCrypto.verifyPin(pin, hash, salt))
        }
    }

    fun changePin(currentPin: String, newPin: String, onResult: (Boolean) -> Unit) {
        if (!SafetyPinCrypto.isValidPin(newPin)) {
            onResult(false)
            return
        }
        viewModelScope.launch {
            val hash = prefs.safetyPinHash.first()
            val salt = prefs.safetyPinSalt.first()
            if (!SafetyPinCrypto.verifyPin(currentPin, hash, salt)) {
                onResult(false)
                return@launch
            }
            val nextSalt = SafetyPinCrypto.generateSalt()
            val nextHash = SafetyPinCrypto.hashPin(newPin, nextSalt)
            prefs.saveSafetyPin(hash = nextHash, salt = nextSalt)
            onResult(true)
        }
    }

    fun removePin(currentPin: String, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val hash = prefs.safetyPinHash.first()
            val salt = prefs.safetyPinSalt.first()
            if (!SafetyPinCrypto.verifyPin(currentPin, hash, salt)) {
                onResult(false)
                return@launch
            }
            prefs.clearSafetyPin()
            onResult(true)
        }
    }

    fun setEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefs.setSafetyPinEnabled(enabled)
        }
    }
}
