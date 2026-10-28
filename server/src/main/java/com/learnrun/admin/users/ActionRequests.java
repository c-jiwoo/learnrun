package com.learnrun.admin.users;

import com.learnrun.shared.json.Required;
import java.time.Instant;

/** contracts/openapi.yaml 조치 요청·응답. */
public final class ActionRequests {
  private ActionRequests() {}

  public record RevokeSessions(@Required String reason) {}

  public record RequestDeletion(@Required String reason, @Required String confirmNickname) {}

  public record RevokeResult(int revokedCount) {}

  public record DeletionResult(Instant deletionRequestedAt, Instant purgeAt) {}
}
