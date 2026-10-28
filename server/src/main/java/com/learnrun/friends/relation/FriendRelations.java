package com.learnrun.friends.relation;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

/** 친구 관계·차단 표를 읽고 쓰는 공용 쿼리(data-model 4·5절). 쓰기는 호출한 쪽이 쌍 잠금을 잡은 트랜잭션 안에서 한다. */
@Component
@RequiredArgsConstructor
public class FriendRelations {
  private final JdbcTemplate jdbc;

  /** 친구 수. 보낸·받은 요청은 세지 않는다(research R7). */
  public int friendCount(UUID userId) {
    Integer count =
        jdbc.queryForObject(
            "SELECT count(*) FROM friendships WHERE user_a = ? OR user_b = ?",
            Integer.class,
            userId,
            userId);
    return count == null ? 0 : count;
  }

  public boolean areFriends(UUID one, UUID other) {
    FriendPair pair = FriendPair.of(one, other);
    return Boolean.TRUE.equals(
        jdbc.queryForObject(
            "SELECT EXISTS (SELECT 1 FROM friendships WHERE user_a = ? AND user_b = ?)",
            Boolean.class,
            pair.low(),
            pair.high()));
  }

  /** {@code blocker}가 {@code blocked}를 차단했는지(한 방향). */
  public boolean blocks(UUID blocker, UUID blocked) {
    return Boolean.TRUE.equals(
        jdbc.queryForObject(
            "SELECT EXISTS (SELECT 1 FROM friend_blocks WHERE blocker_id = ? AND blocked_id = ?)",
            Boolean.class,
            blocker,
            blocked));
  }

  /** 이미 있으면 그대로 둔다. 만든 시각(이미 있으면 처음 시각)을 돌려준다. */
  public Instant addFriendship(UUID one, UUID other, @Nullable UUID sourceRequestId, Instant now) {
    FriendPair pair = FriendPair.of(one, other);
    jdbc.update(
        """
        INSERT INTO friendships (user_a, user_b, created_at, source_request_id) VALUES (?, ?, ?, ?)
        ON CONFLICT (user_a, user_b) DO NOTHING""",
        pair.low(),
        pair.high(),
        now.atOffset(ZoneOffset.UTC),
        sourceRequestId);
    return since(one, other);
  }

  public Instant since(UUID one, UUID other) {
    FriendPair pair = FriendPair.of(one, other);
    return jdbc.queryForObject(
            "SELECT created_at FROM friendships WHERE user_a = ? AND user_b = ?",
            java.sql.Timestamp.class,
            pair.low(),
            pair.high())
        .toInstant();
  }

  public void removeFriendship(UUID one, UUID other) {
    FriendPair pair = FriendPair.of(one, other);
    jdbc.update("DELETE FROM friendships WHERE user_a = ? AND user_b = ?", pair.low(), pair.high());
  }
}
