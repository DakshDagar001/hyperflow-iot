#include "tank_sensor.h"
#include "hardware_pins.h"
#include "safety_logic.h"
#include <algorithm>

void TankSensor::begin() {
  pinMode(Pins::UltrasonicTrigger, OUTPUT);
  digitalWrite(Pins::UltrasonicTrigger, LOW);
  pinMode(Pins::UltrasonicEcho, INPUT);
}

float TankSensor::readDistanceCm() {
  digitalWrite(Pins::UltrasonicTrigger, LOW);
  delayMicroseconds(3);
  digitalWrite(Pins::UltrasonicTrigger, HIGH);
  delayMicroseconds(10);
  digitalWrite(Pins::UltrasonicTrigger, LOW);
  const unsigned long duration = pulseIn(Pins::UltrasonicEcho, HIGH, 25000UL);
  if (duration == 0) return NAN;
  return duration * 0.0343f / 2.0f;
}

void TankSensor::update(uint32_t now, const DeviceConfig& config, DeviceState& state) {
  const uint32_t intervalMs = (count_ < 5) ? 1000UL : 2500UL;
  if (static_cast<uint32_t>(now - lastSampleMs_) < intervalMs) return;
  lastSampleMs_ = now;
  const float sample = readDistanceCm();
  if (!HyperFlow::sensorValueValid(sample, config.emptyDistanceCm, config.fullDistanceCm)) {
    if (consecutiveFailures_ < 255) ++consecutiveFailures_;
    if (consecutiveFailures_ >= 3) { state.sensor = SensorState::Fault; count_ = 0; next_ = 0; }
    return; // Invalid echoes never become a full/100% reading.
  }
  consecutiveFailures_ = 0;
  samples_[next_] = sample;
  next_ = (next_ + 1) % 5;
  if (count_ < 5) ++count_;
  float ordered[5];
  for (uint8_t i = 0; i < count_; ++i) ordered[i] = samples_[i];
  std::sort(ordered, ordered + count_);
  const float median = ordered[count_ / 2];
  if (count_ < 5) return; // Do not arm until the complete median window is populated.
  const float level = HyperFlow::levelFromDistance(median, config.emptyDistanceCm, config.fullDistanceCm);
  if (level < 0) { state.sensor = SensorState::Fault; return; }
  state.distanceCm = median;
  state.levelPct = level;
  state.readingAtMs = now;
  state.sensor = SensorState::Ok;
}
