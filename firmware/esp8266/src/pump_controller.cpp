#include "pump_controller.h"
#include "hardware_pins.h"
#include "safety_logic.h"

namespace { void writeRelay(bool on, bool activeLow) { digitalWrite(Pins::PumpRelay, (on == activeLow) ? LOW : HIGH); } }

void PumpController::begin(const DeviceConfig& config, DeviceState& state) {
  relayActiveLow_ = config.relayActiveLow;
  relayOutputConfigured_ = config.relayPolarityVerified;
  maxRuntimeLatched_ = config.runtimeFaultLatched;
  if (relayOutputConfigured_) {
    digitalWrite(Pins::PumpRelay, config.relayActiveLow ? HIGH : LOW);
    pinMode(Pins::PumpRelay, OUTPUT);
    writeRelay(false, config.relayActiveLow);
  } else {
    // Unknown polarity is never driven: the external hardware must hold the
    // relay inactive while GPIO remains high impedance.
    pinMode(Pins::PumpRelay, INPUT);
  }
  state.relayOn = false;
  state.requestedOn = false;
  state.mode = PumpMode::Auto;
  if (maxRuntimeLatched_) state.faults |= FaultMaxRuntime;
  state.lastPumpStoppedAtMs = millis();
}

void PumpController::forceOff(uint32_t now, DeviceState& state) {
  runtimeCutoff_.detach();
  if (relayOutputConfigured_) writeRelay(false, relayActiveLow_);
  else pinMode(Pins::PumpRelay, INPUT);
  if (state.relayOn) state.lastPumpStoppedAtMs = now;
  state.relayOn = false;
  state.requestedOn = false;
}

bool PumpController::request(bool on, const char*& reason, uint32_t now, const DeviceConfig& config, DeviceState& state, bool safetyOk) {
  if (!on) { forceOff(now, state); reason = "Pump relay output is OFF"; return true; }
  if (!safetyOk) { forceOff(now, state); reason = "Safety interlock is active"; return false; }
  if (maxRuntimeLatched_) { forceOff(now, state); reason = "PUMP_RUNTIME_EXCEEDED requires local service reset"; return false; }
  if (!HyperFlow::pumpRestartReady(now, state.lastPumpStoppedAtMs, 30)) { reason = "Minimum restart delay active"; return false; }
  state.requestedOn = true;
  state.pumpStartedAtMs = now;
  writeRelay(true, relayActiveLow_);
  state.relayOn = true;
  runtimeCutoffTriggered_ = false;
  runtimeCutoff_.once_ms(config.maxRuntimeSeconds * 1000UL, [this]() {
    digitalWrite(Pins::PumpRelay, relayActiveLow_ ? HIGH : LOW);
    runtimeCutoffTriggered_ = true;
  });
  reason = "Relay output activated; motor current and water flow are unmeasured";
  return true;
}

void PumpController::update(uint32_t now, DeviceConfig& config, DeviceState& state, bool safetyOk, bool overflowNormal, bool sourceAvailable) {
  const bool runtimeExceeded = runtimeCutoffTriggered_ || (state.relayOn && HyperFlow::pumpRuntimeExceeded(now, state.pumpStartedAtMs, config.maxRuntimeSeconds));
  if (runtimeExceeded && !maxRuntimeLatched_) {
    maxRuntimeLatched_ = true; config.runtimeFaultLatched = true; saveDeviceConfig(config); state.faults |= FaultMaxRuntime;
    state.safetyReady = false;
  }
  if (!safetyOk || !overflowNormal || !sourceAvailable || runtimeExceeded || maxRuntimeLatched_) {
    forceOff(now, state); return;
  }
  if (state.mode == PumpMode::Auto && isfinite(state.levelPct)) {
    state.requestedOn = HyperFlow::automaticPumpRequest(state.relayOn, state.levelPct, config.pumpOnPct, config.pumpOffPct);
    if (state.requestedOn != state.relayOn) {
      if (state.requestedOn) {
        if (!HyperFlow::pumpRestartReady(now, state.lastPumpStoppedAtMs, 30)) { state.requestedOn = false; return; }
        state.pumpStartedAtMs = now;
      } else state.lastPumpStoppedAtMs = now;
      writeRelay(state.requestedOn, config.relayActiveLow);
      state.relayOn = state.requestedOn;
      if (state.relayOn) {
        runtimeCutoffTriggered_ = false;
        runtimeCutoff_.once_ms(config.maxRuntimeSeconds * 1000UL, [this]() {
          digitalWrite(Pins::PumpRelay, relayActiveLow_ ? HIGH : LOW);
          runtimeCutoffTriggered_ = true;
        });
      } else runtimeCutoff_.detach();
    }
  }
}
