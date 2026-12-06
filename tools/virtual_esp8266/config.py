from __future__ import annotations

import json
import os
from dataclasses import dataclass
from pathlib import Path


@dataclass(frozen=True)
class TankConfig:
    empty_distance_cm: float = 200.0
    full_distance_cm: float = 20.0
    diameter_cm: float = 60.0

    @property
    def water_span_cm(self) -> float:
        return self.empty_distance_cm - self.full_distance_cm

    @property
    def capacity_litres(self) -> float:
        radius = self.diameter_cm / 2
        return 3.141592653589793 * radius * radius * self.water_span_cm / 1000


@dataclass(frozen=True)
class SimulatorConfig:
    backend_url: str
    device_id: str
    device_token: str
    firmware_version: str
    telemetry_interval_seconds: int
    heartbeat_interval_seconds: int
    max_session_seconds: int
    tank: TankConfig


def config_path() -> Path:
    configured = os.environ.get("HYPERFLOW_VIRTUAL_CONFIG")
    return Path(configured).expanduser() if configured else Path.home() / ".hyperflow-secrets" / "virtual-device.json"


def load_config(path: Path | None = None) -> SimulatorConfig:
    path = path or config_path()
    try:
        raw = json.loads(path.read_text(encoding="utf-8"))
        tank_raw = raw.get("tank", {})
        config = SimulatorConfig(
            backend_url=str(raw["backendUrl"]).rstrip("/"),
            device_id=str(raw["deviceId"]),
            device_token=str(raw["deviceToken"]),
            firmware_version=str(raw.get("firmwareVersion", "virtual-esp8266/1.0.0")),
            telemetry_interval_seconds=int(raw.get("telemetryIntervalSeconds", 5)),
            heartbeat_interval_seconds=int(raw.get("heartbeatIntervalSeconds", 15)),
            max_session_seconds=int(raw.get("maxSessionSeconds", 600)),
            tank=TankConfig(
                empty_distance_cm=float(tank_raw.get("emptyDistanceCm", 200)),
                full_distance_cm=float(tank_raw.get("fullDistanceCm", 20)),
                diameter_cm=float(tank_raw.get("diameterCm", 60)),
            ),
        )
    except (OSError, ValueError, KeyError, TypeError) as exc:
        raise ValueError(f"Cannot read simulator configuration at {path}: {exc}") from None
    if not config.backend_url.startswith("https://"):
        raise ValueError("backendUrl must use HTTPS")
    if not config.device_id or not config.device_token:
        raise ValueError("deviceId and deviceToken must be provisioned")
    if not (5 <= config.telemetry_interval_seconds <= 60):
        raise ValueError("Telemetry interval must be 5–60 seconds")
    if not (15 <= config.heartbeat_interval_seconds <= 300):
        raise ValueError("Heartbeat interval must be 15–300 seconds")
    if not (60 <= config.max_session_seconds <= 3600):
        raise ValueError("Maximum session duration must be 60–3600 seconds")
    if config.tank.water_span_cm <= 0 or config.tank.diameter_cm <= 0:
        raise ValueError("Tank sensor calibration and geometry must be positive")
    return config
