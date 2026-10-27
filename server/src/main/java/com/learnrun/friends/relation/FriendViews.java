package com.learnrun.friends.relation;

import java.time.Instant;
import java.util.UUID;

/** 친구 API 응답 조각(contracts/openapi.yaml). peerId는 상대 사용자 id이고 닉네임은 조회 시점 값이다. */
public final class FriendViews {
  private FriendViews() {}

  public record Friend(UUID peerId, String nickname, Instant since) {}

  public record FriendRequestItem(
      UUID requestId, UUID peerId, String nickname, Instant requestedAt, Instant expiresAt) {}

  public record BlockedPeer(UUID peerId, String nickname, Instant blockedAt) {}
}
