package com.learnrun.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Google 로그인 nonce challenge 발급·소비(research 4절). 가입 전에는 계정 대신 이 challenge만 남긴다. 소비는 로그인 트랜잭션 안에서
 * 한다. SIGNUP_REQUIRED·422로 끝나면 롤백돼 같은 challenge로 가입을 이어 갈 수 있다.
 */
@Service
@RequiredArgsConstructor
public class AuthChallengeService {
  // 가입 화면(닉네임·생년월일·동의)을 거치는 시간까지 본 값. 확정 전 임시 기본값이다.
  public static final Duration TTL = Duration.ofMinutes(10);

  private final JdbcTemplate jdbc;
  private final Clock clock;

  // 만료 행 정리는 요청 경로에서 하지 않고 AccountPurgeJob이 맡는다.
  @Transactional
  public AuthChallenge create() {
    Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
    AuthChallenge challenge =
        new AuthChallenge(UUID.randomUUID(), Secrets.randomToken(), now.plus(TTL));
    jdbc.update(
        "INSERT INTO auth_challenges (id, nonce_hash, created_at, expires_at) VALUES (?, ?, ?, ?)",
        challenge.challengeId(),
        Secrets.sha256Hex(challenge.nonce()),
        now.atOffset(ZoneOffset.UTC),
        challenge.expiresAt().atOffset(ZoneOffset.UTC));
    return challenge;
  }

  /** 아직 쓰지 않았고 만료 전이며 ID token nonce와 맞을 때만 소비한다. 호출자 트랜잭션 안에서 부른다. */
  public void consume(UUID challengeId, String nonce) {
    OffsetDateTime now = clock.instant().atOffset(ZoneOffset.UTC);
    int updated =
        jdbc.update(
            """
            UPDATE auth_challenges SET consumed_at = ?
            WHERE id = ? AND nonce_hash = ? AND consumed_at IS NULL AND expires_at > ?
            """,
            now,
            challengeId,
            Secrets.sha256Hex(nonce),
            now);
    if (updated != 1) {
      throw new AuthChallengeInvalidException();
    }
  }
}
