#pragma once
#include <Arduino.h>

struct DeviceConfig {
  String wifiSsid;
  String wifiPassword;
  String deviceId;
  String deviceToken;
  String deviceName = "HyperFlow";
  String setupSecret;
  String pendingSetupSecret;
  bool provisioned = false;
  bool floatPolarityVerified = false;
  bool relayPolarityVerified = false;
  bool relayActiveLow = true;
  bool overflowSafeHigh = false;
  bool sourceLowSafeHigh = false;
  float emptyDistanceCm = 0;
  float fullDistanceCm = 0;
  float tankHeightCm = 0;
  float capacityLitres = 0;
  bool volumeConfigured = false;
  uint8_t pumpOnPct = 25;
  uint8_t pumpOffPct = 90;
  uint32_t maxRuntimeSeconds = 2700;
  bool runtimeFaultLatched = false;
  uint8_t mode = 0; // AUTO; never restore a manual ON request at boot
};

bool loadDeviceConfig(DeviceConfig& config);
bool saveDeviceConfig(const DeviceConfig& config);
