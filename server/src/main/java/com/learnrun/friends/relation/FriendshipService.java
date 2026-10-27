package com.learnrun.friends.relation;

import com.learnrun.friends.FriendsProperties;
import com.learnrun.friends.code.FriendCodeService;
import com.learnrun.friends.code.FriendCodeService.FriendCode;
import com.learnrun.friends.relation.FriendViews.Friend;
import com.learnrun.friends.relation.FriendViews.FriendRequestItem;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 친구 화면 조회와 친구 삭제(data-model 3·4절). 상대 계정이 ACTIVE인 행만 보여 주고, 친구의 기록·스테이지는 내려 주지 않는다(spec FR-016,
 * FR-023). 보낸 요청은 상대가 거절했어도 만료 전까지 그대로 보인다(research R8).
 */
@Service
@RequiredArgsConstructor
public class FriendshipService {
  private final JdbcTemplate jdbc;
  private final FriendCodeService codes;
  private final FriendPairLock pairLock;
  private final FriendRelations relations;
  private final FriendsProperties properties;
  private final Clock clock;

  public record Home(
      FriendCode code,
      List<Friend> friends,
      List<FriendRequestItem> incoming,
      List<FriendRequestItem> outgoing,
      int friendLimit,
      Instant serverTime) {}

  /** 내 코드가 없으면 이 조회에서 발급한다. */
  @Transactional
  public Home home(UUID me) {
    Instant now = clock.instant();
    FriendCode code = codes.currentOrIssue(me);
    List<Friend> friends =
        jdbc.query(
            """
            SELECT u.id AS peer_id, u.nickname, f.created_at
            FROM friendships f
            JOIN users u ON u.id = CASE WHEN f.user_a = ? THEN f.user_b ELSE f.user_a END
            WHERE (f.user_a = ? OR f.user_b = ?) AND u.status = 'ACTIVE'
            ORDER BY u.nickname, u.id""",
            (rs, rowNum) ->
                new Friend(
                    rs.getObject("peer_id", UUID.class),
                    rs.getString("nickname"),
                    rs.getTimestamp("created_at").toInstant()),
            me,
            me,
            me);
    List<FriendRequestItem> incoming =
        jdbc.query(
            """
            SELECT r.id, r.requester_id AS peer_id, u.nickname, r.created_at, r.expires_at
            FROM friend_requests r JOIN users u ON u.id = r.requester_id
            WHERE r.addressee_id = ? AND r.status = 'PENDING' AND r.expires_at > ? AND u.status = 'ACTIVE'
            ORDER BY r.created_at, r.id""",
            REQUEST,
            me,
            now.atOffset(ZoneOffset.UTC));
    List<FriendRequestItem> outgoing =
        jdbc.query(
            """
            SELECT r.id, r.addressee_id AS peer_id, u.nickname, r.created_at, r.expires_at
            FROM friend_requests r JOIN users u ON u.id = r.addressee_id
            WHERE r.requester_id = ? AND r.status IN ('PENDING', 'REJECTED') AND r.expires_at > ?
              AND u.status = 'ACTIVE'
            ORDER BY r.created_at DESC, r.id""",
            REQUEST,
            me,
            now.atOffset(ZoneOffset.UTC));
    return new Home(code, friends, incoming, outgoing, properties.friendLimit(), now);
  }

  /** 양쪽 목록에서 지운다. 상대에게 알리지 않고, 친구가 아니어도 그대로 성공이다. */
  @Transactional
  public void remove(UUID me, UUID peer) {
    if (me.equals(peer)) {
      return;
    }
    pairLock.lock(me, peer);
    relations.removeFriendship(me, peer);
  }

  private static final RowMapper<FriendRequestItem> REQUEST =
      (rs, rowNum) ->
          new FriendRequestItem(
              rs.getObject("id", UUID.class),
              rs.getObject("peer_id", UUID.class),
              rs.getString("nickname"),
              rs.getTimestamp("created_at").toInstant(),
              rs.getTimestamp("expires_at").toInstant());
}
