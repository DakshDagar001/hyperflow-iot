from __future__ import annotations

import uuid


def add_event(payload: dict, device_id: str, category: str, message: str, sequence: int) -> None:
    payload["event"] = {"id": f"{device_id}-event-{uuid.uuid4().hex[:16]}", "category": category, "message": message[:240]}
