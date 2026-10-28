package com.learnrun.friends.push;

import java.time.Duration;
import java.util.Map;

/**
 * FCM HTTP v1 단건 전송(T065, contracts/fcm-messages.md "전송 규칙"). 실제 구현은 Firebase Admin SDK를 감싼 {@link
 * FirebaseFcmTransport}이고, 테스트는 fake로 바꿔 응답 code별 처리를 본다.
 */
public interface FcmTransport {
  /** 실패하면 FCM 오류 code를 담은 {@link FcmSendException}을 던진다. */
  void send(FcmRequest request) throws FcmSendException;

  /** data-only 메시지 하나. {@code notification} 블록은 없다. */
  record FcmRequest(
      String token, Map<String, String> data, String priority, Duration ttl, String collapseKey) {
    @Override
    public String toString() {
      return "FcmRequest[token=***, type="
          + data.get("type")
          + ", priority="
          + priority
          + ", ttl="
          + ttl
          + ", collapseKey="
          + collapseKey
          + "]";
    }
  }

  /** FCM HTTP v1 오류 code. 여기에 없는 값은 {@link #OTHER}다. */
  enum FcmError {
    UNREGISTERED,
    INVALID_ARGUMENT,
    UNAVAILABLE,
    INTERNAL,
    QUOTA_EXCEEDED,
    SENDER_ID_MISMATCH,
    OTHER
  }

  class FcmSendException extends Exception {
    private final FcmError error;

    public FcmSendException(FcmError error, Throwable cause) {
      super(error.name(), cause);
      this.error = error;
    }

    public FcmError error() {
      return error;
    }
  }
}
