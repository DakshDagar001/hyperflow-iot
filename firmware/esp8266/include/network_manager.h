#pragma once
#include <Arduino.h>
#include <ArduinoJson.h>
#include "device_config.h"
#include "device_state.h"

class NetworkManager {
 public:
  void begin(const DeviceConfig& config, bool keepProvisioningAp = false);
  void updateWifi(uint32_t now, const DeviceConfig& config);
  bool connected() const;
  bool timeSynced() const { return timeSynced_; }
  bool submitTelemetry(const DeviceConfig& config, DeviceState& state);
  bool pollCommand(const DeviceConfig& config, JsonDocument& command);
  bool acknowledge(const DeviceConfig& config, const String& id, const char* status, const char* result);
 private:
  uint32_t nextWifiAttemptMs_ = 0;
  uint32_t nextTimeCheckMs_ = 0;
  uint32_t retryDelayMs_ = 1000;
  bool timeSynced_ = false;
  String bootId_;
  uint32_t lastReportedFaults_ = 0;
  bool relayReported_ = false;
  bool relayReportInitialized_ = false;
};
