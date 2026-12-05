#pragma once
#include "device_config.h"
#include "device_state.h"

class TankSensor {
 public:
  void begin();
  void update(uint32_t now, const DeviceConfig& config, DeviceState& state);
 private:
  float samples_[5] = {};
  uint8_t count_ = 0;
  uint8_t next_ = 0;
  uint8_t consecutiveFailures_ = 0;
  uint32_t lastSampleMs_ = 0;
  float readDistanceCm();
};
