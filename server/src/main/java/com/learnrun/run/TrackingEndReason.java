package com.learnrun.run;

/** 1.1.0에서 코드 목록을 고정했고 1.2.0에서 일시정지 방치 자동 종료 PAUSE_TIMEOUT을 더했다(006 FR-032). */
public enum TrackingEndReason {
  USER,
  GOAL,
  SAFETY_LIMIT,
  STOP,
  APP_EXIT,
  PERMISSION_REVOKED,
  LOCATION_OFF,
  START_FAILED,
  PAUSE_TIMEOUT
}
