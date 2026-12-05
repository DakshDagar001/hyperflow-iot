package com.hyper.flow.ui.settings

import androidx.compose.runtime.Composable
import com.hyper.flow.device.TankConfig

/** No developer simulator controls or strings are compiled into release UI. */
@Composable
fun DeveloperDemoSettings(config: TankConfig, vm: SettingsViewModel) = Unit
