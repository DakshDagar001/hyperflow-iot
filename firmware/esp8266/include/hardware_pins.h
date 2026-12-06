#pragma once

// Provisional NodeMCU v2 / ESP-12E map. Verify silk-screen and board revision
// before connecting hardware. Avoid GPIO0, GPIO2, GPIO15, RX and TX.
namespace Pins {
constexpr uint8_t UltrasonicTrigger = D1; // GPIO5
constexpr uint8_t UltrasonicEcho = D2;    // GPIO4; MUST use divider from 5 V Echo
constexpr uint8_t PumpRelay = D5;         // GPIO14; default relay board is unverified
constexpr uint8_t OverflowFloat = D6;     // GPIO12
constexpr uint8_t SourceLowFloat = D7;    // GPIO13
constexpr uint8_t BlueLed = D0;           // GPIO16; optional status only
constexpr uint8_t ProvisionButton = D3;   // GPIO0; hold only after boot; never hold through reset
}

// Common relay boards are active-low, but the installed module is unknown.
// The pump stays disabled until a technician verifies this on the actual module.
constexpr bool RELAY_ACTIVE_LOW = true;
