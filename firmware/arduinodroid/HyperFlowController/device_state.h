#pragma once
#include <Arduino.h>

enum class FloatState : uint8_t { Unknown, Normal, Tripped, Fault };
enum class SensorState : uint8_t { Missing, Fault, Ok };
enum class PumpMode : uint8_t { Auto, Manual };

struct DeviceState {
  float distanceCm = NAN;
  float levelPct = NAN;
  uint32_t readingAtMs = 0;
  SensorState sensor = SensorState::Missing;
  FloatState overflow = FloatState::Unknown;
  FloatState sourceLow = FloatState::Unknown;
  PumpMode mode = PumpMode::Auto;
  bool requestedOn = false;
  bool relayOn = false;
  bool safetyReady = false;
  uint32_t pumpStartedAtMs = 0;
  uint32_t lastPumpStoppedAtMs = 0;
  uint32_t faults = 0;
  uint32_t sequenceNumber = 0;
};

enum FaultCode : uint32_t {
  FaultNone = 0,
  FaultUnprovisioned = 1u << 0,
  FaultFloatConfig = 1u << 1,
  FaultOverflow = 1u << 2,
  FaultSourceLow = 1u << 3,
  FaultUltrasonic = 1u << 4,
  FaultStaleReading = 1u << 5,
  FaultMaxRuntime = 1u << 6,
  FaultRelayConfig = 1u << 7,
  FaultNotTimeSynced = 1u << 8,
};
