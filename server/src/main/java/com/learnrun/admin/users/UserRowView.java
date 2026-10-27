package com.learnrun.admin.users;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** contracts/openapi.yaml UserRow. 목록에는 이 네 값만 내보낸다. */
public record UserRowView(UUID userId, String nickname, Instant createdAt, String status) {

  /** contracts/openapi.yaml UserPage. */
  public record Page(List<UserRowView> items, int page, boolean hasNext) {}
}
