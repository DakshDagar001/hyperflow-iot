#include "lcd_display.h"
#include <Arduino.h>
#include <Wire.h>
#include <stdio.h>
#include <string.h>
#include "hardware_pins.h"

namespace {
constexpr uint8_t LCD_BIT_RS = 0x01;
constexpr uint8_t LCD_BIT_EN = 0x04;
constexpr uint8_t LCD_BIT_BL = 0x08;
constexpr uint32_t LCD_REFRESH_MS = 500UL;
constexpr uint32_t FAULT_CHIRP_MS = 180UL;

void formatFixed16(char* out, const char* text) {
  size_t i = 0;
  if (text != nullptr) {
    while (i < 16 && text[i] != '\0') {
      out[i] = text[i];
      ++i;
    }
  }
  while (i < 16) out[i++] = ' ';
  out[16] = '\0';
}
}  // namespace

bool LcdDisplay::probeAddress(uint8_t addr) {
  Wire.beginTransmission(addr);
  return Wire.endTransmission() == 0;
}

void LcdDisplay::begin() {
  Wire.begin(Pins::I2cSda, Pins::I2cScl);
  Wire.setClock(100000UL);

  if (probeAddress(0x27)) lcdAddr_ = 0x27;
  else if (probeAddress(0x3F)) lcdAddr_ = 0x3F;
  else lcdAddr_ = 0;

  if (lcdAddr_ != 0) {
    initLcd();
    writeLcdLine(0, "HyperFlow v" HF_FIRMWARE_VERSION);
    writeLcdLine(1, "Initializing... ");
  }

  expanderPresent_ = probeAddress(Pins::I2cExpanderAddr);
  if (expanderPresent_) {
    lastExpanderByte_ = 0xFF;
    Wire.beginTransmission(Pins::I2cExpanderAddr);
    Wire.write(lastExpanderByte_);
    Wire.endTransmission();
  }
}

void LcdDisplay::writeLcdNibble(uint8_t nibble, uint8_t modeBits) {
  const uint8_t data = static_cast<uint8_t>((nibble & 0xF0) | LCD_BIT_BL | modeBits);
  Wire.beginTransmission(lcdAddr_);
  Wire.write(data | LCD_BIT_EN);
  Wire.endTransmission();
  delayMicroseconds(1);
  Wire.beginTransmission(lcdAddr_);
  Wire.write(data & static_cast<uint8_t>(~LCD_BIT_EN));
  Wire.endTransmission();
  delayMicroseconds(45);
}

void LcdDisplay::sendLcdByte(uint8_t value, uint8_t modeBits) {
  writeLcdNibble(value & 0xF0, modeBits);
  writeLcdNibble(static_cast<uint8_t>((value << 4) & 0xF0), modeBits);
}

void LcdDisplay::initLcd() {
  delay(50);
  writeLcdNibble(0x30, 0);
  delayMicroseconds(4500);
  writeLcdNibble(0x30, 0);
  delayMicroseconds(4500);
  writeLcdNibble(0x30, 0);
  delayMicroseconds(150);
  writeLcdNibble(0x20, 0); // Switch PCF8574 backpack to 4-bit HD44780 mode

  sendLcdByte(0x28, 0); // 4-bit, 2 lines, 5x8 font
  sendLcdByte(0x0C, 0); // Display ON, cursor OFF
  sendLcdByte(0x06, 0); // Increment cursor, no shift
  sendLcdByte(0x01, 0); // Clear screen
  delay(2);
}

void LcdDisplay::writeLcdLine(uint8_t row, const char* text) {
  if (lcdAddr_ == 0) return;
  char* cache = (row == 0) ? line1Cache_ : line2Cache_;
  if (strncmp(cache, text, 16) == 0) return;
  sendLcdByte(row == 0 ? 0x80 : 0xC0, 0);
  for (uint8_t i = 0; i < 16; ++i) {
    sendLcdByte(static_cast<uint8_t>(text[i]), LCD_BIT_RS);
  }
  memcpy(cache, text, 17);
}

