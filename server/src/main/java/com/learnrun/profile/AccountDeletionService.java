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
import java.util.Optional;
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
              AND purpose = 'DELETION'
            """,
            now.atOffset(ZoneOffset.UTC),
            userId,
            Secrets.sha256Hex(confirmationToken),
            now.atOffset(ZoneOffset.UTC));
    if (consumed != 1) {
      throw new BusinessRuleException(
          AuthErrorCodes.DELETION_CONFIRMATION_INVALID, "삭제 확인이 만료됐어요. 처음부터 다시 해 주세요.", Map.of());
    }
    // 차단된 계정은 인증에서 막히므로 여기서 이미 탈퇴 대기일 일은 없다. 그래도 같은 규칙으로 처리한다.
    return markPending(userId, now)
        .orElseThrow(
            () ->
                new BusinessRuleException(
                    AuthErrorCodes.DELETION_CONFIRMATION_INVALID,
                    "삭제 확인이 만료됐어요. 처음부터 다시 해 주세요.",
                    Map.of()));
  }

  /**
   * 016 운영자 탈퇴 처리(spec FR-022). challenge 확인만 빼고 {@link #confirm}과 같은 상태 전환·보관 기간·세션 폐기·이벤트를 쓴다. 이미
   * 탈퇴 대기면 아무것도 바꾸지 않고 빈 값이다. 계정이 없으면 {@link IllegalStateException}이다.
   */
  @Transactional
  public Optional<DeletionReceipt> requestByOperator(UUID userId) {
    changeLog.lockAccount(userId);
    return markPending(userId, now());
  }

  /**
   * ACTIVE일 때만 DELETION_PENDING으로 바꾸는 조건부 UPDATE다. 바뀐 행이 없으면(이미 탈퇴 대기) 세션 폐기·이벤트 없이 빈 값이다. 먼저 읽고 쓰지
   * 않으므로 동시에 두 요청이 와도 한쪽만 1행을 바꾼다(016 research R6).
   */
  private Optional<DeletionReceipt> markPending(UUID userId, Instant now) {
    DeletionReceipt receipt = new DeletionReceipt(now, now.plus(RETENTION));
    int changed =
        jdbc.update(
            "UPDATE users SET status = 'DELETION_PENDING', deletion_requested_at = ?, purge_at = ? WHERE id = ? AND status = 'ACTIVE'",
            receipt.deletionRequestedAt().atOffset(ZoneOffset.UTC),
            receipt.purgeAt().atOffset(ZoneOffset.UTC),
            userId);
    if (changed != 1) {
      return Optional.empty();
    }
    sessions.revokeAll(userId, now);
    // 소비자는 AFTER_COMMIT으로 받는다. 롤백되면 전달되지 않는다.
    events.publishEvent(new AccountDeletionRequested(this, userId, now));
    return Optional.of(receipt);
  }

  private Instant now() {
    return clock.instant().truncatedTo(ChronoUnit.MILLIS);
  }
}
