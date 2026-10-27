package com.learnrun.friends.request;

import static com.learnrun.friends.api.FriendErrorCodes.ALREADY_FRIENDS;
import static com.learnrun.friends.api.FriendErrorCodes.FRIEND_CODE_NOT_FOUND;
import static com.learnrun.friends.api.FriendErrorCodes.FRIEND_LIMIT_REACHED;
import static com.learnrun.friends.api.FriendErrorCodes.FRIEND_REQUEST_ALREADY_SENT;
import static com.learnrun.friends.api.FriendErrorCodes.FRIEND_REQUEST_NOT_ALLOWED;
import static com.learnrun.friends.api.FriendErrorCodes.FRIEND_REQUEST_NOT_FOUND;
import static com.learnrun.friends.api.FriendErrorCodes.OWN_FRIEND_CODE;
import static com.learnrun.friends.api.FriendErrorCodes.PEER_BLOCKED_BY_ME;
import static com.learnrun.friends.api.FriendErrorCodes.PEER_FRIEND_LIMIT_REACHED;

import com.learnrun.friends.FriendsProperties;
import com.learnrun.friends.code.FriendCodeGenerator;
import com.learnrun.friends.code.FriendCodeService;
import com.learnrun.friends.notify.FriendPushAfterCommit;
import com.learnrun.friends.notify.FriendPushMessage;
import com.learnrun.friends.ratelimit.FriendRequestRateLimiter;
import com.learnrun.friends.relation.FriendPairLock;
import com.learnrun.friends.relation.FriendRelations;
import com.learnrun.friends.relation.FriendUserDirectory;
import com.learnrun.friends.relation.FriendUserDirectory.FriendUser;
import com.learnrun.friends.relation.FriendViews.Friend;
import com.learnrun.friends.relation.FriendViews.FriendRequestItem;
import com.learnrun.shared.error.ApiException;
import com.learnrun.shared.error.ErrorCodes;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 친구 요청 보내기·수락·거절(data-model 3절, research R7·R8). 쓰기는 모두 두 사용자 쌍 잠금 안에서 한다. 보낸 사람이 보는 결과는 research
 * R8 표뿐이라, 받은 사람이 거절했거나 받은 요청에서 차단한 경우도 만료 전까지 대기 중과 똑같이 보인다. 요청·수락 push는 커밋 뒤에 보낸다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FriendRequestService {
  private final JdbcTemplate jdbc;
  private final FriendsProperties properties;
  private final FriendCodeService codes;
  private final FriendRequestRateLimiter rateLimiter;
  private final FriendPairLock pairLock;
  private final FriendRelations relations;
  private final FriendUserDirectory users;
  private final FriendPushAfterCommit push;
  private final Clock clock;

  public enum Source {
    MANUAL,
    LINK
  }

  /** {@code request}는 새 요청, {@code friend}는 맞요청을 수락해 바로 친구가 된 경우. */
  public record SendResult(@Nullable FriendRequestItem request, @Nullable Friend friend) {
    public boolean becameFriends() {
      return friend != null;
    }
  }

  /** 친구 코드로 요청을 보낸다. 검사 순서는 data-model 3절 "생성 순서"다. */
  @Transactional
  public SendResult send(UUID me, String rawCode, Source source) {
    String code =
        FriendCodeGenerator.normalize(rawCode)
            .orElseThrow(
                () ->
                    new ApiException(
                        HttpStatus.BAD_REQUEST,
                        ErrorCodes.VALIDATION_FAILED,
                        "친구 코드는 8자예요.",
                        Map.of("field", "code")));
    rateLimiter.checkCodeLookup(me);
    UUID peer =
        codes
            .findOwner(code)
            .orElseThrow(
                () -> {
                  rateLimiter.recordCodeMiss(me);
                  return error(HttpStatus.NOT_FOUND, FRIEND_CODE_NOT_FOUND, "코드를 다시 확인해 주세요.");
                });
    if (peer.equals(me)) {
      throw error(HttpStatus.UNPROCESSABLE_ENTITY, OWN_FRIEND_CODE, "내 코드예요.");
    }
    pairLock.lock(me, peer);
    Instant now = clock.instant();
    expireStale(me, peer, now);
    if (relations.blocks(me, peer)) {
      throw error(
          HttpStatus.UNPROCESSABLE_ENTITY, PEER_BLOCKED_BY_ME, "차단한 사람이에요. 차단을 풀면 요청할 수 있어요.");
    }
    if (relations.areFriends(me, peer)) {
      throw error(HttpStatus.CONFLICT, ALREADY_FRIENDS, "이미 친구예요.");
    }
    if (liveRequest(me, peer) != null) {
      throw error(HttpStatus.CONFLICT, FRIEND_REQUEST_ALREADY_SENT, "이미 요청을 보냈어요.");
    }
    if (relations.blocks(peer, me)) {
      throw error(HttpStatus.FORBIDDEN, FRIEND_REQUEST_NOT_ALLOWED, "요청을 보낼 수 없어요.");
    }
    UUID reverse = pendingRequest(peer, me);
    if (reverse != null) {
      // 상대가 먼저 보낸 요청이 대기 중이면 내 요청은 그 요청을 수락한 것과 같다(research R7).
      return new SendResult(null, acceptLocked(me, peer, reverse, now));
    }
    if (relations.friendCount(me) >= properties.friendLimit()) {
      throw limitReached(FRIEND_LIMIT_REACHED, "친구는 " + properties.friendLimit() + "명까지 맺을 수 있어요.");
    }
    rateLimiter.checkRequestQuota(me);
    UUID requestId = UUID.randomUUID();
    Instant expiresAt = now.plus(properties.requestExpiry());
    jdbc.update(
        """
        INSERT INTO friend_requests (id, requester_id, addressee_id, status, source, created_at, expires_at)
        VALUES (?, ?, ?, 'PENDING', ?, ?, ?)""",
        requestId,
        me,
        peer,
        source.name(),
        now.atOffset(ZoneOffset.UTC),
        expiresAt.atOffset(ZoneOffset.UTC));
    FriendUser requester = active(me);
    FriendUser addressee = active(peer);
    push.enqueue(
        FriendPushMessage.requestReceived(peer, addressee.accountHint(), requester.nickname()));
    log.info("friend request created source={}", source);
    return new SendResult(
        new FriendRequestItem(requestId, peer, addressee.nickname(), now, expiresAt), null);
  }

  /** 받은 요청을 수락한다. 이미 수락했으면 같은 친구를 돌려준다. */
  @Transactional
  public Friend accept(UUID me, UUID requestId) {
    Received received = received(me, requestId);
    if (received == null || users.findActive(received.requester()).isEmpty()) {
      throw notFound();
    }
    pairLock.lock(me, received.requester());
    Instant now = clock.instant();
    Received locked = received(me, requestId);
    if (locked == null) {
      throw notFound();
    }
    if ("ACCEPTED".equals(locked.status()) && relations.areFriends(me, locked.requester())) {
      return new Friend(
          locked.requester(),
          active(locked.requester()).nickname(),
          relations.since(me, locked.requester()));
    }
    if (!"PENDING".equals(locked.status()) || !locked.expiresAt().isAfter(now)) {
      throw notFound();
    }
    return acceptLocked(me, locked.requester(), requestId, now);
  }

  /** 받은 요청을 거절한다. 상대에게 알리지 않고, 이미 거절했거나 만료된 요청도 그대로 성공이다. */
  @Transactional
  public void reject(UUID me, UUID requestId) {
    Received received = received(me, requestId);
    if (received == null) {
      throw notFound();
    }
    pairLock.lock(me, received.requester());
    jdbc.update(
        """
        UPDATE friend_requests SET status = 'REJECTED', responded_at = ?
        WHERE id = ? AND addressee_id = ? AND status = 'PENDING'""",
        clock.instant().atOffset(ZoneOffset.UTC),
        requestId,
        me);
  }

  // 쌍 잠금 안. 두 사람의 상한을 보고 친구 관계를 만든 뒤 요청한 사람에게 수락 push를 보낸다.
  private Friend acceptLocked(UUID me, UUID requester, UUID requestId, Instant now) {
    if (relations.friendCount(me) >= properties.friendLimit()) {
      throw limitReached(FRIEND_LIMIT_REACHED, "친구는 " + properties.friendLimit() + "명까지 맺을 수 있어요.");
    }
    if (relations.friendCount(requester) >= properties.friendLimit()) {
      throw limitReached(PEER_FRIEND_LIMIT_REACHED, "상대가 친구를 더 맺을 수 없어요.");
    }
    jdbc.update(
        "UPDATE friend_requests SET status = 'ACCEPTED', responded_at = ? WHERE id = ?",
        now.atOffset(ZoneOffset.UTC),
        requestId);
    Instant since = relations.addFriendship(me, requester, requestId, now);
    FriendUser accepter = active(me);
    FriendUser requesterUser = active(requester);
    push.enqueue(
        FriendPushMessage.requestAccepted(
            requester, requesterUser.accountHint(), accepter.nickname()));
    return new Friend(requester, requesterUser.nickname(), since);
  }

  // 같은 쌍에서 만료된 대기·거절 요청을 EXPIRED로 바꾼다(data-model 3절). 쌍 잠금 안에서 부른다.
  private void expireStale(UUID one, UUID other, Instant now) {
    jdbc.update(
        """
        UPDATE friend_requests SET status = 'EXPIRED'
        WHERE ((requester_id = ? AND addressee_id = ?) OR (requester_id = ? AND addressee_id = ?))
          AND status IN ('PENDING', 'REJECTED') AND expires_at <= ?""",
        one,
        other,
        other,
        one,
        now.atOffset(ZoneOffset.UTC));
  }

  // 만료 전 대기·거절 요청. 보낸 사람에게는 둘 다 "요청 보냄"이다.
  @Nullable
  private UUID liveRequest(UUID requester, UUID addressee) {
    return first(
        """
        SELECT id FROM friend_requests
        WHERE requester_id = ? AND addressee_id = ? AND status IN ('PENDING', 'REJECTED')""",
        requester,
        addressee);
  }

  @Nullable
  private UUID pendingRequest(UUID requester, UUID addressee) {
    return first(
        """
        SELECT id FROM friend_requests
        WHERE requester_id = ? AND addressee_id = ? AND status = 'PENDING'""",
        requester,
        addressee);
  }

  @Nullable
  private UUID first(String sql, Object... args) {
    List<UUID> ids = jdbc.queryForList(sql, UUID.class, args);
    return ids.isEmpty() ? null : ids.get(0);
  }

  private record Received(UUID requester, String status, Instant expiresAt) {}

  @Nullable
  private Received received(UUID me, UUID requestId) {
    List<Received> rows =
        jdbc.query(
            "SELECT requester_id, status, expires_at FROM friend_requests WHERE id = ? AND addressee_id = ?",
            (rs, rowNum) ->
                new Received(
                    rs.getObject("requester_id", UUID.class),
                    rs.getString("status"),
                    rs.getTimestamp("expires_at").toInstant()),
            requestId,
            me);
    return rows.isEmpty() ? null : rows.get(0);
  }

  private FriendUser active(UUID userId) {
    return users.findActive(userId).orElseThrow(FriendRequestService::notFound);
  }

  private ApiException limitReached(String code, String message) {
    return new ApiException(
        HttpStatus.CONFLICT, code, message, Map.of("limit", properties.friendLimit()));
  }

  private static ApiException notFound() {
    return error(HttpStatus.NOT_FOUND, FRIEND_REQUEST_NOT_FOUND, "요청을 찾을 수 없어요.");
  }

  private static ApiException error(HttpStatus status, String code, String message) {
    return new ApiException(status, code, message);
  }
}
