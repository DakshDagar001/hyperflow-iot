package com.hyper.flow

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.hyper.flow.data.AppPrefs
import com.hyper.flow.nav.AppNav
import com.hyper.flow.ui.theme.HyperFlowTheme
import androidx.lifecycle.lifecycleScope
import com.hyper.flow.data.LegacyDatabaseCleanup
import com.hyper.flow.data.SettingsRepository
import com.hyper.flow.device.SimulatedDevice
import com.hyper.flow.BuildConfig
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        LegacyDatabaseCleanup.runOnce(applicationContext)
        val prefs = AppPrefs(applicationContext)
        lifecycleScope.launch {
            val repo = SettingsRepository(applicationContext)
            val settings = repo.config.first()
            SimulatedDevice.updateConfig(settings)
            SimulatedDevice.setDemoMode(BuildConfig.DEBUG && settings.demoMode)
            SimulatedDevice.setDeviceName(repo.deviceName.first())
            if (BuildConfig.DEBUG && settings.demoMode) SimulatedDevice.start()
        }
        setContent { HyperFlowTheme { AppNav(prefs) } }
    }
}
