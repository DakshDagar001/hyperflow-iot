package com.hyper.flow.ui.theme

import android.app.Application
import android.content.res.Configuration
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hyper.flow.R
import com.hyper.flow.data.AppPrefs
import com.hyper.flow.ui.dashboard.rememberAnimationsEnabled
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
}

class ThemeViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = AppPrefs(app)
    private val _mode = MutableStateFlow(ThemeMode.SYSTEM)
    val mode = _mode.asStateFlow()

    init {
        viewModelScope.launch {
            prefs.themeMode.collect { stored ->
                val value = runCatching { ThemeMode.valueOf(stored) }.getOrDefault(ThemeMode.SYSTEM)
                _mode.value = value
                apply(value)
            }
        }
    }

    fun set(value: ThemeMode) {
        _mode.value = value
        apply(value)
        viewModelScope.launch { prefs.setThemeMode(value.name) }
    }

    fun toggle(currentlyDark: Boolean) {
        set(if (currentlyDark) ThemeMode.LIGHT else ThemeMode.DARK)
    }

    private fun apply(value: ThemeMode) {
        val systemDark = (getApplication<Application>().resources.configuration.uiMode and
            Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        HfColors.setDark(value == ThemeMode.DARK || (value == ThemeMode.SYSTEM && systemDark))
    }
}

/**
 * Legacy-compatible color bridge synced with the active [HyperFlowColorPalette].
 * New and redesigned screens should prefer [HyperFlowTheme.colors] or [MaterialTheme.colorScheme].
 */
object HfColors {
    private var darkMode by mutableStateOf(true)
    val isDark: Boolean get() = darkMode

    private val palette: HyperFlowColorPalette
        get() = if (darkMode) DarkHyperFlowPalette else LightHyperFlowPalette

    val Background: Color get() = palette.background
    val Surface: Color get() = palette.surface
    val SurfaceElevated: Color get() = palette.surfaceElevated
    val Track: Color get() = palette.track
    val Border: Color get() = palette.border
    val Aqua: Color get() = palette.primary
    val AquaContainer: Color get() = palette.primaryContainer
    val Blue: Color get() = palette.secondary
    val Success: Color get() = palette.success
    val Warning: Color get() = palette.warning
    val Danger: Color get() = palette.danger
    val TextPrimary: Color get() = palette.textPrimary
    val TextMuted: Color get() = palette.textMuted

    internal fun setDark(value: Boolean) {
        darkMode = value
    }
}

@Immutable
object HyperFlowSpacing {
    val xs: Dp = 4.dp
    val sm: Dp = 8.dp
    val md: Dp = 12.dp
    val lg: Dp = 16.dp
    val xl: Dp = 24.dp
    val xxl: Dp = 32.dp
    val maxContentWidth: Dp = 640.dp
}

val PlusJakartaSansFamily = FontFamily(
    Font(R.font.plus_jakarta_sans, FontWeight.Normal),
    Font(R.font.plus_jakarta_sans, FontWeight.Medium),
    Font(R.font.plus_jakarta_sans, FontWeight.SemiBold),
    Font(R.font.plus_jakarta_sans, FontWeight.Bold),
)

val JetBrainsMonoFamily = FontFamily(
    Font(R.font.jetbrains_mono, FontWeight.Normal),
    Font(R.font.jetbrains_mono, FontWeight.Medium),
    Font(R.font.jetbrains_mono, FontWeight.Bold),
)

val HyperFlowTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = PlusJakartaSansFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 44.sp,
        lineHeight = 52.sp,
        letterSpacing = (-1.0).sp,
    ),
    displayMedium = TextStyle(
        fontFamily = PlusJakartaSansFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 36.sp,
        lineHeight = 42.sp,
        letterSpacing = (-0.5).sp,
    ),
    displaySmall = TextStyle(
        fontFamily = PlusJakartaSansFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 30.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.25).sp,
    ),
    headlineLarge = TextStyle(
        fontFamily = PlusJakartaSansFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.25).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = PlusJakartaSansFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = PlusJakartaSansFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = PlusJakartaSansFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = PlusJakartaSansFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = PlusJakartaSansFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = PlusJakartaSansFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = PlusJakartaSansFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = PlusJakartaSansFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 18.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = PlusJakartaSansFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = PlusJakartaSansFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.4.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = PlusJakartaSansFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.5.sp,
    ),
)

val HyperFlowShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

val LocalHyperFlowColors = staticCompositionLocalOf { DarkHyperFlowPalette }

object HyperFlowTheme {
    val colors: HyperFlowColorPalette
        @Composable
        get() = LocalHyperFlowColors.current
}

@Composable
fun HyperFlowTheme(
    themeMode: ThemeMode? = null,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val darkTheme = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> systemDark
        null -> HfColors.isDark
    }

    SideEffect {
        HfColors.setDark(darkTheme)
    }

    val target = if (darkTheme) DarkHyperFlowPalette else LightHyperFlowPalette
    val animationsEnabled = rememberAnimationsEnabled()
    val spec = if (animationsEnabled) tween<Color>(durationMillis = 260) else snap()

    val background by animateColorAsState(target.background, spec, label = "hf_bg")
    val surface by animateColorAsState(target.surface, spec, label = "hf_surface")
    val surfaceElevated by animateColorAsState(target.surfaceElevated, spec, label = "hf_surface_elev")
    val track by animateColorAsState(target.track, spec, label = "hf_track")
    val border by animateColorAsState(target.border, spec, label = "hf_border")
    val primary by animateColorAsState(target.primary, spec, label = "hf_primary")
    val primaryContainer by animateColorAsState(target.primaryContainer, spec, label = "hf_primary_cont")
    val onPrimary by animateColorAsState(target.onPrimary, spec, label = "hf_on_primary")
    val secondary by animateColorAsState(target.secondary, spec, label = "hf_secondary")
    val textPrimary by animateColorAsState(target.textPrimary, spec, label = "hf_text_primary")
    val textMuted by animateColorAsState(target.textMuted, spec, label = "hf_text_muted")
    val success by animateColorAsState(target.success, spec, label = "hf_success")
    val warning by animateColorAsState(target.warning, spec, label = "hf_warning")
    val danger by animateColorAsState(target.danger, spec, label = "hf_danger")

    val animatedPalette = HyperFlowColorPalette(
        isDark = darkTheme,
        background = background,
        surface = surface,
        surfaceElevated = surfaceElevated,
        track = track,
        border = border,
        primary = primary,
        primaryContainer = primaryContainer,
        onPrimary = onPrimary,
        secondary = secondary,
        textPrimary = textPrimary,
        textMuted = textMuted,
        success = success,
        warning = warning,
        danger = danger,
    )

    val colorScheme = if (darkTheme) {
        darkColorScheme(
            primary = primary,
            onPrimary = onPrimary,
            primaryContainer = primaryContainer,
            onPrimaryContainer = primary,
            secondary = secondary,
            onSecondary = Color.White,
            background = background,
            onBackground = textPrimary,
            surface = surface,
            onSurface = textPrimary,
            surfaceVariant = surfaceElevated,
            onSurfaceVariant = textMuted,
            outline = border,
            outlineVariant = track,
            error = danger,
            onError = Color.White,
        )
    } else {
        lightColorScheme(
            primary = primary,
            onPrimary = onPrimary,
            primaryContainer = primaryContainer,
            onPrimaryContainer = primary,
            secondary = secondary,
            onSecondary = Color.White,
            background = background,
            onBackground = textPrimary,
            surface = surface,
            onSurface = textPrimary,
            surfaceVariant = surfaceElevated,
            onSurfaceVariant = textMuted,
            outline = border,
            outlineVariant = track,
            error = danger,
            onError = Color.White,
        )
    }

    CompositionLocalProvider(LocalHyperFlowColors provides animatedPalette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = HyperFlowTypography,
            shapes = HyperFlowShapes,
            content = content,
        )
    }
}
