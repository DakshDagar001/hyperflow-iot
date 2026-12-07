#pragma once
#include "device_config.h"
#include "device_state.h"
#include <Ticker.h>

class PumpController {
 public:
  void begin(const DeviceConfig& config, DeviceState& state);
  void update(uint32_t now, DeviceConfig& config, DeviceState& state, bool safetyOk, bool overflowNormal, bool sourceAvailable);
  bool request(bool on, const char*& reason, uint32_t now, const DeviceConfig& config, DeviceState& state, bool safetyOk);
  void forceOff(uint32_t now, DeviceState& state);
 private:
  bool maxRuntimeLatched_ = false;
  bool relayActiveLow_ = true;
  bool relayOutputConfigured_ = false;
  volatile bool runtimeCutoffTriggered_ = false;
  Ticker runtimeCutoff_;
};
