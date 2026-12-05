# HyperFlow physical-device pairing

## Pair a device

1. Sign in to the app's Firebase cloud account and create a device from Settings. The authenticated app calls `POST /v1/devices` with a display name.
2. The backend creates an owner-linked `devices/{deviceId}` record and a cryptographically random device token. Firestore stores only the SHA-256 hash. The response contains the token once; the app does not persist it.
3. Copy the device ID/token into the local serial provisioning utility. Keep the pump's 9 V supply disconnected. The utility asks for Wi-Fi credentials, float safe levels, relay polarity verification, and measured empty/full calibration. Secrets are entered through hidden prompts and sent only over USB serial.
4. The ESP8266 stores its configuration in EEPROM and connects to the existing HTTPS API. Possession of the physical board can expose those secrets; ESP8266 flash is not a hardware secure element.
5. The app listens to the owner-authorized Firestore device list and per-device status. A device is considered online only while an accepted hardware telemetry/heartbeat has arrived within 20 seconds.

Save the token before leaving the one-time result. Never put it in Git, a screenshot, an issue, a command-line argument, or serial logs. If it is lost, rotate it and provision the new token over USB. Rotation immediately invalidates the old token. Revoke a lost or retired device from Settings; the backend then rejects its telemetry, polling, and acknowledgements.

## API contract

- `POST /v1/devices` — Firebase ID token; JSON `{ "name": "..." }`; returns device ID plus one-time token.
- `POST /v1/devices/{deviceId}/credential/rotate` — Firebase ID token; replaces the token and returns the new token once.
- `POST /v1/devices/{deviceId}/revoke` — Firebase ID token; revokes device access.
- `POST /v1/device/telemetry` — `X-Device-ID`, `X-Device-Token`; authenticated hardware telemetry. The backend assigns `dataSource=HARDWARE`.
- `GET /v1/device/config` and `GET /v1/device/commands/next` — device headers; configuration and queued commands.
- `POST /v1/device/commands/{commandId}/ack` — device headers; records `ACKNOWLEDGED`, `COMPLETED`, `REJECTED`, or `FAILED`.

The firmware only executes unexpired commands. A command is not shown as physically complete merely because Render accepted it. On pump start, the physical report is relay output only because this system has no verified current or flow sensor.

## Windows provisioning

Install Python and the pinned helper dependency with `python -m pip install -r tools/requirements-provisioning.txt`, then run `python tools/provision_esp8266.py`. It prompts for the serial port, Wi-Fi, one-time device ID/token, switch healthy GPIO levels, relay active level, and measured tank calibration. It does not accept credential values as shell arguments or echo them. Do not leave an open serial monitor connected at the same time.

EEPROM content is plaintext at rest and can be extracted by someone with physical access. Revoke/rotate credentials after board loss, service, or replacement. Use a dedicated Wi-Fi network and a unique Firebase device credential per controller.