void LcdDisplay::updateExpander(uint32_t now,
                                const DeviceConfig& config,
                                const DeviceState& state,
                                HyperFlow::WifiConnectionState wifiState,
                                bool backendAuthenticated) {
  if (!expanderPresent_) return;

  const uint32_t activeHardwareFaults =
      state.faults & (FaultUltrasonic | FaultStaleReading | FaultMaxRuntime | FaultOverflow | FaultSourceLow);
  if ((activeHardwareFaults & ~lastFaultMask_) != 0 && config.provisioned) {
    buzzerUntilMs_ = now + FAULT_CHIRP_MS;
  }
  lastFaultMask_ = activeHardwareFaults;

  const bool wifiOk = wifiState == HyperFlow::WifiConnectionState::Connected;
  const bool greenOn = config.provisioned && wifiOk && state.sensor == SensorState::Ok && backendAuthenticated;
  const bool yellowOn = !config.provisioned || !wifiOk || !state.safetyReady || state.sensor != SensorState::Ok;
  const bool buzzerOn = buzzerUntilMs_ != 0 && static_cast<int32_t>(buzzerUntilMs_ - now) > 0;
  if (!buzzerOn) buzzerUntilMs_ = 0;

  uint8_t outByte = 0xFF;
  if (greenOn) outByte &= static_cast<uint8_t>(~(1u << Pins::ExpGreenLedBit));
  if (yellowOn) outByte &= static_cast<uint8_t>(~(1u << Pins::ExpYellowLedBit));
  if (buzzerOn) outByte &= static_cast<uint8_t>(~(1u << Pins::ExpBuzzerBit));

  if (outByte != lastExpanderByte_) {
    lastExpanderByte_ = outByte;
    Wire.beginTransmission(Pins::I2cExpanderAddr);
    Wire.write(outByte);
    Wire.endTransmission();
  }
}

void LcdDisplay::update(uint32_t now,
                        const DeviceConfig& config,
                        const DeviceState& state,
                        HyperFlow::WifiConnectionState wifiState,
                        bool backendAuthenticated) {
  updateExpander(now, config, state, wifiState, backendAuthenticated);
  if (lcdAddr_ == 0 || static_cast<int32_t>(now - lastLcdRefreshMs_) < static_cast<int32_t>(LCD_REFRESH_MS)) {
    return;
  }
  lastLcdRefreshMs_ = now;

  char raw1[24] = {};
  char raw2[24] = {};
  if (!config.provisioned) {
    snprintf(raw1, sizeof(raw1), "HyperFlow Setup");
    snprintf(raw2, sizeof(raw2), "Connect USB OTG");
  } else {
    if (state.sensor == SensorState::Ok && isfinite(state.levelPct) && isfinite(state.distanceCm)) {
      const int pct = static_cast<int>(state.levelPct + 0.5f);
      snprintf(raw1, sizeof(raw1), "Lvl:%3d%% %5.1fcm", pct, state.distanceCm);
    } else if (state.sensor == SensorState::Missing) {
      snprintf(raw1, sizeof(raw1), "Sensor: Warmup..");
    } else {
      snprintf(raw1, sizeof(raw1), "Sensor: FAULT   ");
    }

    const char* netLabel = "WF:?  ";
    if (wifiState == HyperFlow::WifiConnectionState::AuthFailed) netLabel = "WF:ATH";
    else if (wifiState == HyperFlow::WifiConnectionState::NetworkUnavailable) netLabel = "WF:NO ";
    else if (wifiState != HyperFlow::WifiConnectionState::Connected) netLabel = "WF:... ";
    else if (!backendAuthenticated) netLabel = "CLD:..";
    else netLabel = "CLD:OK";

    const char* pwrLabel = state.safetyReady ? (state.relayOn ? "REL:ON " : "REL:OFF") : "SAF:BLK";
    snprintf(raw2, sizeof(raw2), "%-7s %-7s", netLabel, pwrLabel);
  }

  char fixed1[17];
  char fixed2[17];
  formatFixed16(fixed1, raw1);
  formatFixed16(fixed2, raw2);
  writeLcdLine(0, fixed1);
  writeLcdLine(1, fixed2);
}
