package com.hyper.flow.ui.auth

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hyper.flow.BuildConfig
import com.hyper.flow.ui.theme.HyperFlowTheme

@Composable
fun LoginScreen(
    onLoggedIn: () -> Unit,
    onSignUp: () -> Unit,
    onEnterDemoMode: (() -> Unit)? = null,
    vm: AuthViewModel = viewModel(),
) {
    val colors = HyperFlowTheme.colors
    val rememberedEmail by vm.lastEmail.collectAsState()
    var email by rememberSaveable { mutableStateOf("") }
    var emailPrefilled by rememberSaveable { mutableStateOf(false) }
    var password by rememberSaveable { mutableStateOf("") }
    var emailError by remember { mutableStateOf<String?>(null) }
    var passwordError by remember { mutableStateOf<String?>(null) }
    val state by vm.state.collectAsState()
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current

    var showResetDialog by remember { mutableStateOf(false) }
    var resetEmail by remember { mutableStateOf("") }
    var resetError by remember { mutableStateOf<String?>(null) }
    var resetSending by remember { mutableStateOf(false) }
    var resetSuccessBanner by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(rememberedEmail) {
        if (!emailPrefilled && email.isBlank() && rememberedEmail.isNotBlank()) {
            email = rememberedEmail
            emailPrefilled = true
        }
    }

    fun submit() {
        emailError = Validators.email(email)
        passwordError = if (password.isEmpty()) "Enter your password" else null
        if (emailError == null && passwordError == null) {
            keyboard?.hide()
            focus.clearFocus()
            vm.login(email, password, onLoggedIn)
        }
    }

    AuthScaffold("Welcome back", "Sign in to monitor your tank and control your pump") {
        if (!vm.firebaseConfigured) {
            ErrorBanner("Firebase is not configured for this build. Check your project setup or use Demo Mode.")
        }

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
            modifier = Modifier.testTag("login_email_input"),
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
            imeAction = ImeAction.Done,
            onDone = ::submit,
            modifier = Modifier.testTag("login_password_input"),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            TextButton(
                enabled = !state.loading,
                onClick = {
                    resetEmail = email.trim()
                    resetError = null
                    showResetDialog = true
                },
                modifier = Modifier.testTag("login_forgot_password_button"),
            ) {
                Text("Forgot password?", color = colors.primary)
            }
        }

        ErrorBanner(state.error)

        AnimatedVisibility(visible = resetSuccessBanner != null) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = colors.success.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, colors.success.copy(alpha = 0.35f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CheckCircle,
                        contentDescription = null,
                        tint = colors.success,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = resetSuccessBanner.orEmpty(),
                        color = colors.success,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }

        PrimaryButton(
            text = "Sign in",
            loading = state.loading,
            onClick = ::submit,
            modifier = Modifier.testTag("login_submit_button"),
        )

        Spacer(Modifier.height(8.dp))
        TextButton(
            onClick = onSignUp,
            modifier = Modifier.testTag("login_signup_button"),
        ) {
            Text("New here? Create an account", color = colors.primary)
        }

        if (BuildConfig.DEBUG && onEnterDemoMode != null) {
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                HorizontalDivider(modifier = Modifier.weight(1f), color = colors.border)
                Text("or", color = colors.textMuted, style = MaterialTheme.typography.labelSmall)
                HorizontalDivider(modifier = Modifier.weight(1f), color = colors.border)
            }
            Spacer(Modifier.height(12.dp))
            OutlinedButton(
                onClick = onEnterDemoMode,
                enabled = !state.loading,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, colors.warning.copy(alpha = 0.6f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("login_demo_button"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Science,
                    contentDescription = null,
                    tint = colors.warning,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text("Try Full App in Demo Mode", color = colors.textPrimary)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Local simulation only — no hardware or external signals",
                color = colors.textMuted,
                style = MaterialTheme.typography.labelSmall,
                textAlign = TextAlign.Center,
            )
        }

        FirebaseAccountNote()
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { if (!resetSending) showResetDialog = false },
            title = { Text("Reset password") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Enter your account email and we will send you a password reset link.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textMuted,
                    )
                    HfTextField(
                        value = resetEmail,
                        onValueChange = {
                            resetEmail = it
                            resetError = null
                        },
                        label = "Email address",
                        error = resetError,
                        keyboardType = KeyboardType.Email,
                        imeAction = ImeAction.Done,
                        modifier = Modifier.testTag("reset_password_email_input"),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !resetSending,
                    onClick = {
                        val validation = Validators.email(resetEmail)
                        if (validation != null) {
                            resetError = validation
                            return@TextButton
                        }
                        resetSending = true
                        vm.resetPassword(resetEmail) { err ->
                            resetSending = false
                            if (err == null) {
                                showResetDialog = false
                                resetSuccessBanner = "Password reset link sent to ${resetEmail.trim()} if an account exists."
                            } else {
                                resetError = err
                            }
                        }
                    },
                    modifier = Modifier.testTag("reset_password_send_button"),
                ) {
                    Text(if (resetSending) "Sending…" else "Send link")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !resetSending,
                    onClick = { showResetDialog = false },
                ) {
                    Text("Cancel")
                }
            },
        )
    }
}
