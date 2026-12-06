package com.hyper.flow.ui.security

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hyper.flow.data.SafetyPinCrypto
import com.hyper.flow.data.SafetyPinViewModel
import com.hyper.flow.ui.dashboard.pressScale
import com.hyper.flow.ui.dashboard.rememberAnimationsEnabled
import com.hyper.flow.ui.theme.HyperFlowTheme
import com.hyper.flow.ui.theme.JetBrainsMonoFamily
import kotlin.math.roundToInt

/**
 * Pending protected action queued behind Safety PIN verification or first-time PIN setup.
 * Note: Emergency Pump Turn OFF should NEVER be gated by this guard.
 */
data class PendingPinAction(
    val title: String,
    val reason: String,
    val onAuthorized: () -> Unit,
)

class PinGuardState internal constructor(
    private val getPinState: () -> com.hyper.flow.data.SafetyPinState,
    private val setPending: (PendingPinAction?) -> Unit,
) {
    fun requirePin(
        title: String,
        reason: String,
        onAuthorized: () -> Unit,
    ) {
        val current = getPinState()
        if (!current.enabled) {
            onAuthorized()
            return
        }
        setPending(PendingPinAction(title = title, reason = reason, onAuthorized = onAuthorized))
    }
}

/**
 * Reusable Safety PIN gate for any screen.
 * - If Safety PIN is disabled, runs immediately.
 * - If Safety PIN is enabled and configured, prompts for 4-digit PIN verification.
 * - If Safety PIN is enabled and NOT yet configured, guides the user through setting up a 4-digit PIN first,
 *   then executes the action automatically so mishaps are prevented from the very first tap.
 */
@Composable
fun rememberPinGuard(
    pinVm: SafetyPinViewModel = viewModel(),
): PinGuardState {
    val pinState by pinVm.state.collectAsState()
    var pending by remember { mutableStateOf<PendingPinAction?>(null) }

    val controller = remember(pinVm) {
        PinGuardState(
            getPinState = { pinVm.state.value },
            setPending = { pending = it },
        )
    }

    pending?.let { action ->
        if (pinState.hasPin) {
            PinVerifyDialog(
                title = action.title,
                subtitle = action.reason,
                onDismiss = { pending = null },
                onVerify = { pin, onResult ->
                    pinVm.verifyPin(pin) { ok ->
                        onResult(ok)
                        if (ok) {
                            val callback = action.onAuthorized
                            pending = null
                            callback()
                        }
                    }
                },
            )
        } else {
            PinSetupDialog(
                title = "Set Safety PIN First",
                subtitle = "Create a 4-digit PIN to protect pump and threshold controls from accidental taps.",
                onDismiss = { pending = null },
                onPinCreated = { pin ->
                    pinVm.setupPin(pin) { ok ->
                        if (ok) {
                            val callback = action.onAuthorized
                            pending = null
                            callback()
                        }
                    }
                },
            )
        }
    }

    return controller
}

@Composable
fun PinVerifyDialog(
    title: String,
    subtitle: String,
    onDismiss: () -> Unit,
    onVerify: (pin: String, onResult: (Boolean) -> Unit) -> Unit,
) {
    var entered by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }
    var errorTrigger by remember { mutableIntStateOf(0) }
    var checking by remember { mutableStateOf(false) }

    PinDialogFrame(
        iconIsShield = false,
        title = title,
        subtitle = subtitle,
        pinLength = entered.length,
        errorText = errorText,
        errorTrigger = errorTrigger,
        onDigit = { digit ->
            if (checking || entered.length >= SafetyPinCrypto.PIN_LENGTH) return@PinDialogFrame
            errorText = null
            val next = entered + digit
            entered = next
            if (next.length == SafetyPinCrypto.PIN_LENGTH) {
                checking = true
                onVerify(next) { ok ->
                    checking = false
                    if (!ok) {
                        entered = ""
                        errorText = "Incorrect PIN. Try again."
                        errorTrigger++
                    }
                }
            }
        },
        onBackspace = {
            if (!checking && entered.isNotEmpty()) {
                entered = entered.dropLast(1)
                errorText = null
            }
        },
        onDismiss = onDismiss,
    )
}

