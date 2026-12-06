from __future__ import annotations

import asyncio
import httpx

try:
    from .config import SimulatorConfig
except ImportError:  # Direct `python simulator.py` invocation.
    from config import SimulatorConfig


class DeviceClient:
    def __init__(self, config: SimulatorConfig, transport: httpx.AsyncBaseTransport | None = None) -> None:
        self.config = config
        self.client = httpx.AsyncClient(
            base_url=config.backend_url,
            timeout=httpx.Timeout(12.0, connect=8.0),
            headers={"X-Device-ID": config.device_id, "X-Device-Token": config.device_token, "Accept": "application/json"},
            transport=transport,
        )

    async def close(self) -> None:
        await self.client.aclose()

    async def _request(self, method: str, path: str, **kwargs) -> dict:
        for attempt in range(3):
            try:
                response = await self.client.request(method, path, **kwargs)
                break
            except (httpx.TimeoutException, httpx.ConnectError):
                if attempt == 2:
                    raise RuntimeError("Backend request timed out after retrying") from None
                await asyncio.sleep(0.15 * (attempt + 1))
        if not response.is_success:
            raise RuntimeError(f"Backend request failed with HTTP {response.status_code}")
        try:
            return response.json()
        except ValueError:
            raise RuntimeError(f"Backend returned a non-JSON response (HTTP {response.status_code})") from None

    async def submit_telemetry(self, payload: dict) -> dict:
        return await self._request("POST", "/v1/device/telemetry", json=payload)

    async def poll_command(self) -> dict | None:
        return (await self._request("GET", "/v1/device/commands/next")).get("command")

    async def acknowledge(self, command_id: str, status: str, result: str) -> dict:
        return await self._request("POST", f"/v1/device/commands/{command_id}/ack", json={"status": status, "result": result[:500]})

    async def configuration(self) -> dict:
        return (await self._request("GET", "/v1/device/config")).get("configuration", {})
