package com.learnrun.admin.users;

import com.learnrun.shared.logging.UserIdHasher;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Repository;

/** 어드민 유저 검색·상세 읽기(016 data-model 4절). 기존 표를 읽기만 한다. */
@Repository
@RequiredArgsConstructor
public class AdminUserQuery {
  public static final int PAGE_SIZE = 20;
  private static final ZoneId DEFAULT_ZONE = ZoneId.of("Asia/Seoul");

  private final NamedParameterJdbcTemplate jdbc;
  private final Clock clock;
  private final UserIdHasher hasher;

  /** q가 UUID면 id 완전 일치, 아니면 닉네임 부분 일치(대소문자 무시). 가입일 최신순. */
  public UserRowView.Page search(@Nullable String q, @Nullable String status, int page) {
    MapSqlParameterSource params =
        new MapSqlParameterSource()
            .addValue("limit", PAGE_SIZE + 1)
            .addValue("offset", (long) page * PAGE_SIZE);
    List<String> where = new ArrayList<>();
    if (q != null) {
      UUID id = toUuidOrNull(q);
      if (id != null) {
        where.add("id = :id");
        params.addValue("id", id);
      } else {
        where.add("nickname ILIKE :pattern ESCAPE '\\'");
        params.addValue("pattern", "%" + escapeLike(q) + "%");
      }
    }
    if (status != null) {
      where.add("status = :status");
      params.addValue("status", status);
    }
    String sql =
        "SELECT id, nickname, created_at, status FROM users"
            + (where.isEmpty() ? "" : " WHERE " + String.join(" AND ", where))
            + " ORDER BY created_at DESC, id LIMIT :limit OFFSET :offset";
    List<UserRowView> rows =
        jdbc.query(
            sql,
            params,
            (rs, i) ->
                new UserRowView(
                    rs.getObject("id", UUID.class),
                    rs.getString("nickname"),
                    instant(rs, "created_at"),
                    rs.getString("status")));
    boolean hasNext = rows.size() > PAGE_SIZE;
    return new UserRowView.Page(hasNext ? rows.subList(0, PAGE_SIZE) : rows, page, hasNext);
  }

  public boolean exists(UUID userId) {
    Boolean found =
        jdbc.queryForObject(
            "SELECT EXISTS (SELECT 1 FROM users WHERE id = :userId)",
            new MapSqlParameterSource("userId", userId),
            Boolean.class);
    return Boolean.TRUE.equals(found);
  }

  public Optional<UserDetailView> detail(UUID userId) {
    MapSqlParameterSource id = new MapSqlParameterSource("userId", userId);
    List<UserDetailView> found =
        jdbc.query(
            """
            SELECT id, nickname, created_at, status, deletion_requested_at, purge_at
            FROM users WHERE id = :userId
            """,
            id,
            (rs, i) ->
                new UserDetailView(
                    userId,
                    rs.getString("nickname"),
                    instant(rs, "created_at"),
                    rs.getString("status"),
                    instant(rs, "deletion_requested_at"),
                    instant(rs, "purge_at"),
                    consents(id),
                    stage(id),
                    runs(id),
                    engagement(id),
                    friendCount(id),
                    hasher.hash(userId),
                    hasher.isStable(),
                    collected(id),
                    devices(id)));
    return found.stream().findFirst();
  }

  private List<UserDetailView.Consent> consents(MapSqlParameterSource id) {
    return jdbc.query(
        """
        SELECT DISTINCT ON (kind) kind, text_version, agreed_at, withdrawn_at
        FROM consent_records WHERE user_id = :userId
        ORDER BY kind, agreed_at DESC, server_received_at DESC
        """,
        id,
        (rs, i) ->
            new UserDetailView.Consent(
                rs.getString("kind"),
                rs.getString("text_version"),
                instant(rs, "agreed_at"),
                instant(rs, "withdrawn_at")));
  }

  @Nullable
  private UserDetailView.Stage stage(MapSqlParameterSource id) {
    return jdbc
        .query(
            "SELECT current_stage_number, axis, reached_at FROM stage_states WHERE user_id = :userId",
            id,
            (rs, i) ->
                new UserDetailView.Stage(
                    rs.getInt("current_stage_number"),
                    rs.getString("axis"),
                    instant(rs, "reached_at")))
        .stream()
        .findFirst()
        .orElse(null);
  }

  private UserDetailView.Runs runs(MapSqlParameterSource id) {
    return jdbc.queryForObject(
        """
        SELECT count(*) AS total,
               count(*) FILTER (WHERE completed IS TRUE) AS completed,
               coalesce(sum((tracking ->> 'distanceMeters')::double precision)
                   FILTER (WHERE completed IS TRUE), 0) AS distance,
               max(started_at) AS last_started_at
        FROM runs WHERE user_id = :userId
        """,
        id,
        (rs, i) ->
            new UserDetailView.Runs(
                rs.getInt("total"),
                rs.getInt("completed"),
                rs.getDouble("distance"),
                instant(rs, "last_started_at")));
  }

