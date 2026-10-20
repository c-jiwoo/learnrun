package com.learnrun.shared.event;

import com.learnrun.consent.ConsentKind;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import org.springframework.context.ApplicationEvent;

/** 동의 철회 커밋 뒤(재동의 거절로 철회 처리된 경우 포함). 소비: 010·011. */
@Getter
public class ConsentWithdrawn extends ApplicationEvent {
  private final UUID userId;
  private final UUID consentId;
  private final ConsentKind kind;
  private final Instant withdrawnAt;

  public ConsentWithdrawn(
      Object source, UUID userId, UUID consentId, ConsentKind kind, Instant withdrawnAt) {
    super(source);
    this.userId = userId;
    this.consentId = consentId;
    this.kind = kind;
    this.withdrawnAt = withdrawnAt;
  }

  @Override
  public String toString() {
    return "ConsentWithdrawn(userId="
        + userId
        + ", consentId="
        + consentId
        + ", kind="
        + kind
        + ", withdrawnAt="
        + withdrawnAt
        + ")";
  }
}
