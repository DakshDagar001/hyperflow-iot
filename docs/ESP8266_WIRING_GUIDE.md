# HyperFlow ESP8266 wiring guide

## Verification status

This pin map is the **audited electrically safe design for NodeMCU v2 / ESP-12E** aligned with `firmware/esp8266/include/hardware_pins.h`. Physical bench verification of relay input polarity, 5 V buck ripple under Wi-Fi load, I2C LCD address (`0x27`/`0x3F`), and final tank measurements must still be completed on your physical hardware before energizing the pump motor.

Because no physical float switches or pairing button are installed in this build (`HF_HAS_FLOAT_SWITCHES = 0`, `HF_HAS_PROVISION_BUTTON = 0`), firmware reports `floatSwitch`, `overflowFloatState`, and `sourceLowFloatState` as `"UNKNOWN"`, sets `safetyState` to `"BLOCKED"`, and inhibits pump relay activation.

## Audited NodeMCU v2 pin map

| Function | NodeMCU pin | ESP8266 GPIO | Notes |
|---|---:|---:|---|
| 16×2 LCD I2C SCL (shared I2C bus) | D1 | GPIO5 | Standard `Wire` clock; use 3.3 V↔5 V bidirectional I2C level shifter if backpack pulls up to 5 V |
| 16×2 LCD I2C SDA (shared I2C bus) | D2 | GPIO4 | Standard `Wire` data; shares bus with optional PCF8574 (`0x20`) expander |
| 5 V Relay module `IN` | D5 | GPIO14 | Kept high-Z `INPUT` until polarity verified; requires external OFF-hold pull resistor on reset |
| HC-SR04 `TRIG` | D6 | GPIO12 | 3.3 V output (HC-SR04 `VIH >= 2.0 V`) |
| HC-SR04 `ECHO` | D7 | GPIO13 | **Mandatory 5 V → 3.3 V resistive divider** (`1 kΩ + 2 kΩ` or `2.2 kΩ + 3.3 kΩ`); never connect 5 V directly |
| Blue Wi-Fi status LED | D0 | GPIO16 | 220 Ω series resistor, active-low (`3V3 -> 220 Ω -> LED -> D0`) |

### Rejected / unassigned pins (do not wire)

- **`RX` (GPIO3) and `TX` (GPIO1)**: Reserved for USB-to-Serial (`115200` baud provisioning and diagnostics). Connecting an LED to `RX` interferes with CP2102/CH340 serial frames and breaks USB setup.
- **`D3` (GPIO0)**: Boot-strap pin (must remain HIGH on boot/reset to exit flash download mode). An LED + 220 Ω resistor to `GND` drags `GPIO0` low and prevents booting.
- **`D4` (GPIO2)**: Boot-strap pin (must remain HIGH on boot/reset) and tied to the onboard ESP-12E module LED.
- **`D8` (GPIO15)**: Boot-strap pin (must remain LOW at boot via onboard pull-down); unbuffered direct buzzer loads risk brownouts, boot failures, or exceeding ESP8266's ~12 mA GPIO current limit.

### Additional I/O for Green LED, Yellow LED, and Buzzer

NodeMCU v2 provides only six boot-safe, UART-free GPIOs (`D1`, `D2`, `D5`, `D6`, `D7`, `D0`), all of which are consumed by the I2C LCD, HC-SR04, 5 V relay, and Blue status LED. To add the **Green LED**, **Yellow LED**, and **Buzzer** without touching boot-strap or UART pins, attach a **PCF8574 I2C I/O expander** (`0x20`) on the existing `D1`/`D2` I2C bus:

- `P0`: Green LED + 220 Ω resistor to `3V3` (active-low sink)
- `P1`: Yellow LED + 220 Ω resistor to `3V3` (active-low sink)
- `P2`: Buzzer driven via an NPN transistor (e.g., 2N2222 / S8050 + 1 kΩ base resistor; add flyback diode across magnetic coils)

Firmware automatically probes `0x27`/`0x3F` for the LCD and `0x20` for the expander at boot and runs cleanly with or without the expander connected.

## Signal wiring

```text
HC-SR04 VCC  ------------- regulated 5 V (5 V buck / VU)
HC-SR04 GND  ------------- common ESP8266 GND
ESP D6 / GPIO12 ---------- HC-SR04 TRIG
HC-SR04 ECHO -- 1 kΩ --+-- ESP D7 / GPIO13   (5.0 V * 2k / 3k = 3.33 V)
                        |
                       2 kΩ
                        |
                       GND

I2C Level Shifter:
  LV = 3V3, HV = 5 V (VU / buck), common GND
  LV1/LV2 <-> D2 (SDA) / D1 (SCL)
  HV1/HV2 <-> LCD Backpack SDA / SCL (+ optional PCF8574 @ 0x20)

Blue LED (active-low):
  3V3 -- 220 Ω -- LED(+) -- LED(-) -- ESP D0 / GPIO16
```

## Relay and pump power

The ESP8266 is a logic controller only; never power the 9–12 V DC submersible water pump from an ESP8266 pin, regulator, USB connector, or logic breadboard rail. Keep the pump on its own suitably rated DC supply with an inline fuse wired through the relay's **normally-open (NO)** contact and an appropriately rated flyback diode across a DC pump motor (cathode to `+`, anode to `-`). Keep motor supply wiring disconnected during initial bench flashing, USB provisioning, and sensor verification.

No current sensor or flow sensor is connected, so `relayOutputState = "ON"` means only that firmware energized the relay signal pin; `pumpStatus` remains `"UNKNOWN"` when active and `"OFF"` when off.