@Composable
fun PinSetupDialog(
    title: String = "Create Safety PIN",
    subtitle: String = "Enter a 4-digit PIN to protect pump and threshold actions.",
    onDismiss: () -> Unit,
    onPinCreated: (String) -> Unit,
) {
    var step by remember { mutableIntStateOf(0) } // 0 = create, 1 = confirm
    var firstPin by remember { mutableStateOf("") }
    var currentInput by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }
    var errorTrigger by remember { mutableIntStateOf(0) }

    val activeTitle = if (step == 0) title else "Confirm Safety PIN"
    val activeSubtitle = if (step == 0) subtitle else "Re-enter the same 4-digit PIN to confirm."

    PinDialogFrame(
        iconIsShield = true,
        title = activeTitle,
        subtitle = activeSubtitle,
        pinLength = currentInput.length,
        errorText = errorText,
        errorTrigger = errorTrigger,
        secondaryActionLabel = if (step == 1) "Start over" else null,
        onSecondaryAction = {
            step = 0
            firstPin = ""
            currentInput = ""
            errorText = null
        },
        onDigit = { digit ->
            if (currentInput.length >= SafetyPinCrypto.PIN_LENGTH) return@PinDialogFrame
            errorText = null
            val next = currentInput + digit
            currentInput = next
            if (next.length == SafetyPinCrypto.PIN_LENGTH) {
                if (step == 0) {
                    firstPin = next
                    currentInput = ""
                    step = 1
                } else {
                    if (next == firstPin) {
                        onPinCreated(next)
                    } else {
                        currentInput = ""
                        errorText = "PINs did not match. Please try again."
                        errorTrigger++
                    }
                }
            }
        },
        onBackspace = {
            if (currentInput.isNotEmpty()) {
                currentInput = currentInput.dropLast(1)
                errorText = null
            }
        },
        onDismiss = onDismiss,
    )
}

@Composable
fun PinChangeDialog(
    onDismiss: () -> Unit,
    onVerifyCurrent: (pin: String, onResult: (Boolean) -> Unit) -> Unit,
    onChangeConfirmed: (currentPin: String, newPin: String, onResult: (Boolean) -> Unit) -> Unit,
) {
    var step by remember { mutableIntStateOf(0) } // 0 = verify current, 1 = new, 2 = confirm
    var verifiedCurrent by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var input by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }
    var errorTrigger by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }

    val (title, subtitle) = when (step) {
        0 -> "Enter Current PIN" to "Verify your existing 4-digit Safety PIN first."
        1 -> "New Safety PIN" to "Choose a new 4-digit PIN for pump safety."
        else -> "Confirm New PIN" to "Re-enter your new 4-digit PIN."
    }

    PinDialogFrame(
        iconIsShield = true,
        title = title,
        subtitle = subtitle,
        pinLength = input.length,
        errorText = errorText,
        errorTrigger = errorTrigger,
        onDigit = { digit ->
            if (busy || input.length >= SafetyPinCrypto.PIN_LENGTH) return@PinDialogFrame
            errorText = null
            val next = input + digit
            input = next
            if (next.length == SafetyPinCrypto.PIN_LENGTH) {
                when (step) {
                    0 -> {
                        busy = true
                        onVerifyCurrent(next) { ok ->
                            busy = false
                            if (ok) {
                                verifiedCurrent = next
                                input = ""
                                step = 1
                            } else {
                                input = ""
                                errorText = "Current PIN is incorrect."
                                errorTrigger++
                            }
                        }
                    }
                    1 -> {
                        newPin = next
                        input = ""
                        step = 2
                    }
                    else -> {
                        if (next != newPin) {
                            input = ""
                            errorText = "New PINs did not match."
                            errorTrigger++
                        } else {
                            busy = true
                            onChangeConfirmed(verifiedCurrent, next) { ok ->
                                busy = false
                                if (ok) {
                                    onDismiss()
                                } else {
                                    input = ""
                                    errorText = "Could not update PIN. Try again."
                                    errorTrigger++
                                }
                            }
                        }
                    }
                }
            }
        },
        onBackspace = {
            if (!busy && input.isNotEmpty()) {
                input = input.dropLast(1)
                errorText = null
            }
        },
        onDismiss = onDismiss,
    )
}

