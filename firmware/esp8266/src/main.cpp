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
#include "lcd_display.h"
#include "network_manager.h"
#include "pump_controller.h"
#include "safety_logic.h"
#include "tank_sensor.h"
#include "wifi_logic.h"

namespace {
constexpr uint32_t HEARTBEAT_STALE_MS = 20000;
constexpr uint32_t TELEMETRY_INTERVAL_MS = 5000;
constexpr uint32_t COMMAND_POLL_INTERVAL_MS = 5000;
constexpr uint32_t CONFIG_SYNC_INTERVAL_MS = 60000;
constexpr uint32_t SERIAL_PRIORITY_HOLD_MS = 3000;
constexpr uint32_t BOOT_SERIAL_GRACE_MS = 1200;
DeviceConfig config;
DeviceState state;
TankSensor sensor;
FloatSwitches floats;
PumpController pump;
NetworkManager network;
LcdDisplay lcd;
HyperFlow::SerialLineAccumulator serialAccumulator;
ESP8266WebServer provisionServer(80);
WiFiUDP discoveryUdp;
bool pairingWindowActive = false;
bool pairingRoutesConfigured = false;
bool discoveryStarted = false;
bool backendAuthenticated = false;
bool finishPairingRequested = false;
bool bootPairingWindowOpened = false;
uint32_t pairingWindowStartedAt = 0;
#if HF_HAS_PROVISION_BUTTON
uint32_t provisionButtonSince = 0;
bool provisionButtonHandled = false;
#endif
uint32_t nextTelemetryAt = BOOT_SERIAL_GRACE_MS, nextCommandPollAt = BOOT_SERIAL_GRACE_MS + 2500, nextConfigSyncAt = 15000;
uint32_t lastSerialRxMs = 0;
#if HF_HAS_FLOAT_SWITCHES
volatile bool emergencyStopSeen = false;

void IRAM_ATTR floatInterrupt() {
  const bool overflowSafe = (digitalRead(Pins::OverflowFloat) == HIGH) == config.overflowSafeHigh;
  const bool sourceSafe = (digitalRead(Pins::SourceLowFloat) == HIGH) == config.sourceLowSafeHigh;
  if (!overflowSafe || !sourceSafe) {
    digitalWrite(Pins::PumpRelay, config.relayActiveLow ? HIGH : LOW);
    emergencyStopSeen = true;
  }
}
#endif

void ensureDiscoveryUdp() {
  if (!discoveryStarted && config.provisioned && WiFi.status() == WL_CONNECTED) {
    discoveryStarted = discoveryUdp.begin(45834);
  }
}

bool startPairingWindow() {
  if (pairingWindowActive) return true;
  if (!config.provisioned || WiFi.status() != WL_CONNECTED) return false;
  pairingWindowActive = true;
  pairingWindowStartedAt = millis();
  if (!pairingRoutesConfigured) {
    provisionServer.on("/status", HTTP_GET, [] {
      JsonDocument status;
      status["stage"] = backendAuthenticated ? "AUTHENTICATED" : "PAIRING";
      status["wifiConnected"] = WiFi.status() == WL_CONNECTED;
      status["wifiState"] = network.wifiStateCode();
      status["backendAuthenticated"] = backendAuthenticated;
      String body;
      serializeJson(status, body);
      provisionServer.send(200, "application/json", body);
    });
    provisionServer.on("/claim", HTTP_POST, [] {
      JsonDocument request;
      if (!pairingWindowActive || WiFi.status() != WL_CONNECTED ||
          deserializeJson(request, provisionServer.arg("plain")) != DeserializationError::Ok ||
          String(request["deviceId"] | "").length() == 0 || String(request["deviceToken"] | "").length() < 40 ||
          String(request["deviceToken"] | "").length() > 256) {
        provisionServer.send(400, "application/json", "{\"accepted\":false,\"error\":\"Invalid pairing request\"}");
        return;
      }
      DeviceConfig next = config;
      next.deviceId = request["deviceId"].as<String>();
      next.deviceToken = request["deviceToken"].as<String>();
      next.mode = 0;
      if (!saveDeviceConfig(next)) {
        provisionServer.send(500, "application/json", "{\"accepted\":false,\"error\":\"Pairing storage unavailable\"}");
        return;
      }
      config = next;
      backendAuthenticated = false;
      pairingWindowStartedAt = millis();
      nextTelemetryAt = millis();
      provisionServer.send(202, "application/json", "{\"accepted\":true,\"stage\":\"PAIRING\"}");
    });
    provisionServer.on("/finish", HTTP_POST, [] {
      if (!backendAuthenticated) {
        provisionServer.send(409, "application/json", "{\"accepted\":false,\"error\":\"First backend heartbeat has not been accepted\"}");
        return;
      }
      provisionServer.send(200, "application/json", "{\"accepted\":true}");
      finishPairingRequested = true;
    });
    provisionServer.onNotFound([] { provisionServer.send(404, "application/json", "{\"error\":\"not_found\"}"); });
    pairingRoutesConfigured = true;
  }
  provisionServer.begin();
  Serial.println("HyperFlow: local pairing window active on current Wi-Fi; no access point started");
  return true;
}

void handleDiscovery() {
  if (!config.provisioned || WiFi.status() != WL_CONNECTED) return;
  ensureDiscoveryUdp();
  if (!discoveryStarted) return;

  for (int processed = 0; processed < 8; ++processed) {
    const int packetSize = discoveryUdp.parsePacket();
    if (packetSize <= 0) break;
    char request[48] = {};
    const int readLen = discoveryUdp.read(request, sizeof(request) - 1);
    if (readLen <= 0) continue;
    request[readLen] = '\0';
    String trimmed(request);
    trimmed.trim();
    if (trimmed != "HYPERFLOW_DISCOVER_V1") continue;

    JsonDocument response;
    response["protocol"] = "HYPERFLOW_DEVICE_V1";
    char chipId[7];
    snprintf(chipId, sizeof(chipId), "%06X", ESP.getChipId());
    response["chipId"] = chipId;
    response["deviceId"] = config.deviceId;
    response["paired"] = config.deviceId.length() > 0 && config.deviceToken.length() >= 40;
    response["pairingReady"] = pairingWindowActive;
    response["wifiState"] = network.wifiStateCode();
    String body;
    serializeJson(response, body);
    discoveryUdp.beginPacket(discoveryUdp.remoteIP(), discoveryUdp.remotePort());
    discoveryUdp.write(body.c_str(), body.length());
    discoveryUdp.endPacket();
  }
}

void updateProvisioningButton(uint32_t now) {
#if HF_HAS_PROVISION_BUTTON
  if (digitalRead(Pins::ProvisionButton) == LOW) {
    if (provisionButtonSince == 0) provisionButtonSince = now;
    if (!provisionButtonHandled && now - provisionButtonSince >= 3000) {
      provisionButtonHandled = startPairingWindow();
    }
  } else {
    provisionButtonSince = 0;
    provisionButtonHandled = false;
  }
#else
  (void)now;
  // Without a physical button, open the bounded 120s local pairing window once on
  // Wi-Fi connect until backend authentication succeeds, then close automatically.
  if (config.provisioned && WiFi.status() == WL_CONNECTED && !backendAuthenticated &&
      !bootPairingWindowOpened) {
    bootPairingWindowOpened = startPairingWindow();
  }
#endif
}

void serviceLocalPairing(uint32_t now) {
  handleDiscovery();
  if (pairingWindowActive) {
    provisionServer.handleClient();
    if (finishPairingRequested || (HF_HAS_PROVISION_BUTTON == 0 && backendAuthenticated)) {
      provisionServer.stop();
      pairingWindowActive = false;
      finishPairingRequested = false;
    } else if (now - pairingWindowStartedAt > 120000UL) {
      provisionServer.stop();
      pairingWindowActive = false;
    }
  }
}

bool validProvision(JsonDocument& doc, DeviceConfig& c) {
  if (String(doc["action"] | "") != "provision") return false;
  c.wifiSsid = doc["ssid"] | "";
  c.wifiPassword = doc["password"] | "";
  c.deviceId = doc["deviceId"] | "";
  c.deviceToken = doc["deviceToken"] | "";
  c.setupSecret = doc["setupSecret"] | "";
  c.pendingSetupSecret = "";
  const bool wifiOk = HyperFlow::validateWifiCredentials(
      c.wifiSsid.c_str(), c.wifiSsid.length(), c.wifiPassword.c_str(), c.wifiPassword.length());
  c.provisioned = wifiOk && c.deviceId.length() > 0 && c.deviceToken.length() >= 40;
  if (!doc["floatPolarityVerified"].isNull()) c.floatPolarityVerified = doc["floatPolarityVerified"] | false;
  if (!doc["relayPolarityVerified"].isNull()) c.relayPolarityVerified = doc["relayPolarityVerified"] | false;
  if (!doc["overflowSafeLevel"].isNull()) c.overflowSafeHigh = String(doc["overflowSafeLevel"] | "") == "HIGH";
  if (!doc["sourceLowSafeLevel"].isNull()) c.sourceLowSafeHigh = String(doc["sourceLowSafeLevel"] | "") == "HIGH";
  if (!doc["relayActiveLevel"].isNull()) c.relayActiveLow = String(doc["relayActiveLevel"] | "LOW") == "LOW";
  if (!doc["emptyDistanceCm"].isNull()) c.emptyDistanceCm = doc["emptyDistanceCm"] | 0.0f;
  if (!doc["fullDistanceCm"].isNull()) c.fullDistanceCm = doc["fullDistanceCm"] | 0.0f;
  if (!doc["tankHeightCm"].isNull()) c.tankHeightCm = doc["tankHeightCm"] | 0.0f;
  if (!doc["capacityLitres"].isNull()) {
    c.capacityLitres = doc["capacityLitres"] | 0.0f;
    c.volumeConfigured = c.capacityLitres > 0.0f;
  }
  if (!doc["pumpOnPct"].isNull()) c.pumpOnPct = doc["pumpOnPct"] | 25;
  if (!doc["pumpOffPct"].isNull()) c.pumpOffPct = doc["pumpOffPct"] | 90;
  if (!doc["maxRuntimeSeconds"].isNull()) c.maxRuntimeSeconds = doc["maxRuntimeSeconds"] | 2700UL;
  c.runtimeFaultLatched = config.runtimeFaultLatched && !(doc["clearRuntimeFault"] | false);
  c.mode = 0;
  const bool calibration = isfinite(c.emptyDistanceCm) && isfinite(c.fullDistanceCm) &&
      c.emptyDistanceCm > c.fullDistanceCm && c.emptyDistanceCm <= 450 && c.fullDistanceCm >= 2 &&
      c.emptyDistanceCm - c.fullDistanceCm >= 3 && c.tankHeightCm > 0 && c.tankHeightCm <= 400;
  return c.provisioned && c.setupSecret.length() >= 16 && calibration && c.pumpOnPct < c.pumpOffPct &&
      c.pumpOffPct <= 99 && c.maxRuntimeSeconds >= 60 && c.maxRuntimeSeconds <= 86400;
}

void writePongLine() {
  JsonDocument pong;
  char chipId[7];
  snprintf(chipId, sizeof(chipId), "%06X", ESP.getChipId());
  pong["action"] = "pong";
  pong["protocolVersion"] = 1;
  pong["firmwareVersion"] = HF_FIRMWARE_VERSION;
  pong["chipId"] = chipId;
  pong["provisioned"] = config.provisioned;
  pong["wifiState"] = config.provisioned ? network.wifiStateCode() : HyperFlow::wifiStateCode(HyperFlow::WifiConnectionState::WifiNotConfigured);
  String out;
  serializeJson(pong, out);
  Serial.println(out);
  Serial.flush();
}

void writeWifiStatusLine() {
  // Read-only diagnostic response; NEVER includes Wi-Fi password, deviceToken, or setupSecret.
  JsonDocument status;
  status["action"] = "wifiStatus";
  status["wifiState"] = config.provisioned ? network.wifiStateCode() : HyperFlow::wifiStateCode(HyperFlow::WifiConnectionState::WifiNotConfigured);
  status["ssid"] = config.wifiSsid;
  status["rssi"] = WiFi.status() == WL_CONNECTED ? WiFi.RSSI() : 0;
  status["provisioned"] = config.provisioned;
  status["deviceId"] = config.deviceId;
  status["backendAuthenticated"] = backendAuthenticated;
  status["timeSynced"] = network.timeSynced();
  status["wifiRawStatus"] = static_cast<int>(WiFi.status());
  status["telemetryState"] = network.telemetryStateCode();
  status["lastTelemetryHttpStatus"] = network.lastTelemetryHttpStatus();
  status["telemetryChecks"] = network.telemetryChecks();
  status["telemetryAttempts"] = network.telemetryAttempts();
  status["wifiDisconnectReason"] = network.wifiDisconnectReason();
  status["lastSslErrorCode"] = network.lastSslErrorCode();
  status["lastSslError"] = network.lastSslError();
  status["lcdDetected"] = lcd.lcdPresent();
  status["expanderDetected"] = lcd.expanderPresent();
  status["firmwareVersion"] = HF_FIRMWARE_VERSION;
  String out;
  serializeJson(status, out);
  Serial.println(out);
  Serial.flush();
}

void handleProvisioningCommand(const char* line) {
  if (line == nullptr || line[0] == '\0') return;
  JsonDocument doc;
  if (deserializeJson(doc, line) != DeserializationError::Ok) {
    Serial.println("Provisioning rejected: invalid JSON");
    Serial.flush();
    return;
  }

  const String action = doc["action"] | "";
  if (action == "ping") {
    writePongLine();
    return;
  }
  if (action == "wifiStatus") {
    writeWifiStatusLine();
    return;
  }
  if (action == "openPairing") {
    const bool opened = startPairingWindow();
    Serial.println(opened
                       ? "{\"action\":\"openPairing\",\"accepted\":true}"
                       : "{\"action\":\"openPairing\",\"accepted\":false,\"error\":\"Wi-Fi must be connected first\"}");
    Serial.flush();
    return;
  }

  if (action == "updateWifi") {
    if (!config.provisioned || config.deviceId.length() == 0 || config.deviceToken.length() < 40) {
      Serial.println("Wi-Fi update rejected: device is not provisioned yet. Run First-Time USB Setup first.");
      Serial.flush();
      return;
    }
    const String expectedDeviceId = doc["expectedDeviceId"] | "";
    if (expectedDeviceId.length() > 0 && expectedDeviceId != config.deviceId) {
      Serial.println("Wi-Fi update rejected: connected ESP8266 does not match the selected controller.");
      Serial.flush();
      return;
    }
    const String nextSsid = doc["ssid"] | "";
    const String nextPassword = doc["password"] | "";
    if (!HyperFlow::validateWifiCredentials(nextSsid.c_str(), nextSsid.length(), nextPassword.c_str(), nextPassword.length())) {
      Serial.println("Wi-Fi update rejected: invalid 2.4 GHz SSID or WPA2 password (empty or 8-63 chars).");
      Serial.flush();
      return;
    }
    // Preserve existing deviceId, deviceToken, setupSecret, calibration, and safety interlocks.
    DeviceConfig next = config;
    next.wifiSsid = nextSsid;
    next.wifiPassword = nextPassword;
    next.mode = 0;
    if (!saveDeviceConfig(next)) {
      Serial.println("Wi-Fi update failed: flash storage unavailable");
      Serial.flush();
      return;
    }
    config = next;
    Serial.printf("Wi-Fi updated. Device: HyperFlow-%06X. Restarting controller.\n", ESP.getChipId());
    Serial.flush();
    delay(250);
    ESP.restart();
    return;
  }

  if (action == "factorySetup") {
    const String setupSecret = doc["setupSecret"] | "";
    if (setupSecret.length() < 16 || setupSecret.length() > 63) {
      Serial.println("Provisioning rejected: setup password must be 16-63 characters");
      Serial.flush();
      return;
    }
    DeviceConfig next = config;
    next.setupSecret = setupSecret;
    next.pendingSetupSecret = "";
    if (!saveDeviceConfig(next)) {
      Serial.println("Provisioning failed: flash storage unavailable");
      Serial.flush();
      return;
    }
    config = next;
    Serial.printf("Setup bootstrap saved. Setup network: HyperFlow-%06X. Restarting controller.\n", ESP.getChipId());
    Serial.flush();
    delay(250);
    ESP.restart();
    return;
  }

  DeviceConfig next = config;
  if (!validProvision(doc, next)) {
    Serial.println("Provisioning rejected: fields or calibration invalid");
    Serial.flush();
    return;
  }
  if (!saveDeviceConfig(next)) {
    Serial.println("Provisioning failed: flash storage unavailable");
    Serial.flush();
    return;
  }
  Serial.printf("Provisioning saved. Device: HyperFlow-%06X. Restarting controller.\n", ESP.getChipId());
  Serial.flush();
  delay(250);
  ESP.restart();
}

bool serialBusyRecently(uint32_t now) {
  return Serial.available() > 0 || (lastSerialRxMs != 0 && static_cast<uint32_t>(now - lastSerialRxMs) < SERIAL_PRIORITY_HOLD_MS);
}

void pollSerialProvisioning() {
  static char lineBuf[HyperFlow::SerialLineAccumulator::MAX_LINE_BYTES + 1];
  while (Serial.available() > 0) {
    lastSerialRxMs = millis();
    const int raw = Serial.read();
    if (raw < 0) break;
    size_t lineLen = 0;
    const HyperFlow::LineFeedResult result =
        serialAccumulator.feed(static_cast<char>(raw), lineBuf, sizeof(lineBuf), lineLen);
    if (result == HyperFlow::LineFeedResult::Overflow) {
      Serial.println("Provisioning rejected: payload too large");
      Serial.flush();
    } else if (result == HyperFlow::LineFeedResult::Complete && lineLen > 0) {
      handleProvisioningCommand(lineBuf);
    }
  }
}

void updateFaults(uint32_t now) {
  state.faults &= FaultMaxRuntime; // Runtime cutoff remains latched until service/reset.
  if (!config.provisioned) state.faults |= FaultUnprovisioned;
  if (!HF_HAS_FLOAT_SWITCHES || !config.floatPolarityVerified) state.faults |= FaultFloatConfig;
  if (!config.relayPolarityVerified) state.faults |= FaultRelayConfig;
  if (state.overflow == FloatState::Tripped || state.overflow == FloatState::Fault) state.faults |= FaultOverflow;
  if (state.sourceLow == FloatState::Tripped || state.sourceLow == FloatState::Fault) state.faults |= FaultSourceLow;
  if (state.sensor != SensorState::Ok) state.faults |= FaultUltrasonic;
  const bool staleAfterWarmup =
      (state.readingAtMs == 0) ? (now > HEARTBEAT_STALE_MS)
                               : (static_cast<uint32_t>(now - state.readingAtMs) > HEARTBEAT_STALE_MS);
  if (staleAfterWarmup) state.faults |= FaultStaleReading;
  if (!network.timeSynced()) state.faults |= FaultNotTimeSynced;
}

bool safetyOk(uint32_t now) {
  HyperFlow::SafetyInputs input{
      config.provisioned,
      HF_HAS_FLOAT_SWITCHES && config.floatPolarityVerified,
      floats.overflowNormal(),
      floats.sourceAvailable(),
      state.sensor == SensorState::Ok,
      state.readingAtMs != 0 && static_cast<uint32_t>(now - state.readingAtMs) <= HEARTBEAT_STALE_MS,
      (state.faults & FaultMaxRuntime) != 0,
      config.relayPolarityVerified,
  };
  return HyperFlow::mayRunPump(input);
}

void loopOnce() {
  pollSerialProvisioning();
  const uint32_t now = millis();
  updateProvisioningButton(now);
  serviceLocalPairing(now);
  if (!config.provisioned) {
    pump.forceOff(now, state);
    lcd.update(now, config, state, HyperFlow::WifiConnectionState::WifiNotConfigured, false);
    const bool blinkOn = ((now / 500UL) % 2UL) == 0UL;
    digitalWrite(Pins::BlueLed, (BLUE_LED_ACTIVE_LOW ? !blinkOn : blinkOn) ? HIGH : LOW);
    pollSerialProvisioning();
    yield();
    return;
  }
  network.updateWifi(now, config);
  pollSerialProvisioning();
  serviceLocalPairing(millis());
  sensor.update(now, config, state);
  floats.update(now, config, state);
#if HF_HAS_FLOAT_SWITCHES
  if (emergencyStopSeen) {
    emergencyStopSeen = false;
    pump.forceOff(now, state);
  }
#endif
  if (state.readingAtMs != 0 && static_cast<uint32_t>(now - state.readingAtMs) > HEARTBEAT_STALE_MS) {
    state.sensor = SensorState::Fault;
  }
  updateFaults(now);
  state.safetyReady = safetyOk(now);
  if (!state.safetyReady) pump.forceOff(now, state);
  else pump.update(now, config, state, true, floats.overflowNormal(), floats.sourceAvailable());

  bool madeCloudRequest = false;
  // Prioritize pending USB serial commands so incoming handshake/provisioning bytes are never
  // queued behind a synchronous DNS/TLS round-trip.
  const uint32_t requestNow = millis();
  if (!serialBusyRecently(requestNow) && static_cast<int32_t>(requestNow - nextTelemetryAt) >= 0) {
    if (network.submitTelemetry(config, state)) backendAuthenticated = true;
    else if (network.backendAuthRejected()) backendAuthenticated = false;
    nextTelemetryAt = millis() + TELEMETRY_INTERVAL_MS;
    madeCloudRequest = network.connected() && network.timeSynced();
  }
  pollSerialProvisioning();
  serviceLocalPairing(millis());
  // Do not run two synchronous TLS requests in one pass. Each may take 8 s, starving USB serial
  // command handling and delaying the first telemetry heartbeat on a cold Render wake-up.
  // Also skip command/config polling while waiting on a wireless claim or after backend auth rejection.
  const uint32_t pollNow = millis();
  if (!madeCloudRequest && !serialBusyRecently(pollNow) && !(pairingWindowActive && !backendAuthenticated) &&
      !network.backendAuthRejected() && network.connected() && network.timeSynced()) {
    if (static_cast<int32_t>(pollNow - nextCommandPollAt) >= 0) {
      JsonDocument response;
      if (network.pollCommand(config, response)) processCloudCommand(response, config, state, pump, network, state.safetyReady);
      nextCommandPollAt = millis() + COMMAND_POLL_INTERVAL_MS;
      madeCloudRequest = true;
      serviceLocalPairing(millis());
    } else if (static_cast<int32_t>(now - nextConfigSyncAt) >= 0) {
      network.syncConfig(config, state);
      nextConfigSyncAt = millis() + CONFIG_SYNC_INTERVAL_MS;
      madeCloudRequest = true;
      serviceLocalPairing(millis());
    }
  }
  // D0 is an active-low status LED: steady on means associated, blinking means waiting for Wi-Fi.
  const bool wifiConnected = network.connected();
  const bool wifiStatusLedOn = wifiConnected || ((now / 500UL) % 2UL == 0UL);
  digitalWrite(Pins::BlueLed, (BLUE_LED_ACTIVE_LOW ? !wifiStatusLedOn : wifiStatusLedOn) ? HIGH : LOW);
  lcd.update(now, config, state, network.wifiState(), backendAuthenticated);
  pollSerialProvisioning();
  yield();
}
}  // namespace

