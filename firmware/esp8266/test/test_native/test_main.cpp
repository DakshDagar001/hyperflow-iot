#include <unity.h>
#include <string.h>
#include "safety_logic.h"
#include "wifi_logic.h"

using HyperFlow::SafetyInputs;
using HyperFlow::WifiConnectionState;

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

void test_wifi_credential_validation() {
  TEST_ASSERT_TRUE(HyperFlow::validateWifiCredentials("HomeWiFi_2G", 11, "pass1234", 8));
  TEST_ASSERT_TRUE(HyperFlow::validateWifiCredentials("OpenHotspot", 11, "", 0));
  TEST_ASSERT_FALSE(HyperFlow::validateWifiCredentials("", 0, "pass1234", 8));
  TEST_ASSERT_FALSE(HyperFlow::validateWifiCredentials("ShortPassNet", 12, "1234567", 7));
  TEST_ASSERT_FALSE(HyperFlow::validateWifiCredentials("Bad\nSSID", 8, "pass1234", 8));
  const char* longSsid = "123456789012345678901234567890123";
  TEST_ASSERT_FALSE(HyperFlow::validateWifiCredentials(longSsid, strlen(longSsid), "pass1234", 8));
}

void test_wifi_six_state_resolution_and_reconnection() {
  TEST_ASSERT_EQUAL(
      static_cast<int>(WifiConnectionState::WifiNotConfigured),
      static_cast<int>(HyperFlow::resolveWifiConnectionState(false, false, false, false, false, false, false, false)));
  TEST_ASSERT_EQUAL(
      static_cast<int>(WifiConnectionState::Connecting),
      static_cast<int>(HyperFlow::resolveWifiConnectionState(true, true, false, false, false, false, false, false)));
  TEST_ASSERT_EQUAL(
      static_cast<int>(WifiConnectionState::Connected),
      static_cast<int>(HyperFlow::resolveWifiConnectionState(true, true, true, false, false, false, true, false)));
  TEST_ASSERT_EQUAL(
      static_cast<int>(WifiConnectionState::AuthFailed),
      static_cast<int>(HyperFlow::resolveWifiConnectionState(true, true, false, true, false, false, false, false)));
  TEST_ASSERT_EQUAL(
      static_cast<int>(WifiConnectionState::AuthFailed),
      static_cast<int>(HyperFlow::resolveWifiConnectionState(true, true, true, false, false, false, true, true)));
  TEST_ASSERT_EQUAL(
      static_cast<int>(WifiConnectionState::NetworkUnavailable),
      static_cast<int>(HyperFlow::resolveWifiConnectionState(true, true, false, false, false, true, false, false)));
  TEST_ASSERT_EQUAL(
      static_cast<int>(WifiConnectionState::Reconnecting),
      static_cast<int>(HyperFlow::resolveWifiConnectionState(true, true, false, false, false, false, true, false)));
}

void test_wifi_retry_backoff_is_bounded() {
  TEST_ASSERT_EQUAL_UINT32(30000UL, HyperFlow::nextWifiRetryDelayMs(15000UL, WifiConnectionState::Connecting));
  TEST_ASSERT_EQUAL_UINT32(60000UL, HyperFlow::nextWifiRetryDelayMs(30000UL, WifiConnectionState::Reconnecting));
  TEST_ASSERT_EQUAL_UINT32(60000UL, HyperFlow::nextWifiRetryDelayMs(60000UL, WifiConnectionState::NetworkUnavailable));
  TEST_ASSERT_EQUAL_UINT32(30000UL, HyperFlow::nextWifiRetryDelayMs(15000UL, WifiConnectionState::AuthFailed));
}

void test_wifi_disconnect_reasons_distinguish_auth_from_missing_network() {
  TEST_ASSERT_TRUE(HyperFlow::wifiDisconnectIndicatesAuthenticationFailure(HyperFlow::WIFI_REASON_AUTH_FAIL));
  TEST_ASSERT_TRUE(HyperFlow::wifiDisconnectIndicatesAuthenticationFailure(HyperFlow::WIFI_REASON_HANDSHAKE_TIMEOUT));
  TEST_ASSERT_TRUE(HyperFlow::wifiDisconnectIndicatesAuthenticationFailure(HyperFlow::WIFI_REASON_4WAY_HANDSHAKE_TIMEOUT));
  TEST_ASSERT_FALSE(HyperFlow::wifiDisconnectIndicatesAuthenticationFailure(HyperFlow::WIFI_REASON_NO_AP_FOUND));
  TEST_ASSERT_TRUE(HyperFlow::wifiDisconnectIndicatesMissingNetwork(HyperFlow::WIFI_REASON_NO_AP_FOUND));
  TEST_ASSERT_FALSE(HyperFlow::wifiDisconnectIndicatesMissingNetwork(HyperFlow::WIFI_REASON_AUTH_FAIL));
}