@Composable
private fun PinDialogFrame(
    iconIsShield: Boolean,
    title: String,
    subtitle: String,
    pinLength: Int,
    errorText: String?,
    errorTrigger: Int,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
    onDigit: (Char) -> Unit,
    onBackspace: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = HyperFlowTheme.colors
    val animationsEnabled = rememberAnimationsEnabled()
    val shakeOffset = remember { Animatable(0f) }

    LaunchedEffect(errorTrigger) {
        if (errorTrigger > 0 && animationsEnabled) {
            listOf(-14f, 14f, -10f, 10f, -5f, 0f).forEach { target ->
                shakeOffset.animateTo(target, tween(40))
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = true),
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = colors.surface,
            border = BorderStroke(1.dp, colors.border),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("safety_pin_dialog"),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp, vertical = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(colors.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (iconIsShield) Icons.Outlined.Shield else Icons.Outlined.Lock,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(24.dp),
                    )
                }

                Spacer(Modifier.height(14.dp))
                Text(
                    text = title,
                    color = colors.textPrimary,
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    color = colors.textMuted,
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                )

                Spacer(Modifier.height(20.dp))

                // 4 PIN Dots
                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.offset { IntOffset(shakeOffset.value.roundToInt(), 0) },
                ) {
                    repeat(SafetyPinCrypto.PIN_LENGTH) { idx ->
                        val filled = idx < pinLength
                        val dotColor by animateColorAsState(
                            targetValue = when {
                                errorText != null -> colors.danger
                                filled -> colors.primary
                                else -> colors.surfaceElevated
                            },
                            animationSpec = tween(if (animationsEnabled) 150 else 0),
                            label = "pin_dot_$idx",
                        )
                        val borderColor = if (errorText != null) colors.danger else if (filled) colors.primary else colors.border
                        Box(
                            modifier = Modifier
                                .size(16.dp)
                                .clip(CircleShape)
                                .background(dotColor)
                                .border(1.5.dp, borderColor, CircleShape),
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                Box(modifier = Modifier.height(20.dp), contentAlignment = Alignment.Center) {
                    if (errorText != null) {
                        Text(
                            text = errorText,
                            color = colors.danger,
                            style = MaterialTheme.typography.bodySmall,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.testTag("pin_error_text"),
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                // Numeric Keypad (3x4 grid, 56.dp circular keys for generous touch accuracy)
                val rows = listOf(
                    listOf('1', '2', '3'),
                    listOf('4', '5', '6'),
                    listOf('7', '8', '9'),
                )
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    rows.forEach { rowDigits ->
                        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                            rowDigits.forEach { d ->
                                PinDigitKey(digit = d, onClick = { onDigit(d) })
                            }
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(modifier = Modifier.size(56.dp))
                        PinDigitKey(digit = '0', onClick = { onDigit('0') })
                        Surface(
                            onClick = onBackspace,
                            shape = CircleShape,
                            color = colors.surfaceElevated.copy(alpha = 0.5f),
                            modifier = Modifier
                                .size(56.dp)
                                .testTag("pin_key_backspace"),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.Backspace,
                                    contentDescription = "Delete digit",
                                    tint = colors.textPrimary,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = if (secondaryActionLabel != null) Arrangement.SpaceBetween else Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (secondaryActionLabel != null && onSecondaryAction != null) {
                        TextButton(onClick = onSecondaryAction) {
                            Text(secondaryActionLabel, color = colors.textMuted)
                        }
                    }
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("pin_cancel_button"),
                    ) {
                        Text("Cancel", color = colors.primary)
                    }
                }
            }
        }
    }
}

@Composable
private fun PinDigitKey(
    digit: Char,
    onClick: () -> Unit,
) {
    val colors = HyperFlowTheme.colors
    val interaction = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        interactionSource = interaction,
        shape = CircleShape,
        color = colors.surfaceElevated.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, colors.border),
        modifier = Modifier
            .size(56.dp)
            .pressScale(interaction)
            .testTag("pin_key_$digit"),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = digit.toString(),
                color = colors.textPrimary,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.SemiBold,
                ),
            )
        }
    }
}
