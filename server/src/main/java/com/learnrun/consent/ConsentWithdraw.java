package com.learnrun.consent;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record ConsentWithdraw(UUID mutationId, Instant observedAt) {

  // 필수 값이 없으면 본문을 읽지 못한 것으로 보고 400이 되게 한다.
  public ConsentWithdraw {
    Objects.requireNonNull(mutationId, "mutationId");
    Objects.requireNonNull(observedAt, "observedAt");
  }
}
