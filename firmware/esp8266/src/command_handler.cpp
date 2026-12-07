#include "command_handler.h"
#include "safety_logic.h"
#include <math.h>
#include <time.h>

void processCloudCommand(JsonDocument& response, DeviceConfig& config, DeviceState& state,
                         PumpController& pump, NetworkManager& network, bool safetyOk) {
  JsonObject command = response["command"].as<JsonObject>();
  const String id = command["id"] | "";
  const uint64_t expiresAt = command["expiresAt"] | 0ULL;
  JsonObject payload = command["payload"].as<JsonObject>();
  JsonObject parameters = payload["parameters"].as<JsonObject>();
  const String type = payload["type"] | "";
  static String lastHandledCommandId;
  if (id.length() == 0 || !HyperFlow::commandNotExpired(static_cast<uint64_t>(time(nullptr)) * 1000ULL, expiresAt) || id == lastHandledCommandId) return;

  if (!network.acknowledge(config, id, "ACKNOWLEDGED", "Validated by physical controller")) return;
  lastHandledCommandId = id;
  bool accepted = false;
  const char* result = "Unsupported command";

  if (type == "PUMP_STOP") {
    state.mode = PumpMode::Manual;
    const char* reason;
    accepted = pump.request(false, reason, millis(), config, state, safetyOk);
    result = reason;
  } else if (type == "PUMP_START") {
    state.mode = PumpMode::Manual;
    const char* reason;
    accepted = pump.request(true, reason, millis(), config, state, safetyOk);
    result = reason;
  } else if (type == "SET_MODE") {
    const String mode = parameters["mode"] | "";
    if (mode == "AUTO") { state.mode = PumpMode::Auto; accepted = true; result = "Automatic mode selected; local safety remains authoritative"; }
    else if (mode == "MANUAL") { state.mode = PumpMode::Manual; accepted = true; result = "Manual mode selected; local safety remains authoritative"; }
  } else if (type == "UPDATE_CONFIG") {
    DeviceConfig next = config;
    bool valid = true;
    if (!parameters["pumpOnPct"].isNull() || !parameters["pumpOffPct"].isNull()) {
      const int start = parameters["pumpOnPct"] | static_cast<int>(next.pumpOnPct);
      const int stop = parameters["pumpOffPct"] | static_cast<int>(next.pumpOffPct);
      if (start >= 1 && start < stop && stop <= 99) {
        next.pumpOnPct = static_cast<uint8_t>(start);
        next.pumpOffPct = static_cast<uint8_t>(stop);
      } else {
        valid = false;
      }
    }
    if (!parameters["maxRuntimeSeconds"].isNull()) {
      const uint32_t maxRun = parameters["maxRuntimeSeconds"] | 0UL;
      if (maxRun >= 60 && maxRun <= 86400) next.maxRuntimeSeconds = maxRun;
      else valid = false;
    }
    if (!parameters["emptyDistanceCm"].isNull() || !parameters["fullDistanceCm"].isNull() || !parameters["tankHeightCm"].isNull()) {
      const float emptyCm = parameters["emptyDistanceCm"] | next.emptyDistanceCm;
      const float fullCm = parameters["fullDistanceCm"] | next.fullDistanceCm;
      const float heightCm = parameters["tankHeightCm"] | next.tankHeightCm;
      if (isfinite(emptyCm) && isfinite(fullCm) && isfinite(heightCm) &&
          emptyCm > fullCm && emptyCm <= 450.0f && fullCm >= 2.0f &&
          (emptyCm - fullCm) >= 3.0f && heightCm > 0.0f && heightCm <= 400.0f) {
        next.emptyDistanceCm = emptyCm;
        next.fullDistanceCm = fullCm;
        next.tankHeightCm = heightCm;
      } else {
        valid = false;
      }
    }
    if (!parameters["capacityLitres"].isNull()) {
      const float cap = parameters["capacityLitres"] | 0.0f;
      if (isfinite(cap) && cap > 0.0f) {
        next.capacityLitres = cap;
        next.volumeConfigured = true;
      } else if (cap == 0.0f) {
        next.capacityLitres = 0.0f;
        next.volumeConfigured = false;
      }
    }
    if (parameters["controllerName"].is<const char*>()) {
      String cname = parameters["controllerName"].as<String>();
      cname.trim();
      if (cname.length() > 0 && cname.length() <= 40) next.deviceName = cname;
    } else if (parameters["tankName"].is<const char*>()) {
      String tname = parameters["tankName"].as<String>();
      tname.trim();
      if (tname.length() > 0 && tname.length() <= 40) next.deviceName = tname;
    }
    if (parameters["mode"].is<const char*>()) {
      const String mode = parameters["mode"].as<String>();
      if (mode == "AUTO") state.mode = PumpMode::Auto;
      else if (mode == "MANUAL") state.mode = PumpMode::Manual;
    }
    if (valid) {
      accepted = saveDeviceConfig(next);
      if (accepted) config = next;
      result = accepted ? "Configuration saved" : "Configuration could not be persisted";
    } else {
      result = "Invalid pump thresholds, calibration, or runtime limits";
    }
  }

  if (!accepted) {
    const bool stillOff = !state.relayOn;
    network.acknowledge(config, id, "REJECTED", result);
    if (!stillOff) pump.forceOff(millis(), state);
    return;
  }

  network.acknowledge(config, id, "COMPLETED", result);
}
