"""Repeatable operator scenario recipes; run the listed console commands in order."""

SCENARIOS = {
    "normal": ["status", "fill", "status", "pause-flow"],
    "draining-auto": ["set-mode-auto", "set-level 24", "status", "fill"],
    "overflow": ["trigger-overflow", "pump-on", "status", "clear-overflow"],
    "source-low": ["trigger-source-low", "pump-on", "status", "clear-source-low"],
    "sensor-failure": ["sensor-failure timeout", "pump-on", "show-telemetry", "restore-sensor"],
    "disconnect-reconnect": ["disconnect", "status", "reconnect", "status"],
}