  private UserDetailView.Engagement engagement(MapSqlParameterSource id) {
    List<Week> weeks =
        jdbc.query(
            """
            SELECT week_start, success, state, zone_id FROM streak_weeks
            WHERE user_id = :userId ORDER BY week_start DESC
            """,
            id,
            (rs, i) ->
                new Week(
                    rs.getObject("week_start", LocalDate.class),
                    (Boolean) rs.getObject("success"),
                    rs.getString("state"),
                    rs.getString("zone_id")));
    Integer best =
        jdbc
            .query(
                "SELECT best_streak FROM streak_best WHERE user_id = :userId",
                id,
                (rs, i) -> rs.getInt("best_streak"))
            .stream()
            .findFirst()
            .orElse(0);
    Integer xp =
        jdbc.queryForObject(
            "SELECT coalesce(sum(amount), 0) FROM xp_awards WHERE user_id = :userId",
            id,
            Integer.class);
    ZoneId zone = weeks.isEmpty() ? DEFAULT_ZONE : ZoneId.of(weeks.getFirst().zoneId());
    LocalDate thisWeek =
        LocalDate.now(clock.withZone(zone))
            .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    int current = currentStreak(weeks, thisWeek);
    return new UserDetailView.Engagement(current, Math.max(best, current), xp == null ? 0 : xp);
  }

  private int friendCount(MapSqlParameterSource id) {
    Integer count =
        jdbc.queryForObject(
            "SELECT count(*) FROM friendships WHERE user_a = :userId OR user_b = :userId",
            id,
            Integer.class);
    return count == null ? 0 : count;
  }

  /** 종류별 건수와 마지막 수집 시각(FR-035). 각 표의 user_id 인덱스로 유저 한 명 범위만 읽는다. 순서는 화면에 보이는 순서다. */
  private List<UserDetailView.Collected> collected(MapSqlParameterSource id) {
    MapSqlParameterSource params =
        new MapSqlParameterSource(id.getValues()).addValue("now", Timestamp.from(clock.instant()));
    return jdbc.query(
        """
        SELECT 1 AS ord, 'AUTH_SESSION' AS kind,
               count(*) FILTER (WHERE revoked_at IS NULL AND expires_at > :now) AS n,
               max(created_at) AS last_at
        FROM auth_sessions WHERE user_id = :userId
        UNION ALL
        SELECT 2, 'RUN', count(*), max(started_at) FROM runs WHERE user_id = :userId
        UNION ALL
        SELECT 3, 'CHECK_IN', count(*), max(c.recorded_at)
        FROM check_ins c JOIN runs r ON r.id = c.run_id WHERE r.user_id = :userId
        UNION ALL
        SELECT 4, 'MEASUREMENT', count(*), max(measured_at)
        FROM measurement_results WHERE user_id = :userId
        UNION ALL
        SELECT 5, 'WEIGHT_RECORD', count(*), max(created_at)
        FROM weight_records WHERE user_id = :userId
        UNION ALL
        SELECT 6, 'FEEDBACK_REQUEST', count(*), max(created_at)
        FROM feedback_requests WHERE user_id = :userId
        UNION ALL
        SELECT 7, 'FRIEND_REQUEST', count(*), max(created_at)
        FROM friend_requests WHERE requester_id = :userId OR addressee_id = :userId
        UNION ALL
        SELECT 8, 'GOAL_CHANGE', count(*), max(changed_at)
        FROM goal_change_reservations WHERE user_id = :userId
        UNION ALL
        SELECT 9, 'XP_AWARD', count(*), max(earned_at) FROM xp_awards WHERE user_id = :userId
        ORDER BY ord
        """,
        params,
        (rs, i) ->
            new UserDetailView.Collected(
                rs.getString("kind"), rs.getInt("n"), instant(rs, "last_at")));
  }

  /** fcm_token은 고르지 않는다. */
  private List<UserDetailView.Device> devices(MapSqlParameterSource id) {
    return jdbc.query(
        """
        SELECT platform, app_version, registered_at, last_seen_at
        FROM push_devices WHERE user_id = :userId ORDER BY last_seen_at DESC
        """,
        id,
        (rs, i) ->
            new UserDetailView.Device(
                rs.getString("platform"),
                rs.getString("app_version"),
                instant(rs, "registered_at"),
                instant(rs, "last_seen_at")));
  }

  record Week(LocalDate weekStart, @Nullable Boolean success, String state, String zoneId) {}

  /**
   * 012 data-model 3절의 currentStreak. 이번 주 행이 success=true면 이번 주부터, 아니면 지난주부터 거꾸로 이어진 성공 주를 센다. 지난주
   * 행이 없거나(앱을 안 열어 주 결과가 비었다) 중간에 빈 주가 있으면 거기서 끊긴다. weeks는 week_start 내림차순이다.
   *
   * @param thisWeek 유저 시간대 기준 이번 주 월요일.
   */
  static int currentStreak(List<Week> weeks, LocalDate thisWeek) {
    int index = 0;
    LocalDate expected = thisWeek;
    if (!weeks.isEmpty()
        && weeks.getFirst().weekStart().equals(thisWeek)
        && !Boolean.TRUE.equals(weeks.getFirst().success())) {
      index = 1;
      expected = thisWeek.minusWeeks(1);
    } else if (weeks.isEmpty() || !weeks.getFirst().weekStart().equals(thisWeek)) {
      expected = thisWeek.minusWeeks(1);
    }
    int streak = 0;
    for (int i = index; i < weeks.size(); i++) {
      Week week = weeks.get(i);
      if (!week.weekStart().equals(expected) || !Boolean.TRUE.equals(week.success())) {
        break;
      }
      streak++;
      expected = expected.minusWeeks(1);
    }
    return streak;
  }

  @Nullable
  private static Instant instant(ResultSet rs, String column) throws SQLException {
    Timestamp value = rs.getTimestamp(column);
    return value == null ? null : value.toInstant();
  }

  private static String escapeLike(String value) {
    return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
  }

  @Nullable
  private static UUID toUuidOrNull(String value) {
    if (value.length() != 36) {
      return null;
    }
    try {
      return UUID.fromString(value);
    } catch (IllegalArgumentException e) {
      return null;
    }
  }
}
