#pragma once
#include <Arduino.h>
#include <ArduinoJson.h>
#include <ESP8266WiFi.h>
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
  int lastTelemetryHttpStatus() const { return lastTelemetryHttpStatus_; }
  int lastSslErrorCode() const { return lastSslErrorCode_; }
  const char* lastSslError() const { return lastSslError_; }
  uint32_t telemetryChecks() const { return telemetryChecks_; }
  uint32_t telemetryAttempts() const { return telemetryAttempts_; }
  uint16_t wifiDisconnectReason() const { return lastWifiDisconnectReason_; }
  const char* telemetryStateCode() const { return telemetryStateCode_; }
  bool submitTelemetry(const DeviceConfig& config, DeviceState& state);
  bool syncConfig(DeviceConfig& config, DeviceState& state);
  bool pollCommand(const DeviceConfig& config, JsonDocument& command);
  bool acknowledge(const DeviceConfig& config, const String& id, const char* status, const char* result);

 private:
  void triggerTimeSync(uint32_t now);
  uint32_t nextWifiAttemptMs_ = 0;
  uint32_t nextTimeCheckMs_ = 0;
  uint32_t wifiConnectedAtMs_ = 0;
  uint32_t lastNtpTriggerMs_ = 0;
  uint32_t lastHttpTimeFallbackMs_ = 0;
  bool ntpTriggeredForLink_ = false;
  uint32_t retryDelayMs_ = HyperFlow::WIFI_INITIAL_RETRY_MS;
  bool timeSynced_ = false;
  bool wasEverConnected_ = false;
  bool wasConnectedLastTick_ = false;
  bool pendingReconnectEvent_ = false;
  bool backendAuthRejected_ = false;
  int lastHttpStatus_ = 0;
  int lastTelemetryHttpStatus_ = 0;
  int lastSslErrorCode_ = 0;
  char lastSslError_[96] = {};
  uint32_t telemetryChecks_ = 0;
  uint32_t telemetryAttempts_ = 0;
  const char* telemetryStateCode_ = "NOT_STARTED";
  HyperFlow::WifiConnectionState wifiState_ = HyperFlow::WifiConnectionState::WifiNotConfigured;
  String bootId_;
  String lastConfigMode_;
  uint32_t lastReportedFaults_ = 0;
  bool relayReported_ = false;
  bool relayReportInitialized_ = false;
  volatile uint16_t lastWifiDisconnectReason_ = 0;
  WiFiEventHandler disconnectHandler_;
};
