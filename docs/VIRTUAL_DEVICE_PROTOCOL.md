# HyperFlow virtual-device protocol

The simulator implements the existing device API used by ESP8266 firmware. It does not introduce a separate endpoint or connect directly to Firestore.

## Trust and data classification

An operator-only Node utility uses Firebase Admin to create `devices/{deviceId}` for an existing Firebase Auth user. It writes trusted `deviceKind: "VIRTUAL"` and `dataSource: "SIMULATED"`, and writes `SHA-256(deviceToken)` to `devices/{deviceId}/private/credentials`. The plaintext credential exists only in the protected local simulator config. Ordinary authenticated user APIs cannot set either classification field. Physical provisioning writes `deviceKind: "HARDWARE"` and `dataSource: "HARDWARE"`.

Telemetry must send `dataSource` consistent with the authenticated device record. Render compares the field with the trusted classification and rejects mismatches with HTTP 403. Firestore source labels are set by the server. Virtual safety events are stored under the virtual device and do not create user notification records or send FCM.

Android release builds hide records with `deviceKind == VIRTUAL`. Debug builds can read a virtual status only when both trusted fields match and display `Virtual Device — Simulated Hardware`. Debug history may show `SIMULATED` readings for the selected virtual device. Firestore rules continue to deny client writes to device/status/history/commands and private credentials.

## Authentication

The device API uses HTTPS and headers on every call:

```http
X-Device-ID: <provisioned device ID>
X-Device-Token: <one-time generated token>
Accept: application/json
Content-Type: application/json
```

The token is compared by hash; invalid/revoked credentials return 401. Never use the Firebase ID token as a device token.

## Telemetry

`POST https://hyperflow-backend-rsox.onrender.com/v1/device/telemetry`

Required by the current Zod contract: `protocolVersion: 1`, unique `readingId` (8–128 safe characters), current Unix `timestamp` in milliseconds, `dataSource` (`SIMULATED` for a virtual identity), `pumpStatus` (`UNKNOWN` while a simulated relay is active because no motor sensor exists; otherwise `OFF`), `mode` (`AUTO|MANUAL`), `floatSwitch` (`NORMAL|TRIPPED|FAULT|UNKNOWN`), `ultrasonicStatus` (`OK|FAULT|MISSING`), and nonnegative `uptimeSeconds`. `levelPct` and `waterDistanceCm` are required together when the sensor is `OK`. Optional existing fields include `bootId`, `sequenceNumber`, `firmwareVersion`, `tankVolumeLitres`, `relayOutputState`, `pumpRequestedState`, overflow/source float states, `safetyState`, `faultCodes`, `wifiRssi`, and one bounded event.

An accepted sample creates `devices/{id}/readings/{readingId}` (duplicate IDs are idempotent), updates `devices/{id}/status/latest`, and advances `lastSeenAt`. The document `dataSource` is `SIMULATED`. If the sensor is faulted/missing, level/distance/volume are omitted. Distance is derived from calibrated empty/full distances, level is calculated back from that same noisy distance, and cylindrical volume uses configured diameter and fill height.

## Commands

The signed-in Android user requests a command through `POST /v1/devices/{id}/commands` with Firebase Bearer authentication and an `Idempotency-Key`. Existing firmware types are:

- `PUMP_START`, `PUMP_STOP` (`parameters: {}`); these select MANUAL mode in current firmware.
- `SET_MODE` (`parameters: {"mode":"AUTO"|"MANUAL"}`).
- `UPDATE_CONFIG` (`pumpOnPct`, `pumpOffPct`, `maxRuntimeSeconds`, optional `mode`).

The virtual controller polls `GET /v1/device/commands/next`; Render authenticates the same device headers, checks expiry, and returns null or a command with `id`, `payload`, `status`, `createdAt`, and `expiresAt`. It first POSTs `{"status":"ACKNOWLEDGED","result":"..."}` to `/v1/device/commands/{commandId}/ack`, then checks the virtual safety state and POSTs `COMPLETED` or `REJECTED` plus a `[VIRTUAL]` result. It does not execute expired, unsupported, duplicate, or unsafe commands. Valid state changes appear in the next telemetry document. Backend lifecycle values are QUEUED, SENT, ACKNOWLEDGED, COMPLETED, REJECTED, EXPIRED, and FAILED.

## Configuration polling

`GET /v1/device/config` uses the same device headers and returns the authenticated device's configuration. The simulator starts with backend-compatible thresholds (AUTO, 25% ON, 90% OFF, 2700s maximum runtime); `UPDATE_CONFIG` changes its runtime values. API and firmware contracts currently do not include a separate heartbeat-only endpoint: `lastSeenAt` is refreshed when telemetry is accepted.
