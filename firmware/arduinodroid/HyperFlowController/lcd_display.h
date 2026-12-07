#pragma once
#include <stdint.h>
#include "device_config.h"
#include "device_state.h"
#include "wifi_logic.h"

/**
 * Self-contained I2C 16x2 HD44780 LCD driver (PCF8574T backpack at 0x27/0x3F)
 * and optional PCF8574 GPIO expander (0x20) for Green LED, Yellow LED, and Buzzer.
 * Gracefully degrades when neither I2C peripheral responds.
 */
class LcdDisplay {
 public:
  void begin();
  void update(uint32_t now,
              const DeviceConfig& config,
              const DeviceState& state,
              HyperFlow::WifiConnectionState wifiState,
              bool backendAuthenticated);

  bool lcdPresent() const { return lcdAddr_ != 0; }
  uint8_t lcdAddress() const { return lcdAddr_; }
  bool expanderPresent() const { return expanderPresent_; }

 private:
  uint8_t lcdAddr_ = 0;
  bool expanderPresent_ = false;
  uint32_t lastLcdRefreshMs_ = 0;
  uint32_t buzzerUntilMs_ = 0;
  uint32_t lastFaultMask_ = 0;
  uint8_t lastExpanderByte_ = 0xFF;
  char line1Cache_[17] = {};
  char line2Cache_[17] = {};

  bool probeAddress(uint8_t addr);
  void initLcd();
  void writeLcdNibble(uint8_t nibble, uint8_t modeBits);
  void sendLcdByte(uint8_t value, uint8_t modeBits);
  void writeLcdLine(uint8_t row, const char* text);
  void updateExpander(uint32_t now,
                      const DeviceConfig& config,
                      const DeviceState& state,
                      HyperFlow::WifiConnectionState wifiState,
                      bool backendAuthenticated);
};
