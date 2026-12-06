package com.hyper.flow.ui.auth

import android.app.Application
import android.util.Patterns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.hyper.flow.cloud.CloudRepository
import com.hyper.flow.data.AppPrefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class AuthUiState(
    val loading: Boolean = false,
    val error: String? = null,
    val notice: String? = null,
)

enum class PasswordStrength { EMPTY, WEAK, FAIR, STRONG }

object Validators {
    fun name(v: String): String? = if (v.trim().length < 2) "Enter your name (at least 2 characters)" else null
    fun email(v: String): String? = if (!Patterns.EMAIL_ADDRESS.matcher(v.trim()).matches()) "Enter a valid email address" else null
    fun password(v: String): String? = when {
        v.length < 8 -> "Use at least 8 characters"
        v.none { it.isLetter() } || v.none { it.isDigit() } -> "Use both letters and numbers"
        else -> null
    }

    fun confirm(password: String, confirm: String): String? =
        if (password != confirm) "Passwords don't match" else null

    fun passwordStrength(v: String): PasswordStrength = when {
        v.isEmpty() -> PasswordStrength.EMPTY
        v.length < 8 || v.none { it.isLetter() } || v.none { it.isDigit() } -> PasswordStrength.WEAK
        v.length >= 12 || v.any { !it.isLetterOrDigit() } -> PasswordStrength.STRONG
        else -> PasswordStrength.FAIR
    }
}

internal fun friendlyAuthError(error: Throwable): String = when (error) {
    is FirebaseAuthInvalidUserException -> "No account found with that email address."
    is FirebaseAuthInvalidCredentialsException -> "Incorrect email or password. Please check and try again."
    is FirebaseAuthUserCollisionException -> "An account with this email already exists. Try logging in instead."
    is FirebaseAuthWeakPasswordException -> "Password is too weak. Use at least 8 characters with letters and numbers."
    is FirebaseNetworkException -> "No internet connection. Check your network and try again."
    is FirebaseTooManyRequestsException -> "Too many attempts. Please wait a moment and try again."
    is FirebaseAuthException -> when (error.errorCode) {
        "ERROR_INVALID_EMAIL" -> "That email address does not look valid."
        "ERROR_WRONG_PASSWORD", "ERROR_INVALID_CREDENTIAL" -> "Incorrect email or password. Please try again."
        "ERROR_USER_DISABLED" -> "This account has been disabled."
        else -> error.localizedMessage ?: "Authentication failed. Please try again."
    }
    else -> error.message?.takeIf { it.isNotBlank() } ?: "Authentication is currently unavailable."
}

class AuthViewModel(app: Application) : AndroidViewModel(app) {
    private val repository = CloudRepository(app)
    private val prefs = AppPrefs(app)

    val firebaseConfigured: Boolean get() = repository.isConfigured

    val lastEmail: StateFlow<String> = prefs.lastEmail
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "")

    private val _state = MutableStateFlow(AuthUiState())
    val state: StateFlow<AuthUiState> = _state.asStateFlow()

    fun clearError() {
        if (_state.value.error != null || _state.value.notice != null) {
            _state.value = _state.value.copy(error = null, notice = null)
        }
    }

    fun login(email: String, password: String, onSuccess: () -> Unit) = runAuth(email, onSuccess) {
        repository.signIn(email.trim(), password)
    }

    fun signUp(name: String, email: String, password: String, onSuccess: () -> Unit) = runAuth(email, onSuccess) {
        repository.createAccount(name.trim(), email.trim(), password)
    }

    fun resetPassword(email: String, onResult: (String?) -> Unit) = viewModelScope.launch {
        runCatching { repository.sendPasswordReset(email.trim()) }
            .onSuccess { onResult(null) }
            .onFailure { onResult(friendlyAuthError(it)) }
    }

    private fun runAuth(email: String, onSuccess: () -> Unit, block: suspend () -> Unit) = viewModelScope.launch {
        _state.value = AuthUiState(loading = true)
        runCatching { block() }
            .onSuccess {
                prefs.setLastEmail(email.trim())
                _state.value = AuthUiState()
                onSuccess()
            }
            .onFailure {
                _state.value = AuthUiState(error = friendlyAuthError(it))
            }
    }

    fun logout(onDone: () -> Unit) {
        repository.signOut()
        onDone()
    }

    override fun onCleared() {
        repository.close()
        super.onCleared()
    }
}
