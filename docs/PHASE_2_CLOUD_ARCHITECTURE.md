# HyperFlow Phase 2 cloud architecture

## Status and trust boundaries

The Android app keeps Room as its local source for the existing local account, settings, simulator history and offline display. Firebase Authentication is a separate optional cloud identity; creating/signing into it does not migrate the local account or upload a password, password hash, or local simulator events. Cloud device state and trusted telemetry are server-authoritative. Firestore listeners expose server-saved device documents while the app has a signed-in cloud account. The app reports cloud configuration, sign-in and network states independently of its local simulator state.

The Fastify service is stateless and uses Firestore as its only database. User API routes verify Firebase ID tokens and check `ownerUid` on every device operation. Device routes use `X-Device-ID` plus `X-Device-Token`; the token is a high-entropy provisioned credential whose SHA-256 digest is held in the device record. No public endpoint enrolls arbitrary devices. Provisioning is an administrator operation and no physical device is enrolled yet. The ESP8266 must never receive a Firebase service account key or a user's credentials.

## Firestore schema, version 1

All server-written event timestamps use Firestore server timestamps. Incoming device timestamps are retained as `deviceTimestampMs` (UTC epoch milliseconds) for diagnostics; ordering and receipt use server timestamps.

```text
users/{uid}
  displayName, email, schemaVersion, createdAt, updatedAt
users/{uid}/preferences/{preferenceId}
users/{uid}/tokens/{sha256(token)}       # private to Admin SDK
users/{uid}/notifications/{eventId}      # deterministic event key, delivery status
devices/{deviceId}
  ownerUid, name, credentialHash, schemaVersion
devices/{deviceId}/status/latest         # actual latest sensor status
devices/{deviceId}/readings/{readingId}  # immutable; readingId de-duplicates retries
devices/{deviceId}/events/{eventId}
devices/{deviceId}/alerts/{eventId}
devices/{deviceId}/commands/{commandId}
devices/{deviceId}/idempotency/{sha256(uid + key)}
devices/{deviceId}/config/{configId}
```

Actual telemetry is tagged `dataSource: HARDWARE` by the backend. The API accepts only that value; `SIMULATED` telemetry is rejected. The simulator remains on-device and is never uploaded. Rules deny all client writes to device, telemetry, event, alert, status and command data. User profile/preferences access is limited to the signed-in user's own path; notification/token writes are server-only.

## API v1

User operations require `Authorization: Bearer <Firebase ID token>`:

| Method and path | Behavior |
| --- | --- |
| `GET /health/live` | Process liveness |
| `GET /health/ready` | Firestore readiness |
| `GET /v1/me` | Verified Firebase identity/profile |
| `GET /v1/devices` | Owned devices, with credential digests omitted |
| `GET /v1/devices/{deviceId}` | Owned device details |
| `GET /v1/devices/{deviceId}/status` | Server-authoritative latest status |
| `POST /v1/devices/{deviceId}/commands` | Validate and queue an idempotent command |
| `GET /v1/devices/{deviceId}/commands/{commandId}` | Owner-scoped command status |
| `POST /v1/me/tokens` | Associate the signed-in user's FCM token |

The Android backend client requires a configured HTTPS base URL and a current Firebase ID token, refreshing once on `401`. Its pump command call exposes the server's pending-device-confirmation response; no settings button reports execution as successful.

Device operations require both `X-Device-ID` and `X-Device-Token`:

| Method and path | Behavior |
| --- | --- |
| `POST /v1/device/telemetry` | Validate and deduplicate hardware reading/event |
| `GET /v1/device/commands/next` | Claim the next unexpired command as `SENT` |
| `POST /v1/device/commands/{commandId}/ack` | Advance the authenticated device's command lifecycle |

Command states are `QUEUED → SENT → ACKNOWLEDGED → COMPLETED`, with terminal `REJECTED`, `EXPIRED` and `FAILED` states. Queue acceptance returns `202` and `physicalExecution: PENDING_DEVICE_CONFIRMATION`; only a device acknowledgement can confirm progress. A matching idempotency key and payload reuses the original command; reusing its key with another payload returns `409`. A one-minute backend sweep expires overdue work; device polling also expires an overdue next command.

## Device protocol 1

All routes are HTTPS JSON. Send a random device ID and a high-entropy per-device token in the two device headers. Credential provisioning/rotation is administrative and is intentionally not exposed as unauthenticated pairing. Requests include a version, bounded payload, and unique event/reading ID. Telemetry example:

```json
{
  "protocolVersion": 1,
  "readingId": "boot-7f31-seq-000012",
  "timestamp": 1796472000000,
  "dataSource": "HARDWARE",
  "levelPct": 42.5,
  "pumpStatus": "OFF",
  "mode": "AUTO",
  "floatSwitch": "NORMAL",
  "ultrasonicStatus": "OK",
  "uptimeSeconds": 864,
  "wifiRssi": -61,
  "event": { "id": "boot-7f31-event-03", "category": "LOW_WATER", "message": "Low water" }
}
```

`floatSwitch` supports `NORMAL`, `TRIPPED`, `FAULT`, `UNKNOWN`; sensor status supports `OK`, `FAULT`, `MISSING`. Report events for safety, source-tank empty, pump transitions/runtime, sensor faults and connectivity recovery. Use device uptime/boot identity to make IDs unique after reboot; device timestamps are diagnostic only because clocks may be wrong. Poll commands periodically with bounded backoff and report `ACKNOWLEDGED`, followed by `COMPLETED` only after execution, or `REJECTED`/`FAILED` with a concise result. Queue expiry, HTTP timeout, cloud outage and disconnect must leave local automatic operation safe. The ESP8266 itself must enforce overflow, dry-run, sensor-failure and maximum-runtime safety; cloud control is never the safety controller.

## Notifications

Hardware event IDs become deterministic notification document IDs, preventing duplicate notification records. The backend only processes the enumerated real hardware event categories, associates FCM tokens with an authenticated user, and deletes tokens Firebase identifies as invalid. `eventId` is included in FCM data for client-side duplicate handling. Delivery is best-effort/at-least-once: FCM does not provide an atomic transaction with Firestore, so clients should deduplicate by event ID. No simulator event enters the notification path.

## Setup and deployment

See [backend README](../backend/README.md). The Firebase project and Android app registration exist. Email/password Auth provider setup and Firestore database creation/rules deployment are documented manual/CLI steps. Do not put an Admin key in Android; use Render secret environment variable `FIREBASE_SERVICE_ACCOUNT_JSON` or Render's supported service identity/ADC setup. Set `backendBaseUrl` in `~/.gradle/gradle.properties` (or `-PbackendBaseUrl=https://...`) to enable authenticated FCM token registration. No Render service is deployed from this workspace because it has no Git metadata/remote and no Render CLI/authentication.

## Tests and current limitations

Backend tests use an in-memory Store against Fastify's real route injection; they cover bearer auth, ownership, device auth, validation, command idempotency/transitions/expiry, telemetry dedupe and simulator rejection. These do not replace Firebase Emulator rule tests. No Render, production Firestore, production Auth, FCM delivery or physical-device test has been performed. No ESP8266 exists in this phase. Android cloud account/listener code is present, but real sign-in requires enabling the provider, and cloud device updates require registered hardware. Local auth/data remains functional regardless.
