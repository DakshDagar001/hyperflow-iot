from __future__ import annotations

import asyncio
import json
import tempfile
import unittest
from pathlib import Path

import httpx

from tools.virtual_esp8266.command_handler import CommandHandler
from tools.virtual_esp8266.config import load_config
from tools.virtual_esp8266.device_client import DeviceClient
from tools.virtual_esp8266.state_machine import VirtualTank


class StateMachineTests(unittest.TestCase):
    def test_calibration_geometry_and_volume_are_consistent(self):
        state = VirtualTank()
        self.assertAlmostEqual(state.distance_for_level(50), 110)
        self.assertAlmostEqual(state.level_for_distance(110), 50)
        payload, distance = state.telemetry("HF-VIRTUAL-TEST-01", 1, "boot-12345678", 5)
        self.assertAlmostEqual(payload["levelPct"], state.level_for_distance(distance), delta=0.01)
        self.assertAlmostEqual(payload["tankVolumeLitres"], state.capacity_litres * payload["levelPct"] / 100, delta=0.1)
        self.assertEqual(payload["dataSource"], "SIMULATED")
        self.assertEqual(payload["pumpStatus"], "OFF")
        state.relay_on = True
        self.assertEqual(state.telemetry("HF-VIRTUAL-TEST-01", 2, "boot-12345678", 6)[0]["pumpStatus"], "UNKNOWN")

    def test_fill_and_drain_are_gradual_and_bounded(self):
        state = VirtualTank(level_pct=50, filling=True)
        state.step(5)
        self.assertAlmostEqual(state.level_pct, 50.4)
        state.filling = False
        state.draining = True
        state.step(5)
        self.assertAlmostEqual(state.level_pct, 50.2)
        state.level_pct = 99.9
        state.filling = True
        state.step(5)
        self.assertLessEqual(state.level_pct, 100)

    def test_overflow_source_low_and_sensor_faults_block_pump(self):
        state = VirtualTank()
        for field_name, value, code in (("overflow", True, "OVERFLOW_FLOAT"), ("source_low", True, "SOURCE_WATER_LOW")):
            setattr(state, field_name, value)
            accepted, reason = state.command("PUMP_START", {})
            self.assertFalse(accepted)
            self.assertIn(code, state.fault_codes)
            self.assertIn("OFF", reason)
            setattr(state, field_name, False)
        for mode in ("TIMEOUT", "DISCONNECTED", "STALE"):
            state.sensor_mode = mode
            accepted, _ = state.command("PUMP_START", {})
            self.assertFalse(accepted)
            payload, _ = state.telemetry("virtual-1", 1, "boot-12345678", 1)
            self.assertNotIn("levelPct", payload)
        state.sensor_mode = "OK"

    def test_maximum_runtime_latches_relay_off(self):
        state = VirtualTank(max_runtime_seconds=60, relay_on=True)
        for _ in range(12):
            state.step(5)
        self.assertFalse(state.relay_on)
        self.assertTrue(state.max_runtime_latched)
        self.assertIn("PUMP_RUNTIME_EXCEEDED", state.fault_codes)
        self.assertFalse(state.command("PUMP_START", {})[0])

    def test_modes_threshold_updates_and_invalid_config(self):
        state = VirtualTank()
        self.assertEqual(state.command("SET_MODE", {"mode": "MANUAL"})[0], True)
        self.assertEqual(state.mode, "MANUAL")
        self.assertTrue(state.command("UPDATE_CONFIG", {"pumpOnPct": 20, "pumpOffPct": 85, "maxRuntimeSeconds": 600, "mode": "AUTO"})[0])
        self.assertEqual((state.pump_on_pct, state.pump_off_pct, state.max_runtime_seconds, state.mode), (20, 85, 600, "AUTO"))
        self.assertFalse(state.command("UPDATE_CONFIG", {"pumpOnPct": 90, "pumpOffPct": 20, "maxRuntimeSeconds": 30})[0])


class CommandTests(unittest.TestCase):
    def test_expiry_dedup_and_execution(self):
        handler = CommandHandler()
        state = VirtualTank()
        expired = {"id": "cmd-expired-1", "expiresAt": 1000, "payload": {"type": "PUMP_START", "parameters": {}}}
        self.assertEqual(handler.process(expired, state, 1000)[0], "EXPIRED")
        command = {"id": "cmd-live-0001", "expiresAt": 999999, "payload": {"type": "SET_MODE", "parameters": {"mode": "MANUAL"}}}
        self.assertEqual(handler.process(command, state, 1)[0], "COMPLETED")
        self.assertEqual(handler.process(command, state, 1)[0], "COMPLETED")
        self.assertEqual(state.mode, "MANUAL")


class ConfigAndHttpTests(unittest.TestCase):
    def test_config_requires_https_and_valid_intervals(self):
        with tempfile.TemporaryDirectory() as directory:
            config_file = Path(directory) / "virtual-device.json"
            base = {"backendUrl": "https://example.test", "deviceId": "virtual-1", "deviceToken": "test-token", "telemetryIntervalSeconds": 5, "heartbeatIntervalSeconds": 15, "maxSessionSeconds": 600}
            config_file.write_text(json.dumps(base), encoding="utf-8")
            self.assertEqual(load_config(config_file).tank.capacity_litres > 0, True)
            base["backendUrl"] = "http://example.test"
            config_file.write_text(json.dumps(base), encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "HTTPS"):
                load_config(config_file)

    def test_http_headers_auth_failure_and_response_validation(self):
        config = load_config_from_fixture()
        requests = []

        def handle(request):
            requests.append(request)
            return httpx.Response(401, json={"error": "Invalid device credential"})

        async def exercise():
            client = DeviceClient(config, transport=httpx.MockTransport(handle))
            try:
                with self.assertRaisesRegex(RuntimeError, "HTTP 401") as caught:
                    await client.submit_telemetry({"dataSource": "SIMULATED"})
                self.assertNotIn(config.device_token, str(caught.exception))
            finally:
                await client.close()
        asyncio.run(exercise())
        self.assertEqual(requests[0].headers["x-device-id"], config.device_id)
        self.assertEqual(requests[0].headers["x-device-token"], config.device_token)

    def test_transient_network_retry_reuses_idempotent_request(self):
        config = load_config_from_fixture()
        seen = 0

        def handle(request):
            nonlocal seen
            seen += 1
            if seen == 1:
                raise httpx.ConnectError("offline", request=request)
            return httpx.Response(202, json={"accepted": True, "dataSource": "SIMULATED"})

        async def exercise():
            client = DeviceClient(config, transport=httpx.MockTransport(handle))
            try:
                return await client.submit_telemetry({"readingId": "same-reading-id"})
            finally:
                await client.close()
        self.assertEqual(asyncio.run(exercise())["accepted"], True)
        self.assertEqual(seen, 2)


def load_config_from_fixture():
    with tempfile.TemporaryDirectory() as directory:
        file = Path(directory) / "config.json"
        file.write_text(json.dumps({"backendUrl": "https://example.test", "deviceId": "virtual-test-1", "deviceToken": "this-is-a-test-token-only", "telemetryIntervalSeconds": 5, "heartbeatIntervalSeconds": 15, "maxSessionSeconds": 600}), encoding="utf-8")
        return load_config(file)


if __name__ == "__main__":
    unittest.main()
