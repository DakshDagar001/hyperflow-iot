from __future__ import annotations

import time


class CommandHandler:
    def __init__(self) -> None:
        self.processed: set[str] = set()

    def process(self, command: dict, state, now_ms: int | None = None) -> tuple[str, str]:
        now_ms = now_ms if now_ms is not None else int(time.time() * 1000)
        command_id = str(command.get("id", ""))
        expiry = int(command.get("expiresAt", 0))
        if not command_id or expiry <= now_ms:
            return "EXPIRED", "Command expired before virtual execution"
        if command_id in self.processed:
            return "COMPLETED", "Duplicate delivery ignored; original virtual command already processed"
        payload = command.get("payload") or {}
        result = state.command(str(payload.get("type", "")), payload.get("parameters") or {})
        self.processed.add(command_id)
        return ("COMPLETED" if result[0] else "REJECTED"), result[1]
