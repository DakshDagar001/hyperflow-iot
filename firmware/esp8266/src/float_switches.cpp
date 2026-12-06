#include "float_switches.h"
#include "hardware_pins.h"

#if HF_HAS_FLOAT_SWITCHES
bool FloatSwitches::decodeNormal(uint8_t pin, bool safeHigh) const {
  return (digitalRead(pin) == HIGH) == safeHigh;
}

void FloatSwitches::begin(const DeviceConfig& config) {
  pinMode(Pins::OverflowFloat, INPUT_PULLUP);
  pinMode(Pins::SourceLowFloat, INPUT_PULLUP);
  const uint32_t now = millis();
  overflowInput_.begin(decodeNormal(Pins::OverflowFloat, config.overflowSafeHigh), now);
  sourceInput_.begin(decodeNormal(Pins::SourceLowFloat, config.sourceLowSafeHigh), now);
}

void FloatSwitches::update(uint32_t now, const DeviceConfig& config, DeviceState& state) {
  if (!config.floatPolarityVerified) {
    state.overflow = FloatState::Unknown;
    state.sourceLow = FloatState::Unknown;
    return;
  }
  const bool overflowRaw = decodeNormal(Pins::OverflowFloat, config.overflowSafeHigh);
  const bool sourceRaw = decodeNormal(Pins::SourceLowFloat, config.sourceLowSafeHigh);
  // An unsafe raw state stops the relay immediately; debounce only delays recovery.
  const bool overflowSafe = overflowInput_.update(overflowRaw, now);
  const bool sourceSafe = sourceInput_.update(sourceRaw, now);
  state.overflow = overflowSafe ? FloatState::Normal : overflowRaw ? FloatState::Unknown : FloatState::Tripped;
  state.sourceLow = sourceSafe ? FloatState::Normal : sourceRaw ? FloatState::Unknown : FloatState::Tripped;
}
#else
bool FloatSwitches::decodeNormal(uint8_t, bool) const {
  return false;
}

void FloatSwitches::begin(const DeviceConfig&) {
  const uint32_t now = millis();
  overflowInput_.begin(false, now);
  sourceInput_.begin(false, now);
}

void FloatSwitches::update(uint32_t, const DeviceConfig&, DeviceState& state) {
  // No physical float switches are installed; report UNKNOWN rather than hijacking D6/D7.
  state.overflow = FloatState::Unknown;
  state.sourceLow = FloatState::Unknown;
}
#endif
