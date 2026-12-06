from __future__ import annotations

import math
import random
import time
from dataclasses import dataclass, field

try:
    from .config import TankConfig
except ImportError:  # Direct `python simulator.py` invocation.
    from config import TankConfig


@dataclass
class VirtualTank:
    tank: TankConfig = field(default_factory=TankConfig)
    level_pct: float = 50.0
    mode: str = "AUTO"
    pump_on_pct: int = 25
    pump_off_pct: int = 90
    max_runtime_seconds: int = 2700
    overflow: bool = False
    source_low: bool = False
    sensor_mode: str = "OK"  # OK, TIMEOUT, DISCONNECTED, STALE
    relay_on: bool = False
    requested_on: bool = False
    runtime_seconds: float = 0.0
    max_runtime_latched: bool = False
    fill_rate_pct_per_second: float = 0.08
    drain_rate_pct_per_second: float = 0.04
    filling: bool = False
    draining: bool = False
    _last_transition: tuple[object, ...] = field(default_factory=tuple)

    def distance_for_level(self, level: float) -> float:
        clamped = min(100.0, max(0.0, level))
        return self.tank.empty_distance_cm - self.tank.water_span_cm * clamped / 100.0

    def level_for_distance(self, distance_cm: float) -> float:
        return min(100.0, max(0.0, 100.0 * (self.tank.empty_distance_cm - distance_cm) / self.tank.water_span_cm))

    @property
    def capacity_litres(self) -> float:
        return self.tank.capacity_litres

    @property
    def fault_codes(self) -> list[str]:
        faults: list[str] = []
        if self.overflow:
            faults.append("OVERFLOW_FLOAT")
        if self.source_low:
            faults.append("SOURCE_WATER_LOW")
        if self.sensor_mode != "OK":
            faults.append("ULTRASONIC_FAULT")
        if self.max_runtime_latched:
            faults.append("PUMP_RUNTIME_EXCEEDED")
        return faults

    @property
    def safety_state(self) -> str:
        return "FAULT" if self.sensor_mode != "OK" else "BLOCKED" if self.overflow or self.source_low or self.max_runtime_latched else "READY"

    def _can_run(self) -> tuple[bool, str]:
        if self.overflow:
            return False, "Overflow float is active; simulated relay remains OFF"
        if self.source_low:
            return False, "Source-low float is active; simulated relay remains OFF"
        if self.sensor_mode != "OK":
            return False, f"Ultrasonic sensor is {self.sensor_mode.lower()}; simulated relay remains OFF"
        if self.max_runtime_latched:
            return False, "Maximum run time was exceeded; simulated relay is latched OFF"
        return True, "Safety checks passed in virtual simulation"

    def command(self, kind: str, parameters: dict) -> tuple[bool, str]:
        if kind in ("PUMP_START", "PUMP_STOP"):
            self.mode = "MANUAL"
            self.requested_on = kind == "PUMP_START"
            if kind == "PUMP_STOP":
                self.relay_on = False
                self.runtime_seconds = 0.0
                return True, "Virtual simulated relay set OFF; no physical motor is connected"
            allowed, reason = self._can_run()
            self.relay_on = allowed
            if allowed:
                self.runtime_seconds = 0.0
            else:
                self.requested_on = False
            return allowed, reason
        if kind == "SET_MODE":
            mode = parameters.get("mode")
            if mode not in ("AUTO", "MANUAL"):
                return False, "Invalid mode; expected AUTO or MANUAL"
            self.mode = mode
            self.requested_on = self.relay_on if mode == "MANUAL" else False
            return True, f"Virtual device selected {mode} mode"
        if kind == "UPDATE_CONFIG":
            try:
                on = int(parameters["pumpOnPct"])
                off = int(parameters["pumpOffPct"])
                runtime = int(parameters["maxRuntimeSeconds"])
            except (KeyError, ValueError, TypeError):
                return False, "Configuration requires pumpOnPct, pumpOffPct, and maxRuntimeSeconds"
            if not (1 <= on < off <= 99 and 60 <= runtime <= 86400):
                return False, "Invalid pump thresholds or runtime limits"
            mode = parameters.get("mode", self.mode)
            if mode not in ("AUTO", "MANUAL"):
                return False, "Invalid mode; expected AUTO or MANUAL"
            self.pump_on_pct, self.pump_off_pct, self.max_runtime_seconds, self.mode = on, off, runtime, mode
            return True, "Virtual pump thresholds and runtime configuration updated"
        return False, f"Unsupported command type: {kind}"

    def step(self, elapsed: float) -> dict | None:
        dt = min(max(elapsed, 0.0), 5.0)
        if self.filling:
            self.level_pct += self.fill_rate_pct_per_second * dt
        if self.draining:
            self.level_pct -= self.drain_rate_pct_per_second * dt
        if self.mode == "AUTO" and self.sensor_mode == "OK":
            if not self.relay_on and self.level_pct <= self.pump_on_pct:
                self.requested_on = True
                self.relay_on = self._can_run()[0]
            elif self.relay_on and self.level_pct >= self.pump_off_pct:
                self.requested_on = False
                self.relay_on = False
                self.runtime_seconds = 0.0
        if self.relay_on:
            self.runtime_seconds += dt
            self.level_pct += self.fill_rate_pct_per_second * dt
            if self.runtime_seconds >= self.max_runtime_seconds:
                self.relay_on = False
                self.requested_on = False
                self.max_runtime_latched = True
        if self.overflow or self.source_low or self.sensor_mode != "OK":
            self.relay_on = False
            self.requested_on = False
        self.level_pct = min(100.0, max(0.0, self.level_pct))
        transition = (self.overflow, self.source_low, self.sensor_mode, self.relay_on, self.max_runtime_latched)
        event = None
        if transition != self._last_transition:
            if self.overflow:
                event = ("OVERFLOW_WARNING", "Overflow float activated; simulated relay forced OFF")
            elif self.source_low:
                event = ("SOURCE_TANK_EMPTY", "Source-low float activated; simulated relay forced OFF")
            elif self.sensor_mode != "OK":
                event = ("SENSOR_FAILURE", f"Virtual ultrasonic sensor {self.sensor_mode.lower()}; simulated relay forced OFF")
            elif self.max_runtime_latched:
                event = ("PUMP_RUNTIME_EXCEEDED", "Virtual maximum run time reached; simulated relay latched OFF")
            elif self._last_transition:
                event = ("SAFETY_EVENT", "Virtual safety condition cleared")
            self._last_transition = transition
        return event

    def telemetry(self, device_id: str, sequence: int, boot_id: str, uptime: int, now_ms: int | None = None, rng: random.Random | None = None) -> tuple[dict, float | None]:
        rng = rng or random.Random()
        measured_distance = None
        measured_level = None
        sensor_status = {"OK": "OK", "TIMEOUT": "FAULT", "DISCONNECTED": "MISSING", "STALE": "FAULT"}[self.sensor_mode]
        if self.sensor_mode == "OK":
            measured_distance = min(self.tank.empty_distance_cm, max(self.tank.full_distance_cm, self.distance_for_level(self.level_pct) + rng.gauss(0, 0.4)))
            measured_level = self.level_for_distance(measured_distance)
        elif self.sensor_mode == "STALE":
            sensor_status = "FAULT"
        level = measured_level if measured_level is not None else self.level_pct
        height_cm = self.tank.water_span_cm * level / 100.0
        volume = math.pi * (self.tank.diameter_cm / 2) ** 2 * height_cm / 1000.0
        payload = {
            "protocolVersion": 1,
            "readingId": f"{device_id}-{boot_id}-{sequence}",
            "bootId": boot_id,
            "sequenceNumber": sequence,
            "firmwareVersion": "virtual-esp8266/1.0.0",
            "timestamp": now_ms if now_ms is not None else int(time.time() * 1000),
            "dataSource": "SIMULATED",
            "pumpStatus": "UNKNOWN" if self.relay_on else "OFF",
            "relayOutputState": "ON" if self.relay_on else "OFF",
            "pumpRequestedState": "ON" if self.requested_on else "OFF",
            "mode": self.mode,
            "floatSwitch": "TRIPPED" if self.overflow or self.source_low else "NORMAL",
            "overflowFloatState": "TRIPPED" if self.overflow else "NORMAL",
            "sourceLowFloatState": "TRIPPED" if self.source_low else "NORMAL",
            "safetyState": self.safety_state,
            "faultCodes": self.fault_codes,
            "ultrasonicStatus": sensor_status,
            "uptimeSeconds": int(uptime),
            "wifiRssi": -52,
        }
        if measured_level is not None and measured_distance is not None:
            payload.update({"levelPct": round(measured_level, 2), "waterDistanceCm": round(measured_distance, 2), "tankVolumeLitres": round(volume, 2)})
        return payload, measured_distance
