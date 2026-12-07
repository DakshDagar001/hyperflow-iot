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
    const int start = parameters["pumpOnPct"] | -1;
    const int stop = parameters["pumpOffPct"] | -1;
    const uint32_t maxRun = parameters["maxRuntimeSeconds"] | 0UL;
    if (start >= 1 && start < stop && stop <= 99 && maxRun >= 60 && maxRun <= 86400) {
      config.pumpOnPct = start;
      config.pumpOffPct = stop;
      config.maxRuntimeSeconds = maxRun;
      if (parameters["mode"].is<const char*>()) {
        const String mode = parameters["mode"].as<String>();
        if (mode == "AUTO") state.mode = PumpMode::Auto;
        else if (mode == "MANUAL") state.mode = PumpMode::Manual;
      }
      accepted = saveDeviceConfig(config);
      result = accepted ? "Configuration saved" : "Configuration could not be persisted";
    } else result = "Invalid pump thresholds or runtime limits";
  }

  if (!accepted) {
    const bool stillOff = !state.relayOn;
    network.acknowledge(config, id, "REJECTED", result);
    if (!stillOff) pump.forceOff(millis(), state);
    return;
  }

  network.acknowledge(config, id, "COMPLETED", result);
}
