#include "network_manager.h"
#include "gts_root_r4.h"
#include <ESP8266HTTPClient.h>
#include <ESP8266WiFi.h>
#include <WiFiClientSecureBearSSL.h>
#include <time.h>

namespace {
constexpr char API_ROOT[] = "https://hyperflow-backend-rsox.onrender.com";
constexpr uint16_t REQUEST_TIMEOUT_MS = 1500;

int postJson(const DeviceConfig& config, const String& path, const String& body, String* response = nullptr) {
  if (WiFi.status() != WL_CONNECTED) return -1;
  BearSSL::WiFiClientSecure client;
  BearSSL::X509List trust(GTS_ROOT_R4);
  client.setTrustAnchors(&trust);
  client.setBufferSizes(512, 512);
  client.setTimeout(REQUEST_TIMEOUT_MS);
  HTTPClient http;
  http.setTimeout(REQUEST_TIMEOUT_MS);
  if (!http.begin(client, path)) return -2;
  http.addHeader("Content-Type", "application/json");
  http.addHeader("Accept", "application/json");
  http.addHeader("X-Device-ID", config.deviceId);
  http.addHeader("X-Device-Token", config.deviceToken);
  const int code = http.POST(body);
  if (response && code > 0) *response = http.getString();
  http.end();
  return code;
}

int getJson(const DeviceConfig& config, const String& path, String& response) {
  if (WiFi.status() != WL_CONNECTED) return -1;
  BearSSL::WiFiClientSecure client;
  BearSSL::X509List trust(GTS_ROOT_R4);
  client.setTrustAnchors(&trust);
  client.setBufferSizes(512, 512);
  client.setTimeout(REQUEST_TIMEOUT_MS);
  HTTPClient http;
  http.setTimeout(REQUEST_TIMEOUT_MS);
  if (!http.begin(client, path)) return -2;
  http.addHeader("Accept", "application/json");
  http.addHeader("X-Device-ID", config.deviceId);
  http.addHeader("X-Device-Token", config.deviceToken);
  const int code = http.GET();
  if (code > 0) response = http.getString();
  http.end();
  return code;
}
}

void NetworkManager::begin(const DeviceConfig& config, bool keepProvisioningAp) {
  WiFi.persistent(false);
  WiFi.mode(keepProvisioningAp ? WIFI_AP_STA : WIFI_STA);
  WiFi.setAutoReconnect(false);
  WiFi.begin(config.wifiSsid.c_str(), config.wifiPassword.c_str());
  configTime(0, 0, "time.google.com", "pool.ntp.org");
  bootId_ = String(ESP.getChipId(), HEX) + "-" + String(micros(), HEX);
}

bool NetworkManager::connected() const { return WiFi.status() == WL_CONNECTED; }

void NetworkManager::updateWifi(uint32_t now, const DeviceConfig& config) {
  if (!connected() && static_cast<int32_t>(now - nextWifiAttemptMs_) >= 0) {
    WiFi.disconnect();
    WiFi.begin(config.wifiSsid.c_str(), config.wifiPassword.c_str());
    nextWifiAttemptMs_ = now + retryDelayMs_;
    retryDelayMs_ = retryDelayMs_ >= 30000 ? 60000 : retryDelayMs_ * 2;
  }
  if (connected()) retryDelayMs_ = 1000;
  if (static_cast<int32_t>(now - nextTimeCheckMs_) >= 0) {
    timeSynced_ = time(nullptr) > 1'700'000'000;
    nextTimeCheckMs_ = now + 5000;
  }
}

