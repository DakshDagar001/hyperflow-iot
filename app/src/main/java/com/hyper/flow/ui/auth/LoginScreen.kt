package com.hyper.flow.ui.auth

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hyper.flow.ui.theme.HfColors

@Composable
fun LoginScreen(onLoggedIn: () -> Unit, onSignUp: () -> Unit, vm: AuthViewModel = viewModel()) {
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var emailError by remember { mutableStateOf<String?>(null) }
    var passwordError by remember { mutableStateOf<String?>(null) }
    val state by vm.state.collectAsState()
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var resetMessage by remember { mutableStateOf<String?>(null) }

    fun submit() {
        emailError = Validators.email(email)
        passwordError = if (password.isEmpty()) "Enter your password" else null
        if (emailError == null && passwordError == null) {
            keyboard?.hide(); focus.clearFocus()
            vm.login(email, password, onLoggedIn)
        }
    }

    AuthScaffold("Welcome back", "Log in to manage your tank and pump") {
        if (!vm.firebaseConfigured) Text("Firebase is not configured for this application build. Check the Firebase project configuration and try again.", color = HfColors.Danger, modifier = Modifier.padding(bottom = 12.dp))
        HfTextField(
            value = email,
            onValueChange = { email = it; emailError = null; vm.clearError() },
            label = "Email",
            error = emailError,
            keyboardType = KeyboardType.Email
        )
        Spacer(Modifier.height(8.dp))
        HfTextField(
            value = password,
            onValueChange = { password = it; passwordError = null; vm.clearError() },
            label = "Password",
            error = passwordError,
            isPassword = true,
            imeAction = ImeAction.Done,
            onDone = ::submit
        )
        Spacer(Modifier.height(12.dp))
        ErrorBanner(state.error)
        resetMessage?.let { Text(it, color = HfColors.Success, modifier = Modifier.padding(bottom = 8.dp)) }
        TextButton(enabled = !state.loading && email.isNotBlank(), onClick = {
            val error = Validators.email(email)
            if (error != null) resetMessage = error else vm.resetPassword(email) { result ->
                resetMessage = result ?: "Password reset email sent if this address has an account."
            }
        }) { Text("Forgot password?", color = HfColors.Aqua) }
        PrimaryButton("Log in", state.loading, ::submit)
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = onSignUp) {
            Text("New here? Create an account", color = HfColors.Aqua)
        }
        FirebaseAccountNote()
    }
}
