package com.learnrun.friends.relation;

import com.learnrun.friends.relation.FriendViews.BlockedPeer;
import com.learnrun.shared.error.ApiException;
import com.learnrun.shared.error.ErrorCodes;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 차단·해제·차단 목록(data-model 5절, research R8). 친구이거나 나에게 대기 중인 요청을 보낸 사람만 차단할 수 있다. 차단하면 같은 트랜잭션에서 친구
 * 관계를 지우고 두 사람 사이의 대기 요청을 정리한다. 내가 보낸 것은 취소(상대 목록에서 바로 사라짐), 상대가 보낸 것은 거절(상대에게는 만료 시점까지 그대로 보임)이다.
 * 상대에게는 알리지 않는다. 해제해도 친구 관계와 요청은 되살리지 않는다.
 */
@Service
@RequiredArgsConstructor
public class FriendBlockService {
  private final JdbcTemplate jdbc;
  private final FriendPairLock pairLock;
  private final FriendRelations relations;
  private final Clock clock;

  @Transactional
  public void block(UUID me, UUID peer) {
    if (me.equals(peer)) {
      throw new ApiException(
          HttpStatus.BAD_REQUEST,
          ErrorCodes.VALIDATION_FAILED,
          "자기 자신은 차단할 수 없어요.",
          Map.of("field", "peerId"));
    }
    pairLock.lock(me, peer);
    Instant now = clock.instant();
    if (relations.blocks(me, peer)) {
      return;
    }
    // peerId를 추측해 차단 목록을 만들지 못하게, 친구도 아니고 나에게 요청을 보낸 적도 없는 사람은 없는 사람처럼 다룬다.
    if (!relations.areFriends(me, peer) && !hasPendingFrom(peer, me, now)) {
      throw new ApiException(HttpStatus.NOT_FOUND, ErrorCodes.NOT_FOUND, "상대를 찾을 수 없어요.");
    }
    jdbc.update(
        "INSERT INTO friend_blocks (blocker_id, blocked_id, created_at) VALUES (?, ?, ?)",
        me,
        peer,
        now.atOffset(ZoneOffset.UTC));
    relations.removeFriendship(me, peer);
    jdbc.update(
        """
        UPDATE friend_requests SET status = 'CANCELLED', responded_at = ?
        WHERE requester_id = ? AND addressee_id = ? AND status = 'PENDING'""",
        now.atOffset(ZoneOffset.UTC),
        me,
        peer);
    jdbc.update(
        """
        UPDATE friend_requests SET status = 'REJECTED', responded_at = ?
        WHERE requester_id = ? AND addressee_id = ? AND status = 'PENDING'""",
        now.atOffset(ZoneOffset.UTC),
        peer,
        me);
  }

  /** 차단 목록에 없어도 그대로 성공이다. */
  @Transactional
  public void unblock(UUID me, UUID peer) {
    jdbc.update("DELETE FROM friend_blocks WHERE blocker_id = ? AND blocked_id = ?", me, peer);
  }

  /** 내가 차단한 사람. 상대 계정이 ACTIVE가 아니면 빠진다. 최근 차단 순이다. */
  @Transactional(readOnly = true)
  public List<BlockedPeer> list(UUID me) {
    return jdbc.query(
        """
        SELECT b.blocked_id, u.nickname, b.created_at
        FROM friend_blocks b JOIN users u ON u.id = b.blocked_id
        WHERE b.blocker_id = ? AND u.status = 'ACTIVE'
        ORDER BY b.created_at DESC, b.blocked_id""",
        (rs, rowNum) ->
            new BlockedPeer(
                rs.getObject("blocked_id", UUID.class),
                rs.getString("nickname"),
                rs.getTimestamp("created_at").toInstant()),
        me);
  }

  private boolean hasPendingFrom(UUID requester, UUID addressee, Instant now) {
    return Boolean.TRUE.equals(
        jdbc.queryForObject(
            """
            SELECT EXISTS (
                SELECT 1 FROM friend_requests
                WHERE requester_id = ? AND addressee_id = ? AND status = 'PENDING' AND expires_at > ?)""",
            Boolean.class,
            requester,
            addressee,
            now.atOffset(ZoneOffset.UTC)));
  }
}
