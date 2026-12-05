package com.hyper.flow.ui.auth

import android.app.Application
import android.util.Patterns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hyper.flow.data.AppPrefs
import com.hyper.flow.data.AuthRepository
import com.hyper.flow.data.AuthResult
import com.hyper.flow.data.HyperFlowDatabase
import com.hyper.flow.sync.SyncScheduler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class AuthUiState(val loading: Boolean = false, val error: String? = null)

object Validators {
    fun name(v: String): String? = if (v.trim().length < 2) "Enter your name" else null

    fun email(v: String): String? =
        if (!Patterns.EMAIL_ADDRESS.matcher(v.trim()).matches()) "Enter a valid email address" else null

    fun password(v: String): String? = when {
        v.length < 8 -> "Use at least 8 characters"
        v.none { it.isLetter() } || v.none { it.isDigit() } -> "Use both letters and numbers"
        else -> null
    }

    fun confirm(password: String, confirm: String): String? =
        if (password != confirm) "Passwords don't match" else null
}

class AuthViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = AuthRepository(HyperFlowDatabase.get(app).userDao(), AppPrefs(app))
    private val _state = MutableStateFlow(AuthUiState())
    val state: StateFlow<AuthUiState> = _state.asStateFlow()

    fun clearError() { if (_state.value.error != null) _state.value = _state.value.copy(error = null) }

    fun login(email: String, password: String, onSuccess: () -> Unit) {
        viewModelScope.launch {
            _state.value = AuthUiState(loading = true)
            when (val r = repo.login(email, password)) {
                is AuthResult.Success -> { _state.value = AuthUiState(); onSuccess() }
                is AuthResult.Error -> _state.value = AuthUiState(error = r.message)
            }
        }
    }

    fun signUp(name: String, email: String, password: String, onSuccess: () -> Unit) {
        viewModelScope.launch {
            _state.value = AuthUiState(loading = true)
            when (val r = repo.signUp(name, email, password)) {
                is AuthResult.Success -> {
                    SyncScheduler.syncNow(getApplication())
                    _state.value = AuthUiState()
                    onSuccess()
                }
                is AuthResult.Error -> _state.value = AuthUiState(error = r.message)
            }
        }
    }

    fun logout(onDone: () -> Unit) {
        viewModelScope.launch { repo.logout(); onDone() }
    }
}