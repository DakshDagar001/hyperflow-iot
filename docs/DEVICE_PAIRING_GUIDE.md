# HyperFlow physical-device pairing

HyperFlow supports wireless SoftAP and USB serial provisioning. Both register through the signed-in Firebase account and use one idempotent device registration key for the setup attempt. Retrying or switching transports reuses the device identity; a retry rotates the one-time token so an earlier failed transfer cannot keep using a stale credential.

## Wireless setup

1. Sign in, open Add / Pair Real Device, select Wireless Setup, enter the home Wi-Fi name/password and measured tank calibration, then enter the per-device setup SSID/password.
2. Hold the ESP8266 D3/GPIO0 setup button for 3 seconds after normal boot. The device opens a WPA2 SoftAP for at most 10 minutes. Do not hold this boot-strap pin during reset/power-up.
3. Android 10+ requests the specific network with `WifiNetworkSpecifier`; Android shows its system approval prompt and the app keeps local HTTP bound to that Wi-Fi `Network`, preserving the phone's normal internet route. Older Android versions open Wi-Fi Settings for manual joining.
4. The local `/provision` endpoint checks the setup secret and stores the new home Wi-Fi, device ID/token, and a rotated setup secret. Existing pump/sensor safety configuration is retained. The token is never sent to Firebase Admin or logged.
5. The ESP8266 joins the home network and sends authenticated HTTPS telemetry to Render. The app waits until the device reports an accepted heartbeat and Firestore observes a fresh `lastSeenAt` before it displays Device Connected. The stale/offline cutoff is 20 seconds.
6. The app sends `/finish`; the ESP8266 closes its setup AP. The replacement WPA2 setup key is encrypted at rest by Android Keystore for later Wi-Fi changes. If the app is lost, recover by USB and rotate/revoke device credentials from the signed-in app.

Wireless security has a factory bootstrap: a new board first receives a random per-device setup password over the trusted USB serial channel. In `tools/provision_esp8266.py`, choose `WIRELESS_BOOTSTRAP`; it writes only that key, prints the unique `HyperFlow-{chipId}` SSID reported by firmware, and shows the setup password once so it can be stored on the device label. This does not need a Firebase token or home Wi-Fi yet. Then pair in the app over Wireless Setup. For a direct recovery/update, choose `FULL_USB` and provide the home Wi-Fi and device credentials. There is no shared or chip-ID-derived AP password. After pairing, the app rotates the AP key. AP entry also requires the physical button.

## Android USB serial setup

Select **USB Serial Setup**, detect the attached serial device, connect a USB OTG adapter, and approve Android's USB permission prompt. The app uses `usb-serial-for-android` drivers and attempts only devices the library recognizes (including compatible CH340/CP210x variants). USB Host support and chipset compatibility depend on the phone/adapter. If no driver is found or the user denies permission, the app reports the reason and wireless setup remains available.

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