void test_serial_line_accumulator_handles_partial_reads_and_overflow() {
  HyperFlow::SerialLineAccumulator acc;
  char out[64] = {};
  size_t outLen = 0;
  const char* chunk1 = "{\"action\":\"pi";
  const char* chunk2 = "ng\"}\r\n";
  for (size_t i = 0; chunk1[i] != '\0'; ++i) {
    TEST_ASSERT_EQUAL(static_cast<int>(HyperFlow::LineFeedResult::Incomplete),
                      static_cast<int>(acc.feed(chunk1[i], out, sizeof(out), outLen)));
  }
  HyperFlow::LineFeedResult last = HyperFlow::LineFeedResult::Incomplete;
  for (size_t i = 0; chunk2[i] != '\0'; ++i) {
    last = acc.feed(chunk2[i], out, sizeof(out), outLen);
  }
  TEST_ASSERT_EQUAL(static_cast<int>(HyperFlow::LineFeedResult::Complete), static_cast<int>(last));
  TEST_ASSERT_EQUAL_STRING("{\"action\":\"ping\"}", out);

  // Leading or embedded NUL noise from UART baud transitions must not poison the command line.
  const char noisy[] = {'\0', '{', '"', 'a', 'c', 't', 'i', 'o', 'n', '"', ':', '"', 'p', 'i', 'n', 'g', '"', '}', '\n'};
  for (size_t i = 0; i < sizeof(noisy); ++i) {
    last = acc.feed(noisy[i], out, sizeof(out), outLen);
  }
  TEST_ASSERT_EQUAL(static_cast<int>(HyperFlow::LineFeedResult::Complete), static_cast<int>(last));
  TEST_ASSERT_EQUAL_STRING("{\"action\":\"ping\"}", out);

  // Overflow beyond MAX_LINE_BYTES reports Overflow at newline and recovers cleanly.
  for (size_t i = 0; i < HyperFlow::SerialLineAccumulator::MAX_LINE_BYTES + 10; ++i) {
    TEST_ASSERT_EQUAL(static_cast<int>(HyperFlow::LineFeedResult::Incomplete),
                      static_cast<int>(acc.feed('a', out, sizeof(out), outLen)));
  }
  TEST_ASSERT_EQUAL(static_cast<int>(HyperFlow::LineFeedResult::Overflow),
                    static_cast<int>(acc.feed('\n', out, sizeof(out), outLen)));
  // Next normal line succeeds immediately after overflow recovery.
  const char* ok = "ok\n";
  for (size_t i = 0; ok[i] != '\0'; ++i) last = acc.feed(ok[i], out, sizeof(out), outLen);
  TEST_ASSERT_EQUAL(static_cast<int>(HyperFlow::LineFeedResult::Complete), static_cast<int>(last));
  TEST_ASSERT_EQUAL_STRING("ok", out);
}

void test_absent_float_switches_report_unknown_and_safety_blocks_pump() {
  TEST_ASSERT_EQUAL_STRING("UNKNOWN", HyperFlow::floatStateCode(HyperFlow::FloatReportState::Unknown));
  TEST_ASSERT_EQUAL_STRING("NORMAL", HyperFlow::floatStateCode(HyperFlow::FloatReportState::Normal));
  TEST_ASSERT_EQUAL_STRING("TRIPPED", HyperFlow::floatStateCode(HyperFlow::FloatReportState::Tripped));
  TEST_ASSERT_EQUAL_STRING("FAULT", HyperFlow::floatStateCode(HyperFlow::FloatReportState::Fault));
  TEST_ASSERT_EQUAL_STRING(
      "UNKNOWN",
      HyperFlow::aggregateFloatStateCode(HyperFlow::FloatReportState::Unknown, HyperFlow::FloatReportState::Unknown));
  TEST_ASSERT_EQUAL_STRING(
      "TRIPPED",
      HyperFlow::aggregateFloatStateCode(HyperFlow::FloatReportState::Unknown, HyperFlow::FloatReportState::Tripped));
  TEST_ASSERT_EQUAL_STRING(
      "FAULT",
      HyperFlow::aggregateFloatStateCode(HyperFlow::FloatReportState::Tripped, HyperFlow::FloatReportState::Fault));
  TEST_ASSERT_EQUAL_STRING(
      "NORMAL",
      HyperFlow::aggregateFloatStateCode(HyperFlow::FloatReportState::Normal, HyperFlow::FloatReportState::Normal));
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
  RUN_TEST(test_wifi_credential_validation);
  RUN_TEST(test_wifi_six_state_resolution_and_reconnection);
  RUN_TEST(test_wifi_retry_backoff_is_bounded);
  RUN_TEST(test_wifi_disconnect_reasons_distinguish_auth_from_missing_network);
  RUN_TEST(test_serial_line_accumulator_handles_partial_reads_and_overflow);
  RUN_TEST(test_absent_float_switches_report_unknown_and_safety_blocks_pump);
  return UNITY_END();
}
