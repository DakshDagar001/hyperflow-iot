#include "safety_logic.h"

namespace HyperFlow {
void DebouncedInput::begin(bool safeLevel, uint32_t now, uint32_t debounceMs) {
  candidateSafe_ = safeLevel;
  stableSafe_ = false;
  changedAt_ = now;
  debounceMs_ = debounceMs;
}

bool DebouncedInput::update(bool safeLevel, uint32_t now) {
  if (safeLevel != candidateSafe_) { candidateSafe_ = safeLevel; changedAt_ = now; }
  if (!safeLevel) stableSafe_ = false;
  else if (static_cast<uint32_t>(now - changedAt_) >= debounceMs_) stableSafe_ = true;
  return stableSafe_;
}

bool mayRunPump(const SafetyInputs& i) {
  return i.provisioned && i.floatPolarityVerified && i.relayPolarityVerified &&
         i.overflowNormal && i.sourceAvailable && i.sensorValid && i.sensorFresh &&
         !i.maxRuntimeExceeded;
}

bool automaticPumpRequest(bool current, float level, float start, float stop) {
  if (level <= start) return true;
  if (level >= stop) return false;
  return current;
}

bool sensorValueValid(float distance, float empty, float full) {
  return distance >= 2.0f && distance <= 400.0f && empty >= 3.0f && empty <= 450.0f &&
         full >= 2.0f && full <= 400.0f && empty - full >= 3.0f &&
         distance >= full - 5.0f && distance <= empty + 5.0f;
}

float levelFromDistance(float distance, float empty, float full) {
  if (!sensorValueValid(distance, empty, full)) return -1.0f;
  float value = (empty - distance) * 100.0f / (empty - full);
  if (value < 0.0f) value = 0.0f;
  if (value > 100.0f) value = 100.0f;
  return value;
}

bool pumpRuntimeExceeded(uint32_t now, uint32_t startedAt, uint32_t maxRuntimeSeconds) {
  return static_cast<uint32_t>(now - startedAt) >= maxRuntimeSeconds * 1000UL;
}

bool pumpRestartReady(uint32_t now, uint32_t stoppedAt, uint32_t minimumOffSeconds) {
  return static_cast<uint32_t>(now - stoppedAt) >= minimumOffSeconds * 1000UL;
}

bool commandNotExpired(uint64_t nowEpochMs, uint64_t expiresAtEpochMs) {
  return expiresAtEpochMs > nowEpochMs;
}
}
