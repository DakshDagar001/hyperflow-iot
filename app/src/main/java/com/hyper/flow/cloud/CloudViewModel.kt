package com.hyper.flow.cloud

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class CloudViewModel(app: Application) : AndroidViewModel(app) {
    private val repository = CloudRepository(app)
    val state = repository.state.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), if (repository.isConfigured) CloudState.CONNECTING else CloudState.NOT_CONFIGURED)
    val devices = repository.listenDevices().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    fun create(email: String, password: String, onResult: (String?) -> Unit) = viewModelScope.launch {
        runCatching { repository.createAccount(email, password) }.onSuccess { onResult(null) }.onFailure { onResult(it.message ?: "Cloud account creation failed") }
    }
    fun signIn(email: String, password: String, onResult: (String?) -> Unit) = viewModelScope.launch {
        runCatching { repository.signIn(email, password) }.onSuccess { onResult(null) }.onFailure { onResult(it.message ?: "Cloud sign-in failed") }
    }
    fun signOut() = repository.signOut()
    override fun onCleared() { repository.close(); super.onCleared() }
}
