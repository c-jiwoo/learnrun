package com.learnrun.shared.event;

import com.fasterxml.jackson.annotation.JsonValue;

/*
 * 서버 도메인 이벤트(android-interfaces 1.1.0 "서버 도메인 이벤트").
 * - 발행: 해당 변경을 저장하는 트랜잭션 안에서 ApplicationEventPublisher로 낸다.
 * - 소비: @TransactionalEventListener(phase = AFTER_COMMIT)로만 받는다. 롤백되면 전달되지 않는다.
 * - 같은 mutationId 재전송(DUPLICATE)은 다시 발행하지 않는다.
 * 이벤트에는 id·시각·분류만 담는다. 건강 수치·개인정보는 넣지 않는다.
 */

public enum RunSection {
  START("start"),
  TRACKING("tracking"),
  REPORT("report"),
  JUDGEMENT("judgement");

  private final String wire;

  RunSection(String wire) {
    this.wire = wire;
  }

  @JsonValue
  public String getWire() {
    return wire;
  }

  public static RunSection fromWire(String value) {
    for (RunSection section : values()) {
      if (section.wire.equals(value)) {
        return section;
      }
    }
    throw new IllegalArgumentException(value);
  }
}
