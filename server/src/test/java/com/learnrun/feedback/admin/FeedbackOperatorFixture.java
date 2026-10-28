package com.learnrun.feedback.admin;

import com.learnrun.admin.auth.OperatorClaims;
import com.learnrun.admin.auth.OperatorTokenService;
import com.learnrun.auth.Secrets;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/** 016의 실제 운영자 토큰·세션을 만든다. 앱 가입 계정이나 앱 access token은 재사용하지 않는다. */
final class FeedbackOperatorFixture {
  /** application-test.yml learnrun.operator.logins의 운영자 tailnet login(016 research R2). */
  static final String SUBJECT = "operator@example.com";

  static String token(JdbcTemplate jdbc, OperatorTokenService tokens, Clock clock) {
    UUID session = UUID.randomUUID();
    var now = clock.instant();
    var expires = now.plus(Duration.ofHours(8));
    String hash = Secrets.sha256Hex(SUBJECT);
    jdbc.update(
        "INSERT INTO operator_sessions(id, subject_hash, created_at, expires_at) VALUES (?, ?, ?, ?)",
        session,
        hash,
        now.atOffset(ZoneOffset.UTC),
        expires.atOffset(ZoneOffset.UTC));
    return tokens.issue(new OperatorClaims(hash, session, expires), now);
  }

  private FeedbackOperatorFixture() {}
}
