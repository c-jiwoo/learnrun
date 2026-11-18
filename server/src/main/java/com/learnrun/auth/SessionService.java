package com.learnrun.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * session 발급·회전·폐기(research 4절, data-model 16절). access 15분, refresh 30일, refresh는 쓸 때마다 회전한다.
 * refresh 원문은 저장하지 않고 SHA-256만 둔다. 이미 회전·폐기된 refresh를 다시 내면 탈취로 보고 family 전체를 폐기한다.
 */
@Service
@RequiredArgsConstructor
public class SessionService {
  public static final Duration ACCESS_TTL = Duration.ofMinutes(15);
  public static final Duration REFRESH_TTL = Duration.ofDays(30);

  private final JdbcTemplate jdbc;
  private final JwtService jwt;
  private final Clock clock;
  private final TransactionTemplate transactions;

  /** 새 기기 로그인. 새 family를 만든다. 호출자 트랜잭션 안에서 부른다. */
  public TokenPair issue(UUID userId) {
    return issue(userId, UUID.randomUUID());
  }

  /** 재사용 감지 시 family 폐기는 401과 함께 롤백되면 안 되므로 별도 트랜잭션으로 커밋한 뒤 거절한다. */
  public TokenPair refresh(String refreshToken) {
    AccessTokenClaims claims;
    try {
      claims = jwt.verifyRefresh(refreshToken);
    } catch (InvalidAccessTokenException e) {
      throw new RefreshRejectedException();
    }
    Outcome outcome =
        Objects.requireNonNull(transactions.execute(status -> rotate(claims, refreshToken)));
    if (outcome.pair() == null) {
      throw new RefreshRejectedException();
    }
    return outcome.pair();
  }

  /** 현재 session만 폐기한다. 다른 기기 session은 남긴다. */
  @Transactional
  public void logout(UUID sessionId) {
    jdbc.update(
        "UPDATE auth_sessions SET revoked_at = ? WHERE id = ? AND revoked_at IS NULL",
        now().atOffset(ZoneOffset.UTC),
        sessionId);
  }

  /** 계정의 모든 session 폐기. 호출자 트랜잭션 안에서 부른다. */
  /** 열린 세션을 모두 폐기하고 폐기한 수를 돌려준다(016 운영자 세션 강제 만료가 쓴다). */
  public int revokeAll(UUID userId, Instant at) {
    return jdbc.update(
        "UPDATE auth_sessions SET revoked_at = ? WHERE user_id = ? AND revoked_at IS NULL",
        at.atOffset(ZoneOffset.UTC),
        userId);
  }

  private record Outcome(@Nullable TokenPair pair) {}

  private Outcome rotate(AccessTokenClaims claims, String refreshToken) {
    Instant now = now();
    StoredSession session =
        jdbc
            .query(
                """
                SELECT s.family_id, s.revoked_at, s.expires_at, u.status
                FROM auth_sessions s JOIN users u ON u.id = s.user_id
                WHERE s.id = ? AND s.user_id = ? AND s.refresh_token_hash = ?
                FOR UPDATE OF s
                """,
                (rs, rowNum) ->
                    new StoredSession(
                        rs.getObject("family_id", UUID.class),
                        rs.getObject("revoked_at", OffsetDateTime.class) != null,
                        rs.getObject("expires_at", OffsetDateTime.class).toInstant(),
                        "ACTIVE".equals(rs.getString("status"))),
                claims.sessionId(),
                claims.userId(),
                Secrets.sha256Hex(refreshToken))
            .stream()
            .findFirst()
            .orElse(null);
    if (session == null) {
      return new Outcome(null);
    }
    if (session.revoked()) {
      jdbc.update(
          "UPDATE auth_sessions SET revoked_at = ? WHERE family_id = ? AND revoked_at IS NULL",
          now.atOffset(ZoneOffset.UTC),
          session.familyId());
      return new Outcome(null);
    }
    if (!session.active() || !session.expiresAt().isAfter(now)) {
      return new Outcome(null);
    }
    jdbc.update(
        "UPDATE auth_sessions SET revoked_at = ? WHERE id = ?",
        now.atOffset(ZoneOffset.UTC),
        claims.sessionId());
    return new Outcome(issue(claims.userId(), session.familyId()));
  }

  private record StoredSession(UUID familyId, boolean revoked, Instant expiresAt, boolean active) {}

  private TokenPair issue(UUID userId, UUID familyId) {
    Instant now = now();
    UUID sessionId = UUID.randomUUID();
    AccessTokenClaims claims = new AccessTokenClaims(userId, sessionId);
    String access = jwt.issue(claims, JwtService.TOKEN_USE_ACCESS, now, ACCESS_TTL);
    String refresh = jwt.issue(claims, JwtService.TOKEN_USE_REFRESH, now, REFRESH_TTL);
    jdbc.update(
        """
        INSERT INTO auth_sessions (id, user_id, family_id, refresh_token_hash, created_at, expires_at)
        VALUES (?, ?, ?, ?, ?, ?)
        """,
        sessionId,
        userId,
        familyId,
        Secrets.sha256Hex(refresh),
        now.atOffset(ZoneOffset.UTC),
        now.plus(REFRESH_TTL).atOffset(ZoneOffset.UTC));
    Account account =
        Objects.requireNonNull(
            jdbc.queryForObject(
                "SELECT account_hint, data_reset_at FROM users WHERE id = ?",
                (rs, rowNum) -> {
                  OffsetDateTime resetAt = rs.getObject("data_reset_at", OffsetDateTime.class);
                  return new Account(
                      rs.getString("account_hint"), resetAt == null ? null : resetAt.toInstant());
                },
                userId));
    return new TokenPair(
        access,
        refresh,
        TokenPair.BEARER,
        ACCESS_TTL.getSeconds(),
        userId,
        account.accountHint(),
        account.dataResetAt());
  }

  private record Account(String accountHint, @Nullable Instant dataResetAt) {}

  private Instant now() {
    return clock.instant().truncatedTo(ChronoUnit.MILLIS);
  }
}
