package com.hyper.flow.ui.auth

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hyper.flow.ui.theme.HyperFlowTheme

@Composable
fun SignupScreen(
    onSignedUp: () -> Unit,
    onBackToLogin: () -> Unit,
    vm: AuthViewModel = viewModel(),
) {
    val colors = HyperFlowTheme.colors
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

    val strength = remember(password) { Validators.passwordStrength(password) }

    fun submit() {
        nameError = Validators.name(name)
        emailError = Validators.email(email)
        passwordError = Validators.password(password)
        confirmError = Validators.confirm(password, confirm)
        if (listOf(nameError, emailError, passwordError, confirmError).all { it == null }) {
            keyboard?.hide()
            focus.clearFocus()
            vm.signUp(name, email, password, onSignedUp)
        }
    }

    AuthScaffold("Create account", "Set up HyperFlow in under a minute") {
        if (!vm.firebaseConfigured) {
            ErrorBanner("Firebase is not configured for this build. Accounts cannot be created right now.")
        }
        HfTextField(
            value = name,
            onValueChange = {
                name = it
                nameError = null
                vm.clearError()
            },
            label = "Full name",
            error = nameError,
            modifier = Modifier.testTag("signup_name_input"),
        )
        Spacer(Modifier.height(10.dp))
        HfTextField(
            value = email,
            onValueChange = {
                email = it
                emailError = null
                vm.clearError()
            },
            label = "Email",
            error = emailError,
            keyboardType = KeyboardType.Email,
            modifier = Modifier.testTag("signup_email_input"),
        )
        Spacer(Modifier.height(10.dp))
        HfTextField(
            value = password,
            onValueChange = {
                password = it
                passwordError = null
                vm.clearError()
            },
            label = "Password",
            error = passwordError,
            isPassword = true,
            modifier = Modifier.testTag("signup_password_input"),
        )

        AnimatedVisibility(visible = password.isNotEmpty()) {
            PasswordStrengthBar(
                strength = strength,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 4.dp),
            )
        }

        Spacer(Modifier.height(10.dp))
        HfTextField(
            value = confirm,
            onValueChange = {
                confirm = it
                confirmError = null
                vm.clearError()
            },
            label = "Confirm password",
            error = confirmError,
            isPassword = true,
            imeAction = ImeAction.Done,
            onDone = ::submit,
            modifier = Modifier.testTag("signup_confirm_input"),
        )
        Spacer(Modifier.height(14.dp))
        ErrorBanner(state.error)
        PrimaryButton(
            text = "Create account",
            loading = state.loading,
            onClick = ::submit,
            modifier = Modifier.testTag("signup_submit_button"),
        )
        Spacer(Modifier.height(8.dp))
        TextButton(
            onClick = onBackToLogin,
            modifier = Modifier.testTag("signup_back_to_login_button"),
        ) {
            Text("Already have an account? Sign in", color = colors.primary)
        }
        FirebaseAccountNote()
    }
}

@Composable
private fun PasswordStrengthBar(
    strength: PasswordStrength,
    modifier: Modifier = Modifier,
) {
    val colors = HyperFlowTheme.colors
    val activeSegments = when (strength) {
        PasswordStrength.EMPTY -> 0
        PasswordStrength.WEAK -> 1
        PasswordStrength.FAIR -> 2
        PasswordStrength.STRONG -> 3
    }
    val tint by animateColorAsState(
        targetValue = when (strength) {
            PasswordStrength.EMPTY -> colors.border
            PasswordStrength.WEAK -> colors.danger
            PasswordStrength.FAIR -> colors.warning
            PasswordStrength.STRONG -> colors.success
        },
        label = "pw_strength_color",
    )
    val label = when (strength) {
        PasswordStrength.EMPTY -> ""
        PasswordStrength.WEAK -> "Weak · Use 8+ chars with letters & numbers"
        PasswordStrength.FAIR -> "Good password"
        PasswordStrength.STRONG -> "Strong password"
    }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            repeat(3) { idx ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(if (idx < activeSegments) tint else colors.track),
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(text = label, color = tint, style = MaterialTheme.typography.labelSmall)
        }
    }
}
