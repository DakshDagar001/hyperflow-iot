#include "wifi_logic.h"
#include <string.h>

namespace HyperFlow {

const char* wifiStateCode(WifiConnectionState state) {
  switch (state) {
    case WifiConnectionState::WifiNotConfigured: return "WIFI_NOT_CONFIGURED";
    case WifiConnectionState::Connecting: return "CONNECTING";
    case WifiConnectionState::Connected: return "CONNECTED";
    case WifiConnectionState::AuthFailed: return "AUTH_FAILED";
    case WifiConnectionState::NetworkUnavailable: return "NETWORK_UNAVAILABLE";
    case WifiConnectionState::Reconnecting: return "RECONNECTING";
  }
  return "WIFI_NOT_CONFIGURED";
}

const char* wifiStateLabel(WifiConnectionState state) {
  switch (state) {
    case WifiConnectionState::WifiNotConfigured: return "Wi-Fi not configured";
    case WifiConnectionState::Connecting: return "Connecting";
    case WifiConnectionState::Connected: return "Connected";
    case WifiConnectionState::AuthFailed: return "Authentication failed";
    case WifiConnectionState::NetworkUnavailable: return "Network unavailable";
    case WifiConnectionState::Reconnecting: return "Reconnecting";
  }
  return "Wi-Fi not configured";
}

bool validateWifiCredentials(const char* ssid, size_t ssidLen, const char* password, size_t passwordLen) {
  if (ssid == nullptr || ssidLen == 0 || ssidLen > 32) return false;
  if (passwordLen > 0 && password == nullptr) return false;
  if (passwordLen > 0 && (passwordLen < 8 || passwordLen > 63)) return false;
  for (size_t i = 0; i < ssidLen; ++i) {
    const unsigned char c = static_cast<unsigned char>(ssid[i]);
    if (c < 0x20 || c == 0x7F) return false;
  }
  for (size_t i = 0; i < passwordLen; ++i) {
    const unsigned char c = static_cast<unsigned char>(password[i]);
    if (c < 0x20 || c == 0x7F) return false;
  }
  return true;
}

WifiConnectionState resolveWifiConnectionState(
    bool provisioned,
    bool ssidConfigured,
    bool wifiConnected,
    bool wrongPassword,
    bool connectFailed,
    bool noSsidAvailable,
    bool wasEverConnected,
    bool backendAuthRejected) {
  if (!provisioned || !ssidConfigured) return WifiConnectionState::WifiNotConfigured;
  if (wifiConnected) {
    return backendAuthRejected ? WifiConnectionState::AuthFailed : WifiConnectionState::Connected;
  }
  if (wrongPassword || connectFailed) return WifiConnectionState::AuthFailed;
  if (noSsidAvailable) return WifiConnectionState::NetworkUnavailable;
  return wasEverConnected ? WifiConnectionState::Reconnecting : WifiConnectionState::Connecting;
}

uint32_t nextWifiRetryDelayMs(uint32_t currentDelayMs, WifiConnectionState state) {
  if (state == WifiConnectionState::AuthFailed) {
    return currentDelayMs < WIFI_AUTH_FAIL_RETRY_MS ? WIFI_AUTH_FAIL_RETRY_MS : WIFI_MAX_RETRY_MS;
  }
  if (currentDelayMs < WIFI_INITIAL_RETRY_MS) return WIFI_INITIAL_RETRY_MS;
  if (currentDelayMs >= WIFI_MAX_RETRY_MS / 2UL) return WIFI_MAX_RETRY_MS;
  return currentDelayMs * 2UL;
}

bool wifiDisconnectIndicatesAuthenticationFailure(uint16_t reason) {
  return reason == WIFI_REASON_AUTH_FAIL || reason == WIFI_REASON_HANDSHAKE_TIMEOUT ||
         reason == WIFI_REASON_4WAY_HANDSHAKE_TIMEOUT || reason == WIFI_REASON_8021X_AUTH_FAILED ||
         reason == WIFI_REASON_CIPHER_REJECTED;
}

bool wifiDisconnectIndicatesMissingNetwork(uint16_t reason) {
  return reason == WIFI_REASON_NO_AP_FOUND;
}

const char* floatStateCode(FloatReportState state) {
  switch (state) {
    case FloatReportState::Normal: return "NORMAL";
    case FloatReportState::Tripped: return "TRIPPED";
    case FloatReportState::Fault: return "FAULT";
    case FloatReportState::Unknown:
    default: return "UNKNOWN";
  }
}

const char* aggregateFloatStateCode(FloatReportState overflow, FloatReportState sourceLow) {
  if (overflow == FloatReportState::Fault || sourceLow == FloatReportState::Fault) return "FAULT";
  if (overflow == FloatReportState::Tripped || sourceLow == FloatReportState::Tripped) return "TRIPPED";
  if (overflow == FloatReportState::Unknown || sourceLow == FloatReportState::Unknown) return "UNKNOWN";
  return "NORMAL";
}

void SerialLineAccumulator::reset() {
  len_ = 0;
  overflowed_ = false;
  buf_[0] = '\0';
}

LineFeedResult SerialLineAccumulator::feed(char ch, char* outBuf, size_t outBufSize, size_t& outLen) {
  if (ch == '\r' || ch == '\0') return LineFeedResult::Incomplete;
  if (ch == '\n') {
    if (overflowed_) {
      reset();
      outLen = 0;
      return LineFeedResult::Overflow;
    }
    const size_t copyLen = len_ < (outBufSize - 1) ? len_ : (outBufSize - 1);
    if (outBuf != nullptr && outBufSize > 0) {
      memcpy(outBuf, buf_, copyLen);
      outBuf[copyLen] = '\0';
    }
    outLen = copyLen;
    reset();
    return LineFeedResult::Complete;
  }
  if (overflowed_) return LineFeedResult::Incomplete;
  if (len_ >= MAX_LINE_BYTES) {
    overflowed_ = true;
    return LineFeedResult::Incomplete;
  }
  buf_[len_++] = ch;
  return LineFeedResult::Incomplete;
}

}  // namespace HyperFlow
