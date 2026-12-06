package com.hyper.flow.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

// Dark palette — Deep Marine Slate
val MarineBackground = Color(0xFF060E17)
val MarineSurface = Color(0xFF0D1B2A)
val MarineSurfaceElevated = Color(0xFF14263A)
val MarineTrack = Color(0xFF172D44)
val MarineBorder = Color(0xFF1F3954)
val MarineAqua = Color(0xFF22D3EE)
val MarineAquaContainer = Color(0xFF0C3346)
val MarineBlue = Color(0xFF3B82F6)
val MarineTextPrimary = Color(0xFFEDF5FC)
val MarineTextMuted = Color(0xFF8AA4BC)
val MarineSuccess = Color(0xFF34D399)
val MarineWarning = Color(0xFFFBBF24)
val MarineDanger = Color(0xFFF87171)

// Light palette — Clean Alabaster Ice
val IceBackground = Color(0xFFF4F7FA)
val IceSurface = Color(0xFFFFFFFF)
val IceSurfaceElevated = Color(0xFFEAF1F7)
val IceTrack = Color(0xFFE2ECF4)
val IceBorder = Color(0xFFD6E2EC)
val IceAqua = Color(0xFF0284C7)
val IceAquaContainer = Color(0xFFE0F2FE)
val IceBlue = Color(0xFF2563EB)
val IceTextPrimary = Color(0xFF0F1E2E)
val IceTextMuted = Color(0xFF566D82)
val IceSuccess = Color(0xFF059669)
val IceWarning = Color(0xFFD97706)
val IceDanger = Color(0xFFDC2626)

@Immutable
data class HyperFlowColorPalette(
    val isDark: Boolean,
    val background: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val track: Color,
    val border: Color,
    val primary: Color,
    val primaryContainer: Color,
    val onPrimary: Color,
    val secondary: Color,
    val textPrimary: Color,
    val textMuted: Color,
    val success: Color,
    val warning: Color,
    val danger: Color,
)

val DarkHyperFlowPalette = HyperFlowColorPalette(
    isDark = true,
    background = MarineBackground,
    surface = MarineSurface,
    surfaceElevated = MarineSurfaceElevated,
    track = MarineTrack,
    border = MarineBorder,
    primary = MarineAqua,
    primaryContainer = MarineAquaContainer,
    onPrimary = Color(0xFF041520),
    secondary = MarineBlue,
    textPrimary = MarineTextPrimary,
    textMuted = MarineTextMuted,
    success = MarineSuccess,
    warning = MarineWarning,
    danger = MarineDanger,
)

val LightHyperFlowPalette = HyperFlowColorPalette(
    isDark = false,
    background = IceBackground,
    surface = IceSurface,
    surfaceElevated = IceSurfaceElevated,
    track = IceTrack,
    border = IceBorder,
    primary = IceAqua,
    primaryContainer = IceAquaContainer,
    onPrimary = Color.White,
    secondary = IceBlue,
    textPrimary = IceTextPrimary,
    textMuted = IceTextMuted,
    success = IceSuccess,
    warning = IceWarning,
    danger = IceDanger,
)
