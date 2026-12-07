#pragma once
#include "device_config.h"
#include "device_state.h"
#include "safety_logic.h"

class FloatSwitches {
 public:
  void begin(const DeviceConfig& config);
  void update(uint32_t now, const DeviceConfig& config, DeviceState& state);
  bool overflowNormal() const { return overflowInput_.stableSafe(); }
  bool sourceAvailable() const { return sourceInput_.stableSafe(); }
 private:
  HyperFlow::DebouncedInput overflowInput_;
  HyperFlow::DebouncedInput sourceInput_;
  bool decodeNormal(uint8_t pin, bool safeHigh) const;
};
