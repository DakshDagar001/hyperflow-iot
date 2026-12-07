#pragma once
#include <ArduinoJson.h>
#include "device_config.h"
#include "device_state.h"
#include "network_manager.h"
#include "pump_controller.h"

void processCloudCommand(JsonDocument& response, DeviceConfig& config, DeviceState& state,
                         PumpController& pump, NetworkManager& network, bool safetyOk);
