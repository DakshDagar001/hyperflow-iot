"""Provision one HyperFlow ESP8266 over USB serial. Credentials are never echoed."""
from __future__ import annotations

import getpass
import json
import secrets
import sys
import time


def ask_float(label: str, low: float, high: float) -> float:
    while True:
        try:
            value = float(input(f"{label}: ").strip())
            if low < value <= high:
                return value
        except ValueError:
            pass
        print(f"Enter a number greater than {low} and at most {high}.")


def ask_secret(label: str) -> str:
    while True:
        value = getpass.getpass(f"{label}: ")
        if value:
            return value
        print("A value is required.")


def ask_choice(label: str, options: tuple[str, ...]) -> str:
    prompt = "/".join(options)
    while True:
        value = input(f"{label} ({prompt}): ").strip().upper()
        if value in options:
            return value
        print(f"Choose {prompt}.")


def main() -> int:
    try:
        import serial
        from serial.tools import list_ports
    except ImportError:
        print("pyserial is required. Install with: python -m pip install -r tools/requirements-provisioning.txt")
        return 2

    ports = list(list_ports.comports())
    if ports:
        print("Detected serial ports:")
        for item in ports:
            print(f"  {item.device} — {item.description}")
    port = input("USB serial port (for example COM5): ").strip()
    if not port:
        print("A serial port is required.")
        return 2

    mode = ask_choice("Setup method", ("WIRELESS_BOOTSTRAP", "FULL_USB"))
    if mode == "WIRELESS_BOOTSTRAP":
        setup_secret = secrets.token_urlsafe(24)
        try:
            with serial.Serial(port, 115200, timeout=0.25, write_timeout=2, exclusive=True) as connection:
                time.sleep(2.0)
                connection.reset_input_buffer()
                connection.write((json.dumps({"action": "factorySetup", "setupSecret": setup_secret}, separators=(",", ":")) + "\n").encode("utf-8"))
                connection.flush()
                deadline = time.monotonic() + 12
                while time.monotonic() < deadline:
                    line = connection.readline().decode("utf-8", errors="replace").strip()
                    if not line:
                        continue
                    print(line)
                    if "Setup bootstrap saved" in line:
                        print("Factory bootstrap complete. Record this unique WPA2 setup password on the device label; it is shown only now:")
                        print(setup_secret)
                        print("In HyperFlow choose Wireless Setup. Hold the device button for 3 seconds after normal boot.")
                        return 0
                    if "Provisioning rejected" in line or "Provisioning failed" in line:
                        return 1
                print("No confirmation received. Check the USB serial connection and try again.")
                return 1
        except Exception as exc:  # Serial exceptions can vary by platform/driver.
            print(f"USB factory setup failed: {exc}")
            return 1

    ssid = input("Wi-Fi SSID: ").strip()
    password = ask_secret("Wi-Fi password")
    device_id = input("One-time paired device ID: ").strip()
    token = ask_secret("One-time device credential")
    if not ssid or len(ssid) > 32 or len(token) < 40 or not device_id:
        print("SSID, device ID, or device credential is invalid.")
        return 2
    setup_secret = secrets.token_urlsafe(24)

    print("Float switches: use normally-closed wiring to ground where available. The safe level is the measured GPIO level while the switch is in its healthy position.")
    overflow_safe = ask_choice("Overflow switch healthy GPIO level", ("LOW", "HIGH"))
    source_safe = ask_choice("Source-low switch healthy GPIO level", ("LOW", "HIGH"))
    float_verified = ask_choice("Have you physically verified both switch types, wiring, and healthy levels?", ("YES", "NO")) == "YES"
    relay_level = ask_choice("Verified relay ON GPIO level", ("LOW", "HIGH"))
    relay_verified = ask_choice("Is the disconnected-pump relay input verified 3.3V compatible and default-OFF?", ("YES", "NO")) == "YES"
    clear_runtime_fault = ask_choice("If a max-runtime service fault is latched, has the pump/wiring been physically inspected before clearing it?", ("YES", "NO")) == "YES"
    empty = ask_float("Measured sensor-to-water distance at tank EMPTY (cm)", 3, 450)
    full = ask_float("Measured sensor-to-water distance at tank FULL (cm)", 2, 400)
    if empty - full < 3:
        print("Empty and full calibration readings must differ by at least 3 cm.")
        return 2
    tank_height = ask_float("Usable tank height (cm)", 0, 400)
    capacity_text = input("Tank capacity in litres (blank if unknown): ").strip()
    capacity = 0.0
    if capacity_text:
        try:
            capacity = float(capacity_text)
            if capacity <= 0 or capacity > 10_000_000:
                raise ValueError
        except ValueError:
            print("Capacity must be a positive number, or blank.")
            return 2
    payload = {
        "action": "provision", "ssid": ssid, "password": password,
        "deviceId": device_id, "deviceToken": token, "setupSecret": setup_secret,
        "floatPolarityVerified": float_verified,
        "overflowSafeLevel": overflow_safe, "sourceLowSafeLevel": source_safe,
        "relayPolarityVerified": relay_verified, "relayActiveLevel": relay_level,
        "clearRuntimeFault": clear_runtime_fault,
        "emptyDistanceCm": empty, "fullDistanceCm": full, "tankHeightCm": tank_height,
        "capacityLitres": capacity, "pumpOnPct": 25, "pumpOffPct": 90,
        "maxRuntimeSeconds": 2700,
    }
    if not float_verified or not relay_verified:
        print("The controller will save Wi-Fi/device setup, but pump operation stays locked until the physical safety wiring and relay are verified and it is reprovisioned.")
    if ask_choice("Keep the 9V pump supply disconnected and continue", ("YES", "NO")) != "YES":
        print("Provisioning cancelled.")
        return 1

    try:
        with serial.Serial(port, 115200, timeout=0.25, write_timeout=2, exclusive=True) as connection:
            time.sleep(2.0)  # USB serial open resets many ESP8266 boards.
            connection.reset_input_buffer()
            connection.write((json.dumps(payload, separators=(",", ":")) + "\n").encode("utf-8"))
            connection.flush()
            deadline = time.monotonic() + 12
            while time.monotonic() < deadline:
                line = connection.readline().decode("utf-8", errors="replace").strip()
                if not line:
                    continue
                print(line)
                if "Provisioning saved" in line:
                    print("Provisioning complete. The Wi-Fi password and device credential were not displayed.")
                    print("Write this unique setup network password on the device label; it is shown only now:")
                    print(setup_secret)
                    print("Press and hold the device setup button for 3 seconds after boot, then join the printed HyperFlow setup network in the app.")
                    return 0
                if "Provisioning rejected" in line or "Provisioning failed" in line:
                    return 1
            print("No confirmation received. Keep pump power disconnected and inspect the USB serial connection.")
            return 1
    except Exception as exc:  # Serial exceptions can vary by platform/driver.
        print(f"Serial provisioning failed: {exc}")
        return 1


if __name__ == "__main__":
    sys.exit(main())
