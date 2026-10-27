package com.learnrun.admin.auth;

import com.learnrun.admin.AdminErrorCodes;
import com.learnrun.auth.AuthChallengeService;
import com.learnrun.auth.GoogleIdentity;
import com.learnrun.auth.InvalidAccessTokenException;
import com.learnrun.auth.Secrets;
import com.learnrun.shared.error.ApiException;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 운영자 세션(016 research R2). 허용 목록은 subject 해시끼리 비교하고, 로그인 때만이 아니라 요청마다 다시 본다. 목록에서 빠진 운영자는 세션이 남아
 * 있어도 다음 요청부터 거절된다(spec FR-003).
 */
@Slf4j
@Service
public class OperatorSessionService {
  private final JdbcTemplate jdbc;
  private final AuthChallengeService challenges;
  private final OperatorTokenService tokens;
  private final OperatorProperties properties;
  private final Clock clock;
  private final List<String> allowedHashes;

  public OperatorSessionService(
      JdbcTemplate jdbc,
      AuthChallengeService challenges,
      OperatorTokenService tokens,
      OperatorProperties properties,
      Clock clock) {
    this.jdbc = jdbc;
    this.challenges = challenges;
    this.tokens = tokens;
    this.properties = properties;
    this.clock = clock;
    this.allowedHashes = properties.subjects().stream().map(Secrets::sha256Hex).toList();
  }

  public record SignedIn(String token, AuthenticatedOperator operator) {}

  /**
   * challenge nonce를 소비하고 세션을 만든다. 허용 목록에 없으면 403이고 challenge 소비도 롤백된다. 거절한 subject는 원본 대신 해시만 로그에
   * 남긴다.
   */
  @Transactional
  public SignedIn signIn(UUID challengeId, GoogleIdentity identity) {
    challenges.consume(challengeId, identity.nonce());
    String subjectHash = Secrets.sha256Hex(identity.subject());
    if (!allowedHashes.contains(subjectHash)) {
      log.warn("operator sign-in rejected subjectHash={}", subjectHash);
      throw new ApiException(
          HttpStatus.FORBIDDEN, AdminErrorCodes.OPERATOR_FORBIDDEN, "운영자 권한이 없어요.");
    }
    Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
    AuthenticatedOperator operator =
        new AuthenticatedOperator(
            subjectHash, UUID.randomUUID(), identity.email(), now.plus(properties.sessionTtl()));
    jdbc.update(
        "INSERT INTO operator_sessions (id, subject_hash, email, created_at, expires_at) VALUES (?, ?, ?, ?, ?)",
        operator.sessionId(),
        subjectHash,
        operator.email(),
        now.atOffset(ZoneOffset.UTC),
        operator.expiresAt().atOffset(ZoneOffset.UTC));
    log.info("operator signed in subjectHash={} sessionId={}", subjectHash, operator.sessionId());
    String token =
        tokens.issue(
            new OperatorClaims(subjectHash, operator.sessionId(), operator.expiresAt()), now);
    return new SignedIn(token, operator);
  }

  /** 이미 폐기된 세션이어도 조용히 끝낸다. */
  public void logout(UUID sessionId) {
    jdbc.update(
        "UPDATE operator_sessions SET revoked_at = ? WHERE id = ? AND revoked_at IS NULL",
        clock.instant().atOffset(ZoneOffset.UTC),
        sessionId);
  }

  /** 서명·만료, 세션 폐기·만료, 허용 목록을 모두 본다. 하나라도 어긋나면 빈 값이다. */
  public Optional<AuthenticatedOperator> authenticate(String token) {
    OperatorClaims claims;
    try {
      claims = tokens.verify(token);
    } catch (InvalidAccessTokenException e) {
      return Optional.empty();
    }
    if (!allowedHashes.contains(claims.subjectHash())) {
      return Optional.empty();
    }
    List<Map<String, Object>> rows =
        jdbc.queryForList(
            """
            SELECT email FROM operator_sessions
            WHERE id = ? AND subject_hash = ? AND revoked_at IS NULL AND expires_at > ?
            """,
            claims.sessionId(),
            claims.subjectHash(),
            OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC));
    if (rows.isEmpty()) {
      return Optional.empty();
    }
    return Optional.of(
        new AuthenticatedOperator(
            claims.subjectHash(),
            claims.sessionId(),
            (String) rows.getFirst().get("email"),
            claims.expiresAt()));
  }
}
