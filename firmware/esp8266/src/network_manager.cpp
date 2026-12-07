#include "network_manager.h"
#include "gts_root_r4.h"
#include <ESP8266HTTPClient.h>
#include <ESP8266WiFi.h>
#include <WiFiClientSecureBearSSL.h>
#include <sys/time.h>
#include <time.h>

namespace {
constexpr char API_HOST[] = "hyperflow-backend-rsox.onrender.com";
constexpr char API_ROOT[] = "https://hyperflow-backend-rsox.onrender.com";
// Render cold starts + BearSSL TLS handshake on 80 MHz ESP8266 need > 1.5s,
// while BearSSL session resumption + cached DNS keeps normal calls under ~1s.
constexpr uint16_t REQUEST_TIMEOUT_MS = 7000;
constexpr uint32_t DNS_TIMEOUT_MS = 2500;
constexpr uint32_t DNS_CACHE_TTL_MS = 300000;
constexpr uint32_t NTP_FAST_CHECK_MS = 500;
constexpr uint32_t NTP_SYNCED_CHECK_MS = 30000;
constexpr uint32_t NTP_REKICK_MS = 8000;
constexpr uint32_t HTTP_TIME_FALLBACK_AFTER_MS = 4000;
constexpr uint32_t HTTP_TIME_FALLBACK_RETRY_MS = 12000;

IPAddress cachedApiIp;
bool cachedApiIpValid = false;
uint32_t cachedApiIpAtMs = 0;
bool trustAnchorsReady = false;
BearSSL::X509List sharedTrustAnchors;
BearSSL::Session sharedTlsSession;

int64_t daysFromCivil(int y, unsigned m, unsigned d) {
  y -= m <= 2;
  const int era = (y >= 0 ? y : y - 399) / 400;
  const unsigned yoe = static_cast<unsigned>(y - era * 400);
  const unsigned doy = (153 * (m + (m > 2 ? -3 : 9)) + 2) / 5 + d - 1;
  const unsigned doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
  return static_cast<int64_t>(era) * 146097 + static_cast<int64_t>(doe) - 719468;
}

bool parseHttpDateToEpoch(const String& header, time_t& outEpoch) {
  if (header.length() < 25) return false;
  char monStr[4] = {};
  int day = 0, year = 0, hour = 0, minute = 0, second = 0;
  const int comma = header.indexOf(',');
  const char* ptr = (comma >= 0) ? (header.c_str() + comma + 1) : header.c_str();
  if (sscanf(ptr, " %d %3s %d %d:%d:%d", &day, monStr, &year, &hour, &minute, &second) != 6) {
    return false;
  }
  static const char* kMonths[12] = {"Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"};
  int month = 0;
  for (int i = 0; i < 12; ++i) {
    if (strncmp(monStr, kMonths[i], 3) == 0) {
      month = i + 1;
      break;
    }
  }
  if (month == 0 || year < 2023 || day < 1 || day > 31 || hour > 23 || minute > 59 || second > 60) {
    return false;
  }
  const int64_t days = daysFromCivil(year, static_cast<unsigned>(month), static_cast<unsigned>(day));
  const int64_t epoch = days * 86400LL + static_cast<int64_t>(hour) * 3600LL +
                        static_cast<int64_t>(minute) * 60LL + static_cast<int64_t>(second);
  if (epoch <= 1'700'000'000LL) return false;
  outEpoch = static_cast<time_t>(epoch);
  return true;
}

void ensureTrustAnchors() {
  if (!trustAnchorsReady) {
    sharedTrustAnchors.append(GTS_ROOT_R4);
    trustAnchorsReady = true;
  }
}

void startWifiConnection(const DeviceConfig& config) {
  if (config.wifiPassword.length() > 0) {
    WiFi.begin(config.wifiSsid.c_str(), config.wifiPassword.c_str());
  } else {
    WiFi.begin(config.wifiSsid.c_str());
  }
}

bool ensureApiDnsCached(char* sslErrBuf, size_t sslErrBufLen) {
  const uint32_t now = millis();
  if (cachedApiIpValid && static_cast<uint32_t>(now - cachedApiIpAtMs) < DNS_CACHE_TTL_MS) {
    return true;
  }
  IPAddress resolvedIp;
  if (!WiFi.hostByName(API_HOST, resolvedIp, DNS_TIMEOUT_MS)) {
    cachedApiIpValid = false;
    if (sslErrBuf != nullptr && sslErrBufLen > 0) {
      snprintf(sslErrBuf, sslErrBufLen, "DNS lookup failed");
    }
    return false;
  }
  cachedApiIp = resolvedIp;
  cachedApiIpValid = true;
  cachedApiIpAtMs = now;
  return true;
}

int executeHttpsOnce(
    const DeviceConfig* config,
    const String& path,
    const String* postBody,
    String* response,
    bool collectDateHeader,
    uint16_t rxBufSize,
    int& sslErrCode,
    char* sslErrBuf,
    size_t sslErrBufLen) {
  sslErrCode = 0;
  if (sslErrBuf != nullptr && sslErrBufLen > 0) sslErrBuf[0] = '\0';
  if (WiFi.status() != WL_CONNECTED) return -1;
  if (!ensureApiDnsCached(sslErrBuf, sslErrBufLen)) return -1;

  ensureTrustAnchors();
  BearSSL::WiFiClientSecure client;
  client.setTrustAnchors(&sharedTrustAnchors);
  client.setSession(&sharedTlsSession);
  const time_t nowEpoch = time(nullptr);
  if (nowEpoch > 1'700'000'000) {
    client.setX509Time(nowEpoch);
  }
  client.setBufferSizes(rxBufSize, 1024);
  client.setTimeout(REQUEST_TIMEOUT_MS);

  HTTPClient http;
  http.setReuse(false);
  http.setTimeout(REQUEST_TIMEOUT_MS);
  if (!http.begin(client, path)) return -2;
  if (collectDateHeader) {
    static const char* kDateHeaders[] = {"Date"};
    http.collectHeaders(kDateHeaders, 1);
  }
  http.addHeader("Accept", "application/json");
  if (config != nullptr) {
    http.addHeader("X-Device-ID", config->deviceId);
    http.addHeader("X-Device-Token", config->deviceToken);
  }
  if (postBody != nullptr) {
    http.addHeader("Content-Type", "application/json");
  }

  const int code = postBody != nullptr ? http.POST(*postBody) : http.GET();
  if (collectDateHeader && code > 0 && time(nullptr) <= 1'700'000'000) {
    time_t serverEpoch = 0;
    if (parseHttpDateToEpoch(http.header("Date"), serverEpoch)) {
      timeval tv{serverEpoch, 0};
      settimeofday(&tv, nullptr);
    }
  }
  if (code <= 0) {
    sslErrCode = client.getLastSSLError(sslErrBuf, sslErrBufLen);
    cachedApiIpValid = false;
  } else if (response != nullptr) {
    *response = http.getString();
  }
  http.end();
  return code;
}

int runHttpsRequest(
    const DeviceConfig& config,
    const String& path,
    const String* postBody,
    String* response,
    int& sslErrCode,
    char* sslErrBuf,
    size_t sslErrBufLen) {
  int code = executeHttpsOnce(&config, path, postBody, response, false, 4096, sslErrCode, sslErrBuf, sslErrBufLen);
  if (code <= 0 && sslErrBuf != nullptr && strstr(sslErrBuf, "too large") != nullptr) {
    code = executeHttpsOnce(&config, path, postBody, response, false, 8192, sslErrCode, sslErrBuf, sslErrBufLen);
  }
  return code;
}
}  // namespace

void NetworkManager::begin(const DeviceConfig& config, bool keepProvisioningAp) {
  WiFi.persistent(false);
  // Disable light-sleep to prevent intermittent drops on Android mobile hotspots and routers.
  WiFi.setSleepMode(WIFI_NONE_SLEEP);
  WiFi.mode(keepProvisioningAp ? WIFI_AP_STA : WIFI_STA);
  WiFi.setAutoReconnect(true);

  wasEverConnected_ = false;
  wasConnectedLastTick_ = false;
  pendingReconnectEvent_ = false;
  backendAuthRejected_ = false;
  lastWifiDisconnectReason_ = 0;
  disconnectHandler_ = WiFi.onStationModeDisconnected([this](const WiFiEventStationModeDisconnected& event) {
    lastWifiDisconnectReason_ = static_cast<uint16_t>(event.reason);
  });
  lastHttpStatus_ = 0;
  lastTelemetryHttpStatus_ = 0;
  lastSslErrorCode_ = 0;
  lastSslError_[0] = '\0';
  telemetryChecks_ = 0;
  telemetryAttempts_ = 0;
  telemetryStateCode_ = "WAITING_FOR_WIFI";
  retryDelayMs_ = HyperFlow::WIFI_INITIAL_RETRY_MS;
  timeSynced_ = false;
  nextTimeCheckMs_ = 0;
  wifiConnectedAtMs_ = 0;
  lastNtpTriggerMs_ = 0;
  lastHttpTimeFallbackMs_ = 0;
  ntpTriggeredForLink_ = false;
  char bootIdBuf[20];
  snprintf(bootIdBuf, sizeof(bootIdBuf), "%06x-%08lx", ESP.getChipId(), static_cast<unsigned long>(micros()));
  bootId_ = bootIdBuf;

  if (!config.provisioned || config.wifiSsid.length() == 0) {
    wifiState_ = HyperFlow::WifiConnectionState::WifiNotConfigured;
    WiFi.disconnect(false);
    return;
  }

  wifiState_ = HyperFlow::WifiConnectionState::Connecting;
  startWifiConnection(config);
  // Give the initial Wi-Fi association + DHCP handshake a full window before any forced retry.
  nextWifiAttemptMs_ = millis() + HyperFlow::WIFI_INITIAL_RETRY_MS;
  Serial.printf("HyperFlow Wi-Fi: state=%s ssid=%s\n", HyperFlow::wifiStateCode(wifiState_), config.wifiSsid.c_str());
}

void NetworkManager::triggerTimeSync(uint32_t now) {
  configTime(0, 0, "time.google.com", "time.cloudflare.com", "pool.ntp.org");
  lastNtpTriggerMs_ = now;
  ntpTriggeredForLink_ = true;
}

bool NetworkManager::connected() const { return WiFi.status() == WL_CONNECTED; }

void NetworkManager::updateWifi(uint32_t now, const DeviceConfig& config) {
  const bool ssidConfigured = config.wifiSsid.length() > 0;
  if (!config.provisioned || !ssidConfigured) {
    wifiState_ = HyperFlow::WifiConnectionState::WifiNotConfigured;
    return;
  }

  const wl_status_t raw = WiFi.status();
  const bool isConnected = raw == WL_CONNECTED;
  if (isConnected) {
    if (!wasConnectedLastTick_) {
      if (wasEverConnected_) pendingReconnectEvent_ = true;
      wifiConnectedAtMs_ = now;
      cachedApiIpValid = false;
      triggerTimeSync(now);
    } else if (!ntpTriggeredForLink_) {
      triggerTimeSync(now);
    }
    wasEverConnected_ = true;
    wasConnectedLastTick_ = true;
    retryDelayMs_ = HyperFlow::WIFI_INITIAL_RETRY_MS;
  } else {
    wasConnectedLastTick_ = false;
    ntpTriggeredForLink_ = false;
    wifiConnectedAtMs_ = 0;
  }

  const HyperFlow::WifiConnectionState nextState = HyperFlow::resolveWifiConnectionState(
      config.provisioned,
      ssidConfigured,
      isConnected,
      raw == WL_WRONG_PASSWORD || HyperFlow::wifiDisconnectIndicatesAuthenticationFailure(wifiDisconnectReason()),
      raw == WL_CONNECT_FAILED,
      raw == WL_NO_SSID_AVAIL || HyperFlow::wifiDisconnectIndicatesMissingNetwork(wifiDisconnectReason()),
      wasEverConnected_,
      backendAuthRejected_);

  if (nextState != wifiState_) {
    wifiState_ = nextState;
    // Never log passwords or device tokens; only log non-sensitive state and SSID.
    Serial.printf("HyperFlow Wi-Fi: state=%s ssid=%s\n", HyperFlow::wifiStateCode(wifiState_), config.wifiSsid.c_str());
  }

  if (!isConnected && static_cast<int32_t>(now - nextWifiAttemptMs_) >= 0) {
    WiFi.disconnect(false);
    startWifiConnection(config);
    retryDelayMs_ = HyperFlow::nextWifiRetryDelayMs(retryDelayMs_, wifiState_);
    nextWifiAttemptMs_ = now + retryDelayMs_;
  }

  if (static_cast<int32_t>(now - nextTimeCheckMs_) >= 0) {
    timeSynced_ = time(nullptr) > 1'700'000'000;
    if (isConnected && !timeSynced_) {
      if (static_cast<uint32_t>(now - lastNtpTriggerMs_) >= NTP_REKICK_MS) {
        triggerTimeSync(now);
      }
      if (Serial.available() == 0 &&
          wifiConnectedAtMs_ != 0 &&
          static_cast<uint32_t>(now - wifiConnectedAtMs_) >= HTTP_TIME_FALLBACK_AFTER_MS &&
          (lastHttpTimeFallbackMs_ == 0 || static_cast<uint32_t>(now - lastHttpTimeFallbackMs_) >= HTTP_TIME_FALLBACK_RETRY_MS)) {
        lastHttpTimeFallbackMs_ = now;
        executeHttpsOnce(
            nullptr,
            String(API_ROOT) + "/v1/health",
            nullptr,
            nullptr,
            true,
            4096,
            lastSslErrorCode_,
            lastSslError_,
            sizeof(lastSslError_));
        timeSynced_ = time(nullptr) > 1'700'000'000;
      }
    }
    nextTimeCheckMs_ = now + (timeSynced_ ? NTP_SYNCED_CHECK_MS : NTP_FAST_CHECK_MS);
  }
}

namespace {
HyperFlow::FloatReportState toReportState(FloatState s) {
  switch (s) {
    case FloatState::Normal: return HyperFlow::FloatReportState::Normal;
    case FloatState::Tripped: return HyperFlow::FloatReportState::Tripped;
    case FloatState::Fault: return HyperFlow::FloatReportState::Fault;
    case FloatState::Unknown:
    default: return HyperFlow::FloatReportState::Unknown;
  }
}
}  // namespace

bool NetworkManager::submitTelemetry(const DeviceConfig& config, DeviceState& s) {
  ++telemetryChecks_;
  if (!connected()) {
    telemetryStateCode_ = "WAITING_FOR_WIFI";
    return false;
  }
  if (!timeSynced_) {
    telemetryStateCode_ = "WAITING_FOR_TIME_SYNC";
    return false;
  }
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
  const HyperFlow::FloatReportState overflowReport = toReportState(s.overflow);
  const HyperFlow::FloatReportState sourceReport = toReportState(s.sourceLow);
  doc["floatSwitch"] = HyperFlow::aggregateFloatStateCode(overflowReport, sourceReport);
  doc["overflowFloatState"] = HyperFlow::floatStateCode(overflowReport);
  doc["sourceLowFloatState"] = HyperFlow::floatStateCode(sourceReport);
  doc["safetyState"] = s.safetyReady ? "READY" : "BLOCKED";
  doc["ultrasonicStatus"] = s.sensor == SensorState::Ok ? "OK" : s.sensor == SensorState::Missing ? "MISSING" : "FAULT";
  doc["uptimeSeconds"] = millis() / 1000;
  const int32_t rssi = WiFi.RSSI();
  if (rssi >= -127 && rssi <= 0) {
    doc["wifiRssi"] = rssi;
  }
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
  if (pendingReconnectEvent_) {
    eventCategory = "DEVICE_RECONNECTED";
    eventMessage = "Controller reconnected to Wi-Fi and resumed backend heartbeats.";
  } else if (safetyChanged) {
    if (s.faults & FaultOverflow) { eventCategory = "OVERFLOW_WARNING"; eventMessage = "Overflow input is unsafe; pump relay forced off."; }
    else if (s.faults & FaultSourceLow) { eventCategory = "SOURCE_TANK_EMPTY"; eventMessage = "Source-low input is unsafe; pump relay forced off."; }
    else if (s.faults & FaultMaxRuntime) { eventCategory = "PUMP_RUNTIME_EXCEEDED"; eventMessage = "Maximum run time reached; pump relay forced off and latched."; }
    else if (s.faults & (FaultUltrasonic | FaultStaleReading)) { eventCategory = "SENSOR_FAILURE"; eventMessage = "Level sensor is missing, invalid, or stale; pump relay forced off."; }
    else if (s.faults & (FaultFloatConfig | FaultRelayConfig)) {
      eventCategory = "SAFETY_EVENT";
      eventMessage = "Float switches not installed/verified or relay polarity unverified; pump remains interlocked.";
    }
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
  ++telemetryAttempts_;
  const int prevTelemetryStatus = lastTelemetryHttpStatus_;
  const int code = runHttpsRequest(
      config, String(API_ROOT) + "/v1/device/telemetry", &body, nullptr, lastSslErrorCode_, lastSslError_, sizeof(lastSslError_));
  lastTelemetryHttpStatus_ = code;
  lastHttpStatus_ = code;
  if (code == 401 || code == 403) {
    backendAuthRejected_ = true;
    wifiState_ = HyperFlow::WifiConnectionState::AuthFailed;
    telemetryStateCode_ = "AUTH_REJECTED";
    Serial.println("HyperFlow Cloud: device authentication rejected by backend");
    return false;
  }
  const bool accepted = code >= 200 && code < 300;
  if (accepted) {
    telemetryStateCode_ = "ACCEPTED";
  } else if (code <= 0) {
    telemetryStateCode_ = lastSslErrorCode_ != 0 ? "TLS_ERROR" : "CONNECT_ERROR";
    if (code != prevTelemetryStatus) {
      Serial.printf("HyperFlow Cloud: telemetry request failed (code=%d, ssl=%d: %s)\n", code, lastSslErrorCode_, lastSslError_);
    }
  } else {
    telemetryStateCode_ = "HTTP_ERROR";
    if (code != prevTelemetryStatus) {
      Serial.printf("HyperFlow Cloud: telemetry rejected (http=%d)\n", code);
    }
  }
  if (accepted) {
    backendAuthRejected_ = false;
    pendingReconnectEvent_ = false;
    lastReportedFaults_ = s.faults;
    relayReported_ = s.relayOn;
    relayReportInitialized_ = true;
  }
  return accepted;
}

bool NetworkManager::syncConfig(DeviceConfig& config, DeviceState& state) {
  String response;
  const int code = runHttpsRequest(
      config, String(API_ROOT) + "/v1/device/config", nullptr, &response, lastSslErrorCode_, lastSslError_, sizeof(lastSslError_));
  lastHttpStatus_ = code;
  if (code == 401 || code == 403) {
    backendAuthRejected_ = true;
    wifiState_ = HyperFlow::WifiConnectionState::AuthFailed;
    return false;
  }
  JsonDocument doc;
  if (code != 200 || deserializeJson(doc, response) != DeserializationError::Ok) return false;
  backendAuthRejected_ = false;
  JsonObject cfg = doc["configuration"].as<JsonObject>();
  if (cfg.isNull()) return false;

  const int on = cfg["pumpOnPct"] | -1;
  const int off = cfg["pumpOffPct"] | -1;
  const uint32_t maxRun = cfg["maxRuntimeSeconds"] | 0UL;
  const String mode = cfg["mode"] | "";
  if (mode == "AUTO" || mode == "MANUAL") {
    if (lastConfigMode_.length() == 0) {
      lastConfigMode_ = mode;
    } else if (mode != lastConfigMode_) {
      lastConfigMode_ = mode;
      if (mode == "AUTO") state.mode = PumpMode::Auto;
      else if (mode == "MANUAL") state.mode = PumpMode::Manual;
    }
  }

  if (on >= 1 && on < off && off <= 99 && maxRun >= 60 && maxRun <= 86400) {
    const bool changed =
        (on != config.pumpOnPct) || (off != config.pumpOffPct) || (maxRun != config.maxRuntimeSeconds);
    if (changed) {
      config.pumpOnPct = static_cast<uint8_t>(on);
      config.pumpOffPct = static_cast<uint8_t>(off);
      config.maxRuntimeSeconds = maxRun;
      saveDeviceConfig(config);
    }
  }
  return true;
}

bool NetworkManager::pollCommand(const DeviceConfig& config, JsonDocument& command) {
  String response;
  const int code = runHttpsRequest(
      config, String(API_ROOT) + "/v1/device/commands/next", nullptr, &response, lastSslErrorCode_, lastSslError_, sizeof(lastSslError_));
  lastHttpStatus_ = code;
  if (code == 401 || code == 403) {
    backendAuthRejected_ = true;
    wifiState_ = HyperFlow::WifiConnectionState::AuthFailed;
    return false;
  }
  if (code != 200 || deserializeJson(command, response) != DeserializationError::Ok) return false;
  backendAuthRejected_ = false;
  return !command["command"].isNull();
}

bool NetworkManager::acknowledge(const DeviceConfig& config, const String& id, const char* status, const char* result) {
  JsonDocument doc;
  doc["status"] = status;
  doc["result"] = result;
  String body;
  serializeJson(doc, body);
  const int code = runHttpsRequest(
      config, String(API_ROOT) + "/v1/device/commands/" + id + "/ack", &body, nullptr, lastSslErrorCode_, lastSslError_, sizeof(lastSslError_));
  return code >= 200 && code < 300;
}
