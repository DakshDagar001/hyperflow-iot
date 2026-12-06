#pragma once
#include <stddef.h>
#include <stdint.h>

namespace HyperFlow {

enum class WifiConnectionState : uint8_t {
  WifiNotConfigured = 0,
  Connecting = 1,
  Connected = 2,
  AuthFailed = 3,
  NetworkUnavailable = 4,
  Reconnecting = 5,
};

constexpr uint32_t WIFI_INITIAL_RETRY_MS = 15000UL;
constexpr uint32_t WIFI_AUTH_FAIL_RETRY_MS = 30000UL;
constexpr uint32_t WIFI_MAX_RETRY_MS = 60000UL;

const char* wifiStateCode(WifiConnectionState state);
const char* wifiStateLabel(WifiConnectionState state);

/**
 * Validates 2.4 GHz Wi-Fi credentials matching WPA/WPA2 and open-network standards:
 * - SSID: 1..32 bytes
 * - Password: empty (open network) or 8..63 bytes (WPA/WPA2 passphrase)
 */
bool validateWifiCredentials(const char* ssid, size_t ssidLen, const char* password, size_t passwordLen);

/**
 * Maps real ESP8266 Wi-Fi hardware status and backend auth status to one of the
 * 6 explicit HyperFlow connectivity states.
 */
WifiConnectionState resolveWifiConnectionState(
    bool provisioned,
    bool ssidConfigured,
    bool wifiConnected,
    bool wrongPassword,
    bool connectFailed,
    bool noSsidAvailable,
    bool wasEverConnected,
    bool backendAuthRejected);

/** Computes bounded exponential backoff between Wi-Fi reconnect attempts. */
uint32_t nextWifiRetryDelayMs(uint32_t currentDelayMs, WifiConnectionState state);

enum class LineFeedResult : uint8_t {
  Incomplete = 0,
  Complete = 1,
  Overflow = 2,
};

/**
 * Non-blocking newline-delimited serial frame accumulator.
 * Handles arbitrary partial USB bulk packets without readStringUntil() timeout truncation.
 */
class SerialLineAccumulator {
 public:
  static constexpr size_t MAX_LINE_BYTES = 1800;

  LineFeedResult feed(char ch, char* outBuf, size_t outBufSize, size_t& outLen);
  void reset();

 private:
  char buf_[MAX_LINE_BYTES + 1] = {};
  size_t len_ = 0;
  bool overflowed_ = false;
};

}  // namespace HyperFlow
