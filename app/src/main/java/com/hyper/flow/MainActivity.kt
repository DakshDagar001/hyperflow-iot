package com.hyper.flow

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.hyper.flow.data.AppPrefs
import com.hyper.flow.nav.AppNav
import com.hyper.flow.sync.SyncScheduler
import com.hyper.flow.ui.theme.HyperFlowTheme
import androidx.lifecycle.lifecycleScope
import com.hyper.flow.data.HyperFlowDatabase
import com.hyper.flow.data.LevelSampleEntity
import com.hyper.flow.data.DeviceEventEntity
import com.hyper.flow.data.AlertEntity
import com.hyper.flow.data.AlertsRepository
import com.hyper.flow.data.SettingsRepository
import com.hyper.flow.device.SimulatedDevice
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        SyncScheduler.schedule(applicationContext)
        val prefs = AppPrefs(applicationContext)
        SimulatedDevice.start()
        lifecycleScope.launch {
            val db = HyperFlowDatabase.get(applicationContext)
            val alertsRepository = AlertsRepository(db.alertDao())
            val settings = SettingsRepository(applicationContext).config.first()
            SimulatedDevice.updateConfig(settings)
            SimulatedDevice.setDemoMode(settings.demoMode)
            SimulatedDevice.setDeviceName(SettingsRepository(applicationContext).deviceName.first())
            var lastSample = 0L
            var seenEvent = 0L
            var lastRetention = 0L
            var previousActiveAlerts = emptySet<String>()
            while (true) {
                val s = SimulatedDevice.state.value
                val now = System.currentTimeMillis()
                if (s.simulated && s.connected && now - lastSample >= 10_000) {
                    db.historyDao().addSample(LevelSampleEntity(timestamp = now, levelPct = s.levelPct, simulated = true))
                    lastSample = now
                }
                val fresh = if (s.simulated) s.events.filter { it.timeMs > seenEvent } else emptyList()
                if (fresh.isNotEmpty()) {
                    db.historyDao().addEvents(fresh.map { DeviceEventEntity(timestamp = it.timeMs, title = it.title, code = it.code, severity = it.severity.name) })
                    fresh.forEach { event -> db.alertDao().insert(AlertEntity(
                        eventType = event.code.lowercase(), title = event.title, description = event.title,
                        timestamp = event.timeMs, severity = event.severity.name, simulated = s.simulated,
                        resolved = event.code !in setOf("LOW_WATER", "CRITICAL_LOW_WATER", "HIGH_WATER", "ERR_HIGH_LEVEL", "ERR_DRY_RUN", "ERR_SENSOR", "LINK_DOWN")
                    )) }
                    seenEvent = fresh.maxOf { it.timeMs }
                }
                if (s.simulated) {
                    val active = buildSet {
                        if (!s.connected) add("link_down")
                        if (s.overflowFloatTripped) add("err_high_level")
                        if (s.sourceTankEmpty) add("err_dry_run")
                        if (!s.sensorOk) add("err_sensor")
                        if (s.sensorOk && s.levelPct <= s.config.lowWarnPct) add("low_water")
                        if (s.sensorOk && s.levelPct <= s.config.criticalLowPct) add("critical_low_water")
                        if (s.sensorOk && s.levelPct >= s.config.highWarnPct && !s.overflowFloatTripped) add("high_water")
                    }
                    alertsRepository.markResolved((previousActiveAlerts - active).toList())
                    previousActiveAlerts = active
                }
                if (now - lastRetention >= 86_400_000L) {
                    val oneDay = now - 86_400_000L
                    db.historyDao().downsampleOldSamples(oneDay)
                    db.historyDao().deleteOldSamples(now - 30 * 86_400_000L)
                    db.historyDao().deleteOldEvents(now - 30 * 86_400_000L)
                    db.alertDao().deleteOlderThan(now - 30 * 86_400_000L)
                    lastRetention = now
                }
                delay(1_000)
            }
        }
        setContent { HyperFlowTheme { AppNav(prefs) } }
    }
}
