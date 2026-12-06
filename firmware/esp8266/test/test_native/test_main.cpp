#include <unity.h>
#include "safety_logic.h"

using HyperFlow::SafetyInputs;

void test_empty_and_full_calibration() {
  TEST_ASSERT_FLOAT_WITHIN(0.01f, 0.0f, HyperFlow::levelFromDistance(40.0f, 40.0f, 5.0f));
  TEST_ASSERT_FLOAT_WITHIN(0.01f, 100.0f, HyperFlow::levelFromDistance(5.0f, 40.0f, 5.0f));
  TEST_ASSERT_FLOAT_WITHIN(0.01f, 50.0f, HyperFlow::levelFromDistance(22.5f, 40.0f, 5.0f));
}

void test_invalid_or_timeout_distance_never_becomes_full() {
  TEST_ASSERT_FALSE(HyperFlow::sensorValueValid(-1.0f, 40.0f, 5.0f));
  TEST_ASSERT_FALSE(HyperFlow::sensorValueValid(0.0f, 40.0f, 5.0f));
  TEST_ASSERT_FALSE(HyperFlow::sensorValueValid(46.0f, 40.0f, 5.0f));
  TEST_ASSERT_FLOAT_WITHIN(0.01f, -1.0f, HyperFlow::levelFromDistance(0.0f, 40.0f, 5.0f));
}

void test_hysteresis_holds_state_between_thresholds() {
  TEST_ASSERT_TRUE(HyperFlow::automaticPumpRequest(false, 24.0f, 25.0f, 90.0f));
  TEST_ASSERT_TRUE(HyperFlow::automaticPumpRequest(true, 50.0f, 25.0f, 90.0f));
  TEST_ASSERT_FALSE(HyperFlow::automaticPumpRequest(true, 90.0f, 25.0f, 90.0f));
  TEST_ASSERT_FALSE(HyperFlow::automaticPumpRequest(false, 50.0f, 25.0f, 90.0f));
}

SafetyInputs safeInputs() { return {true, true, true, true, true, true, false, true}; }
void test_every_safety_interlock_blocks_pump() {
  SafetyInputs i = safeInputs(); TEST_ASSERT_TRUE(HyperFlow::mayRunPump(i));
  i.overflowNormal = false; TEST_ASSERT_FALSE(HyperFlow::mayRunPump(i));
  i = safeInputs(); i.sourceAvailable = false; TEST_ASSERT_FALSE(HyperFlow::mayRunPump(i));
  i = safeInputs(); i.sensorValid = false; TEST_ASSERT_FALSE(HyperFlow::mayRunPump(i));
  i = safeInputs(); i.sensorFresh = false; TEST_ASSERT_FALSE(HyperFlow::mayRunPump(i));
  i = safeInputs(); i.floatPolarityVerified = false; TEST_ASSERT_FALSE(HyperFlow::mayRunPump(i));
  i = safeInputs(); i.relayPolarityVerified = false; TEST_ASSERT_FALSE(HyperFlow::mayRunPump(i));
  i = safeInputs(); i.maxRuntimeExceeded = true; TEST_ASSERT_FALSE(HyperFlow::mayRunPump(i));
}

void test_float_switch_debounce_trips_immediately_and_recovers_slowly() {
  HyperFlow::DebouncedInput input;
  input.begin(true, 0);
  TEST_ASSERT_FALSE(input.stableSafe());
  TEST_ASSERT_FALSE(input.update(true, 499));
  TEST_ASSERT_TRUE(input.update(true, 500));
  TEST_ASSERT_FALSE(input.update(false, 501)); // trip or open NC wire is immediate and fail-safe
  input.update(true, 600);
  TEST_ASSERT_FALSE(input.stableSafe());
  TEST_ASSERT_TRUE(input.update(true, 1100));
}

void test_runtime_cutoff_and_restart_delay_handle_millis_wrap() {
  const uint32_t started = 0xfffffff0UL;
  TEST_ASSERT_FALSE(HyperFlow::pumpRuntimeExceeded(started + 999UL, started, 1));
  TEST_ASSERT_TRUE(HyperFlow::pumpRuntimeExceeded(started + 1000UL, started, 1));
  TEST_ASSERT_FALSE(HyperFlow::pumpRestartReady(29999, 0, 30));
  TEST_ASSERT_TRUE(HyperFlow::pumpRestartReady(30000, 0, 30));
}

void test_expired_commands_are_never_executable() {
  TEST_ASSERT_TRUE(HyperFlow::commandNotExpired(1000, 1001));
  TEST_ASSERT_FALSE(HyperFlow::commandNotExpired(1001, 1001));
  TEST_ASSERT_FALSE(HyperFlow::commandNotExpired(2000, 1001));
}

int main() {
  UNITY_BEGIN();
  RUN_TEST(test_empty_and_full_calibration);
  RUN_TEST(test_invalid_or_timeout_distance_never_becomes_full);
  RUN_TEST(test_hysteresis_holds_state_between_thresholds);
  RUN_TEST(test_every_safety_interlock_blocks_pump);
  RUN_TEST(test_float_switch_debounce_trips_immediately_and_recovers_slowly);
  RUN_TEST(test_runtime_cutoff_and_restart_delay_handle_millis_wrap);
  RUN_TEST(test_expired_commands_are_never_executable);
  return UNITY_END();
}
