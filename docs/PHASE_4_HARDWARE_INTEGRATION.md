# Phase 4 hardware integration status

## Live backend audit

Service: `https://hyperflow-backend-rsox.onrender.com`, existing Render Web Service `hyperflow-backend`, Node Free in Singapore, connected to `DakshDagar001/hyperflow-iot` on `main`. The dashboard showed source commit `48b15aa` Live before Phase 4; after pushing Phase 4, the new safe root route became live. Root directory is `backend/`, build is `npm ci && npm run build`, start is `npm start`, and auto-deploy is enabled. The repo Blueprint health path is `/health/ready`; the Render dashboard health-check field was blank at inspection, so its control-panel value remains unverified. Post-deploy probes: `/` 200 (201 ms), `/health/live` 200 (119 ms), `/health/ready` 200 (2,568 ms). Readiness checks Firestore by reading `_health/ready`; do not expose the low-level error to clients.

## Hardware inventory observed

Only Bluetooth serial COM3/COM4 and unrelated USB devices were listed; no ESP8266 USB serial interface or matching CH340/CP210/FTDI adapter was detected. No Arduino CLI, PlatformIO, or Arduino IDE command was installed during initial inspection. This does not prove the reported parts are physically absent; they remain unconfirmed until inventoried in person.

| Item | Status | Evidence/limitation |
|---|---|---|
| ESP8266 DevKit/variant | Unconfirmed; not detected over USB | Firmware target is provisional NodeMCU v2 / ESP-12E |
| HC-SR04 | Mentioned, unconfirmed | No sensor reading/wiring verified |
| Overflow float | Mentioned, unconfirmed | Actual NO/NC type and installation unknown |
| Source-low float | Mentioned, unconfirmed | Actual NO/NC type and installation unknown |
| Relay module | Mentioned, unconfirmed | 3.3 V compatibility, polarity, DC motor rating unknown |
| 9 V pump and adapter | Mentioned, unconfirmed | Operating/stall current and supply rating unknown |
| Fuse/motor suppressor | Not confirmed | Must be selected from measured load and wiring ratings |
| Breadboard/jumpers/buck | Mentioned, unconfirmed | Not inspected |
| LEDs, buzzer, buttons | Mentioned, unconfirmed | Only optional D0 blue LED is mapped; other IO needs an expander |
| 16×2 I2C LCD | Optional, unconfirmed | Not connected by this firmware |
| INA219 current sensor | Optional, unconfirmed | No current or pump-run measurement is emitted |

## Firmware and safety design

The firmware is PlatformIO/ESP8266 Arduino, provisionally `nodemcuv2`. It performs a five-sample median for HC-SR04, timeout/invalid/stale checks, float debounce with immediate raw unsafe shutdown, local AUTO hysteresis, MANUAL command interlocks, minimum restart delay, and a configured maximum runtime. Boot output is set OFF; startup resets to AUTO and does not restore a manual ON request. Pump operation remains inhibited until provisioning, measured tank calibration, float polarity, relay polarity/3.3 V compatibility, valid fresh sensor data, and both healthy float states are present.

HTTPS uses BearSSL with a verified GTS Root R4 trust anchor and NTP time; certificate validation is not disabled. The trust anchor matches the observed `onrender.com` TLS chain and must be reviewed if Render rotates its chain. Device credentials and Wi-Fi credentials are provided over USB and stored in ESP8266 EEPROM, which is not tamper-resistant. The 9 V pump must remain disconnected until wiring and relay ratings are verified. Without current/flow hardware, relay output is not proof of motor operation.

## Cloud and app status

Backend pairing uses authenticated owner registration, one-time 256-bit device credentials (stored as SHA-256 hashes), rotation, revocation, configuration, telemetry idempotency, and queued command ACKs. Firebase Admin production connectivity is exercised by readiness. The production database is Firestore Standard in `asia-southeast1`; the owner-scoped, trusted-write-only rules in `firestore.rules` passed emulator tests and were deployed. FCM remains disabled by current service configuration. Android now has device pairing with a one-time token, credential rotation/revocation, live Firestore status, hardware-only home/pump/history/alerts screens when Demo Mode is off, and queued pump/mode commands with observed status. Local Demo Mode remains separate. Android build, unit tests, and lint pass; actual Firebase sign-in, Firestore listeners, and device pairing have not been exercised against a physical device in this environment.

## Physical verification boundary

Firmware compilation for the provisional NodeMCU v2 target is a software check only (RAM 39.4%, flash 41.1%). Native firmware tests are present but could not run because the Windows host does not have GCC/G++; no firmware upload, Wi-Fi pairing, real sensor measurement, relay operation, pump test, or full hardware-to-Android end-to-end test has been verified. Keep pump supply disconnected until a person verifies board, wiring, switches, relay input/contact ratings, fuse, suppression, and pump current. No mains is part of the design.
