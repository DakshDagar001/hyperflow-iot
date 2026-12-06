from __future__ import annotations

import argparse
import asyncio
import json
import random
import shlex
import time
import uuid
from dataclasses import replace

import httpx

try:
    from .command_handler import CommandHandler
    from .config import load_config
    from .device_client import DeviceClient
    from .state_machine import VirtualTank
    from .telemetry import add_event
except ImportError:  # Allows `python simulator.py start` from this folder.
    from command_handler import CommandHandler
    from config import load_config
    from device_client import DeviceClient
    from state_machine import VirtualTank
    from telemetry import add_event


HELP = """Commands: status, fill, drain, pause-flow, set-level 0..100, pump-on, pump-off,
set-mode-auto, set-mode-manual, trigger-overflow, clear-overflow,
trigger-source-low, clear-source-low, sensor-failure [timeout|disconnected|stale],
restore-sensor, disconnect, reconnect, show-telemetry, reset, help, exit"""


class Simulation:
    def __init__(self, config) -> None:
        self.config = config
        self.client = DeviceClient(config)
        self.state = VirtualTank(config.tank)
        self.commands = CommandHandler()
        self.started = time.monotonic()
        self.boot_id = uuid.uuid4().hex[:24]
        self.sequence = 0
        self.connected = True
        self.running = True
        self.last_telemetry: dict | None = None
        self.last_step = time.monotonic()
        self.last_config_poll = 0.0
        self.rng = random.Random()

    def status_text(self) -> str:
        sensor_distance = self.state.distance_for_level(self.state.level_pct) if self.state.sensor_mode == "OK" else None
        return (
            f"Virtual device {self.config.device_id} | network={'connected' if self.connected else 'DISCONNECTED'} | "
            f"level={self.state.level_pct:.1f}% distance={sensor_distance:.1f}cm" if sensor_distance is not None else
            f"Virtual device {self.config.device_id} | network={'connected' if self.connected else 'DISCONNECTED'} | level=last-known {self.state.level_pct:.1f}% distance=unavailable"
        ) + (
            f" | mode={self.state.mode} simulated relay={'ON' if self.state.relay_on else 'OFF'} "
            f"safety={self.state.safety_state} elapsed={time.monotonic() - self.started:.0f}s"
        )

    async def telemetry_loop(self) -> None:
        interval = self.config.telemetry_interval_seconds
        deadline = self.started + self.config.max_session_seconds
        while self.running and time.monotonic() < deadline:
            now = time.monotonic()
            elapsed = now - self.last_step
            before_relay = self.state.relay_on
            event = self.state.step(elapsed)
            if before_relay != self.state.relay_on and event is None:
                event = ("PUMP_STARTED" if self.state.relay_on else "PUMP_STOPPED", "Virtual simulated relay changed; no physical motor or water flow is measured")
            self.last_step = now
            if self.connected:
                payload, _ = self.state.telemetry(self.config.device_id, self.sequence, self.boot_id, int(now - self.started), rng=self.rng)
                if event:
                    add_event(payload, self.config.device_id, event[0], event[1], self.sequence)
                self.last_telemetry = payload
                try:
                    result = await self.client.submit_telemetry(payload)
                    print(f"telemetry seq={self.sequence} accepted={result.get('accepted')} source={result.get('dataSource')} level={payload.get('levelPct', 'unavailable')}%", flush=True)
                except RuntimeError as exc:
                    print(f"Telemetry error: {exc}", flush=True)
                    if "HTTP 401" in str(exc) or "HTTP 403" in str(exc):
                        self.running = False
                        return
                except httpx.RequestError:
                    print("Telemetry request timed out or lost connection; will retry with a new reading next interval", flush=True)
                self.sequence += 1
            await asyncio.sleep(max(0, interval - (time.monotonic() - now)))
        self.running = False
        print("Maximum virtual session duration reached; simulator stopped safely.", flush=True)

    async def command_loop(self) -> None:
        while self.running:
            if self.connected:
                try:
                    if time.monotonic() - self.last_config_poll >= 60:
                        config = await self.client.configuration()
                        if config.get("mode") in ("AUTO", "MANUAL"):
                            self.state.mode = config["mode"]
                        self.state.pump_on_pct = int(config.get("pumpOnPct", self.state.pump_on_pct))
                        self.state.pump_off_pct = int(config.get("pumpOffPct", self.state.pump_off_pct))
                        self.state.max_runtime_seconds = int(config.get("maxRuntimeSeconds", self.state.max_runtime_seconds))
                        self.last_config_poll = time.monotonic()
                    command = await self.client.poll_command()
                    if command:
                        command_id = str(command.get("id", ""))
                        if command_id in self.commands.processed:
                            print("Duplicate command delivery ignored.", flush=True)
                        else:
                            await self.client.acknowledge(command_id, "ACKNOWLEDGED", "Received by virtual ESP8266; safety checks pending")
                            status, result = self.commands.process(command, self.state)
                            await self.client.acknowledge(command_id, status, f"[VIRTUAL] {result}")
                            print(f"command {status.lower()}: {result}", flush=True)
                except RuntimeError as exc:
                    print(f"Command channel error: {exc}", flush=True)
                    if "HTTP 401" in str(exc) or "HTTP 403" in str(exc):
                        self.running = False
                        return
                except httpx.RequestError:
                    print("Command poll timed out; retrying next cycle.", flush=True)
            await asyncio.sleep(5)

    async def console_loop(self) -> None:
        print(self.status_text(), flush=True)
        print(HELP, flush=True)
        while self.running:
            try:
                line = await asyncio.to_thread(input, "virtual> ")
            except (EOFError, KeyboardInterrupt):
                self.running = False
                return
            words = shlex.split(line.strip().lower())
            if not words:
                continue
            op, *args = words
            try:
                if op in ("exit", "quit", "stop"):
                    self.running = False
                elif op == "help":
                    print(HELP)
                elif op == "status":
                    print(self.status_text())
                elif op == "fill":
                    self.state.filling, self.state.draining = True, False
                    print("Gradual virtual fill started.")
                elif op == "drain":
                    self.state.draining, self.state.filling = True, False
                    print("Gradual virtual drain started.")
                elif op == "pause-flow":
                    self.state.filling = self.state.draining = False
                    print("Virtual fill/drain paused.")
                elif op == "set-level" and len(args) == 1:
                    self.state.level_pct = min(100.0, max(0.0, float(args[0])))
                    print(f"Virtual water level set to {self.state.level_pct:.1f}%.")
                elif op in ("pump-on", "pump-off"):
                    ok, reason = self.state.command("PUMP_START" if op == "pump-on" else "PUMP_STOP", {})
                    print(f"Virtual command {'accepted' if ok else 'rejected'}: {reason}")
                elif op in ("set-mode-auto", "set-mode-manual"):
                    mode = "AUTO" if op.endswith("auto") else "MANUAL"
                    self.state.command("SET_MODE", {"mode": mode})
                    print(f"Virtual mode set to {mode}.")
                elif op == "trigger-overflow":
                    self.state.overflow = True
                    print("Virtual overflow float TRIPPED; next telemetry records the safety event.")
                elif op == "clear-overflow":
                    self.state.overflow = False
                    print("Virtual overflow float cleared.")
                elif op == "trigger-source-low":
                    self.state.source_low = True
                    print("Virtual source-low float TRIPPED.")
                elif op == "clear-source-low":
                    self.state.source_low = False
                    print("Virtual source-low float cleared.")
                elif op == "sensor-failure":
                    self.state.sensor_mode = args[0].upper() if args else "TIMEOUT"
                    if self.state.sensor_mode not in ("TIMEOUT", "DISCONNECTED", "STALE"):
                        raise ValueError("Use timeout, disconnected, or stale")
                    print(f"Virtual ultrasonic sensor state: {self.state.sensor_mode}.")
                elif op == "restore-sensor":
                    self.state.sensor_mode = "OK"
                    print("Virtual ultrasonic sensor restored.")
                elif op == "disconnect":
                    self.connected = False
                    print("Simulator cloud connection paused; no heartbeat is sent. The backend will mark the device stale.")
                elif op == "reconnect":
                    self.connected = True
                    print("Simulator cloud connection restored using the same virtual device identity.")
                elif op == "show-telemetry":
                    print(json.dumps(self.last_telemetry, indent=2) if self.last_telemetry else "No telemetry sent yet.")
                elif op == "reset":
                    self.state = VirtualTank(self.config.tank)
                    print("Virtual tank and safety state reset; device identity retained.")
                else:
                    print("Unknown command. Type help.")
            except (ValueError, IndexError) as exc:
                print(f"Invalid input: {exc}")

    async def run(self) -> None:
        print("Virtual ESP8266 session starting; HTTPS only; no Firebase Admin or Firestore access from Python.")
        print(f"Maximum session: {self.config.max_session_seconds}s · telemetry: {self.config.telemetry_interval_seconds}s · server lastSeenAt updates with each telemetry")
        tasks = [asyncio.create_task(self.telemetry_loop()), asyncio.create_task(self.command_loop()), asyncio.create_task(self.console_loop())]
        try:
            done, pending = await asyncio.wait(tasks, return_when=asyncio.FIRST_COMPLETED)
            self.running = False
            for task in pending:
                task.cancel()
            await asyncio.gather(*pending, return_exceptions=True)
            for task in done:
                if task.exception():
                    raise task.exception()
        finally:
            self.running = False
            self.state.relay_on = False
            await self.client.close()
            print("Virtual relay output set OFF locally; simulator stopped. No physical device was controlled.", flush=True)


async def start() -> None:
    config = load_config()
    await Simulation(config).run()


def main() -> None:
    parser = argparse.ArgumentParser(description="HyperFlow virtual ESP8266 integration simulator")
    parser.add_argument("command", choices=["start"])
    args = parser.parse_args()
    try:
        if args.command == "start":
            asyncio.run(start())
    except KeyboardInterrupt:
        print("\nStopped by Ctrl+C.")
    except ValueError as exc:
        parser.error(str(exc))


if __name__ == "__main__":
    main()
