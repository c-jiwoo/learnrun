package com.learnrun.admin.users;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Repository;

/**
 * 유저 한 명의 활동 타임라인(016 FR-036, research R14). 기존 표에서 시각·종류만 골라 합치고 따로 저장하지 않는다. detail에는 상태·종류 코드만
 * 넣고 값 원본(체중, 통증 부위, 페이스, 좌표)은 넣지 않는다.
 */
@Repository
@RequiredArgsConstructor
public class AdminActivityQuery {
  public static final int PAGE_SIZE = 50;

  private final NamedParameterJdbcTemplate jdbc;

  /** contracts/openapi.yaml ActivityEvent. refId는 달리기 같은 관련 기록 ID이고 세션·기기에는 없다. */
  public record Event(
      Instant occurredAt, String kind, @Nullable String detail, @Nullable UUID refId) {}

  /** contracts/openapi.yaml ActivityPage. */
  public record Page(List<Event> items, int page, boolean hasNext) {}

  // 로그인은 refresh token family의 첫 발급이다. 토큰을 갱신할 때마다 auth_sessions 행이 생겨서 행마다 세면 갱신 횟수가 된다.
  private static final String SQL =
      """
      SELECT occurred_at, kind, detail, ref_id, sort_key FROM (
        SELECT created_at AS occurred_at, 'SIGNED_UP' AS kind, NULL::text AS detail,
               NULL::uuid AS ref_id, id::text AS sort_key
        FROM users WHERE id = :userId
        UNION ALL
        SELECT deletion_requested_at, 'DELETION_REQUESTED', NULL, NULL, id::text
        FROM users WHERE id = :userId AND deletion_requested_at IS NOT NULL
        UNION ALL
        SELECT min(created_at), 'SIGNED_IN', NULL, NULL, family_id::text
        FROM auth_sessions WHERE user_id = :userId GROUP BY family_id
        UNION ALL
        SELECT agreed_at, 'CONSENT_AGREED', kind || ' ' || text_version, NULL, id::text
        FROM consent_records WHERE user_id = :userId
        UNION ALL
        SELECT withdrawn_at, 'CONSENT_WITHDRAWN', kind || ' ' || text_version, NULL, id::text
        FROM consent_records WHERE user_id = :userId AND withdrawn_at IS NOT NULL
        UNION ALL
        SELECT started_at, 'RUN_STARTED', kind || ' · ' || mode, id, id::text
        FROM runs WHERE user_id = :userId
        UNION ALL
        SELECT measured_at, 'MEASUREMENT', type || CASE WHEN valid THEN '' ELSE ' · 무효' END,
               run_id, id::text
        FROM measurement_results WHERE user_id = :userId
        UNION ALL
        SELECT c.recorded_at, 'CHECK_IN', NULL, c.run_id, c.run_id::text
        FROM check_ins c JOIN runs r ON r.id = c.run_id WHERE r.user_id = :userId
        UNION ALL
        SELECT created_at, 'WEIGHT_RECORDED', source, NULL, id::text
        FROM weight_records WHERE user_id = :userId
        UNION ALL
        SELECT created_at, 'FEEDBACK_REQUESTED', status, run_id, id::text
        FROM feedback_requests WHERE user_id = :userId
        UNION ALL
        SELECT created_at, 'FRIEND_REQUEST_SENT', status, NULL, id::text
        FROM friend_requests WHERE requester_id = :userId
        UNION ALL
        SELECT created_at, 'FRIEND_REQUEST_RECEIVED', status, NULL, id::text
        FROM friend_requests WHERE addressee_id = :userId
        UNION ALL
        SELECT created_at, 'FRIEND_ADDED', NULL, NULL, user_a::text || user_b::text
        FROM friendships WHERE user_a = :userId OR user_b = :userId
        UNION ALL
        SELECT changed_at, 'GOAL_CHANGED', field || ' · ' || status, NULL, id::text
        FROM goal_change_reservations WHERE user_id = :userId
        UNION ALL
        SELECT registered_at, 'DEVICE_REGISTERED', platform || ' ' || app_version, NULL,
               device_id::text
        FROM push_devices WHERE user_id = :userId
      ) events
      ORDER BY occurred_at DESC, kind, sort_key
      LIMIT :limit OFFSET :offset
      """;

  public Page find(UUID userId, int page) {
    MapSqlParameterSource params =
        new MapSqlParameterSource("userId", userId)
            .addValue("limit", PAGE_SIZE + 1)
            .addValue("offset", (long) page * PAGE_SIZE);
    List<Event> rows =
        jdbc.query(
            SQL,
            params,
            (rs, i) ->
                new Event(
                    rs.getTimestamp("occurred_at").toInstant(),
                    rs.getString("kind"),
                    rs.getString("detail"),
                    rs.getObject("ref_id", UUID.class)));
    boolean hasNext = rows.size() > PAGE_SIZE;
    return new Page(hasNext ? rows.subList(0, PAGE_SIZE) : rows, page, hasNext);
  }
}
