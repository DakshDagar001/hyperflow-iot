package com.hyper.flow.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontWeight
import android.app.Application
import android.content.res.Configuration
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hyper.flow.data.AppPrefs
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
}

class ThemeViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = AppPrefs(app)
    private val _mode = MutableStateFlow(ThemeMode.SYSTEM)
    val mode = _mode.asStateFlow()

    init { viewModelScope.launch { prefs.themeMode.collect { stored ->
        val value = runCatching { ThemeMode.valueOf(stored) }.getOrDefault(ThemeMode.SYSTEM)
        _mode.value = value; apply(value)
    } } }

    fun set(value: ThemeMode) {
        _mode.value = value
        apply(value)
        viewModelScope.launch { prefs.setThemeMode(value.name) }
    }

    private fun apply(value: ThemeMode) {
        val systemDark = (getApplication<Application>().resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        HfColors.setDark(value == ThemeMode.DARK || (value == ThemeMode.SYSTEM && systemDark))
    }
}

object HfColors {
    private var darkMode by mutableStateOf(true)
    val isDark: Boolean get() = darkMode

    val Background: Color get() = if (darkMode) Color(0xFF07131F) else Color(0xFFF3F6FA)
    val Surface: Color get() = if (darkMode) Color(0xFF0E2233) else Color.White
    val Track: Color get() = if (darkMode) Color(0xFF132B3E) else Color(0xFFE5EBF2)
    val Aqua: Color get() = if (darkMode) Color(0xFF22D3EE) else Color(0xFF087F9C)
    val Blue: Color get() = if (darkMode) Color(0xFF3B82F6) else Color(0xFF2868C7)
    val Success = Color(0xFF34D399)
    val Warning = Color(0xFFFBBF24)
    val Danger = Color(0xFFF87171)
    val TextPrimary: Color get() = if (darkMode) Color(0xFFE6F1FA) else Color(0xFF172B3A)
    val TextMuted: Color get() = if (darkMode) Color(0xFF8FA8BD) else Color(0xFF607487)

    internal fun setDark(value: Boolean) {
        darkMode = value
    }
}

@Composable
fun HyperFlowTheme(content: @Composable () -> Unit) {
    val colorScheme = if (HfColors.isDark) {
        darkColorScheme(
            primary = HfColors.Aqua,
            onPrimary = HfColors.Background,
            secondary = HfColors.Blue,
            background = HfColors.Background,
            onBackground = HfColors.TextPrimary,
            surface = HfColors.Surface,
            onSurface = HfColors.TextPrimary,
            error = HfColors.Danger,
        )
    } else {
        lightColorScheme(
            primary = HfColors.Aqua,
            onPrimary = Color.White,
            secondary = HfColors.Blue,
            background = HfColors.Background,
            onBackground = HfColors.TextPrimary,
            surface = HfColors.Surface,
            onSurface = HfColors.TextPrimary,
            error = HfColors.Danger,
        )
    }
    MaterialTheme(colorScheme = colorScheme, typography = HyperFlowTypography, content = content)
}

private val HyperFlowTypography = Typography().let { base ->
    val hyperFlowFont = FontFamily(
        Font(com.hyper.flow.R.font.hyperflow_roboto_regular, FontWeight.Normal),
        Font(com.hyper.flow.R.font.hyperflow_roboto_medium, FontWeight.Medium),
        Font(com.hyper.flow.R.font.hyperflow_roboto_bold, FontWeight.Bold),
    )
    base.copy(
        displayLarge = base.displayLarge.copy(fontFamily = hyperFlowFont),
        displayMedium = base.displayMedium.copy(fontFamily = hyperFlowFont),
        displaySmall = base.displaySmall.copy(fontFamily = hyperFlowFont),
        headlineLarge = base.headlineLarge.copy(fontFamily = hyperFlowFont),
        headlineMedium = base.headlineMedium.copy(fontFamily = hyperFlowFont),
        headlineSmall = base.headlineSmall.copy(fontFamily = hyperFlowFont),
        titleLarge = base.titleLarge.copy(fontFamily = hyperFlowFont),
        titleMedium = base.titleMedium.copy(fontFamily = hyperFlowFont),
        titleSmall = base.titleSmall.copy(fontFamily = hyperFlowFont),
        bodyLarge = base.bodyLarge.copy(fontFamily = hyperFlowFont),
        bodyMedium = base.bodyMedium.copy(fontFamily = hyperFlowFont),
        bodySmall = base.bodySmall.copy(fontFamily = hyperFlowFont),
        labelLarge = base.labelLarge.copy(fontFamily = hyperFlowFont),
        labelMedium = base.labelMedium.copy(fontFamily = hyperFlowFont),
        labelSmall = base.labelSmall.copy(fontFamily = hyperFlowFont),
    )
}
