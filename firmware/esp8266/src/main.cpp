#include <Arduino.h>
#include <ArduinoJson.h>
#include <ESP8266WiFi.h>
#include <ESP8266WebServer.h>
#include <WiFiUdp.h>
#include <math.h>
#include <time.h>
#include "command_handler.h"
#include "device_config.h"
#include "device_state.h"
#include "float_switches.h"
#include "hardware_pins.h"
#include "network_manager.h"
#include "pump_controller.h"
#include "safety_logic.h"
#include "tank_sensor.h"

namespace {
constexpr uint32_t HEARTBEAT_STALE_MS = 20000;
constexpr uint32_t TELEMETRY_INTERVAL_MS = 5000;
constexpr uint32_t COMMAND_POLL_INTERVAL_MS = 5000;
DeviceConfig config;
DeviceState state;
TankSensor sensor;
FloatSwitches floats;
PumpController pump;
NetworkManager network;
ESP8266WebServer provisionServer(80);
WiFiUDP discoveryUdp;
bool pairingWindowActive = false;
bool pairingRoutesConfigured = false;
bool backendAuthenticated = false;
bool finishPairingRequested = false;
uint32_t pairingWindowStartedAt = 0;
uint32_t provisionButtonSince = 0;
bool provisionButtonHandled = false;
uint32_t nextTelemetryAt = 0, nextCommandPollAt = 0;
volatile bool emergencyStopSeen = false;

void IRAM_ATTR floatInterrupt() {
  const bool overflowSafe = (digitalRead(Pins::OverflowFloat) == HIGH) == config.overflowSafeHigh;
  const bool sourceSafe = (digitalRead(Pins::SourceLowFloat) == HIGH) == config.sourceLowSafeHigh;
  if (!overflowSafe || !sourceSafe) {
    digitalWrite(Pins::PumpRelay, config.relayActiveLow ? HIGH : LOW);
    emergencyStopSeen = true;
  }
}

void startPairingWindow() {
  if (pairingWindowActive || !config.provisioned || WiFi.status() != WL_CONNECTED) return;
  pairingWindowActive = true;
  pairingWindowStartedAt = millis();
  if (!pairingRoutesConfigured) {
  provisionServer.on("/status", HTTP_GET, [] {
    JsonDocument status;
    status["stage"] = backendAuthenticated ? "AUTHENTICATED" : "PAIRING";
    status["wifiConnected"] = WiFi.status() == WL_CONNECTED;
    status["backendAuthenticated"] = backendAuthenticated;
    String body; serializeJson(status, body); provisionServer.send(200, "application/json", body);
  });
  provisionServer.on("/claim", HTTP_POST, [] {
    JsonDocument request;
    if (!pairingWindowActive || WiFi.status() != WL_CONNECTED ||
        deserializeJson(request, provisionServer.arg("plain")) != DeserializationError::Ok ||
        String(request["deviceId"] | "").length() == 0 || String(request["deviceToken"] | "").length() < 40 ||
        String(request["deviceToken"] | "").length() > 256) {
      provisionServer.send(400, "application/json", "{\"accepted\":false,\"error\":\"Invalid pairing request\"}"); return;
    }
    DeviceConfig next = config;
    next.deviceId = request["deviceId"].as<String>();
    next.deviceToken = request["deviceToken"].as<String>();
    next.mode = 0;
    if (!saveDeviceConfig(next)) { provisionServer.send(500, "application/json", "{\"accepted\":false,\"error\":\"Pairing storage unavailable\"}"); return; }
    config = next;
    backendAuthenticated = false;
    provisionServer.send(202, "application/json", "{\"accepted\":true,\"stage\":\"PAIRING\"}");
  });
  provisionServer.on("/finish", HTTP_POST, [] {
    if (!backendAuthenticated) { provisionServer.send(409, "application/json", "{\"accepted\":false,\"error\":\"First backend heartbeat has not been accepted\"}"); return; }
    provisionServer.send(200, "application/json", "{\"accepted\":true}");
    finishPairingRequested = true;
  });
  provisionServer.onNotFound([] { provisionServer.send(404, "application/json", "{\"error\":\"not_found\"}"); });
  pairingRoutesConfigured = true;
  }
  provisionServer.begin();
  Serial.println("HyperFlow: local pairing window active on current Wi-Fi; no access point started");
}

void handleDiscovery() {
  if (!config.provisioned || WiFi.status() != WL_CONNECTED) return;
  const int packetSize = discoveryUdp.parsePacket();
  if (packetSize <= 0) return;
  char request[48] = {};
  discoveryUdp.read(request, sizeof(request) - 1);
  if (String(request) != "HYPERFLOW_DISCOVER_V1") return;
  JsonDocument response;
  response["protocol"] = "HYPERFLOW_DEVICE_V1";
  char chipId[7]; snprintf(chipId, sizeof(chipId), "%06X", ESP.getChipId());
  response["chipId"] = chipId;
  response["deviceId"] = config.deviceId;
  response["paired"] = config.deviceId.length() > 0 && config.deviceToken.length() >= 40;
  response["pairingReady"] = pairingWindowActive;
  String body; serializeJson(response, body);
  discoveryUdp.beginPacket(discoveryUdp.remoteIP(), discoveryUdp.remotePort());
  discoveryUdp.write(body.c_str(), body.length());
  discoveryUdp.endPacket();
}

void updateProvisioningButton(uint32_t now) {
  if (digitalRead(Pins::ProvisionButton) == LOW) {
    if (provisionButtonSince == 0) provisionButtonSince = now;
    if (!provisionButtonHandled && now - provisionButtonSince >= 3000) { provisionButtonHandled = true; startPairingWindow(); }
  } else { provisionButtonSince = 0; provisionButtonHandled = false; }
}

bool validProvision(JsonDocument& doc, DeviceConfig& c) {
  if (String(doc["action"] | "") != "provision") return false;
  c.wifiSsid = doc["ssid"] | "";
  c.wifiPassword = doc["password"] | "";
  c.deviceId = doc["deviceId"] | "";
  c.deviceToken = doc["deviceToken"] | "";
  c.setupSecret = doc["setupSecret"] | "";
  c.pendingSetupSecret = "";
  c.provisioned = c.wifiSsid.length() > 0 && c.wifiSsid.length() <= 32 && c.deviceId.length() > 0 && c.deviceToken.length() >= 40;
  if (doc.containsKey("floatPolarityVerified")) c.floatPolarityVerified = doc["floatPolarityVerified"] | false;
  if (doc.containsKey("relayPolarityVerified")) c.relayPolarityVerified = doc["relayPolarityVerified"] | false;
  if (doc.containsKey("overflowSafeLevel")) c.overflowSafeHigh = String(doc["overflowSafeLevel"] | "") == "HIGH";
  if (doc.containsKey("sourceLowSafeLevel")) c.sourceLowSafeHigh = String(doc["sourceLowSafeLevel"] | "") == "HIGH";
  if (doc.containsKey("relayActiveLevel")) c.relayActiveLow = String(doc["relayActiveLevel"] | "LOW") == "LOW";
  if (doc.containsKey("emptyDistanceCm")) c.emptyDistanceCm = doc["emptyDistanceCm"] | 0.0f;
  if (doc.containsKey("fullDistanceCm")) c.fullDistanceCm = doc["fullDistanceCm"] | 0.0f;
  if (doc.containsKey("tankHeightCm")) c.tankHeightCm = doc["tankHeightCm"] | 0.0f;
  if (doc.containsKey("capacityLitres")) c.capacityLitres = doc["capacityLitres"] | 0.0f;
  if (doc.containsKey("capacityLitres")) c.volumeConfigured = c.capacityLitres > 0.0f;
  if (doc.containsKey("pumpOnPct")) c.pumpOnPct = doc["pumpOnPct"] | 25;
  if (doc.containsKey("pumpOffPct")) c.pumpOffPct = doc["pumpOffPct"] | 90;
  if (doc.containsKey("maxRuntimeSeconds")) c.maxRuntimeSeconds = doc["maxRuntimeSeconds"] | 2700UL;
  c.runtimeFaultLatched = config.runtimeFaultLatched && !(doc["clearRuntimeFault"] | false);
  c.mode = 0;
  const bool calibration = isfinite(c.emptyDistanceCm) && isfinite(c.fullDistanceCm) &&
      c.emptyDistanceCm > c.fullDistanceCm && c.emptyDistanceCm <= 450 && c.fullDistanceCm >= 2 &&
      c.emptyDistanceCm - c.fullDistanceCm >= 3 && c.tankHeightCm > 0 && c.tankHeightCm <= 400;
  return c.provisioned && c.setupSecret.length() >= 16 && calibration && c.pumpOnPct < c.pumpOffPct &&
      c.pumpOffPct <= 99 && c.maxRuntimeSeconds >= 60 && c.maxRuntimeSeconds <= 86400;
}

void acceptProvisioningLine() {
  if (!Serial.available()) return;
  String line = Serial.readStringUntil('\n');
  if (line.length() > 1800) { Serial.println("Provisioning rejected: payload too large"); return; }
  JsonDocument doc;
  if (deserializeJson(doc, line) != DeserializationError::Ok) { Serial.println("Provisioning rejected: invalid JSON"); return; }
  if (String(doc["action"] | "") == "factorySetup") {
    const String setupSecret = doc["setupSecret"] | "";
    if (setupSecret.length() < 16 || setupSecret.length() > 63) { Serial.println("Provisioning rejected: setup password must be 16-63 characters"); return; }
    DeviceConfig next = config;
    next.setupSecret = setupSecret;
    next.pendingSetupSecret = "";
    if (!saveDeviceConfig(next)) { Serial.println("Provisioning failed: flash storage unavailable"); return; }
    config = next;
    Serial.printf("Setup bootstrap saved. Setup network: HyperFlow-%06X. Restarting controller.\n", ESP.getChipId());
    delay(100); ESP.restart(); return;
  }
  DeviceConfig next = config;
  if (!validProvision(doc, next)) { Serial.println("Provisioning rejected: fields or calibration invalid"); return; }
  if (!saveDeviceConfig(next)) { Serial.println("Provisioning failed: flash storage unavailable"); return; }
  Serial.printf("Provisioning saved. Device: HyperFlow-%06X. Restarting controller.\n", ESP.getChipId());
  delay(100);
  ESP.restart();
}

void updateFaults(uint32_t now) {
  state.faults &= FaultMaxRuntime; // Runtime cutoff remains latched until service/reset.
  if (!config.provisioned) state.faults |= FaultUnprovisioned;
  if (!config.floatPolarityVerified) state.faults |= FaultFloatConfig;
  if (!config.relayPolarityVerified) state.faults |= FaultRelayConfig;
  if (state.overflow != FloatState::Normal) state.faults |= FaultOverflow;
  if (state.sourceLow != FloatState::Normal) state.faults |= FaultSourceLow;
  if (state.sensor != SensorState::Ok) state.faults |= FaultUltrasonic;
  if (state.readingAtMs == 0 || now - state.readingAtMs > HEARTBEAT_STALE_MS) state.faults |= FaultStaleReading;
  if (!network.timeSynced()) state.faults |= FaultNotTimeSynced;
}

bool safetyOk(uint32_t now) {
  HyperFlow::SafetyInputs input{
    config.provisioned,
    config.floatPolarityVerified,
    floats.overflowNormal(),
    floats.sourceAvailable(),
    state.sensor == SensorState::Ok,
    state.readingAtMs != 0 && now - state.readingAtMs <= HEARTBEAT_STALE_MS,
    (state.faults & FaultMaxRuntime) != 0,
    config.relayPolarityVerified
  };
  return HyperFlow::mayRunPump(input);
}

void loopOnce() {
  acceptProvisioningLine();
  const uint32_t now = millis();
  updateProvisioningButton(now);
  handleDiscovery();
  if (pairingWindowActive) {
    provisionServer.handleClient();
    if (finishPairingRequested) { provisionServer.stop(); pairingWindowActive = false; finishPairingRequested = false; }
    if (now - pairingWindowStartedAt > 120000UL) { provisionServer.stop(); pairingWindowActive = false; }
  }
  if (!config.provisioned) { pump.forceOff(now, state); return; }
  network.updateWifi(now, config);
  sensor.update(now, config, state);
  floats.update(now, config, state);
  if (emergencyStopSeen) { emergencyStopSeen = false; pump.forceOff(now, state); }
  if (state.readingAtMs == 0 || now - state.readingAtMs > HEARTBEAT_STALE_MS) state.sensor = SensorState::Fault;
  updateFaults(now);
  state.safetyReady = safetyOk(now);
  if (!state.safetyReady) pump.forceOff(now, state);
  else pump.update(now, config, state, true, floats.overflowNormal(), floats.sourceAvailable());

  if (static_cast<int32_t>(now - nextTelemetryAt) >= 0) {
    if (network.submitTelemetry(config, state)) backendAuthenticated = true;
    nextTelemetryAt = now + TELEMETRY_INTERVAL_MS;
  }
  if (static_cast<int32_t>(now - nextCommandPollAt) >= 0 && network.connected() && network.timeSynced()) {
    JsonDocument response;
    if (network.pollCommand(config, response)) processCloudCommand(response, config, state, pump, network, state.safetyReady);
    nextCommandPollAt = now + COMMAND_POLL_INTERVAL_MS;
  }
  digitalWrite(Pins::BlueLed, network.connected() ? LOW : HIGH);
  yield();
}
}

