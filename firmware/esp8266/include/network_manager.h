#pragma once
#include <Arduino.h>
#include <ArduinoJson.h>
#include "device_config.h"
#include "device_state.h"
#include "wifi_logic.h"

class NetworkManager {
 public:
  void begin(const DeviceConfig& config, bool keepProvisioningAp = false);
  void updateWifi(uint32_t now, const DeviceConfig& config);
  bool connected() const;
  bool timeSynced() const { return timeSynced_; }
  HyperFlow::WifiConnectionState wifiState() const { return wifiState_; }
  const char* wifiStateCode() const { return HyperFlow::wifiStateCode(wifiState_); }
  bool backendAuthRejected() const { return backendAuthRejected_; }
  int lastHttpStatus() const { return lastHttpStatus_; }
  bool submitTelemetry(const DeviceConfig& config, DeviceState& state);
  bool pollCommand(const DeviceConfig& config, JsonDocument& command);
  bool acknowledge(const DeviceConfig& config, const String& id, const char* status, const char* result);

 private:
  uint32_t nextWifiAttemptMs_ = 0;
  uint32_t nextTimeCheckMs_ = 0;
  uint32_t retryDelayMs_ = HyperFlow::WIFI_INITIAL_RETRY_MS;
  bool timeSynced_ = false;
  bool wasEverConnected_ = false;
  bool wasConnectedLastTick_ = false;
  bool pendingReconnectEvent_ = false;
  bool backendAuthRejected_ = false;
  int lastHttpStatus_ = 0;
  HyperFlow::WifiConnectionState wifiState_ = HyperFlow::WifiConnectionState::WifiNotConfigured;
  String bootId_;
  uint32_t lastReportedFaults_ = 0;
  bool relayReported_ = false;
  bool relayReportInitialized_ = false;
};
