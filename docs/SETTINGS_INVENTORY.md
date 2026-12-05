# HyperFlow Settings inventory (before Phase 5 redesign)

This inventory records the controls present before the Phase 5 settings layout changes.

| Existing control | Existing behavior | Current persistence | New section | Remains visible | Behavior change |
|---|---|---|---|---|---|
| Theme: system/light/dark | Updates Material theme | DataStore `hyperflow_prefs/theme_mode` | Appearance & Accessibility | Yes | None |
| Measurement units | Converts dimensions/capacity entry and display units | DataStore `tank_settings/measurement_units` | Regional Preferences | Yes | None |
| Time format | Selects 12/24 hour display | DataStore `tank_settings/time_format` | Regional Preferences | Yes | None |
| Demo Mode | Switches simulator on/off; currently defaults on | DataStore `tank_settings/demo_mode` | Developer Options, debug only | Debug builds only | Opt-in confirmation; default off; release forced off |
| Tank name | Edits tank label | DataStore `tank_settings/tank_name` | Tank Configuration | Yes | None |
| Tank shape | Rectangular/cylindrical selector | DataStore `tank_settings/tank_shape` | Tank Configuration | Yes | None |
| Tank height, width, length, diameter | Dimensional configuration | DataStore `tank_settings/*` | Tank Configuration | Yes | None |
| Tank capacity | Optional volume estimate | DataStore `tank_settings/capacity_litres` and configured flag | Tank Configuration | Yes | None |
| Sensor mounting distance | Tank geometry input | DataStore `tank_settings/sensor_mount_cm` | Tank Configuration | Yes | None |
| Empty/full calibration | Sensor distance calibration | DataStore `tank_settings/calibration_*_cm` | Tank Configuration | Yes | None |
| Pump ON/OFF thresholds | Automatic hysteresis thresholds | DataStore `tank_settings/pump_*_pct` | Pump & Automation | Yes | Sync to selected device when configured |
| Automatic mode enabled | Pump automation preference | DataStore `tank_settings/automatic_enabled` | Pump & Automation | Yes | Sync to selected device when configured |
| Maximum pump runtime | Runtime limit in minutes | DataStore `tank_settings/max_runtime_sec` | Pump & Automation | Yes | Sync to selected device when configured |
| Low, critical-low, high warnings | Water alert thresholds | DataStore `tank_settings/*_pct` | Alerts & Notifications | Yes | Sync thresholds to selected device when configured |
| Device name | Local simulator device rename | DataStore `tank_settings/device_name` | Device Management | Yes | Renames selected cloud device through backend; debug simulator remains local |
| Device ID/type/status/firmware/last communication/sensor | Simulator status summary | In-memory simulator; paired devices via Firestore | Device Management | Yes | Show real device status and stale age; no fake default device |
| Refresh status | Refreshes local simulator state | In-memory | Device Management | Yes | Refresh cloud status |
| Disconnect / reconnect | Toggles simulator connection | In-memory | Debug Developer Options | Debug only | No simulated connection control in release |
| Add device / one-time token display | Backend registration and provisioning credential | Render backend; token only in UI session | Device Management | Yes | None |
| Select paired device | Selects active cloud device | In-memory ViewModel | Device Management | Yes | None |
| Rotate credential | Backend credential rotation | Render backend; token only in UI session | Device Management | Yes | None |
| Revoke device | Backend revocation | Render backend | Device Management | Yes | None |
| Account email / cloud connection | Separate cloud sign-in and account creation | Firebase Auth | Account | Yes | Becomes the only account system on Login/Signup |
| Notification permission | Requests Android notification permission | Android OS permission state | Alerts & Notifications | Yes | None |
| Save / reset | Saves/reset tank, pump, units, time, demo settings | DataStore | Within relevant groups | Yes | Reset does not enable demo mode |
| Logout | Previously labeled local account logout | Local session preference | Account | Yes | Signs out Firebase Auth |

## Persistence plan

- Firebase Authentication owns account identity and persistent sessions.
- Firestore/backend own paired devices, readings, events, alerts and per-device pump configuration.
- DataStore remains for local theme, accessibility, regional display preferences and device-independent form defaults.
- No replacement local database will be introduced.
- Upgrade cleanup targets only the legacy Room database named `hyperflow.db`, using Android `deleteDatabase` once. That API removes its SQLite sidecars; DataStore and cloud data are not touched.
