package com.hyper.flow.ui.auth

import android.app.Application
import android.util.Patterns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hyper.flow.cloud.CloudRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class AuthUiState(val loading: Boolean = false, val error: String? = null, val notice: String? = null)

object Validators {
    fun name(v: String): String? = if (v.trim().length < 2) "Enter your name" else null
    fun email(v: String): String? = if (!Patterns.EMAIL_ADDRESS.matcher(v.trim()).matches()) "Enter a valid email address" else null
    fun password(v: String): String? = when {
        v.length < 8 -> "Use at least 8 characters"
        v.none { it.isLetter() } || v.none { it.isDigit() } -> "Use both letters and numbers"
        else -> null
    }
    fun confirm(password: String, confirm: String): String? = if (password != confirm) "Passwords don't match" else null
}

class AuthViewModel(app: Application) : AndroidViewModel(app) {
    private val repository = CloudRepository(app)
    val firebaseConfigured: Boolean get() = repository.isConfigured
    private val _state = MutableStateFlow(AuthUiState())
    val state: StateFlow<AuthUiState> = _state.asStateFlow()

    fun clearError() { if (_state.value.error != null) _state.value = _state.value.copy(error = null) }
    fun login(email: String, password: String, onSuccess: () -> Unit) = runAuth(onSuccess) { repository.signIn(email, password) }
    fun signUp(name: String, email: String, password: String, onSuccess: () -> Unit) = runAuth(onSuccess) { repository.createAccount(name, email, password) }
    fun resetPassword(email: String, onResult: (String?) -> Unit) = viewModelScope.launch {
        runCatching { repository.sendPasswordReset(email) }.onSuccess { onResult(null) }
            .onFailure { onResult(it.message ?: "Password reset email could not be sent") }
    }

    private fun runAuth(onSuccess: () -> Unit, block: suspend () -> Unit) = viewModelScope.launch {
        _state.value = AuthUiState(loading = true)
        runCatching { block() }.onSuccess { _state.value = AuthUiState(); onSuccess() }
            .onFailure { _state.value = AuthUiState(error = it.message ?: "Firebase Authentication is unavailable") }
    }

    fun logout(onDone: () -> Unit) { repository.signOut(); onDone() }
    override fun onCleared() { repository.close(); super.onCleared() }
}
