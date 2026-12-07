#pragma once
#include <stdint.h>

#ifndef HF_FIRMWARE_VERSION
#define HF_FIRMWARE_VERSION "1.0.0"
#endif

// Hardware feature flags for the actual attached peripherals.
// User hardware omits float switches and any physical pairing button; keep both 0
// unless verified float hardware is added via a safe I/O expander.
#define HF_HAS_FLOAT_SWITCHES 0
#define HF_HAS_PROVISION_BUTTON 0

// Audited NodeMCU v2 / ESP-12E pin map (all assigned GPIOs are boot-safe and UART-free).
// Rejected/unassigned pins:
// - D3 (GPIO0): Boot-strap (must be HIGH on reset; LED/load prevents booting)
// - D4 (GPIO2): Boot-strap (must be HIGH on reset) + onboard ESP-12E LED
// - D8 (GPIO15): Boot-strap (must stay LOW on reset) + too weak/noisy for direct buzzer
// - RX (GPIO3) & TX (GPIO1): Reserved for 115200 baud USB-Serial provisioning & logs
namespace Pins {
constexpr uint8_t I2cSda = 4;             // D2 / GPIO4  (16x2 LCD + optional PCF8574 expander via 3.3V<->5V shifter)
constexpr uint8_t I2cScl = 5;             // D1 / GPIO5  (I2C clock)
constexpr uint8_t PumpRelay = 14;         // D5 / GPIO14 (5V relay IN; keep OFF pull resistor on module input)
constexpr uint8_t UltrasonicTrigger = 12; // D6 / GPIO12 (HC-SR04 TRIG, 3.3V output)
constexpr uint8_t UltrasonicEcho = 13;    // D7 / GPIO13 (HC-SR04 ECHO; MUST use 5V->3.3V divider)
constexpr uint8_t BlueLed = 16;           // D0 / GPIO16 (Wi-Fi/cloud indicator + 220-ohm resistor, active-low)

#if HF_HAS_FLOAT_SWITCHES
constexpr uint8_t OverflowFloat = 12;     // Only used when HF_HAS_FLOAT_SWITCHES == 1 via dedicated I/O
constexpr uint8_t SourceLowFloat = 13;
#endif
#if HF_HAS_PROVISION_BUTTON
constexpr uint8_t ProvisionButton = 0;    // D3 / GPIO0; only hold after boot, never through reset
#endif

// Optional PCF8574 I2C I/O expander (address 0x20 on D1/D2) for remaining outputs
// that do not fit safely on NodeMCU direct GPIOs alongside LCD + HC-SR04 + Relay.
constexpr uint8_t I2cExpanderAddr = 0x20;
constexpr uint8_t ExpGreenLedBit = 0;     // P0: active-low sink through 220-ohm resistor
constexpr uint8_t ExpYellowLedBit = 1;    // P1: active-low sink through 220-ohm resistor
constexpr uint8_t ExpBuzzerBit = 2;       // P2: active-low sink driving buzzer transistor stage
}  // namespace Pins

// Common 5V opto/relay modules are active-low, but the physical module polarity
// remains unverified until configured; PumpController keeps PumpRelay high-Z INPUT.
constexpr bool RELAY_ACTIVE_LOW = true;
constexpr bool BLUE_LED_ACTIVE_LOW = true;
