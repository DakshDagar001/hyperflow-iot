# HyperFlow ESP8266 firmware

## Target and verification boundary

This is a separate PlatformIO ESP8266 Arduino firmware project. `nodemcuv2` (NodeMCU v2, ESP-12E) is a **provisional compile target**, not an identified physical board. Windows inspection found no ESP8266 COM device. Confirm the physical board before upload. Version: `1.0.0`.

The code never restores a manual pump-ON command after reboot. The relay is initialized OFF, local AUTO hysteresis runs on the device, and unsafe/stale sensor readings, unverified switch/relay configuration, overflow/source switch trips, and max runtime inhibit the pump. The network layer uses bounded HTTPS timeouts and BearSSL certificate validation with the GTS Root R4 anchor matching the inspected Render `onrender.com` chain. TLS does not use `setInsecure()`. NTP must succeed before cloud requests; local sensing and safety remain active if NTP/Wi-Fi/Render/Firebase is unavailable.

## Build

Install PlatformIO Core in a Python environment, then run from this directory:

```powershell
python -m pip install platformio
pio run -e nodemcuv2
pio test -e native
```

PlatformIO pins ESP8266 platform `4.2.1`, board `nodemcuv2`, Arduino framework, and ArduinoJson `7.3.1`. Do not run `pio run -t upload` until the physical board is identified, wiring has been checked, and the pump's 9 V supply is disconnected. This project has no tracked Wi-Fi credentials, device tokens, or Firebase Admin keys.

The firmware compiled successfully in this environment with 32,308 / 81,920 bytes RAM (39.4%) and 429,611 / 1,044,464 bytes flash (41.1%). The Unity native tests are in `test/test_native`; PlatformIO native testing requires a working host GCC/G++ toolchain, which was not installed in the Windows environment used for this build.

## Wireless and USB provisioning

Pair an ESP8266 in the signed-in Android app to obtain a one-time device ID/token, then run from repo root:

```powershell
python -m pip install -r tools/requirements-provisioning.txt
python tools/provision_esp8266.py
```

The tool requests COM port, SSID, password, device ID/token, measured safe float levels, relay polarity/verification, and empty/full distances. It generates a unique random WPA2 setup password and prints it once after the firmware acknowledges the serial write. Record it on the device label. Android Wireless Setup uses that password: hold the D3/GPIO0 button for 3 seconds after normal boot; the `HyperFlow-{chipId}` WPA2 network and local status/provisioning endpoints stay available for up to ten minutes. The app rotates the setup password, firmware commits it after an accepted backend heartbeat, and `/finish` closes the AP. No Wi-Fi password or device token is printed in firmware logs.

Android USB Serial Setup sends the same newline-delimited JSON command at 115200 baud. On first USB setup the app stores the replacement AP key in Android Keystore and reads the unique AP name from the firmware acknowledgement. Supported adapters depend on Android USB Host and the chipset driver. Keep pump supply disconnected. Wireless configuration retains the existing pump and sensor safety settings; pump operation remains locked until physical wiring verification. To recover a lost board credential, rotate it in the authenticated app and use USB. EEPROM stores secrets in plaintext and is not a hardware secure element.

## Modules

- `tank_sensor.*`: HC-SR04 pulse timeout, distance range checks, five-sample median, stale/failure state, calibrated percent.
- `float_switches.*`: explicit per-switch healthy level, 500 ms debounce; raw unsafe state trips immediately. Prefer NC-to-ground fail-safe wiring.
- `safety_logic.*`: host-testable pump interlock, hysteresis, and water calibration functions.
- `pump_controller.*`: OFF startup, manual/auto output control, 30-second minimum restart, runtime stop.
- `network_manager.*`: Wi-Fi retry, NTP, BearSSL-verified HTTPS, 5-second telemetry and command polling.
- `command_handler.*`: existing command types, expiry, idempotent backend queue, safe ACK/reject result.
- `device_config.*`: EEPROM provisioning; manual mode resets to AUTO at every boot.

The GPIO map and electrical diagram are in [`docs/ESP8266_WIRING_GUIDE.md`](../../docs/ESP8266_WIRING_GUIDE.md). The relay contact only reports its control output; no verified current/flow device exists, so firmware reports `pumpStatus=UNKNOWN` when relay is active.
