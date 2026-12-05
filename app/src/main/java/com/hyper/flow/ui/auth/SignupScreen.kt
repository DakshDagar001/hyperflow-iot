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
fun SignupScreen(onSignedUp: () -> Unit, onBackToLogin: () -> Unit, vm: AuthViewModel = viewModel()) {
    var name by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var confirm by rememberSaveable { mutableStateOf("") }
    var nameError by remember { mutableStateOf<String?>(null) }
    var emailError by remember { mutableStateOf<String?>(null) }
    var passwordError by remember { mutableStateOf<String?>(null) }
    var confirmError by remember { mutableStateOf<String?>(null) }
    val state by vm.state.collectAsState()
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current

    fun submit() {
        nameError = Validators.name(name)
        emailError = Validators.email(email)
        passwordError = Validators.password(password)
        confirmError = Validators.confirm(password, confirm)
        if (listOf(nameError, emailError, passwordError, confirmError).all { it == null }) {
            keyboard?.hide(); focus.clearFocus()
            vm.signUp(name, email, password, onSignedUp)
        }
    }

    AuthScaffold("Create account", "Set up HyperFlow in under a minute") {
        if (!vm.firebaseConfigured) Text("Firebase is not configured for this application build. No local account can be created.", color = HfColors.Danger, modifier = Modifier.padding(bottom = 12.dp))
        HfTextField(name, { name = it; nameError = null; vm.clearError() }, "Full name", nameError)
        Spacer(Modifier.height(8.dp))
        HfTextField(
            email, { email = it; emailError = null; vm.clearError() }, "Email", emailError,
            keyboardType = KeyboardType.Email
        )
        Spacer(Modifier.height(8.dp))
        HfTextField(
            password, { password = it; passwordError = null }, "Password", passwordError,
            isPassword = true
        )
        Spacer(Modifier.height(8.dp))
        HfTextField(
            confirm, { confirm = it; confirmError = null }, "Confirm password", confirmError,
            isPassword = true, imeAction = ImeAction.Done, onDone = ::submit
        )
        Spacer(Modifier.height(12.dp))
        ErrorBanner(state.error)
        PrimaryButton("Sign up", state.loading, ::submit)
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = onBackToLogin) {
            Text("Already have an account? Log in", color = HfColors.Aqua)
        }
        FirebaseAccountNote()
    }
}
