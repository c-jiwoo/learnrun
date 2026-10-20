package com.learnrun.consent;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.springframework.lang.Nullable;

public record ConsentCreate(
    UUID mutationId,
    ConsentKind kind,
    String textVersion,
    // 1.1.0. 기기에서 동의한 시각. 없으면 서버 수신 시각을 agreedAt으로 쓴다.
    @Nullable Instant agreedObservedAt) {

  // 필수 값이 없으면 본문을 읽지 못한 것으로 보고 400이 되게 한다.
  public ConsentCreate {
    Objects.requireNonNull(mutationId, "mutationId");
    Objects.requireNonNull(kind, "kind");
    Objects.requireNonNull(textVersion, "textVersion");
  }
}