void setup() {
  Serial.begin(115200);
  Serial.setTimeout(20);
  // Keep the relay GPIO high-impedance until its persisted polarity is known.
  // The external relay interface must provide a defined OFF pull resistor.
  pinMode(Pins::PumpRelay, INPUT);
  pinMode(Pins::BlueLed, OUTPUT);
  pinMode(Pins::ProvisionButton, INPUT_PULLUP);
  digitalWrite(Pins::BlueLed, HIGH);
  sensor.begin();
  const bool loaded = loadDeviceConfig(config);
  pump.begin(config, state);
  if (!loaded) { config.provisioned = false; state.faults |= FaultUnprovisioned; Serial.println("HyperFlow 1.0.0: unprovisioned; pump output OFF"); }
  else {
    floats.begin(config);
    if (config.relayPolarityVerified) {
      attachInterrupt(digitalPinToInterrupt(Pins::OverflowFloat), floatInterrupt, CHANGE);
      attachInterrupt(digitalPinToInterrupt(Pins::SourceLowFloat), floatInterrupt, CHANGE);
    }
    network.begin(config);
    discoveryUdp.begin(45834);
    Serial.println("HyperFlow 1.0.0: provision loaded; pump output OFF until local safety checks pass");
  }
}

void loop() { loopOnce(); }
