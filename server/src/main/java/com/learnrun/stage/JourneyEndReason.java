package com.learnrun.stage;

/** 여정이 끝난 사유. 여정 전환 이력의 reason과 같은 이름이다. 기록 초기화는 행을 지우므로 사유가 없다. */
public enum JourneyEndReason {
  NEXT_JOURNEY,
  GOAL_CHANGE,
  REASSESSMENT
}
