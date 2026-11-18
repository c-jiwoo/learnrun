package com.learnrun.consent;

/** 전송을 막은 이유. 010 `ConsentGate`가 {@link #getCode()}를 실패 사유(`CONSENT_*`)로 쓴다. */
public enum ConsentDenial {
  // 시작 snapshot에 그 용도의 동의 참조가 없다(시작 때 미동의).
  NONE_AT_START,

  // 이 계정의 서버 동의 이력에 없는 id다(ack 전 로컬 id, 다른 계정 id 포함).
  UNKNOWN,
  KIND_MISMATCH,
  AGREED_AFTER_START,

  // 시작 때 이미 새 문구가 발효돼 그 동의가 현재 버전이 아니었다.
  OUTDATED_AT_START,
  WITHDRAWN_BEFORE_START,
  WITHDRAWN,
  RECONSENT_REQUIRED,
  RUN_NOT_FOUND;

  public String getCode() {
    return "CONSENT_" + name();
  }
}
