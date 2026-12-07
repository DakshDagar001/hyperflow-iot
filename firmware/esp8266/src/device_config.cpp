#include "device_config.h"
#include <ArduinoJson.h>
#include <EEPROM.h>

namespace { constexpr size_t EEPROM_BYTES = 1024; }

bool loadDeviceConfig(DeviceConfig& c) {
  EEPROM.begin(EEPROM_BYTES);
  char json[EEPROM_BYTES + 1] = {};
  for (size_t i = 0; i < EEPROM_BYTES; ++i) json[i] = static_cast<char>(EEPROM.read(i));
  JsonDocument doc;
  if (deserializeJson(doc, json) != DeserializationError::Ok) return false;
  c.wifiSsid = doc["ssid"] | "";
  c.wifiPassword = doc["password"] | "";
  c.deviceId = doc["deviceId"] | "";
  c.deviceToken = doc["deviceToken"] | "";
  c.deviceName = doc["deviceName"] | "HyperFlow";
  c.setupSecret = doc["setupSecret"] | "";
  c.pendingSetupSecret = doc["pendingSetupSecret"] | "";
  c.provisioned = doc["provisioned"] | false;
  c.floatPolarityVerified = doc["floatPolarityVerified"] | false;
  c.relayPolarityVerified = doc["relayPolarityVerified"] | false;
  c.relayActiveLow = doc["relayActiveLow"] | true;
  c.overflowSafeHigh = doc["overflowSafeHigh"] | false;
  c.sourceLowSafeHigh = doc["sourceLowSafeHigh"] | false;
  c.emptyDistanceCm = doc["emptyDistanceCm"] | 0.0f;
  c.fullDistanceCm = doc["fullDistanceCm"] | 0.0f;
  c.tankHeightCm = doc["tankHeightCm"] | 0.0f;
  c.capacityLitres = doc["capacityLitres"] | 0.0f;
  c.volumeConfigured = doc["volumeConfigured"] | false;
  c.pumpOnPct = doc["pumpOnPct"] | 25;
  c.pumpOffPct = doc["pumpOffPct"] | 90;
  c.maxRuntimeSeconds = doc["maxRuntimeSeconds"] | 2700;
  c.runtimeFaultLatched = doc["runtimeFaultLatched"] | false;
  c.mode = 0; // Deliberately reset to AUTO after every reboot.
  return c.provisioned && c.wifiSsid.length() > 0 && c.deviceId.length() > 0 && c.deviceToken.length() >= 40;
}

bool saveDeviceConfig(const DeviceConfig& c) {
  EEPROM.begin(EEPROM_BYTES);
  JsonDocument doc;
  doc["ssid"] = c.wifiSsid;
  doc["password"] = c.wifiPassword;
  doc["deviceId"] = c.deviceId;
  doc["deviceToken"] = c.deviceToken;
  doc["deviceName"] = c.deviceName;
  doc["setupSecret"] = c.setupSecret;
  doc["pendingSetupSecret"] = c.pendingSetupSecret;
  doc["provisioned"] = c.provisioned;
  doc["floatPolarityVerified"] = c.floatPolarityVerified;
  doc["relayPolarityVerified"] = c.relayPolarityVerified;
  doc["relayActiveLow"] = c.relayActiveLow;
  doc["overflowSafeHigh"] = c.overflowSafeHigh;
  doc["sourceLowSafeHigh"] = c.sourceLowSafeHigh;
  doc["emptyDistanceCm"] = c.emptyDistanceCm;
  doc["fullDistanceCm"] = c.fullDistanceCm;
  doc["tankHeightCm"] = c.tankHeightCm;
  doc["capacityLitres"] = c.capacityLitres;
  doc["volumeConfigured"] = c.volumeConfigured;
  doc["pumpOnPct"] = c.pumpOnPct;
  doc["pumpOffPct"] = c.pumpOffPct;
  doc["maxRuntimeSeconds"] = c.maxRuntimeSeconds;
  doc["runtimeFaultLatched"] = c.runtimeFaultLatched;
  doc["mode"] = "AUTO";
  String json;
  serializeJson(doc, json);
  if (json.length() >= EEPROM_BYTES) return false;
  for (size_t i = 0; i < EEPROM_BYTES; ++i) EEPROM.write(i, i < json.length() ? json[i] : 0);
  return EEPROM.commit();
}
