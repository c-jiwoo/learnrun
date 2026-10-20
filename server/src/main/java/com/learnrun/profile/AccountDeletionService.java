package com.learnrun.profile;

import com.learnrun.auth.AuthErrorCodes;
import com.learnrun.auth.Secrets;
import com.learnrun.auth.SessionService;
import com.learnrun.shared.error.BusinessRuleException;
import com.learnrun.shared.event.AccountDeletionRequested;
import com.learnrun.shared.sync.ChangeLogService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 계정 삭제(FR-004, research 4절). UI 두 번째 확인 뒤 일회성 확인 token으로 확정한다. 확정하면 바로 DELETION_PENDING으로 막고 모든
 * session을 폐기한다. 되돌리지 않는다. 행은 {@link AccountPurgeJob}이 지울 때까지 남겨 같은 Google subject 재가입을 막는다.
 */
@Service
@RequiredArgsConstructor
public class AccountDeletionService {
  public static final Duration CHALLENGE_TTL = Duration.ofMinutes(5);

  // 삭제 요청 뒤 보관 기간(FR-004 초안 30일).
  public static final Duration RETENTION = Duration.ofDays(30);

  private final JdbcTemplate jdbc;
  private final SessionService sessions;
  private final ChangeLogService changeLog;
  private final ApplicationEventPublisher events;
  private final Clock clock;

  @Transactional
  public DeletionChallenge createChallenge(UUID userId) {
    Instant now = now();
    String token = Secrets.randomToken();
    DeletionChallenge challenge = new DeletionChallenge(token, now.plus(CHALLENGE_TTL));
    jdbc.update(
        "INSERT INTO deletion_challenges (id, user_id, token_hash, created_at, expires_at) VALUES (?, ?, ?, ?, ?)",
        UUID.randomUUID(),
        userId,
        Secrets.sha256Hex(token),
        now.atOffset(ZoneOffset.UTC),
        challenge.expiresAt().atOffset(ZoneOffset.UTC));
    return challenge;
  }

  @Transactional
  public DeletionReceipt confirm(UUID userId, String confirmationToken) {
    changeLog.lockAccount(userId);
    Instant now = now();
    int consumed =
        jdbc.update(
            """
            UPDATE deletion_challenges SET consumed_at = ?
            WHERE user_id = ? AND token_hash = ? AND consumed_at IS NULL AND expires_at > ?
            """,
            now.atOffset(ZoneOffset.UTC),
            userId,
            Secrets.sha256Hex(confirmationToken),
            now.atOffset(ZoneOffset.UTC));
    if (consumed != 1) {
      throw new BusinessRuleException(
          AuthErrorCodes.DELETION_CONFIRMATION_INVALID, "삭제 확인이 만료됐어요. 처음부터 다시 해 주세요.", Map.of());
    }
    DeletionReceipt receipt = new DeletionReceipt(now, now.plus(RETENTION));
    jdbc.update(
        "UPDATE users SET status = 'DELETION_PENDING', deletion_requested_at = ?, purge_at = ? WHERE id = ? AND status = 'ACTIVE'",
        receipt.deletionRequestedAt().atOffset(ZoneOffset.UTC),
        receipt.purgeAt().atOffset(ZoneOffset.UTC),
        userId);
    sessions.revokeAll(userId, now);
    // 소비자는 AFTER_COMMIT으로 받는다. 롤백되면 전달되지 않는다.
    events.publishEvent(new AccountDeletionRequested(this, userId, now));
    return receipt;
  }

  private Instant now() {
    return clock.instant().truncatedTo(ChronoUnit.MILLIS);
  }
}
