# HyperFlow ESP8266 wiring guide

## Verification status

No ESP8266 serial device or pump/sensor hardware was present in the inspected Windows USB/COM inventory. The map below is a **provisional design for a NodeMCU v2 / ESP-12E**, not a verified wiring of an actual board. Confirm the module silkscreen, voltage levels, relay input polarity, contact rating, pump current, switch contacts, and tank calibration before wiring. The ESP8266 firmware stays interlocked until float and relay configuration is marked verified during provisioning.

## Provisional pin map

| Function | NodeMCU pin | ESP8266 GPIO | Notes |
|---|---:|---:|---|
| HC-SR04 trigger | D1 | GPIO5 | 3.3 V output |
| HC-SR04 echo | D2 | GPIO4 | Divider is mandatory; never connect 5 V Echo directly |
| Relay input | D5 | GPIO14 | Requires verified 3.3 V input compatibility and inactive polarity |
| Overflow float | D6 | GPIO12 | Internal pull-up; normally-closed to ground is preferred |
| Source-low float | D7 | GPIO13 | Internal pull-up; normally-closed to ground is preferred |
| Blue status LED | D0 | GPIO16 | Optional; no buzzer/LCD/INA219 pins are assigned |
| Provision button | D3 | GPIO0 | External 10 kΩ pull-up to 3.3 V; button to GND; hold 3 seconds after boot. Never hold through reset or it may prevent normal boot. |

GPIO0 (D3) is used only for a momentary provisioning button and is also a boot strap: an external 10 kΩ pull-up is mandatory, and the button must not be held while resetting or powering on. GPIO2 and GPIO15 are unused. UART pins are reserved for USB provisioning and logs. If LEDs/buzzer/LCD are needed, add an appropriate I/O expander after selecting and verifying one; this design does not pretend the board has spare safe pins.

## Signal wiring

```text
HC-SR04 VCC ------------- regulated 5 V
HC-SR04 GND ------------- ESP8266 GND
ESP D1 / GPIO5 ---------- HC-SR04 TRIG
HC-SR04 ECHO -- 1 kΩ --+-- ESP D2 / GPIO4
                        |
                       2 kΩ
                        |
                       GND

ESP D6 / GPIO12 -- overflow NC contact -- GND
ESP D7 / GPIO13 -- source-low NC contact -- GND
```

The divider yields about 3.3 V from a 5 V Echo signal. Use the resistor values shown (or calculate and measure a safe divider); confirm at the ESP pin with a meter before connecting the board. Grounds for the ESP8266 and sensor must be common.

For each float, identify the actual COM/NC/NO contacts with a meter. Configure the GPIO level observed in the *healthy* physical condition using the serial provisioner. With an NC contact to ground, a broken wire opens the input and is treated as unsafe, stopping the pump. The device cannot distinguish a real float trip from an open wire using a single contact; both are reported as a fail-safe trip. A normally-open-only switch cannot detect a broken wire and must not be marked fail-safe.

## Relay and pump power

The ESP8266 is a logic controller only; never power a motor from its pin, regulator, USB connector, or breadboard logic rail. Keep the 9 V pump on its own suitable DC supply, with an inline fuse selected from the measured motor operating and stall current and the wire/contact ratings. Place the pump in series with the relay's **normally-open (NO)** contact so an unpowered relay does not intentionally run it. Select a relay/contact rating specifically for the pump's DC motor inrush/stall current; an AC-only rating is not enough.

The relay module in the reported BOM is unconfirmed. Verify that its input is compatible with 3.3 V logic, determine active-high/active-low behavior, and verify that its default state is OFF before connecting the motor supply. Firmware leaves the relay GPIO high-impedance until the relay polarity has been verified and stored; provide an external pull resistor at the driver input that holds the relay OFF during reset and while the GPIO is high-impedance (pull-down for active-high, pull-up for active-low, after validating the actual module). If it is not compatible, use a suitable transistor/MOSFET driver with a gate/base resistor and a defined OFF pull resistor, or a verified 3.3 V logic relay module. Do not connect mains. Use an appropriately rated flyback diode across a one-direction brushed DC pump (cathode to pump positive, anode to pump negative) or a correctly selected motor suppressor; verify the pump driver's topology first. Keep motor wiring physically separated from sensor and ESP wiring.

Power the ESP8266 from USB or a regulated 5 V supply with adequate peak current for Wi-Fi. If a buck converter is used, verify its output and ripple under Wi-Fi load before connection. The buck converter in the reported BOM is not confirmed. Do not feed 9 V into the ESP8266.

Before the first upload or provisioning, keep the 9 V pump supply disconnected and no mains wiring present. During wiring validation, leave the pump motor disconnected from relay contacts. An actual ESP8266 can briefly have GPIOs in reset/boot states; fit an external resistor that holds the *verified* relay input OFF state.

## Physical installation

Mount the ultrasonic sensor above the water surface, perpendicular to the surface, within its usable range, away from tank walls and turbulent inlet flow. Protect the module from condensation/splash. Measure empty and full distances with the final sensor mounting and enter those measured values; do not use demo tank dimensions. Install the overflow switch so its unsafe condition is reached before water can spill. Install the source-low switch so it trips before the pump inlet draws air. Test each switch with the motor supply disconnected.

The 16×2 I2C display and INA219 were mentioned but not confirmed, and are not used by this firmware. No current, power, flow, or actual motor-running measurement is reported. `relayOutputState=ON` means only that firmware drove the relay control output; `pumpStatus=UNKNOWN` in that case.
