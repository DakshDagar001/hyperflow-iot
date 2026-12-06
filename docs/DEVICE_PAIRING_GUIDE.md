# HyperFlow physical-device pairing

HyperFlow has three connection choices: same Wi-Fi, phone hotspot, and USB cable. Same Wi-Fi and phone-hotspot pairing scan the network the phone is already using; the app never joins another network or changes the phone's Wi-Fi. USB serial is used for first-time Wi-Fi setup and recovery. Cloud registration uses the signed-in Firebase account and an idempotent registration key.

## Wireless setup

1. For **Same Wi-Fi**, connect both phone and ESP8266 to the same router. For **Phone hotspot**, turn on the phone hotspot and connect the ESP8266 to it first.
2. Select that choice in the app. Discovery binds to the phone's Wi-Fi route (or hotspot interface) and broadcasts on that subnet, then lists ESP8266 devices with their local IP and pairing-window status. The local claim request uses that same network route.
3. Hold the board's D3/GPIO0 button for 3 seconds after normal boot. This opens the pairing endpoint for up to 2 minutes on the ESP's existing Wi-Fi connection. It does not start an access point or change either device's network. Do not hold this boot-strap pin during reset/power-up.
4. Select the detected board and pair it. The app registers it with the signed-in Firebase account and sends the device ID/token over the local network. The ESP retains its current Wi-Fi credentials, calibration, sensor settings, and safety configuration.
5. The ESP sends authenticated HTTPS telemetry to Render. The app waits for Render acceptance and a fresh Firestore heartbeat before reporting it online. The offline cutoff is 20 seconds. The pairing endpoint closes after success or timeout.

The pairing endpoint is physically enabled and uses local HTTP; use a trusted private Wi-Fi or hotspot while pairing. A new/unconfigured board has no LAN connection to discover, so connect it once over **USB cable** and enter the intended Wi-Fi credentials there. No temporary HyperFlow Wi-Fi network is created. If discovery finds no response, the debug build's **Logs** panel shows the selected phone interface, UDP sends/replies, scan cancellations, and USB/cloud stages; Wi-Fi status over USB also reports NTP and last telemetry HTTP status.

A new/unconfigured board has no current Wi-Fi to scan, so perform the initial configuration over USB cable: the Android app or Windows tool writes the intended Wi-Fi credentials, device identity, and calibration through the USB serial connection. After the ESP joins that network, future account pairing can use Same Wi-Fi or Phone hotspot discovery.

## Android USB serial setup

Select **USB cable**, connect the ESP8266 USB-UART adapter with a USB OTG cable, and approve Android's USB permission prompt. The latest HyperFlow ESP8266 firmware must already be flashed onto the board; the Android app configures Wi-Fi/device settings but does not install firmware. The app verifies the firmware's USB protocol v1 `pong` before sending any credentials, so an older firmware is rejected safely with an update instruction. See the firmware README for building/flashing the board. The app uses `usb-serial-for-android` drivers and attempts only devices the library recognizes (including compatible CH340/CP210x variants). USB Host support and chipset compatibility depend on the phone/adapter. If no driver is found or permission is denied, the app reports why.

The Android app sends the same newline-delimited JSON `action: "provision"` command at 115200 baud as the Windows utility. Firmware confirms with `Provisioning saved`; that is only a local write acknowledgement. The app still waits for the server heartbeat and Firestore update.

## Windows USB serial setup

Install the pinned helper dependency and run:

```powershell
python -m pip install -r tools/requirements-provisioning.txt
python tools/provision_esp8266.py
```

The utility prompts for COM port, home Wi-Fi, one-time device ID/token, measured float/relay safety verification, and tank calibration. It generates a cryptographically random per-device WPA2 setup password, sends it in the shared firmware protocol, and displays it once after an explicit setup acknowledgement. Store it on the device label. Credentials are hidden while entered and are not included in command arguments or serial logs.

## Firmware serial protocol

One compact UTF-8 JSON object per line, 115200 baud. The Android app and Windows tool use this same request shape:

```json
{"action":"provision","ssid":"...","password":"...","deviceId":"...","deviceToken":"...","setupSecret":"...","floatPolarityVerified":false,"relayPolarityVerified":false,"overflowSafeLevel":"LOW","sourceLowSafeLevel":"LOW","relayActiveLevel":"LOW","emptyDistanceCm":120,"fullDistanceCm":15,"tankHeightCm":100,"capacityLitres":0,"pumpOnPct":25,"pumpOffPct":90,"maxRuntimeSeconds":2700}
```

The line limit is 1800 bytes. Factory bootstrap is a separate line object such as `{"action":"factorySetup","setupSecret":"<random 32-character key>"}`; it stores only the WPA2 setup key while leaving an unprovisioned board unprovisioned. The serial success response includes the unique setup SSID but no secrets. Credentials and Wi-Fi passwords are not printed by firmware. The serial receiver accepts the current protocol over USB; opening the port may reset the ESP8266.

## Backend API and lifecycle

- `POST /v1/devices` requires a Firebase ID token and an `Idempotency-Key` header. Firestore keeps the key-to-device mapping under the owner's private registration subcollection. It stores only a SHA-256 device credential hash in the private credential document.
- Repeating the same registration key returns the existing device ID with a newly rotated one-time token. Never retry the device transfer using an older token.
- `POST /v1/devices/{deviceId}/credential/rotate` replaces the device token; `POST /v1/devices/{deviceId}/revoke` disables the device.
- `POST /v1/device/telemetry` uses `X-Device-ID` and `X-Device-Token`; Render validates the token and stores the accepted hardware reading and heartbeat.

ESP8266 EEPROM stores device and Wi-Fi secrets in plaintext; it is not a hardware secure element. Keep pump supply disconnected during setup. Wireless provisioning preserves persisted safety configuration; on a first setup, unverified switches/relay keep the pump locked. Actual Android/ESP8266 and USB adapter verification must be recorded separately from simulated or build tests.
