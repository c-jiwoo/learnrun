package com.learnrun.feedback.weekly.application;

/** 주간 리포트 알림 상태(data-model 2절, research R12). 처음 만들 때 {@link #WAITING}이고 다시 만들기는 바꾸지 않는다. */
public enum WeeklyNotifyState {
  WAITING,
  SENT,
  SKIPPED_OFF,
  SKIPPED_LATE,
  SKIPPED_NO_DEVICE
}
