#pragma once
#include <stdint.h>

namespace HyperFlow {
class DebouncedInput {
 public:
  void begin(bool safeLevel, uint32_t now, uint32_t debounceMs = 500);
  bool update(bool safeLevel, uint32_t now);
  bool stableSafe() const { return stableSafe_; }
 private:
  bool candidateSafe_ = false;
  bool stableSafe_ = false;
  uint32_t changedAt_ = 0;
  uint32_t debounceMs_ = 500;
};

struct SafetyInputs {
  bool provisioned;
  bool floatPolarityVerified;
  bool overflowNormal;
  bool sourceAvailable;
  bool sensorValid;
  bool sensorFresh;
  bool maxRuntimeExceeded;
  bool relayPolarityVerified;
};

bool mayRunPump(const SafetyInputs& inputs);
bool automaticPumpRequest(bool currentRequest, float levelPct, float startPct, float stopPct);
bool sensorValueValid(float distanceCm, float emptyDistanceCm, float fullDistanceCm);
float levelFromDistance(float distanceCm, float emptyDistanceCm, float fullDistanceCm);
bool pumpRuntimeExceeded(uint32_t now, uint32_t startedAt, uint32_t maxRuntimeSeconds);
bool pumpRestartReady(uint32_t now, uint32_t stoppedAt, uint32_t minimumOffSeconds);
bool commandNotExpired(uint64_t nowEpochMs, uint64_t expiresAtEpochMs);
}