void setup() {
  // Expand UART RX ring buffer from default 256 bytes to 2048 bytes so full provisioning JSON
  // payloads (~350-500 bytes) never overflow HardwareSerial before loop() drains them.
  Serial.setRxBufferSize(2048);
  Serial.begin(115200);
  // Keep the relay GPIO high-impedance until its persisted polarity is known.
  // Pump and relay remain strictly OFF during Wi-Fi testing and unverified setups.
  pinMode(Pins::PumpRelay, INPUT);
  pinMode(Pins::BlueLed, OUTPUT);
#if HF_HAS_PROVISION_BUTTON
  pinMode(Pins::ProvisionButton, INPUT_PULLUP);
#endif
  digitalWrite(Pins::BlueLed, BLUE_LED_ACTIVE_LOW ? HIGH : LOW);
  lcd.begin();
  sensor.begin();
  const bool loaded = loadDeviceConfig(config);
  pump.begin(config, state);
  if (!loaded) {
    config.provisioned = false;
    state.faults |= FaultUnprovisioned;
    Serial.println("HyperFlow 1.0.0: unprovisioned (WIFI_NOT_CONFIGURED); pump output OFF");
  } else {
    floats.begin(config);
#if HF_HAS_FLOAT_SWITCHES
    if (config.relayPolarityVerified) {
      attachInterrupt(digitalPinToInterrupt(Pins::OverflowFloat), floatInterrupt, CHANGE);
      attachInterrupt(digitalPinToInterrupt(Pins::SourceLowFloat), floatInterrupt, CHANGE);
    }
#endif
    network.begin(config);
    discoveryStarted = discoveryUdp.begin(45834);
    Serial.println("HyperFlow 1.0.0: provision loaded; pump output OFF until local safety checks pass");
  }
  Serial.flush();
}

void loop() { loopOnce(); }
