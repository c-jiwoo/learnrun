package com.learnrun.friends.notify;

import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 친구 러닝 알림을 받을 사람(T048, research R2). 달린 사람과 친구이고, "친구 달리기 알림 받기"가 켜져 있고, 어느 방향으로도 차단이 없고, 계정이
 * ACTIVE인 사용자다. 받는 사람의 OS 알림 권한은 서버가 알 수 없어 앱이 받은 뒤 확인한다.
 */
@Component
@RequiredArgsConstructor
public class FriendRecipientQuery {
  private final JdbcTemplate jdbc;

  /** 받는 사용자와 그 계정의 대조 값(accountHint). */
  public record Recipient(UUID userId, String accountHint) {}

  public List<Recipient> recipients(UUID runnerId) {
    return jdbc.query(
        """
        SELECT u.id, u.account_hint
        FROM friendships f
        JOIN users u ON u.id = CASE WHEN f.user_a = ? THEN f.user_b ELSE f.user_a END
        LEFT JOIN user_profiles p ON p.user_id = u.id
        WHERE (f.user_a = ? OR f.user_b = ?)
          AND u.status = 'ACTIVE'
          AND COALESCE(p.friend_notification_receive, true)
          AND NOT EXISTS (
              SELECT 1 FROM friend_blocks b
              WHERE (b.blocker_id = ? AND b.blocked_id = u.id) OR (b.blocker_id = u.id AND b.blocked_id = ?))
        ORDER BY u.id""",
        (rs, rowNum) -> new Recipient(rs.getObject("id", UUID.class), rs.getString("account_hint")),
        runnerId,
        runnerId,
        runnerId,
        runnerId,
        runnerId);
  }
}
