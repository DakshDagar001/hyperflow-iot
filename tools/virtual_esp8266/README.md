# HyperFlow virtual ESP8266

This integration tool models a water tank and ESP8266 controller on Windows. It sends telemetry to the existing HTTPS Render API and receives commands from that API. It never connects to Firestore and never uses Firebase Admin credentials. The relay and water flow are simulation state only; no physical motor is connected or controlled.

## Requirements and first-time setup

From the repository root in PowerShell:

```powershell
py -3 --version
py -3 -m venv .venv
.\.venv\Scripts\Activate.ps1
py -3 -m pip install -r tools\virtual_esp8266\requirements.txt
cd backend
npm ci
npm run build
npm run virtual:device -- provision --uid <Firebase-auth-uid>
cd ..
```

Provisioning uses the local Admin key at `%USERPROFILE%\.hyperflow-secrets\firebase-admin.json` (or `FIREBASE_ADMIN_KEY_PATH`) and verifies project `hyperflow-water-2026`. Copy the UID for the account signed into the Android app from Firebase Console → Authentication → Users. `--email` is available when the Admin service account has Firebase Auth lookup permission; the current key is intentionally not granted that permission. The script creates one unique `VIRTUAL`/`SIMULATED` record plus a private hashed device credential. The raw device token is written only to `%USERPROFILE%\.hyperflow-secrets\virtual-device.json` with a Windows ACL for the current user and SYSTEM. Neither key nor token belongs in the repo. Do not copy the config into `.env`, issue trackers, or logs.

The simulator stores no Firebase Admin key and accepts no `isVirtual` option. A device's virtual classification is written only by the local Admin provisioning utility. Device credentials are SHA-256 hashed using the backend's existing `hash()` implementation.

## Start and stop

```powershell
cd tools\virtual_esp8266
..\..\.venv\Scripts\python.exe .\simulator.py start
```

The default session ends after ten minutes. `exit`, `stop`, Ctrl+C, and closing the foreground terminal stop it. Each stop sets the local simulated relay to OFF; there is no background process. Defaults are 5-second telemetry and 15-second heartbeat configuration. The existing API updates `lastSeenAt` on every accepted telemetry, so effective cloud freshness is currently 5 seconds. The app calls data stale after 20 seconds.

While running, use the interactive console:

```text
status
fill                    # gradual fill, 0.08 percentage points/second
drain                   # gradual drain, 0.04 percentage points/second
pause-flow
set-level 45
pump-on                 # local simulator control; Android command test should use the app
pump-off
set-mode-auto
set-mode-manual
trigger-overflow
clear-overflow
trigger-source-low
clear-source-low
sensor-failure timeout  # also: disconnected, stale
restore-sensor
disconnect
reconnect
show-telemetry
reset
exit
```

`disconnect` pauses cloud traffic but leaves the foreground console running. Android should retain last-known data and mark the device offline/stale; `reconnect` resumes the same ID. Telemetry retries use the same reading ID on timeout-safe retry logic; device auth and validation failures are reported by HTTP status only and stop the session for 401/403.

## Scenarios

| Scenario | Interactive commands | Expected result |
| --- | --- | --- |
| Normal operation | `status`, `fill`, `pause-flow` | Gradual, physically consistent level/distance/volume updates |
| Drain / AUTO | `set-mode-auto`, `set-level 24`, `fill` | AUTO starts simulated relay below the configured threshold; stops at the high threshold |
| Overflow | `trigger-overflow`, then request ON in Android | Local safety blocks the virtual relay; safety event is stored and visible to debug app |
| Source empty | `trigger-source-low`, then request ON in Android | Command is acknowledged `REJECTED` with a reason; relay remains OFF |
| Sensor failure | `sensor-failure timeout`, then request ON in Android | Level fields are omitted, fault is stored, ON is rejected; restore with `restore-sensor` |
| Disconnect/reconnect | `disconnect`, wait >20 seconds, `reconnect` | Android shows stale/offline, then online after telemetry resumes without duplicate device |
| Expiry | Leave simulator stopped while an Android command expires | Backend changes QUEUED commands to EXPIRED when polled; expired command is never executed |

An overflow/source/sensor rejection should be exercised using the Android command so that the actual authenticated app → Render → simulator path is covered. The local `pump-on` command is for model diagnosis only.

## Tests

```powershell
py -3 -m unittest discover -s tools\virtual_esp8266\tests -v
```

These local tests cover calibration and cylindrical volume consistency, gradual fill/drain, sensor modes, safety interlocks, maximum runtime, modes and threshold updates, deduplication, expiry, HTTPS config, authenticated headers, redacted auth failures, and retry behavior. They are not production integration tests.

See [VIRTUAL_DEVICE_PROTOCOL.md](../../docs/VIRTUAL_DEVICE_PROTOCOL.md) for exact backend requests, Firestore source labels, and Android debug/release filtering.