bool NetworkManager::submitTelemetry(const DeviceConfig& config, DeviceState& s) {
  if (!connected() || !timeSynced_) return false;
  JsonDocument doc;
  const uint32_t sequence = s.sequenceNumber++;
  doc["protocolVersion"] = 1;
  doc["readingId"] = config.deviceId + "-" + bootId_ + "-" + String(sequence);
  doc["bootId"] = bootId_;
  doc["sequenceNumber"] = sequence;
  doc["firmwareVersion"] = HF_FIRMWARE_VERSION;
  doc["timestamp"] = static_cast<uint64_t>(time(nullptr)) * 1000ULL;
  doc["dataSource"] = "HARDWARE";
  if (s.sensor == SensorState::Ok && isfinite(s.levelPct) && isfinite(s.distanceCm)) {
    doc["levelPct"] = s.levelPct;
    doc["waterDistanceCm"] = s.distanceCm;
    if (config.volumeConfigured && config.capacityLitres > 0) doc["tankVolumeLitres"] = config.capacityLitres * s.levelPct / 100.0f;
  }
  doc["pumpStatus"] = s.relayOn ? "UNKNOWN" : "OFF"; // No current/flow sensor is installed or verified.
  doc["relayOutputState"] = s.relayOn ? "ON" : "OFF";
  doc["pumpRequestedState"] = s.requestedOn ? "ON" : "OFF";
  doc["mode"] = s.mode == PumpMode::Auto ? "AUTO" : "MANUAL";
  doc["floatSwitch"] = (s.overflow == FloatState::Normal && s.sourceLow == FloatState::Normal) ? "NORMAL" : "TRIPPED";
  doc["overflowFloatState"] = s.overflow == FloatState::Normal ? "NORMAL" : "TRIPPED";
  doc["sourceLowFloatState"] = s.sourceLow == FloatState::Normal ? "NORMAL" : "TRIPPED";
  doc["safetyState"] = s.safetyReady ? "READY" : "BLOCKED";
  doc["ultrasonicStatus"] = s.sensor == SensorState::Ok ? "OK" : s.sensor == SensorState::Missing ? "MISSING" : "FAULT";
  doc["uptimeSeconds"] = millis() / 1000;
  doc["wifiRssi"] = WiFi.RSSI();
  JsonArray faults = doc["faultCodes"].to<JsonArray>();
  if (s.faults & FaultUnprovisioned) faults.add("UNPROVISIONED");
  if (s.faults & FaultFloatConfig) faults.add("FLOAT_POLARITY_UNVERIFIED");
  if (s.faults & FaultOverflow) faults.add("OVERFLOW_FLOAT");
  if (s.faults & FaultSourceLow) faults.add("SOURCE_WATER_LOW");
  if (s.faults & FaultUltrasonic) faults.add("ULTRASONIC_FAULT");
  if (s.faults & FaultStaleReading) faults.add("STALE_SENSOR_READING");
  if (s.faults & FaultMaxRuntime) faults.add("PUMP_RUNTIME_EXCEEDED");
  if (s.faults & FaultRelayConfig) faults.add("RELAY_CONFIG_UNVERIFIED");
  if (s.faults & FaultNotTimeSynced) faults.add("TIME_NOT_SYNCED");
  String eventCategory;
  String eventMessage;
  const bool safetyChanged = s.faults != lastReportedFaults_;
  const bool relayChanged = relayReportInitialized_ && s.relayOn != relayReported_;
  if (safetyChanged) {
    if (s.faults & FaultOverflow) { eventCategory = "OVERFLOW_WARNING"; eventMessage = "Overflow input is unsafe; pump relay forced off."; }
    else if (s.faults & FaultSourceLow) { eventCategory = "SOURCE_TANK_EMPTY"; eventMessage = "Source-low input is unsafe; pump relay forced off."; }
    else if (s.faults & FaultMaxRuntime) { eventCategory = "PUMP_RUNTIME_EXCEEDED"; eventMessage = "Maximum run time reached; pump relay forced off and latched."; }
    else if (s.faults & (FaultUltrasonic | FaultStaleReading)) { eventCategory = "SENSOR_FAILURE"; eventMessage = "Level sensor is missing, invalid, or stale; pump relay forced off."; }
    else { eventCategory = "SAFETY_EVENT"; eventMessage = s.faults == 0 ? "Device safety faults cleared after local checks." : "Device safety state changed; pump remains locally interlocked."; }
  } else if (relayChanged) {
    eventCategory = s.relayOn ? "PUMP_STARTED" : "PUMP_STOPPED";
    eventMessage = s.relayOn ? "Relay output activated; motor current and water flow are not measured." : "Relay output deactivated.";
  }
  if (eventCategory.length()) {
    JsonObject event = doc["event"].to<JsonObject>();
    event["id"] = config.deviceId + "-" + bootId_ + "-event-" + String(sequence);
    event["category"] = eventCategory;
    event["message"] = eventMessage;
  }
  String body;
  serializeJson(doc, body);
  const int code = postJson(config, String(API_ROOT) + "/v1/device/telemetry", body);
  const bool accepted = code >= 200 && code < 300;
  if (accepted) { lastReportedFaults_ = s.faults; relayReported_ = s.relayOn; relayReportInitialized_ = true; }
  return accepted;
}

bool NetworkManager::pollCommand(const DeviceConfig& config, JsonDocument& command) {
  String response;
  const int code = getJson(config, String(API_ROOT) + "/v1/device/commands/next", response);
  if (code != 200 || deserializeJson(command, response) != DeserializationError::Ok) return false;
  return !command["command"].isNull();
}

bool NetworkManager::acknowledge(const DeviceConfig& config, const String& id, const char* status, const char* result) {
  JsonDocument doc;
  doc["status"] = status;
  doc["result"] = result;
  String body;
  serializeJson(doc, body);
  const int code = postJson(config, String(API_ROOT) + "/v1/device/commands/" + id + "/ack", body);
  return code >= 200 && code < 300;
}
