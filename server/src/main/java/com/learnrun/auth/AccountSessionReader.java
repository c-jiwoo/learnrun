package com.learnrun.auth;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

/** 매 요청 계정 status와 session 폐기 여부를 DB에서 다시 읽는다(research 4절). */
@Component
@RequiredArgsConstructor
public class AccountSessionReader {
  private final JdbcTemplate jdbc;
  private final Clock clock;

  private record Row(
      String userStatus, @Nullable OffsetDateTime revokedAt, OffsetDateTime expiresAt) {}

  public SessionStatus status(AccessTokenClaims claims) {
    List<Row> rows =
        jdbc.query(
            """
            SELECT u.status, s.revoked_at, s.expires_at
            FROM auth_sessions s
            JOIN users u ON u.id = s.user_id
            WHERE s.id = ? AND s.user_id = ?""",
            (rs, rowNum) ->
                new Row(
                    rs.getString("status"),
                    rs.getObject("revoked_at", OffsetDateTime.class),
                    rs.getObject("expires_at", OffsetDateTime.class)),
            claims.sessionId(),
            claims.userId());
    if (rows.isEmpty()) {
      return SessionStatus.REVOKED;
    }
    Row row = rows.get(0);
    if (!"ACTIVE".equals(row.userStatus())) {
      return SessionStatus.ACCOUNT_BLOCKED;
    }
    if (row.revokedAt() != null) {
      return SessionStatus.REVOKED;
    }
    if (!row.expiresAt().toInstant().isAfter(clock.instant())) {
      return SessionStatus.REVOKED;
    }
    return SessionStatus.ACTIVE;
  }

  /** 마지막 기록 초기화 시각(001 US7). 초기화한 적이 없으면 null이다. {@link DataResetGuard}가 쓴다. */
  @Nullable
  public java.time.Instant dataResetAt(java.util.UUID userId) {
    List<OffsetDateTime> rows =
        jdbc.query(
            "SELECT data_reset_at FROM users WHERE id = ?",
            (rs, rowNum) -> rs.getObject("data_reset_at", OffsetDateTime.class),
            userId);
    return rows.isEmpty() || rows.get(0) == null ? null : rows.get(0).toInstant();
  }
}
