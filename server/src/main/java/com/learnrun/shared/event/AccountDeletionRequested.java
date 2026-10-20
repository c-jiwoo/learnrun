package com.learnrun.shared.event;

import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import org.springframework.context.ApplicationEvent;

/** {@code DELETE /me} 커밋 뒤. 소비: 010·011·012. */
@Getter
public class AccountDeletionRequested extends ApplicationEvent {
  private final UUID userId;
  private final Instant requestedAt;

  public AccountDeletionRequested(Object source, UUID userId, Instant requestedAt) {
    super(source);
    this.userId = userId;
    this.requestedAt = requestedAt;
  }

  @Override
  public String toString() {
    return "AccountDeletionRequested(userId=" + userId + ", requestedAt=" + requestedAt + ")";
  }
}
