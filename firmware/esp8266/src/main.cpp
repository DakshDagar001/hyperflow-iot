#include <Arduino.h>
#include <ArduinoJson.h>
#include <ESP8266WiFi.h>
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

bool validProvision(JsonDocument& doc, DeviceConfig& c) {
  if (String(doc["action"] | "") != "provision") return false;
  c.wifiSsid = doc["ssid"] | "";
  c.wifiPassword = doc["password"] | "";
  c.deviceId = doc["deviceId"] | "";
  c.deviceToken = doc["deviceToken"] | "";
  c.provisioned = c.wifiSsid.length() > 0 && c.wifiSsid.length() <= 32 && c.deviceId.length() > 0 && c.deviceToken.length() >= 40;
  c.floatPolarityVerified = doc["floatPolarityVerified"] | false;
  c.relayPolarityVerified = doc["relayPolarityVerified"] | false;
  c.overflowSafeHigh = String(doc["overflowSafeLevel"] | "") == "HIGH";
  c.sourceLowSafeHigh = String(doc["sourceLowSafeLevel"] | "") == "HIGH";
  c.relayActiveLow = String(doc["relayActiveLevel"] | "LOW") == "LOW";
  c.emptyDistanceCm = doc["emptyDistanceCm"] | 0.0f;
  c.fullDistanceCm = doc["fullDistanceCm"] | 0.0f;
  c.tankHeightCm = doc["tankHeightCm"] | 0.0f;
  c.capacityLitres = doc["capacityLitres"] | 0.0f;
  c.volumeConfigured = c.capacityLitres > 0.0f;
  c.pumpOnPct = doc["pumpOnPct"] | 25;
  c.pumpOffPct = doc["pumpOffPct"] | 90;
  c.maxRuntimeSeconds = doc["maxRuntimeSeconds"] | 2700UL;
  c.runtimeFaultLatched = config.runtimeFaultLatched && !(doc["clearRuntimeFault"] | false);
  c.mode = 0;
  const bool calibration = isfinite(c.emptyDistanceCm) && isfinite(c.fullDistanceCm) &&
      c.emptyDistanceCm > c.fullDistanceCm && c.emptyDistanceCm <= 450 && c.fullDistanceCm >= 2 &&
      c.emptyDistanceCm - c.fullDistanceCm >= 3 && c.tankHeightCm > 0 && c.tankHeightCm <= 400;
  return c.provisioned && calibration && c.pumpOnPct < c.pumpOffPct &&
      c.pumpOffPct <= 99 && c.maxRuntimeSeconds >= 60 && c.maxRuntimeSeconds <= 86400;
}

void acceptProvisioningLine() {
  if (!Serial.available()) return;
  String line = Serial.readStringUntil('\n');
  if (line.length() > 1800) { Serial.println("Provisioning rejected: payload too large"); return; }
  JsonDocument doc;
  if (deserializeJson(doc, line) != DeserializationError::Ok) { Serial.println("Provisioning rejected: invalid JSON"); return; }
  DeviceConfig next;
  if (!validProvision(doc, next)) { Serial.println("Provisioning rejected: fields or calibration invalid"); return; }
  if (!saveDeviceConfig(next)) { Serial.println("Provisioning failed: flash storage unavailable"); return; }
  Serial.println("Provisioning saved. Secrets were not printed. Restarting controller.");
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
    network.submitTelemetry(config, state);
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
    Serial.println("HyperFlow 1.0.0: provision loaded; pump output OFF until local safety checks pass");
  }
}

void loop() { loopOnce(); }
