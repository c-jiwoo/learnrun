package com.learnrun.admin.audit;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Repository;

/** 감사 로그 조회(spec FR-027). 읽기만 한다. */
@Repository
@RequiredArgsConstructor
public class AdminAuditQuery {
  public static final int PAGE_SIZE = 50;
  private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");

  private final NamedParameterJdbcTemplate jdbc;

  /** contracts/openapi.yaml AuditEntry. */
  public record Entry(
      UUID id,
      Instant occurredAt,
      @Nullable String operatorEmail,
      String kind,
      @Nullable UUID targetUserId,
      @Nullable String reason,
      String outcome,
      @Nullable String failureCode,
      @Nullable String traceId) {}

  /** contracts/openapi.yaml AuditPage. */
  public record Page(List<Entry> items, int page, boolean hasNext) {}

  public record Filter(
      @Nullable LocalDate from,
      @Nullable LocalDate to,
      @Nullable String operatorEmail,
      @Nullable UUID userId,
      @Nullable AuditKind kind) {}

  /** from·to는 한국 시간 날짜이고 양 끝을 포함한다. 시각 최신순 50건. */
  public Page find(Filter filter, int page) {
    MapSqlParameterSource params =
        new MapSqlParameterSource()
            .addValue("limit", PAGE_SIZE + 1)
            .addValue("offset", (long) page * PAGE_SIZE);
    List<String> where = new ArrayList<>();
    if (filter.from() != null) {
      where.add("occurred_at >= :from");
      params.addValue("from", Timestamp.from(filter.from().atStartOfDay(ZONE).toInstant()));
    }
    if (filter.to() != null) {
      where.add("occurred_at < :to");
      params.addValue("to", Timestamp.from(filter.to().plusDays(1).atStartOfDay(ZONE).toInstant()));
    }
    if (filter.operatorEmail() != null) {
      where.add("operator_email = :email");
      params.addValue("email", filter.operatorEmail());
    }
    if (filter.userId() != null) {
      where.add("target_user_id = :userId");
      params.addValue("userId", filter.userId());
    }
    if (filter.kind() != null) {
      where.add("kind = :kind");
      params.addValue("kind", filter.kind().name());
    }
    String sql =
        """
        SELECT id, occurred_at, operator_email, kind, target_user_id, reason, outcome, failure_code, trace_id
        FROM admin_audit_log"""
            + (where.isEmpty() ? "" : " WHERE " + String.join(" AND ", where))
            + " ORDER BY occurred_at DESC, id LIMIT :limit OFFSET :offset";
    List<Entry> rows =
        jdbc.query(
            sql,
            params,
            (rs, i) ->
                new Entry(
                    rs.getObject("id", UUID.class),
                    rs.getTimestamp("occurred_at").toInstant(),
                    rs.getString("operator_email"),
                    rs.getString("kind"),
                    rs.getObject("target_user_id", UUID.class),
                    rs.getString("reason"),
                    rs.getString("outcome"),
                    rs.getString("failure_code"),
                    rs.getString("trace_id")));
    boolean hasNext = rows.size() > PAGE_SIZE;
    return new Page(hasNext ? rows.subList(0, PAGE_SIZE) : rows, page, hasNext);
  }
}
