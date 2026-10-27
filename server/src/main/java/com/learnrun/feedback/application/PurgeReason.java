package com.learnrun.feedback.application;

/** 운영 기록 정리 사유(research R12). */
public enum PurgeReason {
  /** 보관 기간(초안 90일)이 지났다. */
  RETENTION,
  /** 소유자가 AI 피드백 동의를 철회했다(철회 후 24시간 안). */
  CONSENT_WITHDRAWN
}
